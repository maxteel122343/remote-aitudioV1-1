-- CareerHub V1 — Migration 0004: Job Expiration Tracking & RLS/Search-Path Hardening
-- Target: Clean or migrated CareerHub V1 Supabase PostgreSQL project.

-- ============================================================================
-- 1. JOBS EXPIRATION & OFFICIAL STATUS VERIFICATION METADATA
-- ============================================================================

ALTER TABLE public.jobs
  ADD COLUMN IF NOT EXISTS expires_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS closed_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS last_check_status TEXT NOT NULL DEFAULT 'unknown';

ALTER TABLE public.jobs
  DROP CONSTRAINT IF EXISTS jobs_last_check_status_check;

ALTER TABLE public.jobs
  ADD CONSTRAINT jobs_last_check_status_check
  CHECK (
    last_check_status IN (
      'unknown',
      'active_200',
      'closed_404',
      'closed_410',
      'expired',
      'unconfirmed_aggregator',
      'error'
    )
  );

CREATE INDEX IF NOT EXISTS idx_jobs_expires_at
  ON public.jobs (expires_at)
  WHERE expires_at IS NOT NULL;

-- ============================================================================
-- 2. CATALOG WRITE LOCKOUT (Explicit defense-in-depth alongside RLS SELECT-only)
-- ============================================================================

REVOKE INSERT, UPDATE, DELETE ON public.sources FROM anon, authenticated;
REVOKE INSERT, UPDATE, DELETE ON public.companies FROM anon, authenticated;
REVOKE INSERT, UPDATE, DELETE ON public.jobs FROM anon, authenticated;

-- ============================================================================
-- 3. FUNCTION SEARCH_PATH HARDENING (SECURITY INVOKER + explicit search_path)
-- ============================================================================

CREATE OR REPLACE FUNCTION public.careerhub_set_updated_at()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = public, auth
AS $$
BEGIN
  NEW.updated_at = timezone('utc', now());
  RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION public.export_my_careerhub_data()
RETURNS JSONB
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = public, auth
AS $$
DECLARE
  uid UUID := auth.uid();
BEGIN
  IF uid IS NULL THEN
    RAISE EXCEPTION 'Autenticacao obrigatoria para exportar dados.';
  END IF;

  RETURN jsonb_build_object(
    'exported_at', timezone('utc', now()),
    'profile', (SELECT to_jsonb(p) FROM public.candidate_profiles p WHERE p.user_id = uid),
    'saved_jobs', COALESCE((SELECT jsonb_agg(to_jsonb(sj)) FROM public.saved_jobs sj WHERE sj.user_id = uid), '[]'::jsonb),
    'saved_searches', COALESCE((SELECT jsonb_agg(to_jsonb(ss)) FROM public.saved_searches ss WHERE ss.user_id = uid), '[]'::jsonb),
    'applications', COALESCE((SELECT jsonb_agg(to_jsonb(a)) FROM public.applications a WHERE a.user_id = uid), '[]'::jsonb),
    'resume_documents', COALESCE((SELECT jsonb_agg(to_jsonb(rd)) FROM public.resume_documents rd WHERE rd.user_id = uid), '[]'::jsonb),
    'resume_versions', COALESCE((SELECT jsonb_agg(to_jsonb(rv)) FROM public.resume_versions rv WHERE rv.user_id = uid), '[]'::jsonb),
    'interview_sessions', COALESCE((SELECT jsonb_agg(to_jsonb(ips)) FROM public.interview_practice_sessions ips WHERE ips.user_id = uid), '[]'::jsonb),
    'notifications', COALESCE((SELECT jsonb_agg(to_jsonb(n)) FROM public.notifications n WHERE n.user_id = uid), '[]'::jsonb),
    'job_feedback', COALESCE((SELECT jsonb_agg(to_jsonb(jf)) FROM public.job_feedback jf WHERE jf.user_id = uid), '[]'::jsonb)
  );
END;
$$;

CREATE OR REPLACE FUNCTION public.delete_my_careerhub_data()
RETURNS VOID
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = public, auth
AS $$
DECLARE
  uid UUID := auth.uid();
BEGIN
  IF uid IS NULL THEN
    RAISE EXCEPTION 'Autenticacao obrigatoria para excluir dados.';
  END IF;

  DELETE FROM public.job_feedback WHERE user_id = uid;
  DELETE FROM public.notifications WHERE user_id = uid;
  DELETE FROM public.interview_practice_sessions WHERE user_id = uid;
  DELETE FROM public.resume_versions WHERE user_id = uid;
  DELETE FROM public.resume_documents WHERE user_id = uid;
  DELETE FROM public.applications WHERE user_id = uid;
  DELETE FROM public.saved_searches WHERE user_id = uid;
  DELETE FROM public.saved_jobs WHERE user_id = uid;
  DELETE FROM public.candidate_profiles WHERE user_id = uid;
END;
$$;

REVOKE ALL ON FUNCTION public.export_my_careerhub_data() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.export_my_careerhub_data() TO authenticated;

REVOKE ALL ON FUNCTION public.delete_my_careerhub_data() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.delete_my_careerhub_data() TO authenticated;

-- ============================================================================
-- 4. STORAGE BUCKET 'resumes': STRICT SINGLE-FOLDER PREFIX DEPTH (<uid>/<file>)
-- ============================================================================

DROP POLICY IF EXISTS "resumes_bucket_select_own" ON storage.objects;
DROP POLICY IF EXISTS "resumes_bucket_insert_own" ON storage.objects;
DROP POLICY IF EXISTS "resumes_bucket_update_own" ON storage.objects;
DROP POLICY IF EXISTS "resumes_bucket_delete_own" ON storage.objects;

CREATE POLICY "resumes_bucket_select_own"
  ON storage.objects FOR SELECT
  TO authenticated
  USING (
    bucket_id = 'resumes'
    AND (storage.foldername(name))[1] = auth.uid()::text
    AND array_length(storage.foldername(name), 1) = 1
  );

CREATE POLICY "resumes_bucket_insert_own"
  ON storage.objects FOR INSERT
  TO authenticated
  WITH CHECK (
    bucket_id = 'resumes'
    AND (storage.foldername(name))[1] = auth.uid()::text
    AND array_length(storage.foldername(name), 1) = 1
  );

CREATE POLICY "resumes_bucket_update_own"
  ON storage.objects FOR UPDATE
  TO authenticated
  USING (
    bucket_id = 'resumes'
    AND (storage.foldername(name))[1] = auth.uid()::text
    AND array_length(storage.foldername(name), 1) = 1
  )
  WITH CHECK (
    bucket_id = 'resumes'
    AND (storage.foldername(name))[1] = auth.uid()::text
    AND array_length(storage.foldername(name), 1) = 1
  );

CREATE POLICY "resumes_bucket_delete_own"
  ON storage.objects FOR DELETE
  TO authenticated
  USING (
    bucket_id = 'resumes'
    AND (storage.foldername(name))[1] = auth.uid()::text
    AND array_length(storage.foldername(name), 1) = 1
  );
