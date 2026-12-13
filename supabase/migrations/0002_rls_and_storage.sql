-- CareerHub V1 — Migration 0002: Row Level Security (RLS) & Private Resume Storage Bucket
-- Ensures strict per-user isolation via auth.uid() across all private tables and Storage objects.

-- ============================================================================
-- 1. CATALOG TABLES: Public read-only, no anonymous/authenticated writes
-- ============================================================================

ALTER TABLE public.sources ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.companies ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.jobs ENABLE ROW LEVEL SECURITY;

CREATE POLICY "sources_public_read"
  ON public.sources FOR SELECT
  TO anon, authenticated
  USING (true);

CREATE POLICY "companies_public_read"
  ON public.companies FOR SELECT
  TO anon, authenticated
  USING (true);

CREATE POLICY "jobs_public_read"
  ON public.jobs FOR SELECT
  TO anon, authenticated
  USING (true);

-- ============================================================================
-- 2. PRIVATE USER TABLES: Strict auth.uid() = user_id isolation
-- ============================================================================

ALTER TABLE public.candidate_profiles ENABLE ROW LEVEL SECURITY;
CREATE POLICY "candidate_profiles_select_own"
  ON public.candidate_profiles FOR SELECT
  TO authenticated
  USING (auth.uid() = user_id);
CREATE POLICY "candidate_profiles_insert_own"
  ON public.candidate_profiles FOR INSERT
  TO authenticated
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "candidate_profiles_update_own"
  ON public.candidate_profiles FOR UPDATE
  TO authenticated
  USING (auth.uid() = user_id)
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "candidate_profiles_delete_own"
  ON public.candidate_profiles FOR DELETE
  TO authenticated
  USING (auth.uid() = user_id);

ALTER TABLE public.saved_jobs ENABLE ROW LEVEL SECURITY;
CREATE POLICY "saved_jobs_select_own"
  ON public.saved_jobs FOR SELECT
  TO authenticated
  USING (auth.uid() = user_id);
CREATE POLICY "saved_jobs_insert_own"
  ON public.saved_jobs FOR INSERT
  TO authenticated
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "saved_jobs_update_own"
  ON public.saved_jobs FOR UPDATE
  TO authenticated
  USING (auth.uid() = user_id)
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "saved_jobs_delete_own"
  ON public.saved_jobs FOR DELETE
  TO authenticated
  USING (auth.uid() = user_id);

ALTER TABLE public.saved_searches ENABLE ROW LEVEL SECURITY;
CREATE POLICY "saved_searches_select_own"
  ON public.saved_searches FOR SELECT
  TO authenticated
  USING (auth.uid() = user_id);
CREATE POLICY "saved_searches_insert_own"
  ON public.saved_searches FOR INSERT
  TO authenticated
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "saved_searches_update_own"
  ON public.saved_searches FOR UPDATE
  TO authenticated
  USING (auth.uid() = user_id)
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "saved_searches_delete_own"
  ON public.saved_searches FOR DELETE
  TO authenticated
  USING (auth.uid() = user_id);

ALTER TABLE public.applications ENABLE ROW LEVEL SECURITY;
CREATE POLICY "applications_select_own"
  ON public.applications FOR SELECT
  TO authenticated
  USING (auth.uid() = user_id);
CREATE POLICY "applications_insert_own"
  ON public.applications FOR INSERT
  TO authenticated
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "applications_update_own"
  ON public.applications FOR UPDATE
  TO authenticated
  USING (auth.uid() = user_id)
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "applications_delete_own"
  ON public.applications FOR DELETE
  TO authenticated
  USING (auth.uid() = user_id);

ALTER TABLE public.resume_documents ENABLE ROW LEVEL SECURITY;
CREATE POLICY "resume_documents_select_own"
  ON public.resume_documents FOR SELECT
  TO authenticated
  USING (auth.uid() = user_id);
CREATE POLICY "resume_documents_insert_own"
  ON public.resume_documents FOR INSERT
  TO authenticated
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "resume_documents_update_own"
  ON public.resume_documents FOR UPDATE
  TO authenticated
  USING (auth.uid() = user_id)
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "resume_documents_delete_own"
  ON public.resume_documents FOR DELETE
  TO authenticated
  USING (auth.uid() = user_id);

