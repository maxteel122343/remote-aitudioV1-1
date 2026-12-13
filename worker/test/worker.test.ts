import test from 'node:test';
import assert from 'node:assert/strict';
import worker from '../src/index.ts';
import { isAllowedTextModel } from '../src/aiPrompts.ts';
import { validateResumeFileMeta } from '../src/resumeExtractor.ts';

test('rejects image/embedding models and accepts multilingual text models', () => {
  assert.equal(isAllowedTextModel('@cf/meta/llama-3.1-8b-instruct'), true);
  assert.equal(isAllowedTextModel('@cf/stabilityai/stable-diffusion-xl-base-1.0'), false);
  assert.equal(isAllowedTextModel('@cf/baai/bge-base-en-v1.5'), false);
});

test('AI endpoint blocks requests without explicit consent', async () => {
  const req = new Request('https://worker.test/api/ai/chat', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      consentGranted: false,
      question: 'Quero vagas Kotlin',
    }),
  });
  const res = await worker.fetch(req, {});
  assert.equal(res.status, 403);
  const data = (await res.json()) as { code: string };
  assert.equal(data.code, 'CONSENT_REQUIRED');
});

test('AI endpoint returns explicit recoverable error when Workers AI is not configured (no mock answer)', async () => {
  const req = new Request('https://worker.test/api/ai/chat', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      consentGranted: true,
      question: 'Quero vagas Kotlin',
      profile: { targetRole: 'Android Developer' },
    }),
  });
  const res = await worker.fetch(req, {});
  assert.equal(res.status, 502);
  const data = (await res.json()) as { error: string; recoverable: boolean };
  assert.equal(data.recoverable, true);
  assert.match(data.error, /nao configurado/i);
});

test('AI endpoint uses Workers AI binding and validates structured JSON response', async () => {
  const mockEnv = {
    WORKERS_AI_MODEL: '@cf/meta/llama-3.1-8b-instruct',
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
  };
  const req = new Request('https://worker.test/api/ai/chat', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      consentGranted: true,
      question: 'Vagas Kotlin Brasil',
      profile: { targetRole: 'Android', residenceCountry: 'Brasil' },
    }),
  });
  const res = await worker.fetch(req, mockEnv);
  assert.equal(res.status, 200);
  const data = (await res.json()) as { answer: string; proposedFilters: { query: string } };
  assert.match(data.answer, /perfil confirmado/i);
  assert.equal(data.proposedFilters.query, 'Kotlin');
});

test('reflection limits suggestedActions to max 3', async () => {
  const mockEnv = {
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
  };
  const req = new Request('https://worker.test/api/ai/reflection', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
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

test('resume file metadata validation enforces format and 10 MB limit', () => {
  assert.equal(validateResumeFileMeta('cv.pdf', 'application/pdf', 1024).valid, true);
  assert.equal(
    validateResumeFileMeta('cv.docx', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', 2048).valid,
    true
  );
  assert.equal(validateResumeFileMeta('cv.exe', 'application/octet-stream', 1024).valid, false);
  assert.equal(validateResumeFileMeta('cv.pdf', 'application/pdf', 11 * 1024 * 1024).valid, false);
});
