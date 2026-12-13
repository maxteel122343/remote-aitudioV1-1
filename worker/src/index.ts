import {
  STRICT_GROUNDING_SYSTEM_PROMPT,
  extractJsonObject,
  isAllowedTextModel,
  minimizeJob,
  minimizeProfile,
  type MinimalJobInput,
  type MinimalProfileInput,
} from './aiPrompts.ts';
import { MAX_RESUME_FILE_BYTES, processResumeUpload } from './resumeExtractor.ts';

export interface WorkersAiBinding {
  run(model: string, input: { messages: Array<{ role: string; content: string }>; max_tokens?: number }): Promise<unknown>;
}

export interface RateLimiterBinding {
  limit(options: { key: string }): Promise<{ success: boolean }>;
}

export interface Env {
  AI?: WorkersAiBinding;
  RATE_LIMITER?: RateLimiterBinding;
  CLOUDFLARE_ACCOUNT_ID?: string;
  CLOUDFLARE_API_TOKEN?: string;
  WORKERS_AI_MODEL?: string;
  ALLOWED_ORIGINS?: string;
  SUPABASE_URL?: string;
  SUPABASE_ANON_KEY?: string;
}

const DEFAULT_MODEL = '@cf/meta/llama-3.3-70b-instruct-fp8-fast';
const MAX_JSON_BODY_BYTES = 64 * 1024; // 64 KB
const MAX_MULTIPART_BYTES = MAX_RESUME_FILE_BYTES + 512 * 1024; // 10 MB + multipart boundary overhead

function parseAllowedOrigins(env: Env): string[] {
  return (env.ALLOWED_ORIGINS || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);
}

function buildSecurityHeaders(corsOrigin: string | null): Record<string, string> {
  const headers: Record<string, string> = {
    'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
    'Access-Control-Allow-Headers': 'Content-Type, Authorization',
    'X-Content-Type-Options': 'nosniff',
    'Cache-Control': 'no-store',
    Vary: 'Origin',
  };
  if (corsOrigin) {
    headers['Access-Control-Allow-Origin'] = corsOrigin;
  }
  return headers;
}

function evaluateCors(request: Request, env: Env): {
  allowed: boolean;
  headers: Record<string, string>;
} {
  const origin = request.headers.get('Origin')?.trim() || '';
  if (!origin) {
    // Requisicoes nativas (Android / servidor) sem cabecalho Origin de navegador
    return { allowed: true, headers: buildSecurityHeaders(null) };
  }
  const allowedList = parseAllowedOrigins(env);
  if (!allowedList.includes(origin)) {
    return { allowed: false, headers: buildSecurityHeaders(null) };
  }
  return { allowed: true, headers: buildSecurityHeaders(origin) };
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

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === 'object' && !Array.isArray(value);
}

async function verifySupabaseSession(
  request: Request,
  env: Env,
  headers: Record<string, string>
): Promise<{ ok: true; userId: string } | { ok: false; response: Response }> {
  const authHeader = request.headers.get('Authorization')?.trim() || '';
  const match = /^Bearer\s+(\S+)$/i.exec(authHeader);
  if (!match) {
    return {
      ok: false,
      response: jsonResponse(
        {
          error: 'Autenticacao Supabase obrigatoria (Authorization: Bearer <token>).',
          code: 'AUTH_REQUIRED',
        },
        401,
        headers
      ),
    };
  }
  const token = match[1];
  if (token.length < 20 || token.length > 8192) {
    return {
      ok: false,
      response: jsonResponse(
        { error: 'Token de autenticacao invalido.', code: 'INVALID_TOKEN' },
        401,
        headers
      ),
    };
  }

  const supabaseUrl = (env.SUPABASE_URL || '').trim().replace(/\/+$/, '');
  const supabaseAnonKey = (env.SUPABASE_ANON_KEY || '').trim();
  if (!supabaseUrl || !supabaseAnonKey) {
    return {
      ok: false,
      response: jsonResponse(
        {
          error: 'Validacao de autenticacao Supabase nao configurada no Worker.',
          code: 'AUTH_NOT_CONFIGURED',
        },
        503,
        headers
      ),
    };
  }

  let authRes: Response;
  try {
    authRes = await fetch(`${supabaseUrl}/auth/v1/user`, {
      method: 'GET',
      headers: {
        apikey: supabaseAnonKey,
        Authorization: `Bearer ${token}`,
      },
    });
  } catch {
    return {
      ok: false,
      response: jsonResponse(
        { error: 'Nao foi possivel validar a sessao com o servidor de autenticacao.', code: 'AUTH_UNAVAILABLE' },
        503,
        headers
      ),
    };
  }

  if (authRes.status === 401 || authRes.status === 403) {
    return {
      ok: false,
      response: jsonResponse(
        { error: 'Sessao invalida ou expirada. Faca login novamente.', code: 'INVALID_TOKEN' },
        401,
        headers
      ),
    };
  }

  if (!authRes.ok) {
    return {
      ok: false,
      response: jsonResponse(
        { error: 'Falha ao verificar autenticacao no servidor.', code: 'AUTH_UNAVAILABLE' },
        503,
        headers
      ),
    };
  }

  const userPayload = (await authRes.json().catch(() => null)) as { id?: unknown } | null;
  const userId = typeof userPayload?.id === 'string' ? userPayload.id.trim() : '';
  if (!userId) {
    return {
      ok: false,
      response: jsonResponse(
        { error: 'Token sem identificador de usuario valido.', code: 'INVALID_TOKEN' },
        401,
        headers
      ),
    };
  }

  return { ok: true, userId };
}

