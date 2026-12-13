-- CareerHub V1 — Migration 0001: Catalog & Private User Tables
-- Target: Clean Supabase PostgreSQL project (do not run destructive DROP commands).
-- Versioned source of truth for Android & Web targets.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- Trigger helper to keep updated_at current
CREATE OR REPLACE FUNCTION public.careerhub_set_updated_at()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
  NEW.updated_at = timezone('utc', now());
  RETURN NEW;
END;
$$;

-- ============================================================================
-- 1. CATALOG TABLES (Publicly readable, server/pipeline managed)
-- ============================================================================

CREATE TABLE IF NOT EXISTS public.sources (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  url TEXT NOT NULL,
  source_type TEXT NOT NULL CHECK (source_type IN ('official_ats', 'company_careers', 'public_api', 'aggregator', 'directory')),
  license_notes TEXT NOT NULL DEFAULT '',
  allowed_collection_method TEXT NOT NULL DEFAULT 'api',
  official_confirmation_capable BOOLEAN NOT NULL DEFAULT false,
  refresh_frequency_hours INTEGER NOT NULL DEFAULT 24,
  last_verified_at TIMESTAMPTZ,
  status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'paused', 'deprecated')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc', now())
);

CREATE TABLE IF NOT EXISTS public.companies (
  slug TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  website TEXT NOT NULL DEFAULT '',
  careers_url TEXT NOT NULL DEFAULT '',
  region TEXT NOT NULL DEFAULT '',
  region_details TEXT NOT NULL DEFAULT '',
  remote_policy TEXT NOT NULL DEFAULT 'unknown',
  remote_details TEXT NOT NULL DEFAULT '',
  company_size TEXT NOT NULL DEFAULT 'unknown',
  technologies JSONB NOT NULL DEFAULT '[]'::jsonb,
  tech_summary TEXT NOT NULL DEFAULT '',
  description TEXT NOT NULL DEFAULT '',
  source_name TEXT NOT NULL DEFAULT 'remoteintech.company (diretorio comunitario)',
  source_url TEXT NOT NULL DEFAULT '',
  source_updated_at TEXT NOT NULL DEFAULT '',
  created_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc', now())
);

CREATE TABLE IF NOT EXISTS public.jobs (
  id TEXT PRIMARY KEY,
  title TEXT NOT NULL,
  company TEXT NOT NULL,
  company_slug TEXT REFERENCES public.companies(slug) ON DELETE SET NULL,
  description_summary TEXT NOT NULL,
  requirements JSONB NOT NULL DEFAULT '[]'::jsonb,
  work_mode TEXT NOT NULL DEFAULT '100% Remoto',
  contract_type TEXT NOT NULL DEFAULT 'Nao informado',
  seniority TEXT NOT NULL DEFAULT 'Nao informado',
  eligible_regions JSONB NOT NULL DEFAULT '[]'::jsonb,
  eligibility_display TEXT NOT NULL DEFAULT 'Nao informado',
  language_requirement TEXT NOT NULL DEFAULT 'Nao informado',
  timezone_requirement TEXT NOT NULL DEFAULT 'Nao informado',
  skills JSONB NOT NULL DEFAULT '[]'::jsonb,
  salary_display TEXT NOT NULL DEFAULT 'Nao informado',
  salary_source TEXT NOT NULL DEFAULT 'Nao informado',
  apply_url TEXT NOT NULL,
  source_id TEXT REFERENCES public.sources(id) ON DELETE SET NULL,
  source_name TEXT NOT NULL,
  source_url TEXT NOT NULL,
  additional_sources JSONB NOT NULL DEFAULT '[]'::jsonb,
  official_open_confirmed BOOLEAN NOT NULL DEFAULT false,
  is_explicitly_closed BOOLEAN NOT NULL DEFAULT false,
  freshness_status TEXT NOT NULL DEFAULT 'UNCONFIRMED'
    CHECK (freshness_status IN ('ACTIVE_CONFIRMED', 'UNCONFIRMED', 'CLOSED')),
  published_at TIMESTAMPTZ,
  verified_at TIMESTAMPTZ,
  dedup_key TEXT NOT NULL DEFAULT '',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc', now())
);

