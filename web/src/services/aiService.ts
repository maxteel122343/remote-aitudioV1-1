import { validateResumeUpload } from '../domain/resumeFormats.ts';
import type {
  AiChatMessage,
  AiInterviewFeedback,
  AiReflectionResponse,
  AiResumeSuggestion,
  CandidateProfile,
  InterviewTurn,
  Job,
  JobApplicationItem,
  ResumeLanguage,
  ResumeProcessingState,
  ResumeSections,
  SearchFilters,
} from '../domain/types.ts';
import { createDefaultFilters } from '../domain/types.ts';
import { getCurrentAccessToken } from './supabaseClient.ts';

const AI_ENDPOINT_URL = String(import.meta.env.VITE_AI_ENDPOINT_URL ?? '').trim().replace(/\/+$/, '');

export function isAiEndpointConfigured(): boolean {
  return (
    (AI_ENDPOINT_URL.startsWith('https://') || AI_ENDPOINT_URL.startsWith('http://')) &&
    !AI_ENDPOINT_URL.includes('YOUR_CAREERHUB_WORKER')
  );
}

function minimizeProfile(profile: CandidateProfile) {
  return {
    targetRole: profile.targetRole,
    seniority: profile.seniority,
    skills: profile.skills.slice(0, 12),
    residenceCountry: profile.residenceCountry,
    eligibleCountries: profile.eligibleCountries.slice(0, 8),
    workModes: profile.workModes.slice(0, 4),
    languages: profile.languages.slice(0, 6),
    timezonePreference: profile.timezonePreference,
  };
}

function minimizeJob(job: Job | null | undefined) {
  if (!job) return null;
  return {
    id: job.id,
    title: job.title,
    company: job.company,
    eligibilityDisplay: job.eligibilityDisplay,
    skills: job.skills.slice(0, 10),
    requirements: job.requirements.slice(0, 5),
    seniority: job.seniority,
    workMode: job.workMode,
    languageRequirement: job.languageRequirement,
    timezoneRequirement: job.timezoneRequirement,
    salaryDisplay: job.salaryDisplay,
    sourceName: job.sourceName,
    sourceUrl: job.sourceUrl,
    freshnessStatus: job.freshnessStatus,
  };
}