async function enforceRateLimit(
  env: Env,
  bucket: 'ai' | 'resume',
  authenticatedUserId: string,
  headers: Record<string, string>
): Promise<Response | null> {
  if (!env.RATE_LIMITER) {
    return jsonResponse(
      {
        error: 'Limitador distribuido (RATE_LIMITER) nao configurado no Worker.',
        code: 'RATE_LIMITER_NOT_CONFIGURED',
      },
      503,
      headers
    );
  }
  const result = await env.RATE_LIMITER.limit({ key: `${bucket}:${authenticatedUserId}` });
  if (!result?.success) {
    return jsonResponse(
      {
        error: 'Limite de requisicoes atingido. Aguarde alguns instantes antes de tentar novamente.',
        code: 'RATE_LIMIT_EXCEEDED',
      },
      429,
      { ...headers, 'Retry-After': '60' }
    );
  }
  return null;
}

async function readBoundedJsonBody(
  request: Request,
  headers: Record<string, string>
): Promise<{ ok: true; body: Record<string, unknown> } | { ok: false; response: Response }> {
  const contentType = (request.headers.get('Content-Type') || '').toLowerCase();
  if (!contentType.includes('application/json')) {
    return {
      ok: false,
      response: jsonResponse(
        { error: 'Content-Type deve ser application/json.', code: 'INVALID_CONTENT_TYPE' },
        415,
        headers
      ),
    };
  }

  const contentLength = Number(request.headers.get('Content-Length') || '0');
  if (Number.isFinite(contentLength) && contentLength > MAX_JSON_BODY_BYTES) {
    return {
      ok: false,
      response: jsonResponse(
        { error: 'Payload excede o limite maximo de 64 KB.', code: 'PAYLOAD_TOO_LARGE' },
        413,
        headers
      ),
    };
  }

  const rawText = await request.text();
  if (new TextEncoder().encode(rawText).byteLength > MAX_JSON_BODY_BYTES) {
    return {
      ok: false,
      response: jsonResponse(
        { error: 'Payload excede o limite maximo de 64 KB.', code: 'PAYLOAD_TOO_LARGE' },
        413,
        headers
      ),
    };
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(rawText);
  } catch {
    return {
      ok: false,
      response: jsonResponse({ error: 'Corpo JSON invalido.', code: 'INVALID_JSON' }, 400, headers),
    };
  }

  if (!isPlainObject(parsed)) {
    return {
      ok: false,
      response: jsonResponse(
        { error: 'Corpo JSON deve ser um objeto valido.', code: 'INVALID_PAYLOAD' },
        400,
        headers
      ),
    };
  }

  return { ok: true, body: parsed };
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

function requireConsentFlag(consentGranted: unknown, headers: Record<string, string>): Response | null {
  if (consentGranted !== true && consentGranted !== 'true') {
    return jsonResponse(
      {
        error: 'Consentimento explicito obrigatorio antes de enviar dados pessoais, curriculos ou textos.',
        code: 'CONSENT_REQUIRED',
      },
      403,
      headers
    );
  }
  return null;
}

async function fetchJobFeedJson(url: string, cacheTtl: number): Promise<unknown> {
  const init: RequestInit & { cf: { cacheEverything: boolean; cacheTtl: number } } = {
    headers: { Accept: 'application/json' },
    cf: { cacheEverything: true, cacheTtl },
  };
  const response = await fetch(url, init);
  if (!response.ok) {
    throw new Error(`Job feed returned HTTP ${response.status}.`);
  }
  return response.json();
}

async function fetchHimalayasFeed(): Promise<{ jobs: Record<string, unknown>[] }> {
  const jobs: Record<string, unknown>[] = [];
  let cursor = '';
  const maxPages = 5;

  for (let page = 0; page < maxPages; page++) {
    const url = new URL('https://himalayas.app/jobs/api');
    url.searchParams.set('limit', '20');
    if (cursor) url.searchParams.set('cursor', cursor);

    const payload = await fetchJobFeedJson(url.toString(), 7200);
    if (!isPlainObject(payload) || !Array.isArray(payload.jobs)) {
      throw new Error('Himalayas returned an invalid feed.');
    }
    jobs.push(...payload.jobs.filter(isPlainObject));

    if (typeof payload.nextCursor !== 'string' || !payload.nextCursor) break;
    cursor = payload.nextCursor;
  }

  return { jobs };
}

async function fetchJobicyFeed(): Promise<Record<string, unknown>> {
  const payload = await fetchJobFeedJson('https://jobicy.com/api/jobs?count=100&geo=latam', 600);
  if (!isPlainObject(payload) || !Array.isArray(payload.jobs)) {
    throw new Error('Jobicy returned an invalid feed.');
  }
  return payload;
}

async function fetchRemoteOkFeed(): Promise<Record<string, unknown>[]> {
  const payload = await fetchJobFeedJson('https://remoteok.com/api', 600);
  if (!Array.isArray(payload)) {
    throw new Error('Remote OK returned an invalid feed.');
  }
  return payload.filter(isPlainObject);
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const cors = evaluateCors(request, env);
    if (!cors.allowed) {
      return jsonResponse(
        { error: 'Origem CORS nao autorizada.', code: 'CORS_ORIGIN_DENIED' },
        403,
        cors.headers
      );
    }
    const headers = cors.headers;

    if (request.method === 'OPTIONS') {
      return new Response(null, { status: 204, headers });
    }

    const url = new URL(request.url);
    const path = url.pathname;

    if (path === '/api/health' && request.method === 'GET') {
      const model = (env.WORKERS_AI_MODEL || DEFAULT_MODEL).trim();
      const aiConfigured = Boolean(env.AI || (env.CLOUDFLARE_ACCOUNT_ID && env.CLOUDFLARE_API_TOKEN));
      const authConfigured = Boolean((env.SUPABASE_URL || '').trim() && (env.SUPABASE_ANON_KEY || '').trim());
      return jsonResponse(
        {
          ok: true,
          aiConfigured,
          authConfigured,
          rateLimiterConfigured: Boolean(env.RATE_LIMITER),
          model: isAllowedTextModel(model) ? model : 'invalid',
        },
        200,
        headers
      );
    }

    if (request.method === 'GET' && path.startsWith('/api/jobs/')) {
      try {
        let payload: unknown;
        if (path === '/api/jobs/himalayas') {
          payload = await fetchHimalayasFeed();
        } else if (path === '/api/jobs/jobicy') {
          payload = await fetchJobicyFeed();
        } else if (path === '/api/jobs/remoteok') {
          payload = await fetchRemoteOkFeed();
        } else {
          return jsonResponse({ error: 'Fonte de vagas nao encontrada.', code: 'NOT_FOUND' }, 404, headers);
        }
        return jsonResponse(payload, 200, { ...headers, 'Cache-Control': 'public, max-age=300' });
      } catch (error) {
        console.error(
          'Job feed upstream failed',
          path,
          error instanceof Error ? error.message : 'Unknown upstream error.',
        );
        return jsonResponse(
          { error: 'Nao foi possivel consultar esta fonte de vagas.', code: 'JOB_SOURCE_UNAVAILABLE' },
          502,
          headers,
        );
      }
    }

    if (request.method !== 'POST') {
      return jsonResponse({ error: 'Metodo nao suportado.', code: 'METHOD_NOT_ALLOWED' }, 405, headers);
    }

    if (path !== '/api/resume/extract' && !path.startsWith('/api/ai/')) {
      return jsonResponse({ error: 'Rota nao encontrada.', code: 'NOT_FOUND' }, 404, headers);
    }

    // Autenticacao obrigatoria em todas as rotas de extracao de curriculo e IA
    const auth = await verifySupabaseSession(request, env, headers);
    if (!auth.ok) return auth.response;

    // Rate limiting distribuido vinculado exclusivamente ao userId verificado no JWT
    const rateBucket = path === '/api/resume/extract' ? 'resume' : 'ai';
    const rateErr = await enforceRateLimit(env, rateBucket, auth.userId, headers);
    if (rateErr) return rateErr;

    if (path === '/api/resume/extract') {
      try {
        const contentType = (request.headers.get('Content-Type') || '').toLowerCase();
        if (!contentType.includes('multipart/form-data')) {
          return jsonResponse(
            { error: 'Envie multipart/form-data com os campos consentGranted=true e file.', code: 'INVALID_CONTENT_TYPE' },
            400,
            headers
          );
        }
        const contentLength = Number(request.headers.get('Content-Length') || '0');
        if (Number.isFinite(contentLength) && contentLength > MAX_MULTIPART_BYTES) {
          return jsonResponse(
            { error: 'Arquivo excede o limite maximo de 10 MB.', code: 'FILE_TOO_LARGE' },
            413,
            headers
          );
        }

        const form = await request.formData();
        const consentErr = requireConsentFlag(form.get('consentGranted'), headers);
        if (consentErr) return consentErr;

        const file = form.get('file');
        if (!(file instanceof File)) {
          return jsonResponse({ error: 'Arquivo ausente no campo file.', code: 'INVALID_PAYLOAD' }, 400, headers);
        }
        if (file.size > MAX_RESUME_FILE_BYTES) {
          return jsonResponse(
            { error: 'O arquivo excede o limite de 10 MB.', code: 'FILE_TOO_LARGE', state: 'INVALID_FORMAT' },
            413,
            headers
          );
        }

        const bytes = new Uint8Array(await file.arrayBuffer());
        if (bytes.byteLength > MAX_RESUME_FILE_BYTES) {
          return jsonResponse(
            { error: 'O arquivo excede o limite de 10 MB.', code: 'FILE_TOO_LARGE', state: 'INVALID_FORMAT' },
            413,
            headers
          );
        }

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

    const bodyResult = await readBoundedJsonBody(request, headers);
    if (!bodyResult.ok) return bodyResult.response;
    const body = bodyResult.body;

    const consentErr = requireConsentFlag(body.consentGranted === true, headers);
    if (consentErr) return consentErr;

    try {
      if (path === '/api/ai/chat') {
        if (typeof body.question !== 'string') {
          return jsonResponse({ error: 'Campo question deve ser texto.', code: 'INVALID_PAYLOAD' }, 400, headers);
        }
        const question = body.question.trim().slice(0, 600);
        if (!question) {
          return jsonResponse({ error: 'Pergunta obrigatoria.', code: 'INVALID_PAYLOAD' }, 400, headers);
        }
        const profile = minimizeProfile(isPlainObject(body.profile) ? (body.profile as MinimalProfileInput) : null);
        const focusedJob = minimizeJob(isPlainObject(body.focusedJob) ? (body.focusedJob as MinimalJobInput) : null);
        const availableJobs = Array.isArray(body.availableJobs)
          ? body.availableJobs
              .slice(0, 5)
              .map((j) => (isPlainObject(j) ? minimizeJob(j as MinimalJobInput) : null))
              .filter(Boolean)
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
            proposedFilters: isPlainObject(parsed.proposedFilters) ? parsed.proposedFilters : null,
            referencedJobId: typeof parsed.referencedJobId === 'string' ? parsed.referencedJobId : null,
            referencedJobTitle: typeof parsed.referencedJobTitle === 'string' ? parsed.referencedJobTitle : null,
            sourceUrl: typeof parsed.sourceUrl === 'string' ? parsed.sourceUrl : null,
          },
          200,
          headers
        );
      }

      if (path === '/api/ai/interview/question') {
        const job = isPlainObject(body.job) ? minimizeJob(body.job as MinimalJobInput) : null;
        if (!job || !job.title) {
          return jsonResponse({ error: 'Vaga valida obrigatoria.', code: 'INVALID_PAYLOAD' }, 400, headers);
        }
        const profile = minimizeProfile(isPlainObject(body.profile) ? (body.profile as MinimalProfileInput) : null);
        const mode = body.mode === 'STAR_STRUCTURE' ? 'STAR_STRUCTURE' : body.mode === 'JOB_QUESTIONS' || body.mode == null ? 'JOB_QUESTIONS' : null;
        if (!mode) {
          return jsonResponse({ error: 'Modalidade de entrevista invalida.', code: 'INVALID_PAYLOAD' }, 400, headers);
        }
        const turnIndex = body.turnIndex == null ? 0 : Number(body.turnIndex);
        if (!Number.isInteger(turnIndex) || turnIndex < 0 || turnIndex > 20) {
          return jsonResponse({ error: 'turnIndex invalido.', code: 'INVALID_PAYLOAD' }, 400, headers);
        }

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
        const job = isPlainObject(body.job) ? minimizeJob(body.job as MinimalJobInput) : null;
        const question = typeof body.question === 'string' ? body.question.trim().slice(0, 500) : '';
        const answer = typeof body.answer === 'string' ? body.answer.trim().slice(0, 2000) : '';
        const mode = body.mode === 'STAR_STRUCTURE' ? 'STAR_STRUCTURE' : body.mode === 'JOB_QUESTIONS' || body.mode == null ? 'JOB_QUESTIONS' : null;
        if (!job || !job.title || !question || !answer || !mode) {
          return jsonResponse({ error: 'Vaga, pergunta, resposta e modalidade sao obrigatorias.', code: 'INVALID_PAYLOAD' }, 400, headers);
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
        const job = isPlainObject(body.job) ? minimizeJob(body.job as MinimalJobInput) : null;
        if (!job || !job.title || !Array.isArray(body.turns)) {
          return jsonResponse({ error: 'Vaga e turnos validos sao obrigatorios.', code: 'INVALID_PAYLOAD' }, 400, headers);
        }
        const turns = body.turns.slice(0, 12).filter(isPlainObject).map((t) => ({
          question: String(t.question || '').slice(0, 500),
          answer: String(t.answer || '').slice(0, 2000),
          skipped: Boolean(t.skipped),
        }));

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
        if (!isPlainObject(body.sections)) {
          return jsonResponse({ error: 'Secoes do curriculo invalidas.', code: 'INVALID_PAYLOAD' }, 400, headers);
        }
        const rawSections = body.sections;
        const sections = {
          headline: String(rawSections.headline || '').slice(0, 200),
          summary: String(rawSections.summary || '').slice(0, 1200),
          experience: String(rawSections.experience || '').slice(0, 2500),
          skills: String(rawSections.skills || '').slice(0, 400),
          education: String(rawSections.education || '').slice(0, 400),
          languages: String(rawSections.languages || '').slice(0, 200),
        };
        const targetJob = isPlainObject(body.targetJob) ? minimizeJob(body.targetJob as MinimalJobInput) : null;
        const profile = minimizeProfile(isPlainObject(body.profile) ? (body.profile as MinimalProfileInput) : null);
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
        if (!isPlainObject(body.application)) {
          return jsonResponse({ error: 'Dados da candidatura invalidos.', code: 'INVALID_PAYLOAD' }, 400, headers);
        }
        const application = body.application;
        const job = isPlainObject(body.job) ? minimizeJob(body.job as MinimalJobInput) : null;
        const profile = minimizeProfile(isPlainObject(body.profile) ? (body.profile as MinimalProfileInput) : null);
        const hasCompanyFeedback = String(application.companyFeedback || '').trim().length > 0;

        const prompt = `Tarefa: Apoiar reflexao pos-candidatura com no maximo 3 proximas acoes praticas.
REGRA CRITICA: ${
          hasCompanyFeedback
            ? 'Ha retorno real informado pela pessoa; cite-o separadamente dos requisitos da vaga e do perfil.'
            : 'NAO HA retorno da empresa. Voce DEVE declarar explicitamente que o motivo do resultado e desconhecido e NAO inferir causa de rejeicao nem capacidade profissional.'
        }
Candidatura: ${JSON.stringify({
          jobTitle: String(application.jobTitle || '').slice(0, 180),
          company: String(application.company || '').slice(0, 120),
          status: String(application.status || '').slice(0, 40),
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

      return jsonResponse({ error: 'Rota nao encontrada.', code: 'NOT_FOUND' }, 404, headers);
    } catch (err) {
      const rawMsg = err instanceof Error ? err.message : '';
      const safeMessage =
        rawMsg && !rawMsg.includes('http') && !rawMsg.includes('Bearer') && !rawMsg.includes('stack')
          ? rawMsg
          : 'Falha recuperavel ao consultar servico de IA.';
      return jsonResponse(
        {
          error: safeMessage,
          recoverable: true,
        },
        502,
        headers
      );
    }
  },
};