ALTER TABLE public.resume_versions ENABLE ROW LEVEL SECURITY;
CREATE POLICY "resume_versions_select_own"
  ON public.resume_versions FOR SELECT
  TO authenticated
  USING (auth.uid() = user_id);
CREATE POLICY "resume_versions_insert_own"
  ON public.resume_versions FOR INSERT
  TO authenticated
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "resume_versions_update_own"
  ON public.resume_versions FOR UPDATE
  TO authenticated
  USING (auth.uid() = user_id)
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "resume_versions_delete_own"
  ON public.resume_versions FOR DELETE
  TO authenticated
  USING (auth.uid() = user_id);

ALTER TABLE public.interview_practice_sessions ENABLE ROW LEVEL SECURITY;
CREATE POLICY "interview_sessions_select_own"
  ON public.interview_practice_sessions FOR SELECT
  TO authenticated
  USING (auth.uid() = user_id);
CREATE POLICY "interview_sessions_insert_own"
  ON public.interview_practice_sessions FOR INSERT
  TO authenticated
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "interview_sessions_update_own"
  ON public.interview_practice_sessions FOR UPDATE
  TO authenticated
  USING (auth.uid() = user_id)
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "interview_sessions_delete_own"
  ON public.interview_practice_sessions FOR DELETE
  TO authenticated
  USING (auth.uid() = user_id);

ALTER TABLE public.notifications ENABLE ROW LEVEL SECURITY;
CREATE POLICY "notifications_select_own"
  ON public.notifications FOR SELECT
  TO authenticated
  USING (auth.uid() = user_id);
CREATE POLICY "notifications_insert_own"
  ON public.notifications FOR INSERT
  TO authenticated
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "notifications_update_own"
  ON public.notifications FOR UPDATE
  TO authenticated
  USING (auth.uid() = user_id)
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "notifications_delete_own"
  ON public.notifications FOR DELETE
  TO authenticated
  USING (auth.uid() = user_id);

ALTER TABLE public.job_feedback ENABLE ROW LEVEL SECURITY;
CREATE POLICY "job_feedback_select_own"
  ON public.job_feedback FOR SELECT
  TO authenticated
  USING (auth.uid() = user_id);
CREATE POLICY "job_feedback_insert_own"
  ON public.job_feedback FOR INSERT
  TO authenticated
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "job_feedback_update_own"
  ON public.job_feedback FOR UPDATE
  TO authenticated
  USING (auth.uid() = user_id)
  WITH CHECK (auth.uid() = user_id);
CREATE POLICY "job_feedback_delete_own"
  ON public.job_feedback FOR DELETE
  TO authenticated
  USING (auth.uid() = user_id);

-- ============================================================================
-- 3. PRIVATE STORAGE BUCKET FOR RESUMES (Signed URLs only, folder = auth.uid())
-- ============================================================================

INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
  'resumes',
  'resumes',
  false,
  10485760,
  ARRAY[
    'application/pdf',
    'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
  ]
)
ON CONFLICT (id) DO UPDATE SET
  public = false,
  file_size_limit = 10485760,
  allowed_mime_types = EXCLUDED.allowed_mime_types;

CREATE POLICY "resumes_bucket_select_own"
  ON storage.objects FOR SELECT
  TO authenticated
  USING (
    bucket_id = 'resumes'
    AND (storage.foldername(name))[1] = auth.uid()::text
  );

CREATE POLICY "resumes_bucket_insert_own"
  ON storage.objects FOR INSERT
  TO authenticated
  WITH CHECK (
    bucket_id = 'resumes'
    AND (storage.foldername(name))[1] = auth.uid()::text
  );

CREATE POLICY "resumes_bucket_update_own"
  ON storage.objects FOR UPDATE
  TO authenticated
  USING (
    bucket_id = 'resumes'
    AND (storage.foldername(name))[1] = auth.uid()::text
  )
  WITH CHECK (
    bucket_id = 'resumes'
    AND (storage.foldername(name))[1] = auth.uid()::text
  );

CREATE POLICY "resumes_bucket_delete_own"
  ON storage.objects FOR DELETE
  TO authenticated
  USING (
    bucket_id = 'resumes'
    AND (storage.foldername(name))[1] = auth.uid()::text
  );
