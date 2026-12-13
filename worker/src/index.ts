import {
  STRICT_GROUNDING_SYSTEM_PROMPT,
  extractJsonObject,
  isAllowedTextModel,
  minimizeJob,
  minimizeProfile,
  type MinimalJobInput,
  type MinimalProfileInput,
} from './aiPrompts.ts';
import { processResumeUpload } from './resumeExtractor.ts';

export interface WorkersAiBinding {
  run(model: string, input: { messages: Array<{ role: string; content: string }>; max_tokens?: number }): Promise<unknown>;
}

export interface Env {
  AI?: WorkersAiBinding;
  CLOUDFLARE_ACCOUNT_ID?: string;
  CLOUDFLARE_API_TOKEN?: string;
  WORKERS_AI_MODEL?: string;
  ALLOWED_ORIGINS?: string;
  SUPABASE_URL?: string;
  SUPABASE_ANON_KEY?: string;
  SUPABASE_SERVICE_ROLE_KEY?: string;
}

const DEFAULT_MODEL = '@cf/meta/llama-3.1-8b-instruct';

function corsHeaders(request: Request, env: Env): Record<string, string> {
  const origin = request.headers.get('Origin') || '';
  const allowed = (env.ALLOWED_ORIGINS || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);

  const allowOrigin =
    origin && (allowed.includes(origin) || origin.startsWith('http://localhost:') || origin.startsWith('http://127.0.0.1:'))
      ? origin
      : allowed[0] || '';

  const headers: Record<string, string> = {
    'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
    'Access-Control-Allow-Headers': 'Content-Type, Authorization',
    Vary: 'Origin',
  };
  if (allowOrigin) {
    headers['Access-Control-Allow-Origin'] = allowOrigin;
  }
  return headers;
}

function jsonResponse(body: unknown, status: number, headers: Record<string, string>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      ...headers,
    },
  });
}

async function runWorkersAi(env: Env, userPrompt: string, maxTokens = 900): Promise<string> {
  const model = (env.WORKERS_AI_MODEL || DEFAULT_MODEL).trim();
  if (!isAllowedTextModel(model)) {
    throw new Error('Modelo configurado nao e um modelo de texto valido para o CareerHub.');
  }

  const messages = [
    { role: 'system', content: STRICT_GROUNDING_SYSTEM_PROMPT },
    { role: 'user', content: userPrompt },
  ];

  if (env.AI) {
    const res = (await env.AI.run(model, { messages, max_tokens: maxTokens })) as { response?: string };
    if (!res?.response) {
      throw new Error('Workers AI nao retornou conteudo de texto.');
    }
    return res.response;
  }

  if (env.CLOUDFLARE_ACCOUNT_ID && env.CLOUDFLARE_API_TOKEN) {
    const endpoint = `https://api.cloudflare.com/client/v4/accounts/${encodeURIComponent(
      env.CLOUDFLARE_ACCOUNT_ID
    )}/ai/run/${model}`;

    const res = await fetch(endpoint, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${env.CLOUDFLARE_API_TOKEN}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({ messages, max_tokens: maxTokens }),
    });
    if (!res.ok) {
      throw new Error(`Cloudflare Workers AI respondeu HTTP ${res.status}.`);
    }
    const payload = (await res.json()) as { success?: boolean; result?: { response?: string } };
    const text = payload?.result?.response;
    if (!payload?.success || !text) {
      throw new Error('Resposta invalida da API Cloudflare Workers AI.');
    }
    return text;
  }

  throw new Error('Cloudflare Workers AI nao configurado no ambiente do servidor.');
}

