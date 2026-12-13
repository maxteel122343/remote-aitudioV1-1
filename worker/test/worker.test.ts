import test from 'node:test';
import assert from 'node:assert/strict';
import worker, { type Env } from '../src/index.ts';
import { isAllowedTextModel } from '../src/aiPrompts.ts';
import { processResumeUpload, validateResumeFileMeta } from '../src/resumeExtractor.ts';

const ALLOWED_ORIGIN = 'http://localhost:5173';
const DISALLOWED_ORIGIN = 'https://evil-attacker.example';
const VALID_TOKEN = 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.valid-user-token-payload.signature';
const INVALID_TOKEN = 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.invalid-token-payload.signature';

function createBaseEnv(overrides: Partial<Env> = {}): Env {
  return {
    SUPABASE_URL: 'https://supabase.test',
    SUPABASE_ANON_KEY: 'public-anon-key-test',
    ALLOWED_ORIGINS: ALLOWED_ORIGIN,
    WORKERS_AI_MODEL: '@cf/meta/llama-3.3-70b-instruct-fp8-fast',
    RATE_LIMITER: {
      async limit() {
        return { success: true };
      },
    },
    ...overrides,
  };
}

async function withMockedAuthFetch<T>(fn: (observedRateKeys: string[]) => Promise<T>, maxRateCalls = 10): Promise<T> {
  const originalFetch = globalThis.fetch;
  const observedRateKeys: string[] = [];
  let calls = 0;

  globalThis.fetch = (async (input: string | URL | Request, init?: RequestInit) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
    if (url === 'https://supabase.test/auth/v1/user') {
      const auth =
        (init?.headers as Record<string, string> | undefined)?.Authorization ||
        (init?.headers as Record<string, string> | undefined)?.authorization ||
        '';
      if (auth === `Bearer ${VALID_TOKEN}`) {
        calls++;
        if (calls > maxRateCalls) {
          return new Response(JSON.stringify({ id: 'jwt-verified-user-123' }), { status: 200 });
        }
        return new Response(JSON.stringify({ id: 'jwt-verified-user-123', email: 'dev@careerhub.test' }), {
          status: 200,
          headers: { 'Content-Type': 'application/json' },
        });
      }
      return new Response(JSON.stringify({ msg: 'Invalid JWT' }), { status: 401 });
    }
    return originalFetch(input, init);
  }) as typeof fetch;

  try {
    return await fn(observedRateKeys);
  } finally {
    globalThis.fetch = originalFetch;
  }
}

test('rejects image/embedding models and accepts multilingual text models', () => {
  assert.equal(isAllowedTextModel('@cf/meta/llama-3.3-70b-instruct-fp8-fast'), true);
  assert.equal(isAllowedTextModel('@cf/stabilityai/stable-diffusion-xl-base-1.0'), false);
  assert.equal(isAllowedTextModel('@cf/baai/bge-base-en-v1.5'), false);
});

test('health endpoint uses the available text model when no model is configured', async () => {
  const env = createBaseEnv();
  delete env.WORKERS_AI_MODEL;

  const res = await worker.fetch(new Request('https://worker.test/api/health'), env);
  const data = (await res.json()) as { model: string };

  assert.equal(data.model, '@cf/meta/llama-3.3-70b-instruct-fp8-fast');
});

