export const config = { runtime: 'edge' };

const ALLOWED_ORIGINS = new Set(['https://careerhub-v1.vercel.app', 'http://localhost:5173']);
const VERCEL_PREVIEW_ORIGIN = /^https:\/\/careerhub-v1-[a-z0-9-]+-gen-maxs-projects\.vercel\.app$/;
const HIMALAYAS_MAX_PAGES = 5;

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === 'object' && !Array.isArray(value);
}

function isAllowedOrigin(origin: string): boolean {
  if (ALLOWED_ORIGINS.has(origin)) return true;
  return VERCEL_PREVIEW_ORIGIN.test(origin);
}

function responseHeaders(origin: string | null, cacheControl: string): Headers {
  const headers = new Headers({
    'Cache-Control': cacheControl,
    'Content-Type': 'application/json; charset=utf-8',
    'Vary': 'Origin',
    'X-Content-Type-Options': 'nosniff',
  });
  if (origin && isAllowedOrigin(origin)) {
    headers.set('Access-Control-Allow-Origin', origin);
    headers.set('Access-Control-Allow-Methods', 'GET, OPTIONS');
    headers.set('Access-Control-Allow-Headers', 'Accept');
  }
  return headers;
}

function jsonResponse(body: unknown, status: number, origin: string | null, cacheControl: string): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: responseHeaders(origin, cacheControl),
  });
}

async function fetchFeedJson(url: string): Promise<unknown> {
  const response = await fetch(url, { headers: { Accept: 'application/json' } });
  if (!response.ok) {
    throw new Error(`Upstream returned HTTP ${response.status}.`);
  }
  return response.json();
}

async function fetchHimalayasFeed(): Promise<{ jobs: Record<string, unknown>[] }> {
  const jobs: Record<string, unknown>[] = [];
  let cursor = '';

  for (let page = 0; page < HIMALAYAS_MAX_PAGES; page++) {
    const url = new URL('https://himalayas.app/jobs/api');
    url.searchParams.set('limit', '20');
    if (cursor) url.searchParams.set('cursor', cursor);

    const payload = await fetchFeedJson(url.toString());
    if (!isRecord(payload) || !Array.isArray(payload.jobs)) {
      throw new Error('Himalayas returned an invalid feed.');
    }
    jobs.push(...payload.jobs.filter(isRecord));

    if (typeof payload.nextCursor !== 'string' || !payload.nextCursor) break;
    cursor = payload.nextCursor;
  }

  return { jobs };
}

async function fetchJobicyFeed(): Promise<Record<string, unknown>> {
  const payload = await fetchFeedJson('https://jobicy.com/api/jobs?count=100&geo=latam');
  if (!isRecord(payload) || !Array.isArray(payload.jobs)) {
    throw new Error('Jobicy returned an invalid feed.');
  }
  return payload;
}

async function fetchRemoteOkFeed(): Promise<Record<string, unknown>[]> {
  const payload = await fetchFeedJson('https://remoteok.com/api');
  if (!Array.isArray(payload)) {
    throw new Error('Remote OK returned an invalid feed.');
  }
  return payload.filter(isRecord);
}

export default async function handler(request: Request): Promise<Response> {
  const origin = request.headers.get('Origin');
  if (origin && !isAllowedOrigin(origin)) {
    return jsonResponse({ error: 'Origem nao autorizada.', code: 'CORS_ORIGIN_DENIED' }, 403, null, 'no-store');
  }

  if (request.method === 'OPTIONS') {
    return new Response(null, {
      status: 204,
      headers: responseHeaders(origin, 'no-store'),
    });
  }
  if (request.method !== 'GET') {
    return jsonResponse({ error: 'Metodo nao suportado.', code: 'METHOD_NOT_ALLOWED' }, 405, origin, 'no-store');
  }

  const source = new URL(request.url).searchParams.get('source');
  const cacheControl =
    source === 'himalayas'
      ? 'public, s-maxage=7200, stale-while-revalidate=86400'
      : 'public, s-maxage=600, stale-while-revalidate=300';

  try {
    if (source === 'himalayas') {
      return jsonResponse(await fetchHimalayasFeed(), 200, origin, cacheControl);
    }
    if (source === 'jobicy') {
      return jsonResponse(await fetchJobicyFeed(), 200, origin, cacheControl);
    }
    if (source === 'remoteok') {
      return jsonResponse(await fetchRemoteOkFeed(), 200, origin, cacheControl);
    }
    return jsonResponse({ error: 'Fonte de vagas nao encontrada.', code: 'NOT_FOUND' }, 404, origin, 'no-store');
  } catch (error) {
    console.error(
      'Job feed upstream failed',
      source ?? 'missing',
      error instanceof Error ? error.message : 'Unknown upstream error.',
    );
    return jsonResponse(
      { error: 'Nao foi possivel consultar esta fonte de vagas.', code: 'JOB_SOURCE_UNAVAILABLE' },
      502,
      origin,
      'no-store',
    );
  }
}