function requireConsent(body: Record<string, unknown>, headers: Record<string, string>): Response | null {
  if (body.consentGranted !== true) {
    return jsonResponse(
      {
        error: 'Consentimento explicito obrigatorio antes de enviar dados pessoais ou textos para IA.',
        code: 'CONSENT_REQUIRED',
      },
      403,
      headers
    );
  }
  return null;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const headers = corsHeaders(request, env);

    if (request.method === 'OPTIONS') {
      return new Response(null, { status: 204, headers });
    }

    const url = new URL(request.url);
    const path = url.pathname;

    if (path === '/api/health' && request.method === 'GET') {
      const model = (env.WORKERS_AI_MODEL || DEFAULT_MODEL).trim();
      const aiConfigured = Boolean(env.AI || (env.CLOUDFLARE_ACCOUNT_ID && env.CLOUDFLARE_API_TOKEN));
      return jsonResponse(
        {
          ok: true,
          aiConfigured,
          model: isAllowedTextModel(model) ? model : 'invalid',
        },
        200,
        headers
      );
    }

    if (path === '/api/resume/extract' && request.method === 'POST') {
      try {
        const contentType = request.headers.get('Content-Type') || '';
        if (!contentType.includes('multipart/form-data')) {
          return jsonResponse({ error: 'Envie multipart/form-data com campo file.' }, 400, headers);
        }
        const form = await request.formData();
        const file = form.get('file');
        if (!(file instanceof File)) {
          return jsonResponse({ error: 'Arquivo ausente no campo file.' }, 400, headers);
        }
        const bytes = new Uint8Array(await file.arrayBuffer());
        const result = await processResumeUpload(file.name, file.type, bytes);
        return jsonResponse(result, result.state === 'INVALID_FORMAT' ? 400 : 200, headers);
      } catch {
        return jsonResponse(
          { error: 'Falha recuperavel ao processar o arquivo enviado.', state: 'RECOVERABLE_ERROR' },
          500,
          headers
        );
      }
    }

    if (request.method !== 'POST') {
      return jsonResponse({ error: 'Metodo nao suportado.' }, 405, headers);
    }

    let body: Record<string, unknown>;
    try {
      body = (await request.json()) as Record<string, unknown>;
    } catch {
      return jsonResponse({ error: 'Corpo JSON invalido.' }, 400, headers);
    }

    try {
      if (path === '/api/ai/chat') {
        const consentErr = requireConsent(body, headers);
        if (consentErr) return consentErr;

        const question = String(body.question || '').trim().slice(0, 600);
        if (!question) {
          return jsonResponse({ error: 'Pergunta obrigatoria.' }, 400, headers);
        }
        const profile = minimizeProfile(body.profile as MinimalProfileInput);
        const focusedJob = minimizeJob(body.focusedJob as MinimalJobInput);
        const availableJobs = Array.isArray(body.availableJobs)
          ? body.availableJobs.slice(0, 5).map((j) => minimizeJob(j as MinimalJobInput)).filter(Boolean)
          : [];

        const prompt = `Tarefa: Responder duvida de carreira/busca no CareerHub.
Pergunta da pessoa: ${JSON.stringify(question)}
Perfil confirmado: ${JSON.stringify(profile)}
Vaga em foco: ${JSON.stringify(focusedJob)}
Resumo de vagas disponiveis (apenas contexto): ${JSON.stringify(availableJobs)}

Retorne JSON com exatas chaves:
{
  "answer": "texto em pt-BR citando a fonte quando falar da vaga, separando dado confirmado de sugestao",
  "proposedFilters": { "query": "", "eligibleCountry": "", "technology": "", "seniority": "", "onlyWithSalary": false } | null,
  "referencedJobId": "string | null",
  "referencedJobTitle": "string | null",
  "sourceUrl": "string | null"
}`;

        const raw = await runWorkersAi(env, prompt, 800);
        const parsed = extractJsonObject(raw);
        const answer = typeof parsed.answer === 'string' && parsed.answer.trim() ? parsed.answer.trim() : '';
        if (!answer) {
          throw new Error('Resposta vazia do provedor de IA.');
        }
        return jsonResponse(
          {
            answer,
            proposedFilters: parsed.proposedFilters && typeof parsed.proposedFilters === 'object' ? parsed.proposedFilters : null,
            referencedJobId: typeof parsed.referencedJobId === 'string' ? parsed.referencedJobId : null,
            referencedJobTitle: typeof parsed.referencedJobTitle === 'string' ? parsed.referencedJobTitle : null,
            sourceUrl: typeof parsed.sourceUrl === 'string' ? parsed.sourceUrl : null,
          },
          200,
          headers
        );
      }

      if (path === '/api/ai/interview/question') {
        const consentErr = requireConsent(body, headers);
        if (consentErr) return consentErr;

        const job = minimizeJob(body.job as MinimalJobInput);
        if (!job) return jsonResponse({ error: 'Vaga obrigatoria.' }, 400, headers);
        const profile = minimizeProfile(body.profile as MinimalProfileInput);
        const mode = String(body.mode || 'JOB_QUESTIONS');
        const turnIndex = Number(body.turnIndex || 0);

        const prompt = `Tarefa: Gerar UMA pergunta de simulacao de entrevista por texto (nao e previsao das perguntas reais da empresa).
Modalidade: ${mode === 'STAR_STRUCTURE' ? 'Estruturar resposta com experiencias reais (STAR)' : 'Perguntas praticas relacionadas a vaga'}
Numero da pergunta: ${turnIndex + 1}
Vaga: ${JSON.stringify(job)}
Perfil confirmado: ${JSON.stringify(profile)}

Retorne JSON:
{ "question": "string com uma unica pergunta objetiva em pt-BR" }`;

        const raw = await runWorkersAi(env, prompt, 350);
        const parsed = extractJsonObject(raw);
        const question = typeof parsed.question === 'string' && parsed.question.trim() ? parsed.question.trim() : '';
        if (!question) throw new Error('Pergunta invalida gerada pela IA.');
        return jsonResponse({ question }, 200, headers);
      }

      if (path === '/api/ai/interview/evaluate') {
        const consentErr = requireConsent(body, headers);
        if (consentErr) return consentErr;

        const job = minimizeJob(body.job as MinimalJobInput);
        const question = String(body.question || '').trim().slice(0, 500);
        const answer = String(body.answer || '').trim().slice(0, 2000);
        const mode = String(body.mode || 'JOB_QUESTIONS');
        if (!job || !question || !answer) {
          return jsonResponse({ error: 'Vaga, pergunta e resposta sao obrigatorias.' }, 400, headers);
        }

        const prompt = `Tarefa: Avaliar resposta real do candidato sem inventar fatos nem dar nota numerica.
Modalidade: ${mode}
Vaga: ${JSON.stringify(job)}
Pergunta feita: ${JSON.stringify(question)}
Resposta real enviada pelo usuario: ${JSON.stringify(answer)}

Retorne JSON:
{
  "clarityNote": "analise sobre clareza",
  "specificityNote": "analise sobre especificidade sem fabricar metricas",
  "requirementAlignmentNote": "relacao com requisitos publicados da vaga",
  "starTip": "orientacao pratica de estrutura STAR"
}`;

        const raw = await runWorkersAi(env, prompt, 550);
        const parsed = extractJsonObject(raw);
        return jsonResponse(
          {
            clarityNote: String(parsed.clarityNote || ''),
            specificityNote: String(parsed.specificityNote || ''),
            requirementAlignmentNote: String(parsed.requirementAlignmentNote || ''),
            starTip: String(parsed.starTip || ''),
          },
          200,
          headers
        );
      }

      if (path === '/api/ai/interview/summarize') {
        const consentErr = requireConsent(body, headers);
        if (consentErr) return consentErr;

        const job = minimizeJob(body.job as MinimalJobInput);
        const turns = Array.isArray(body.turns) ? body.turns.slice(0, 12) : [];
        if (!job) return jsonResponse({ error: 'Vaga obrigatoria.' }, 400, headers);

        const prompt = `Tarefa: Resumir sessao de pratica de entrevista (pontos fortes observados e itens para revisar, sem inventar fatos).
Vaga: ${JSON.stringify(job)}
Turnos: ${JSON.stringify(turns)}

Retorne JSON:
{ "summary": "resumo em pt-BR citando que e uma simulacao textual e nao preve perguntas reais da empresa" }`;

        const raw = await runWorkersAi(env, prompt, 550);
        const parsed = extractJsonObject(raw);
        const summary = typeof parsed.summary === 'string' && parsed.summary.trim() ? parsed.summary.trim() : '';
        if (!summary) throw new Error('Resumo invalido.');
        return jsonResponse({ summary }, 200, headers);
      }

      if (path === '/api/ai/resume/suggest') {
        const consentErr = requireConsent(body, headers);
        if (consentErr) return consentErr;

        const sections = (body.sections && typeof body.sections === 'object' ? body.sections : {}) as Record<string, unknown>;
        const targetJob = minimizeJob(body.targetJob as MinimalJobInput);
        const profile = minimizeProfile(body.profile as MinimalProfileInput);
        const language = body.language === 'en' ? 'en' : 'pt-BR';

        const prompt = `Tarefa: Gerar ate 3 sugestoes de rascunho de curriculo no idioma ${language} usando EXCLUSIVAMENTE fatos confirmados.
NAO invente formacao, empresas, cargos, datas, metricas ou competencias.
Secoes atuais do curriculo: ${JSON.stringify(sections)}
Perfil confirmado: ${JSON.stringify(profile)}
Vaga alvo opcional: ${JSON.stringify(targetJob)}

Retorne JSON:
{
  "suggestions": [
    {
      "sectionName": "Resumo profissional | Competencias | Experiencias",
      "suggestedText": "rascunho revisavel no idioma ${language}",
      "rationale": "explicacao em pt-BR distinguindo fato confirmado de sugestao"
    }
  ]
}`;

        const raw = await runWorkersAi(env, prompt, 900);
        const parsed = extractJsonObject(raw);
        const suggestions = Array.isArray(parsed.suggestions) ? parsed.suggestions.slice(0, 3) : [];
        if (suggestions.length === 0) throw new Error('Nenhuma sugestao valida gerada.');
        return jsonResponse({ suggestions }, 200, headers);
      }

      if (path === '/api/ai/reflection') {
        const consentErr = requireConsent(body, headers);
        if (consentErr) return consentErr;

        const application = (body.application && typeof body.application === 'object'
          ? body.application
          : {}) as Record<string, unknown>;
        const job = minimizeJob(body.job as MinimalJobInput);
        const profile = minimizeProfile(body.profile as MinimalProfileInput);
        const hasCompanyFeedback = String(application.companyFeedback || '').trim().length > 0;

        const prompt = `Tarefa: Apoiar reflexao pos-candidatura com no maximo 3 proximas acoes praticas.
REGRA CRITICA: ${
          hasCompanyFeedback
            ? 'Ha retorno real informado pela pessoa; cite-o separadamente dos requisitos da vaga e do perfil.'
            : 'NAO HA retorno da empresa. Voce DEVE declarar explicitamente que o motivo do resultado e desconhecido e NAO inferir causa de rejeicao nem capacidade profissional.'
        }
Candidatura: ${JSON.stringify({
          jobTitle: application.jobTitle,
          company: application.company,
          status: application.status,
          companyFeedback: String(application.companyFeedback || '').slice(0, 600),
          personalReflection: String(application.personalReflection || '').slice(0, 600),
        })}
Vaga: ${JSON.stringify(job)}
Perfil confirmado: ${JSON.stringify(profile)}

Retorne JSON:
{
  "summary": "resumo em pt-BR",
  "evidenceBreakdown": ["Fonte da vaga: ...", "Perfil confirmado: ...", "Retorno informado: ..."],
  "suggestedActions": [
    { "title": "acao pequena e pratica", "evidenceSource": "origem da evidencia" }
  ]
}`;

        const raw = await runWorkersAi(env, prompt, 800);
        const parsed = extractJsonObject(raw);
        const suggestedActions = Array.isArray(parsed.suggestedActions) ? parsed.suggestedActions.slice(0, 3) : [];
        return jsonResponse(
          {
            summary: String(parsed.summary || ''),
            evidenceBreakdown: Array.isArray(parsed.evidenceBreakdown) ? parsed.evidenceBreakdown.map(String) : [],
            suggestedActions,
          },
          200,
          headers
        );
      }

      return jsonResponse({ error: 'Rota nao encontrada.' }, 404, headers);
    } catch (err) {
      const message = err instanceof Error ? err.message : 'Falha ao consultar servico de IA.';
      return jsonResponse(
        {
          error: message,
          recoverable: true,
        },
        502,
        headers
      );
    }
  },
};