test('CORS rejects unauthorized browser Origin with 403 and omits Allow-Origin', async () => {
  const req = new Request('https://worker.test/api/ai/chat', {
    method: 'POST',
    headers: {
      Origin: DISALLOWED_ORIGIN,
      Authorization: `Bearer ${VALID_TOKEN}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify({ consentGranted: true, question: 'Ola' }),
  });
  const res = await worker.fetch(req, createBaseEnv());
  assert.equal(res.status, 403);
  assert.equal(res.headers.get('Access-Control-Allow-Origin'), null);
  const data = (await res.json()) as { code: string };
  assert.equal(data.code, 'CORS_ORIGIN_DENIED');
});

test('public job feed routes proxy fixed sources, paginate Himalayas, and allow the configured origin', async () => {
  const originalFetch = globalThis.fetch;
  const requests: string[] = [];
  globalThis.fetch = (async (input: string | URL | Request) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
    requests.push(url);
    if (url.startsWith('https://himalayas.app/jobs/api')) {
      const parsed = new URL(url);
      return new Response(
        JSON.stringify(
          parsed.searchParams.has('cursor')
            ? { jobs: [{ title: 'Second page' }], nextCursor: null }
            : { jobs: [{ title: 'First page' }], nextCursor: 'next-page' },
        ),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      );
    }
    if (url === 'https://jobicy.com/api/jobs?count=100&geo=latam') {
      return new Response(JSON.stringify({ jobs: [{ id: 1 }] }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      });
    }
    if (url === 'https://remoteok.com/api') {
      return new Response(JSON.stringify([{ legal: 'Credit Remote OK.' }, { id: 'remote-1' }]), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      });
    }
    throw new Error(`Unexpected upstream URL: ${url}`);
  }) as typeof fetch;

  try {
    const himalayas = await worker.fetch(
      new Request('https://worker.test/api/jobs/himalayas', { headers: { Origin: ALLOWED_ORIGIN } }),
      createBaseEnv(),
    );
    assert.equal(himalayas.status, 200);
    assert.equal(himalayas.headers.get('Access-Control-Allow-Origin'), ALLOWED_ORIGIN);
    assert.equal(himalayas.headers.get('Cache-Control'), 'public, max-age=300');
    assert.deepEqual(
      (await himalayas.json() as { jobs: Array<{ title: string }> }).jobs.map((job) => job.title),
      ['First page', 'Second page'],
    );
    assert.equal(requests.filter((url) => url.startsWith('https://himalayas.app/jobs/api')).length, 2);

    const jobicy = await worker.fetch(
      new Request('https://worker.test/api/jobs/jobicy', { headers: { Origin: ALLOWED_ORIGIN } }),
      createBaseEnv(),
    );
    assert.equal(jobicy.status, 200);
    assert.deepEqual((await jobicy.json() as { jobs: unknown[] }).jobs, [{ id: 1 }]);

    const remoteOk = await worker.fetch(
      new Request('https://worker.test/api/jobs/remoteok', { headers: { Origin: ALLOWED_ORIGIN } }),
      createBaseEnv(),
    );
    assert.equal(remoteOk.status, 200);
    assert.equal((await remoteOk.json() as Array<Record<string, unknown>>).length, 2);
    assert.ok(requests.some((url) => url === 'https://jobicy.com/api/jobs?count=100&geo=latam'));
    assert.ok(requests.some((url) => url === 'https://remoteok.com/api'));
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test('public job feed routes return an explicit upstream error', async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = (async () => new Response('unavailable', { status: 503 })) as typeof fetch;
  try {
    const response = await worker.fetch(
      new Request('https://worker.test/api/jobs/jobicy', { headers: { Origin: ALLOWED_ORIGIN } }),
      createBaseEnv(),
    );
    assert.equal(response.status, 502);
    assert.equal(response.headers.get('Access-Control-Allow-Origin'), ALLOWED_ORIGIN);
    assert.equal(((await response.json()) as { code: string }).code, 'JOB_SOURCE_UNAVAILABLE');
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test('AI and resume routes reject unauthenticated requests with 401', async () => {
  const aiReq = new Request('https://worker.test/api/ai/chat', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ consentGranted: true, question: 'Vagas Kotlin' }),
  });
  const aiRes = await worker.fetch(aiReq, createBaseEnv());
  assert.equal(aiRes.status, 401);
  assert.equal(((await aiRes.json()) as { code: string }).code, 'AUTH_REQUIRED');

  const form = new FormData();
  form.append('consentGranted', 'true');
  form.append('file', new File(['%PDF-1.4\n(Hello World Kotlin Dev) Tj'], 'cv.pdf', { type: 'application/pdf' }));
  const resumeReq = new Request('https://worker.test/api/resume/extract', {
    method: 'POST',
    body: form,
  });
  const resumeRes = await worker.fetch(resumeReq, createBaseEnv());
  assert.equal(resumeRes.status, 401);
  assert.equal(((await resumeRes.json()) as { code: string }).code, 'AUTH_REQUIRED');
});

test('routes reject invalid or expired Supabase JWT with 401', async () => {
  await withMockedAuthFetch(async () => {
    const req = new Request('https://worker.test/api/ai/chat', {
      method: 'POST',
      headers: {
        Origin: ALLOWED_ORIGIN,
        Authorization: `Bearer ${INVALID_TOKEN}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({ consentGranted: true, question: 'Vagas Kotlin' }),
    });
    const res = await worker.fetch(req, createBaseEnv());
    assert.equal(res.status, 401);
    assert.equal(((await res.json()) as { code: string }).code, 'INVALID_TOKEN');
  });
});

