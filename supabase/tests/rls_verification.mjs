import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

const MIGRATIONS_DIR = path.resolve(process.cwd(), 'supabase/migrations');

const PRIVATE_TABLES = [
  'candidate_profiles',
  'saved_jobs',
  'saved_searches',
  'applications',
  'resume_documents',
  'resume_versions',
  'interview_practice_sessions',
  'notifications',
  'job_feedback',
];

const CATALOG_TABLES = ['sources', 'companies', 'jobs'];

test('migrations exist in expected order and avoid destructive drops or secrets', () => {
  const files = fs.readdirSync(MIGRATIONS_DIR).sort();
  assert.deepEqual(files, [
    '0001_careerhub_v1_schema.sql',
    '0002_rls_and_storage.sql',
    '0003_account_deletion_rpc.sql',
  ]);

  for (const file of files) {
    const sql = fs.readFileSync(path.join(MIGRATIONS_DIR, file), 'utf8');
    assert.equal(/\bDROP\s+TABLE\b/i.test(sql), false, `${file} must not drop tables`);
    assert.equal(/service_role/i.test(sql), false, `${file} must not embed service_role`);
  }
});

test('all private user tables enable RLS and enforce auth.uid() = user_id', () => {
  const rlsSql = fs.readFileSync(path.join(MIGRATIONS_DIR, '0002_rls_and_storage.sql'), 'utf8');

  for (const table of [...CATALOG_TABLES, ...PRIVATE_TABLES]) {
    const rlsRegex = new RegExp(`ALTER\\s+TABLE\\s+public\\.${table}\\s+ENABLE\\s+ROW\\s+LEVEL\\s+SECURITY`, 'i');
    assert.match(rlsSql, rlsRegex, `Missing ENABLE ROW LEVEL SECURITY on ${table}`);
  }

  for (const table of PRIVATE_TABLES) {
    for (const op of ['SELECT', 'INSERT', 'UPDATE', 'DELETE']) {
      const policyRegex = new RegExp(
        `ON\\s+public\\.${table}\\s+FOR\\s+${op}[\\s\\S]*?auth\\.uid\\(\\)\\s*=\\s*user_id`,
        'i'
      );
      assert.match(rlsSql, policyRegex, `Missing ${op} auth.uid() = user_id policy on ${table}`);
    }
  }
});

test('private resumes storage bucket enforces public=false and folder owner isolation', () => {
  const rlsSql = fs.readFileSync(path.join(MIGRATIONS_DIR, '0002_rls_and_storage.sql'), 'utf8');
  assert.match(rlsSql, /INSERT\s+INTO\s+storage\.buckets[\s\S]*?'resumes'[\s\S]*?false/i);
  for (const op of ['SELECT', 'INSERT', 'UPDATE', 'DELETE']) {
    const storageRegex = new RegExp(
      `ON\\s+storage\\.objects\\s+FOR\\s+${op}[\\s\\S]*?bucket_id\\s*=\\s*'resumes'[\\s\\S]*?storage\\.foldername\\(name\\)\\)\\[1\\]\\s*=\\s*auth\\.uid\\(\\)::text`,
      'i'
    );
    assert.match(rlsSql, storageRegex, `Missing Storage ${op} policy isolating resumes folder to auth.uid()`);
  }
});

// Live 2-user RLS verification when SUPABASE_URL + SUPABASE_ANON_KEY + LIVE_RLS_TEST=1 are provided
const runLive = process.env.LIVE_RLS_TEST === '1' && process.env.SUPABASE_URL && process.env.SUPABASE_ANON_KEY;

test('live two-user RLS isolation check', { skip: !runLive }, async () => {
  const baseUrl = process.env.SUPABASE_URL.replace(/\/+$/, '');
  const anonKey = process.env.SUPABASE_ANON_KEY;

  async function authSignInOrUp(email, password) {
    const signInRes = await fetch(`${baseUrl}/auth/v1/token?grant_type=password`, {
      method: 'POST',
      headers: { apikey: anonKey, 'Content-Type': 'application/json' },
      body: JSON.stringify({ email, password }),
    });
    if (signInRes.ok) return signInRes.json();
    const signUpRes = await fetch(`${baseUrl}/auth/v1/signup`, {
      method: 'POST',
      headers: { apikey: anonKey, 'Content-Type': 'application/json' },
      body: JSON.stringify({ email, password }),
    });
    assert.equal(signUpRes.ok, true, `Failed to sign up test user: ${await signUpRes.text()}`);
    return signUpRes.json();
  }

  const ts = Date.now();
  const userA = await authSignInOrUp(
    process.env.TEST_USER_A_EMAIL || `rls_a_${ts}@example.com`,
    process.env.TEST_USER_A_PASSWORD || `CareerHubRls!${ts}A`
  );
  const userB = await authSignInOrUp(
    process.env.TEST_USER_B_EMAIL || `rls_b_${ts}@example.com`,
    process.env.TEST_USER_B_PASSWORD || `CareerHubRls!${ts}B`
  );

  assert.ok(userA.access_token && userA.user?.id, 'User A must have access_token');
  assert.ok(userB.access_token && userB.user?.id, 'User B must have access_token');

  // 1. User A inserts own application
  const insertRes = await fetch(`${baseUrl}/rest/v1/applications`, {
    method: 'POST',
    headers: {
      apikey: anonKey,
      Authorization: `Bearer ${userA.access_token}`,
      'Content-Type': 'application/json',
      Prefer: 'return=representation',
    },
    body: JSON.stringify({
      user_id: userA.user.id,
      job_id: `rls_test_job_${ts}`,
      job_title: 'Android Engineer',
      company: 'RLS Test Co',
      status: 'SALVA',
    }),
  });
  assert.equal(insertRes.ok, true, 'User A should insert own application');

  // 2. User B tries to read User A's applications -> must return []
  const bReadRes = await fetch(`${baseUrl}/rest/v1/applications?user_id=eq.${userA.user.id}`, {
    headers: {
      apikey: anonKey,
      Authorization: `Bearer ${userB.access_token}`,
    },
  });
  assert.equal(bReadRes.ok, true);
  const bRows = await bReadRes.json();
  assert.equal(bRows.length, 0, 'User B must NOT see User A applications');

  // 3. Anonymous read on private table must return [] or 401/403
  const anonReadRes = await fetch(`${baseUrl}/rest/v1/applications`, {
    headers: { apikey: anonKey },
  });
  if (anonReadRes.ok) {
    const anonRows = await anonReadRes.json();
    assert.equal(anonRows.length, 0, 'Anon must NOT see private applications');
  }

  // 4. Cleanup User A test data
  await fetch(`${baseUrl}/rest/v1/rpc/delete_my_careerhub_data`, {
    method: 'POST',
    headers: {
      apikey: anonKey,
      Authorization: `Bearer ${userA.access_token}`,
    },
  });
});