CREATE INDEX IF NOT EXISTS idx_jobs_freshness_verified ON public.jobs (freshness_status, verified_at DESC);
CREATE INDEX IF NOT EXISTS idx_jobs_dedup_key ON public.jobs (dedup_key);

-- ============================================================================
-- 2. PRIVATE USER TABLES (Strictly scoped to auth.uid() via RLS)
-- ============================================================================

CREATE TABLE IF NOT EXISTS public.candidate_profiles (
  user_id UUID PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
  target_role TEXT NOT NULL DEFAULT '',
  seniority TEXT NOT NULL DEFAULT 'A definir',
  skills JSONB NOT NULL DEFAULT '[]'::jsonb,
  experience_summary TEXT NOT NULL DEFAULT '',
  residence_country TEXT NOT NULL DEFAULT 'Brasil',
  eligible_countries JSONB NOT NULL DEFAULT '["Brasil","LATAM","Global"]'::jsonb,
  work_modes JSONB NOT NULL DEFAULT '["100% Remoto"]'::jsonb,
  contract_types JSONB NOT NULL DEFAULT '[]'::jsonb,
  languages JSONB NOT NULL DEFAULT '["Portugues"]'::jsonb,
  timezone_preference TEXT NOT NULL DEFAULT 'America/Sao_Paulo (UTC-3)',
  optional_salary_range TEXT NOT NULL DEFAULT '',
  portfolio_links JSONB NOT NULL DEFAULT '[]'::jsonb,
  onboarding_completed BOOLEAN NOT NULL DEFAULT false,
  ai_consent_granted BOOLEAN NOT NULL DEFAULT false,
  alerts_enabled BOOLEAN NOT NULL DEFAULT false,
  alert_frequency TEXT NOT NULL DEFAULT 'Diario' CHECK (alert_frequency IN ('Diario', 'Resumo semanal')),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc', now())
);

CREATE TABLE IF NOT EXISTS public.saved_jobs (
  user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  job_id TEXT NOT NULL,
  job_snapshot JSONB NOT NULL,
  saved_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc', now()),
  PRIMARY KEY (user_id, job_id)
);

CREATE INDEX IF NOT EXISTS idx_saved_jobs_user ON public.saved_jobs (user_id, saved_at DESC);