test('AI endpoint blocks authenticated requests when consentGranted is missing or false', async () => {
  await withMockedAuthFetch(async () => {
    const req = new Request('https://worker.test/api/ai/chat', {
      method: 'POST',
      headers: {
        Origin: ALLOWED_ORIGIN,
        Authorization: `Bearer ${VALID_TOKEN}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        consentGranted: false,
        question: 'Quero vagas Kotlin',
      }),
    });
    const res = await worker.fetch(req, createBaseEnv());
    assert.equal(res.status, 403);
    const data = (await res.json()) as { code: string };
    assert.equal(data.code, 'CONSENT_REQUIRED');
  });
});

test('resume extraction requires explicit consentGranted=true even when authenticated', async () => {
  await withMockedAuthFetch(async () => {
    const form = new FormData();
    form.append('consentGranted', 'false');
    form.append('file', new File(['%PDF-1.4\n(Kotlin Android Developer Resume) Tj'], 'cv.pdf', { type: 'application/pdf' }));

    const req = new Request('https://worker.test/api/resume/extract', {
      method: 'POST',
      headers: {
        Origin: ALLOWED_ORIGIN,
        Authorization: `Bearer ${VALID_TOKEN}`,
      },
      body: form,
    });
    const res = await worker.fetch(req, createBaseEnv());
    assert.equal(res.status, 403);
    assert.equal(((await res.json()) as { code: string }).code, 'CONSENT_REQUIRED');
  });
});

test('payload validation rejects oversized JSON and invalid fields', async () => {
  await withMockedAuthFetch(async () => {
    const hugeBody = JSON.stringify({
      consentGranted: true,
      question: 'A'.repeat(70 * 1024),
    });
    const oversizedReq = new Request('https://worker.test/api/ai/chat', {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${VALID_TOKEN}`,
        'Content-Type': 'application/json',
      },
      body: hugeBody,
    });
    const oversizedRes = await worker.fetch(oversizedReq, createBaseEnv());
    assert.equal(oversizedRes.status, 413);
    assert.equal(((await oversizedRes.json()) as { code: string }).code, 'PAYLOAD_TOO_LARGE');

    const badPayloadReq = new Request('https://worker.test/api/ai/interview/question', {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${VALID_TOKEN}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        consentGranted: true,
        job: { title: 'Backend Dev' },
        mode: 'UNKNOWN_MODE',
      }),
    });
    const badRes = await worker.fetch(badPayloadReq, createBaseEnv());
    assert.equal(badRes.status, 400);
    assert.equal(((await badRes.json()) as { code: string }).code, 'INVALID_PAYLOAD');
  });
});

test('resume extraction rejects oversized file, unsupported extension, and spoofed PDF magic bytes', async () => {
  await withMockedAuthFetch(async () => {
    const oversizedForm = new FormData();
    oversizedForm.append('consentGranted', 'true');
    oversizedForm.append(
      'file',
      new File([new Uint8Array(10 * 1024 * 1024 + 64)], 'huge.pdf', { type: 'application/pdf' })
    );
    const oversizedRes = await worker.fetch(
      new Request('https://worker.test/api/resume/extract', {
        method: 'POST',
        headers: { Authorization: `Bearer ${VALID_TOKEN}` },
        body: oversizedForm,
      }),
      createBaseEnv()
    );
    assert.equal(oversizedRes.status, 413);

    const spoofedForm = new FormData();
    spoofedForm.append('consentGranted', 'true');
    spoofedForm.append('file', new File(['<html>not a pdf</html>'], 'fake.pdf', { type: 'application/pdf' }));
    const spoofedRes = await worker.fetch(
      new Request('https://worker.test/api/resume/extract', {
        method: 'POST',
        headers: { Authorization: `Bearer ${VALID_TOKEN}` },
        body: spoofedForm,
      }),
      createBaseEnv()
    );
    assert.equal(spoofedRes.status, 400);
    const spoofedJson = (await spoofedRes.json()) as { state: string; errorDetail: string };
    assert.equal(spoofedJson.state, 'INVALID_FORMAT');
    assert.match(spoofedJson.errorDetail, /Assinatura binaria invalida/i);
  });
});

