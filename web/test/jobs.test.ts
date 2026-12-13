import test from 'node:test';
import assert from 'node:assert/strict';
import handler from '../api/jobs.ts';

const ALLOWED_ORIGIN = 'https://careerhub-v1.vercel.app';

test('Himalayas feed is cursor-paginated and cached with CORS for the app origin', async () => {
  const originalFetch = globalThis.fetch;
  const requests: string[] = [];
  globalThis.fetch = (async (input: string | URL | Request) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
    requests.push(url);
    const cursor = new URL(url).searchParams.get('cursor');
    return new Response(
      JSON.stringify(
        cursor
          ? { jobs: [{ title: 'Second page' }], nextCursor: null }
          : { jobs: [{ title: 'First page' }], nextCursor: 'next-page' },
      ),
      { status: 200, headers: { 'Content-Type': 'application/json' } },
    );
  }) as typeof fetch;

  try {
    const response = await handler(
      new Request('https://careerhub-v1.vercel.app/api/jobs?source=himalayas', {
        headers: { Origin: ALLOWED_ORIGIN },
      }),
    );
    const payload = (await response.json()) as { jobs: Array<{ title: string }> };
    assert.equal(response.status, 200);
    assert.equal(response.headers.get('Access-Control-Allow-Origin'), ALLOWED_ORIGIN);
    assert.equal(response.headers.get('Cache-Control'), 'public, s-maxage=7200, stale-while-revalidate=86400');
    assert.deepEqual(payload.jobs.map((job) => job.title), ['First page', 'Second page']);
    assert.equal(requests.length, 2);
    assert.ok(requests.every((url) => new URL(url).origin === 'https://himalayas.app'));
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test('Jobicy and Remote OK feeds use fixed public endpoints', async () => {
  const originalFetch = globalThis.fetch;
  const requests: string[] = [];
  globalThis.fetch = (async (input: string | URL | Request) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
    requests.push(url);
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
    const jobicy = await handler(
      new Request('https://careerhub-v1.vercel.app/api/jobs?source=jobicy', {
        headers: { Origin: ALLOWED_ORIGIN },
      }),
    );
    const remoteOk = await handler(
      new Request('https://careerhub-v1.vercel.app/api/jobs?source=remoteok', {
        headers: { Origin: ALLOWED_ORIGIN },
      }),
    );
    assert.equal(jobicy.status, 200);
    assert.equal(remoteOk.status, 200);
    assert.deepEqual(requests, [
      'https://jobicy.com/api/jobs?count=100&geo=latam',
      'https://remoteok.com/api',
    ]);
    assert.equal(jobicy.headers.get('Cache-Control'), 'public, s-maxage=600, stale-while-revalidate=300');
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test('rejects unknown origins and unsupported feed methods', async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = (async () => {
    throw new Error('A rejected request must not reach an upstream.');
  }) as typeof fetch;

  try {
    const denied = await handler(
      new Request('https://careerhub-v1.vercel.app/api/jobs?source=jobicy', {
        headers: { Origin: 'https://not-careerhub.example' },
      }),
    );
    const methodNotAllowed = await handler(
      new Request('https://careerhub-v1.vercel.app/api/jobs?source=jobicy', {
        method: 'POST',
        headers: { Origin: ALLOWED_ORIGIN },
      }),
    );
    assert.equal(denied.status, 403);
    assert.equal(((await denied.json()) as { code: string }).code, 'CORS_ORIGIN_DENIED');
    assert.equal(methodNotAllowed.status, 405);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
