-- CareerHub V1 — Migration 0003: User-Controlled Data Export & Deletion RPC
-- Allows authenticated users to export or delete all of their own CareerHub records cleanly.

CREATE OR REPLACE FUNCTION public.export_my_careerhub_data()
RETURNS JSONB
LANGUAGE plpgsql
SECURITY INVOKER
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