test('distributed RATE_LIMITER binding keys on verified JWT userId and enforces 429', async () => {
  await withMockedAuthFetch(async () => {
    const seenKeys: string[] = [];
    const limitedEnv = createBaseEnv({
      RATE_LIMITER: {
        async limit({ key }) {
          seenKeys.push(key);
          return { success: false };
        },
      },
    });
    const req = new Request('https://worker.test/api/ai/chat', {
      method: 'POST',
      headers: {
        Origin: ALLOWED_ORIGIN,
        Authorization: `Bearer ${VALID_TOKEN}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        consentGranted: true,
        userId: 'spoofed-attacker-id',
        question: 'Quero vagas Kotlin',
      }),
    });
    const res = await worker.fetch(req, limitedEnv);
    assert.equal(res.status, 429);
    assert.equal(seenKeys[0], 'ai:jwt-verified-user-123');
    assert.equal(((await res.json()) as { code: string }).code, 'RATE_LIMIT_EXCEEDED');
  });
});

test('AI endpoint returns explicit recoverable error when Workers AI is not configured (no mock answer)', async () => {
  await withMockedAuthFetch(async () => {
    const req = new Request('https://worker.test/api/ai/chat', {
      method: 'POST',
      headers: {
        Origin: ALLOWED_ORIGIN,
        Authorization: `Bearer ${VALID_TOKEN}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        consentGranted: true,
        question: 'Quero vagas Kotlin',
        profile: { targetRole: 'Android Developer' },
      }),
    });
    const res = await worker.fetch(req, createBaseEnv());
    assert.equal(res.status, 502);
    const data = (await res.json()) as { error: string; recoverable: boolean };
    assert.equal(data.recoverable, true);
    assert.match(data.error, /nao configurado/i);
  });
});

test('AI endpoint uses Workers AI binding when authenticated and consented', async () => {
  await withMockedAuthFetch(async () => {
    const mockEnv = createBaseEnv({
      AI: {
        async run() {
          return {
            response: JSON.stringify({
              answer: 'Baseado no seu perfil confirmado, sugerimos buscar Kotlin no Brasil.',
              proposedFilters: {
                query: 'Kotlin',
                eligibleCountry: 'Brasil',
                technology: 'Kotlin',
                seniority: '',
                onlyWithSalary: false,
              },
              referencedJobId: null,
              referencedJobTitle: null,
              sourceUrl: null,
            }),
          };
        },
      },
    });
    const req = new Request('https://worker.test/api/ai/chat', {
      method: 'POST',
      headers: {
        Origin: ALLOWED_ORIGIN,
        Authorization: `Bearer ${VALID_TOKEN}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        consentGranted: true,
        question: 'Vagas Kotlin Brasil',
        profile: { targetRole: 'Android', residenceCountry: 'Brasil' },
      }),
    });
    const res = await worker.fetch(req, mockEnv);
    assert.equal(res.status, 200);
    assert.equal(res.headers.get('Access-Control-Allow-Origin'), ALLOWED_ORIGIN);
    const data = (await res.json()) as { answer: string; proposedFilters: { query: string } };
    assert.match(data.answer, /perfil confirmado/i);
    assert.equal(data.proposedFilters.query, 'Kotlin');
  });
});

test('reflection limits suggestedActions to max 3', async () => {
  await withMockedAuthFetch(async () => {
    const mockEnv = createBaseEnv({
      AI: {
        async run() {
          return {
            response: JSON.stringify({
              summary: 'Sem feedback da empresa, o motivo do resultado e desconhecido.',
              evidenceBreakdown: ['Perfil confirmado'],
              suggestedActions: [
                { title: 'Acao 1', evidenceSource: 'Perfil' },
                { title: 'Acao 2', evidenceSource: 'Vaga' },
                { title: 'Acao 3', evidenceSource: 'Reflexao' },
                { title: 'Acao 4', evidenceSource: 'Extra' },
              ],
            }),
          };
        },
      },
    });
    const req = new Request('https://worker.test/api/ai/reflection', {
      method: 'POST',
      headers: {
        Origin: ALLOWED_ORIGIN,
        Authorization: `Bearer ${VALID_TOKEN}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        consentGranted: true,
        application: { jobTitle: 'Dev', company: 'ACME', status: 'ENCERRADA', companyFeedback: '' },
      }),
    });
    const res = await worker.fetch(req, mockEnv);
    assert.equal(res.status, 200);
    const data = (await res.json()) as { suggestedActions: unknown[] };
    assert.equal(data.suggestedActions.length, 3);
  });
});

test('resume file metadata validation enforces format, magic bytes, and 10 MB limit', async () => {
  assert.equal(validateResumeFileMeta('cv.pdf', 'application/pdf', 1024).valid, true);
  assert.equal(
    validateResumeFileMeta('cv.docx', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', 2048).valid,
    true
  );
  assert.equal(validateResumeFileMeta('cv.exe', 'application/octet-stream', 1024).valid, false);
  assert.equal(validateResumeFileMeta('cv.pdf', 'application/pdf', 11 * 1024 * 1024).valid, false);

  const validPdfText = new TextEncoder().encode('%PDF-1.4\n(Senior Kotlin Android Engineer with 5 years experience) Tj');
  const okPdf = await processResumeUpload('cv.pdf', 'application/pdf', validPdfText);
  assert.equal(okPdf.state, 'NEEDS_REVIEW');
  assert.match(okPdf.extractedText, /Kotlin Android Engineer/);
});