async function postAiJson<T>(route: string, body: Record<string, unknown>): Promise<T> {
  if (!isAiEndpointConfigured()) {
    throw new Error(
      'Servico de IA (Cloudflare Workers AI) nao configurado neste ambiente (VITE_AI_ENDPOINT_URL). Nenhuma resposta simulada sera gerada.',
    );
  }
  const accessToken = await getCurrentAccessToken();
  if (!accessToken) {
    throw new Error('Entre na sua conta antes de enviar consultas para o Assistente IA autenticado.');
  }
  const res = await fetch(`${AI_ENDPOINT_URL}${route}`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${accessToken}`,
    },
    body: JSON.stringify(body),
  });
  const payload = (await res.json().catch(() => ({}))) as Record<string, unknown>;
  if (!res.ok) {
    throw new Error(String(payload.error ?? `Erro no endpoint de IA (HTTP ${res.status}).`));
  }
  return payload as T;
}

export async function askCareerChat(params: {
  question: string;
  profile: CandidateProfile;
  availableJobs: Job[];
  focusedJob: Job | null;
  consentGranted: boolean;
}): Promise<AiChatMessage> {
  if (!params.consentGranted) {
    throw new Error('Conceda consentimento explicito antes de enviar dados do perfil para o Assistente IA.');
  }
  const data = await postAiJson<{
    answer: string;
    proposedFilters?: Partial<SearchFilters> | null;
    referencedJobId?: string | null;
    referencedJobTitle?: string | null;
    sourceUrl?: string | null;
  }>('/api/ai/chat', {
    consentGranted: true,
    question: params.question,
    profile: minimizeProfile(params.profile),
    focusedJob: minimizeJob(params.focusedJob),
    availableJobs: params.availableJobs.slice(0, 5).map(minimizeJob),
  });

  const proposedFilters = data.proposedFilters
    ? { ...createDefaultFilters(), ...data.proposedFilters }
    : undefined;

  return {
    id: `ai_${Date.now()}`,
    isUser: false,
    text: data.answer,
    proposedFilters,
    referencedJobId: data.referencedJobId ?? undefined,
    referencedJobTitle: data.referencedJobTitle ?? undefined,
    sourceUrl: data.sourceUrl ?? undefined,
  };
}

export async function generateInterviewQuestion(params: {
  job: Job;
  profile: CandidateProfile;
  mode: 'JOB_QUESTIONS' | 'STAR_STRUCTURE';
  turnIndex: number;
  consentGranted: boolean;
}): Promise<string> {
  if (!params.consentGranted) {
    throw new Error('Consentimento explicito necessario para iniciar simulacao com IA.');
  }
  const data = await postAiJson<{ question: string }>('/api/ai/interview/question', {
    consentGranted: true,
    job: minimizeJob(params.job),
    profile: minimizeProfile(params.profile),
    mode: params.mode,
    turnIndex: params.turnIndex,
  });
  return data.question;
}

export async function evaluateInterviewAnswer(params: {
  job: Job;
  question: string;
  answer: string;
  mode: 'JOB_QUESTIONS' | 'STAR_STRUCTURE';
  consentGranted: boolean;
}): Promise<AiInterviewFeedback> {
  if (!params.consentGranted) {
    throw new Error('Consentimento explicito necessario para enviar resposta de entrevista a IA.');
  }
  return postAiJson<AiInterviewFeedback>('/api/ai/interview/evaluate', {
    consentGranted: true,
    job: minimizeJob(params.job),
    question: params.question,
    answer: params.answer,
    mode: params.mode,
  });
}

export async function summarizeInterviewSession(params: {
  job: Job;
  turns: InterviewTurn[];
  consentGranted: boolean;
}): Promise<string> {
  if (!params.consentGranted) {
    throw new Error('Consentimento explicito necessario para resumir a sessao com IA.');
  }
  const data = await postAiJson<{ summary: string }>('/api/ai/interview/summarize', {
    consentGranted: true,
    job: minimizeJob(params.job),
    turns: params.turns.map((t) => ({ question: t.question, answer: t.answer, skipped: t.skipped })),
  });
  return data.summary;
}

export async function generateResumeSuggestions(params: {
  sections: ResumeSections;
  targetJob: Job | null;
  profile: CandidateProfile;
  language: ResumeLanguage;
  consentGranted: boolean;
}): Promise<AiResumeSuggestion[]> {
  if (!params.consentGranted) {
    throw new Error('Consentimento explicito necessario antes de enviar secoes do curriculo a IA.');
  }
  const data = await postAiJson<{ suggestions: AiResumeSuggestion[] }>('/api/ai/resume/suggest', {
    consentGranted: true,
    sections: params.sections,
    targetJob: minimizeJob(params.targetJob),
    profile: minimizeProfile(params.profile),
    language: params.language,
  });
  return data.suggestions ?? [];
}

export async function generatePostApplicationReflection(params: {
  application: JobApplicationItem;
  job: Job | null;
  profile: CandidateProfile;
  consentGranted: boolean;
}): Promise<AiReflectionResponse> {
  if (!params.consentGranted) {
    throw new Error('Consentimento explicito necessario antes de enviar sua reflexao a IA.');
  }
  return postAiJson<AiReflectionResponse>('/api/ai/reflection', {
    consentGranted: true,
    application: {
      jobTitle: params.application.jobTitle,
      company: params.application.company,
      status: params.application.status,
      companyFeedback: params.application.companyFeedback,
      personalReflection: params.application.personalReflection,
    },
    job: minimizeJob(params.job),
    profile: minimizeProfile(params.profile),
  });
}

// --- Client-side fallback extractor for PDF/DOCX when Worker URL isn't configured locally ---
function readU16(buf: Uint8Array, off: number): number {
  return buf[off] | (buf[off + 1] << 8);
}

function readU32(buf: Uint8Array, off: number): number {
  return (buf[off] | (buf[off + 1] << 8) | (buf[off + 2] << 16) | (buf[off + 3] << 24)) >>> 0;
}

async function inflateRaw(data: Uint8Array, fmt: 'deflate' | 'deflate-raw'): Promise<Uint8Array | null> {
  try {
    const ds = new DecompressionStream(fmt);
    const writer = ds.writable.getWriter();
    await writer.write(data.slice().buffer);
    await writer.close();
    const out = await new Response(ds.readable).arrayBuffer();
    return new Uint8Array(out);
  } catch {
    return null;
  }
}

async function extractDocxLocally(bytes: Uint8Array): Promise<string> {
  let offset = 0;
  const decoder = new TextDecoder('utf-8', { fatal: false });
  while (offset + 30 <= bytes.length) {
    if (readU32(bytes, offset) !== 0x04034b50) break;
    const flags = readU16(bytes, offset + 6);
    const method = readU16(bytes, offset + 8);
    let compSize = readU32(bytes, offset + 18);
    const nameLen = readU16(bytes, offset + 26);
    const extraLen = readU16(bytes, offset + 28);
    const nameStart = offset + 30;
    const entryName = decoder.decode(bytes.subarray(nameStart, nameStart + nameLen));
    const dataStart = nameStart + nameLen + extraLen;
    if ((flags & 0x08) !== 0 && compSize === 0) {
      let scan = dataStart;
      while (scan + 4 <= bytes.length && readU32(bytes, scan) !== 0x04034b50 && readU32(bytes, scan) !== 0x02014b50) {
        if (readU32(bytes, scan) === 0x08074b50 && scan + 16 <= bytes.length) {
          compSize = readU32(bytes, scan + 8);
          break;
        }
        scan++;
      }
      if (compSize === 0) compSize = scan - dataStart;
    }
    const dataEnd = Math.min(bytes.length, dataStart + compSize);
    if (entryName === 'word/document.xml') {
      const slice = bytes.subarray(dataStart, dataEnd);
      const xmlBytes = method === 0 ? slice : method === 8 ? await inflateRaw(slice, 'deflate-raw') : null;
      if (!xmlBytes) return '';
      const xml = decoder.decode(xmlBytes);
      return xml
        .replace(/<\/w:p>/g, '\n')
        .replace(/<w:br\s*\/>/g, '\n')
        .replace(/<[^>]+>/g, '')
        .replace(/&amp;/g, '&')
        .replace(/&lt;/g, '<')
        .replace(/&gt;/g, '>')
        .replace(/&quot;/g, '"')
        .replace(/\n{3,}/g, '\n\n')
        .trim();
    }
    offset = dataEnd + ((flags & 0x08) !== 0 ? 16 : 0);
  }
  return '';
}

async function extractPdfLocally(bytes: Uint8Array): Promise<string> {
  const latin = new TextDecoder('latin1').decode(bytes);
  const chunks: string[] = [];
  let searchFrom = 0;
  const collectTj = (content: string) => {
    for (const m of content.matchAll(/\(([^()\\]*(?:\\.[^()\\]*)*)\)\s*Tj/g)) {
      const s = m[1].replace(/\\\(/g, '(').replace(/\\\)/g, ')').replace(/\\\\/g, '\\');
      if (/[a-zA-Z0-9]/.test(s)) chunks.push(s);
    }
  };
  while (true) {
    const idx = latin.indexOf('stream', searchFrom);
    if (idx < 0) break;
    let start = idx + 6;
    if (latin[start] === '\r') start++;
    if (latin[start] === '\n') start++;
    const end = latin.indexOf('endstream', start);
    if (end < 0) break;
    const header = latin.slice(Math.max(0, idx - 220), idx);
    const slice = bytes.subarray(start, end);
    const decoded = header.includes('FlateDecode')
      ? await inflateRaw(slice, 'deflate').then((u) => (u ? new TextDecoder('latin1').decode(u) : ''))
      : new TextDecoder('latin1').decode(slice);
    if (decoded) collectTj(decoded);
    searchFrom = end + 9;
  }
  if (chunks.length === 0) collectTj(latin);
  return chunks.join(' ').replace(/\s+/g, ' ').trim();
}

export async function extractResumeFile(
  file: File,
  options?: { consentGranted?: boolean },
): Promise<{
  format: 'PDF' | 'DOCX' | 'UNKNOWN';
  mimeType: string;
  bytes: Uint8Array;
  state: ResumeProcessingState;
  extractedText: string;
  errorDetail: string;
}> {
  const bytes = new Uint8Array(await file.arrayBuffer());
  const validation = validateResumeUpload(file.name, file.type, bytes.byteLength);
  if (!validation.valid) {
    return {
      format: validation.format,
      mimeType: validation.mimeType,
      bytes,
      state: validation.state,
      extractedText: '',
      errorDetail: validation.errorDetail,
    };
  }

  if (isAiEndpointConfigured() && options?.consentGranted) {
    const accessToken = await getCurrentAccessToken();
    if (accessToken) {
      try {
        const form = new FormData();
        form.append('consentGranted', 'true');
        form.append('file', file);
        const res = await fetch(`${AI_ENDPOINT_URL}/api/resume/extract`, {
          method: 'POST',
          headers: {
            Authorization: `Bearer ${accessToken}`,
          },
          body: form,
        });
        const payload = (await res.json()) as {
          state?: ResumeProcessingState;
          extractedText?: string;
          errorDetail?: string;
        };
        if (payload.state) {
          return {
            format: validation.format,
            mimeType: validation.mimeType,
            bytes,
            state: payload.state,
            extractedText: payload.extractedText ?? '',
            errorDetail: payload.errorDetail ?? '',
          };
        }
      } catch {
        // Fallback to local parser below if endpoint unreachable during upload extraction
      }
    }
  }

  const text =
    validation.format === 'DOCX'
      ? await extractDocxLocally(bytes)
      : await extractPdfLocally(bytes);

  if (text.trim().length < (validation.format === 'PDF' ? 20 : 1)) {
    return {
      format: validation.format,
      mimeType: validation.mimeType,
      bytes,
      state: 'NO_EXTRACTABLE_TEXT',
      extractedText: '',
      errorDetail:
        validation.format === 'PDF'
          ? 'Este PDF parece escaneado ou nao possui texto extraivel (OCR nao incluido na V1). Envie outro arquivo ou cole o texto manualmente.'
          : 'Nao foi possivel extrair texto do DOCX. Cole o texto manualmente.',
    };
  }

  return {
    format: validation.format,
    mimeType: validation.mimeType,
    bytes,
    state: 'NEEDS_REVIEW',
    extractedText: text,
    errorDetail: '',
  };
}
