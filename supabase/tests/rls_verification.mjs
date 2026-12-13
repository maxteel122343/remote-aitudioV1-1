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

test('migrations exist in expected order and avoid destructive table drops or secrets', () => {
  const files = fs.readdirSync(MIGRATIONS_DIR).sort();
  assert.deepEqual(files, [
    '0001_careerhub_v1_schema.sql',
    '0002_rls_and_storage.sql',
    '0003_account_deletion_rpc.sql',
    '0004_job_expiration_and_rls_hardening.sql',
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

test('catalog tables remain read-only for anon/authenticated and lock out client writes', () => {
  const rlsSql = fs.readFileSync(path.join(MIGRATIONS_DIR, '0002_rls_and_storage.sql'), 'utf8');
  const hardeningSql = fs.readFileSync(path.join(MIGRATIONS_DIR, '0004_job_expiration_and_rls_hardening.sql'), 'utf8');

  for (const table of CATALOG_TABLES) {
    assert.match(
      rlsSql,
      new RegExp(`ON\\s+public\\.${table}\\s+FOR\\s+SELECT\\s+TO\\s+anon,\\s*authenticated`, 'i'),
      `Missing public SELECT policy on ${table}`
    );
    assert.equal(
      new RegExp(`ON\\s+public\\.${table}\\s+FOR\\s+(INSERT|UPDATE|DELETE)`, 'i').test(rlsSql + hardeningSql),
      false,
      `Catalog table ${table} must NOT have client write policies`
    );
    assert.match(
      hardeningSql,
      new RegExp(`REVOKE\\s+INSERT,\\s*UPDATE,\\s*DELETE\\s+ON\\s+public\\.${table}\\s+FROM\\s+anon,\\s*authenticated`, 'i'),
      `Catalog table ${table} must explicitly revoke client write grants`
    );
  }
});

test('migration 0004 hardens search_path, job expiration columns, and strict resumes folder depth', () => {
  const hardeningSql = fs.readFileSync(path.join(MIGRATIONS_DIR, '0004_job_expiration_and_rls_hardening.sql'), 'utf8');

  assert.match(hardeningSql, /ADD\s+COLUMN\s+IF\s+NOT\s+EXISTS\s+expires_at\s+TIMESTAMPTZ/i);
  assert.match(hardeningSql, /ADD\s+COLUMN\s+IF\s+NOT\s+EXISTS\s+closed_at\s+TIMESTAMPTZ/i);
  assert.match(hardeningSql, /ADD\s+COLUMN\s+IF\s+NOT\s+EXISTS\s+last_check_status\s+TEXT/i);
  assert.match(hardeningSql, /idx_jobs_expires_at/i);

  for (const fn of ['careerhub_set_updated_at', 'export_my_careerhub_data', 'delete_my_careerhub_data']) {
    const fnRegex = new RegExp(`FUNCTION\\s+public\\.${fn}\\(\\)\\s+RETURNS[\\s\\S]*?SET\\s+search_path\\s*=\\s*public,\\s*auth`, 'i');
    assert.match(hardeningSql, fnRegex, `Missing explicit search_path on ${fn}`);
  }

  for (const op of ['SELECT', 'INSERT', 'UPDATE', 'DELETE']) {
    const storageRegex = new RegExp(
      `ON\\s+storage\\.objects\\s+FOR\\s+${op}[\\s\\S]*?bucket_id\\s*=\\s*'resumes'[\\s\\S]*?storage\\.foldername\\(name\\)\\)\\[1\\]\\s*=\\s*auth\\.uid\\(\\)::text[\\s\\S]*?array_length\\(storage\\.foldername\\(name\\),\\s*1\\)\\s*=\\s*1`,
      'i'
    );
    assert.match(hardeningSql, storageRegex, `Missing strict single-folder Storage ${op} policy on resumes`);
  }
});

// Live 2-user RLS verification when SUPABASE_URL + SUPABASE_ANON_KEY + LIVE_RLS_TEST=1 are provided
const runLive = process.env.LIVE_RLS_TEST === '1' && process.env.SUPABASE_URL && process.env.SUPABASE_ANON_KEY;

test('live two-user RLS and private storage isolation check', { skip: !runLive }, async () => {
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

  const headersA = {
    apikey: anonKey,
    Authorization: `Bearer ${userA.access_token}`,
    'Content-Type': 'application/json',
  };
  const headersB = {
    apikey: anonKey,
    Authorization: `Bearer ${userB.access_token}`,
    'Content-Type': 'application/json',
  };

  // 1. User A inserts own private records across profile, saved_searches, and applications
  const profileRes = await fetch(`${baseUrl}/rest/v1/candidate_profiles`, {
    method: 'POST',
    headers: { ...headersA, Prefer: 'resolution=merge-duplicates,return=representation' },
    body: JSON.stringify({
      user_id: userA.user.id,
      target_role: 'Kotlin Engineer',
      onboarding_completed: true,
    }),
  });
  assert.equal(profileRes.ok, true, 'User A should upsert own candidate_profile');

  const searchRes = await fetch(`${baseUrl}/rest/v1/saved_searches`, {
    method: 'POST',
    headers: { ...headersA, Prefer: 'return=representation' },
    body: JSON.stringify({
      user_id: userA.user.id,
      name: `RLS Search ${ts}`,
      filters: { query: 'Kotlin' },
    }),
  });
  assert.equal(searchRes.ok, true, 'User A should insert own saved_search');

  const appRes = await fetch(`${baseUrl}/rest/v1/applications`, {
    method: 'POST',
    headers: { ...headersA, Prefer: 'return=representation' },
    body: JSON.stringify({
      user_id: userA.user.id,
      job_id: `rls_test_job_${ts}`,
      job_title: 'Android Engineer',
      company: 'RLS Test Co',
      status: 'SALVA',
    }),
  });
  assert.equal(appRes.ok, true, 'User A should insert own application');

  // 2. User B tries to read User A's records -> must return []
  for (const table of ['candidate_profiles', 'saved_searches', 'applications']) {
    const bReadRes = await fetch(`${baseUrl}/rest/v1/${table}?user_id=eq.${userA.user.id}`, {
      headers: { apikey: anonKey, Authorization: `Bearer ${userB.access_token}` },
    });
    assert.equal(bReadRes.ok, true);
    const bRows = await bReadRes.json();
    assert.equal(bRows.length, 0, `User B must NOT see User A rows in ${table}`);
  }

  // 3. User B tries to insert/update directly with User A's user_id -> must be rejected by RLS
  const bSpoofInsert = await fetch(`${baseUrl}/rest/v1/applications`, {
    method: 'POST',
    headers: headersB,
    body: JSON.stringify({
      user_id: userA.user.id,
      job_id: `rls_spoof_${ts}`,
      job_title: 'Spoofed',
      company: 'Blocked',
      status: 'SALVA',
    }),
  });
  assert.equal(bSpoofInsert.ok, false, 'User B must NOT insert application on behalf of User A');

  // 4. Anonymous read on private table must return [] or 401/403
  const anonReadRes = await fetch(`${baseUrl}/rest/v1/applications`, {
    headers: { apikey: anonKey },
  });
  if (anonReadRes.ok) {
    const anonRows = await anonReadRes.json();
    assert.equal(anonRows.length, 0, 'Anon must NOT see private applications');
  }

  // 5. Catalog write lockout check
  const userWriteJob = await fetch(`${baseUrl}/rest/v1/jobs`, {
    method: 'POST',
    headers: headersA,
    body: JSON.stringify({
      id: `unauthorized_job_${ts}`,
      title: 'Unauthorized',
      company: 'Blocked',
      description_summary: 'Should fail',
      apply_url: 'https://example.com/job',
      source_name: 'Client',
      source_url: 'https://example.com',
    }),
  });
  assert.equal(userWriteJob.ok, false, 'Authenticated client must NOT write to public.jobs');

  // 6. Private Storage isolation check (resumes bucket)
  const storagePathA = `${userA.user.id}/rls_${ts}.pdf`;
  const pdfBytes = new TextEncoder().encode('%PDF-1.4\n% CareerHub RLS test\n');
  const uploadA = await fetch(`${baseUrl}/storage/v1/object/resumes/${storagePathA}`, {
    method: 'POST',
    headers: {
      apikey: anonKey,
      Authorization: `Bearer ${userA.access_token}`,
      'Content-Type': 'application/pdf',
      'x-upsert': 'false',
    },
    body: pdfBytes,
  });
  assert.equal(uploadA.ok, true, 'User A should upload own PDF to resumes/<uid_a>/...');

  const bSignRes = await fetch(`${baseUrl}/storage/v1/object/sign/resumes/${storagePathA}`, {
    method: 'POST',
    headers: headersB,
    body: JSON.stringify({ expiresIn: 60 }),
  });
  assert.equal(bSignRes.ok, false, 'User B must NOT generate signed URL for User A resume');

  const bDeleteRes = await fetch(`${baseUrl}/storage/v1/object/resumes/${storagePathA}`, {
    method: 'DELETE',
    headers: { apikey: anonKey, Authorization: `Bearer ${userB.access_token}` },
  });
  assert.equal(bDeleteRes.ok, false, 'User B must NOT delete User A resume object');

  const bHijackUpload = await fetch(`${baseUrl}/storage/v1/object/resumes/${userA.user.id}/hijack_${ts}.pdf`, {
    method: 'POST',
    headers: {
      apikey: anonKey,
      Authorization: `Bearer ${userB.access_token}`,
      'Content-Type': 'application/pdf',
    },
    body: pdfBytes,
  });
  assert.equal(bHijackUpload.ok, false, 'User B must NOT upload into User A resumes folder');

  // 7. Cleanup User A storage object & database records
  await fetch(`${baseUrl}/storage/v1/object/resumes/${storagePathA}`, {
    method: 'DELETE',
    headers: { apikey: anonKey, Authorization: `Bearer ${userA.access_token}` },
  });
  await fetch(`${baseUrl}/rest/v1/rpc/delete_my_careerhub_data`, {
    method: 'POST',
    headers: { apikey: anonKey, Authorization: `Bearer ${userA.access_token}` },
  });
});