CREATE TABLE IF NOT EXISTS public.saved_searches (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  name TEXT NOT NULL,
  filters JSONB NOT NULL DEFAULT '{}'::jsonb,
  alerts_enabled BOOLEAN NOT NULL DEFAULT false,
  frequency TEXT NOT NULL DEFAULT 'Diario' CHECK (frequency IN ('Diario', 'Resumo semanal')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc', now())
);

CREATE INDEX IF NOT EXISTS idx_saved_searches_user ON public.saved_searches (user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS public.applications (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  job_id TEXT NOT NULL,
  job_title TEXT NOT NULL,
  company TEXT NOT NULL,
  apply_url TEXT NOT NULL DEFAULT '',
  source_name TEXT NOT NULL DEFAULT '',
  status TEXT NOT NULL DEFAULT 'SALVA'
    CHECK (status IN ('SALVA', 'ENVIADA', 'EM_ANALISE', 'ENTREVISTA', 'OFERTA', 'ENCERRADA')),
  notes TEXT NOT NULL DEFAULT '',
  interview_date_time TEXT NOT NULL DEFAULT '',
  interview_timezone TEXT NOT NULL DEFAULT '',
  interview_link TEXT NOT NULL DEFAULT '',
  interview_notes TEXT NOT NULL DEFAULT '',
  interview_reminder_enabled BOOLEAN NOT NULL DEFAULT false,
  closed_reason TEXT NOT NULL DEFAULT '',
  company_feedback TEXT NOT NULL DEFAULT '',
  personal_reflection TEXT NOT NULL DEFAULT '',
  next_action TEXT NOT NULL DEFAULT '',
  next_action_done BOOLEAN NOT NULL DEFAULT false,
  job_unavailable_notice BOOLEAN NOT NULL DEFAULT false,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc', now()),
  UNIQUE (user_id, job_id)
);

CREATE INDEX IF NOT EXISTS idx_applications_user ON public.applications (user_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS public.resume_documents (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  file_name TEXT NOT NULL,
  format TEXT NOT NULL CHECK (format IN ('PDF', 'DOCX', 'TEXTO')),
  storage_path TEXT NOT NULL DEFAULT '',
  file_size_bytes BIGINT NOT NULL DEFAULT 0 CHECK (file_size_bytes >= 0 AND file_size_bytes <= 10485760),
  extracted_text TEXT NOT NULL DEFAULT '',
  processing_state TEXT NOT NULL DEFAULT 'NEEDS_REVIEW'
    CHECK (processing_state IN ('WAITING_UPLOAD', 'PROCESSING', 'NEEDS_REVIEW', 'READY', 'INVALID_FORMAT', 'NO_EXTRACTABLE_TEXT', 'RECOVERABLE_ERROR')),
  error_detail TEXT NOT NULL DEFAULT '',
  consent_granted BOOLEAN NOT NULL DEFAULT false,
  created_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc', now())
);

CREATE INDEX IF NOT EXISTS idx_resume_documents_user ON public.resume_documents (user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS public.resume_versions (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  source_document_id BIGINT REFERENCES public.resume_documents(id) ON DELETE SET NULL,
  title TEXT NOT NULL,
  language TEXT NOT NULL DEFAULT 'pt-BR' CHECK (language IN ('pt-BR', 'en')),
  target_job_id TEXT,
  target_job_title TEXT,
  sections JSONB NOT NULL DEFAULT '{}'::jsonb,
  last_export_format TEXT NOT NULL DEFAULT '',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc', now())
);

CREATE INDEX IF NOT EXISTS idx_resume_versions_user ON public.resume_versions (user_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS public.interview_practice_sessions (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  job_id TEXT NOT NULL,
  job_title TEXT NOT NULL,
  company TEXT NOT NULL,
  mode TEXT NOT NULL CHECK (mode IN ('JOB_QUESTIONS', 'STAR_STRUCTURE')),
  turns JSONB NOT NULL DEFAULT '[]'::jsonb,
  summary TEXT NOT NULL DEFAULT '',
  saved_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc', now())
);

CREATE INDEX IF NOT EXISTS idx_interview_sessions_user ON public.interview_practice_sessions (user_id, saved_at DESC);

CREATE TABLE IF NOT EXISTS public.notifications (
  id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  type TEXT NOT NULL,
  reference_id TEXT NOT NULL DEFAULT '',
  title TEXT NOT NULL,
  subtitle TEXT NOT NULL DEFAULT '',
  is_read BOOLEAN NOT NULL DEFAULT false,
  created_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc', now())
);

CREATE INDEX IF NOT EXISTS idx_notifications_user ON public.notifications (user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS public.job_feedback (
  user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  job_id TEXT NOT NULL,
  feedback_type TEXT NOT NULL CHECK (feedback_type IN ('RELEVANT', 'NOT_INTERESTED', 'INCORRECT_DATA')),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT timezone('utc', now()),
  PRIMARY KEY (user_id, job_id)
);

-- Updated_at triggers
DROP TRIGGER IF EXISTS trg_candidate_profiles_updated ON public.candidate_profiles;
CREATE TRIGGER trg_candidate_profiles_updated
  BEFORE UPDATE ON public.candidate_profiles
  FOR EACH ROW EXECUTE FUNCTION public.careerhub_set_updated_at();

DROP TRIGGER IF EXISTS trg_applications_updated ON public.applications;
CREATE TRIGGER trg_applications_updated
  BEFORE UPDATE ON public.applications
  FOR EACH ROW EXECUTE FUNCTION public.careerhub_set_updated_at();

DROP TRIGGER IF EXISTS trg_resume_versions_updated ON public.resume_versions;
CREATE TRIGGER trg_resume_versions_updated
  BEFORE UPDATE ON public.resume_versions
  FOR EACH ROW EXECUTE FUNCTION public.careerhub_set_updated_at();

DROP TRIGGER IF EXISTS trg_jobs_updated ON public.jobs;
CREATE TRIGGER trg_jobs_updated
  BEFORE UPDATE ON public.jobs
  FOR EACH ROW EXECUTE FUNCTION public.careerhub_set_updated_at();
