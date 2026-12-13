import { createClient, type Session, type SupabaseClient } from '@supabase/supabase-js';
import type {
  AppNotificationItem,
  ApplicationStatus,
  CandidateProfile,
  InterviewPracticeMode,
  InterviewPracticeSessionItem,
  InterviewTurn,
  Job,
  JobApplicationItem,
  JobFeedbackType,
  ResumeDocumentItem,
  ResumeLanguage,
  ResumeProcessingState,
  ResumeSections,
  ResumeVersionItem,
  SavedJobItem,
  SavedSearchItem,
  SearchFilters,
} from '../domain/types.ts';
import { createDefaultFilters } from '../domain/types.ts';

const SUPABASE_URL = String(import.meta.env.VITE_SUPABASE_URL ?? '').trim().replace(/\/+$/, '');
const SUPABASE_ANON_KEY = String(import.meta.env.VITE_SUPABASE_ANON_KEY ?? '').trim();

let clientInstance: SupabaseClient | null = null;

export function isSupabaseConfigured(): boolean {
  return (
    (SUPABASE_URL.startsWith('https://') || SUPABASE_URL.startsWith('http://')) &&
    SUPABASE_ANON_KEY.length > 0 &&
    !SUPABASE_URL.includes('YOUR_PROJECT_REF') &&
    !SUPABASE_ANON_KEY.includes('YOUR_SUPABASE')
  );
}

export function getSupabase(): SupabaseClient | null {
  if (!isSupabaseConfigured()) return null;
  if (!clientInstance) {
    clientInstance = createClient(SUPABASE_URL, SUPABASE_ANON_KEY, {
      auth: {
        persistSession: true,
        autoRefreshToken: true,
        detectSessionInUrl: true,
      },
    });
  }
  return clientInstance;
}

export interface AuthSessionSummary {
  userId: string;
  email: string;
}

export interface RemoteUserSnapshot {
  profile: CandidateProfile | null;
  savedJobs: SavedJobItem[];
  savedSearches: SavedSearchItem[];
  applications: JobApplicationItem[];
  resumeDocuments: ResumeDocumentItem[];
  resumeVersions: ResumeVersionItem[];
  interviewSessions: InterviewPracticeSessionItem[];
  notifications: AppNotificationItem[];
  jobFeedback: Record<string, JobFeedbackType>;
}

function toSessionSummary(session: Session | null): AuthSessionSummary | null {
  if (!session?.user?.id) return null;
  return {
    userId: session.user.id,
    email: session.user.email ?? '',
  };
}

export async function getCurrentAuthSession(): Promise<AuthSessionSummary | null> {
  const sb = getSupabase();
  if (!sb) return null;
  const { data } = await sb.auth.getSession();
  return toSessionSummary(data.session);
}

export async function getCurrentAccessToken(): Promise<string | null> {
  const sb = getSupabase();
  if (!sb) return null;
  const { data } = await sb.auth.getSession();
  return data.session?.access_token ?? null;
}

export function subscribeAuthState(cb: (session: AuthSessionSummary | null) => void): () => void {
  const sb = getSupabase();
  if (!sb) return () => {};
  const { data } = sb.auth.onAuthStateChange((_event, session) => {
    cb(toSessionSummary(session));
  });
  return () => data.subscription.unsubscribe();
}

export async function signInWithEmail(email: string, password: string): Promise<AuthSessionSummary> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado (VITE_SUPABASE_URL / VITE_SUPABASE_ANON_KEY).');
  const { data, error } = await sb.auth.signInWithPassword({ email: email.trim(), password });
  if (error) throw new Error(error.message);
  const summary = toSessionSummary(data.session);
  if (!summary) throw new Error('Sessao nao iniciada.');
  return summary;
}

export async function signUpWithEmail(
  email: string,
  password: string,
): Promise<{ status: 'authenticated'; session: AuthSessionSummary } | { status: 'confirmation_required'; email: string }> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado (VITE_SUPABASE_URL / VITE_SUPABASE_ANON_KEY).');
  const { data, error } = await sb.auth.signUp({ email: email.trim(), password });
  if (error) throw new Error(error.message);
  const summary = toSessionSummary(data.session);
  if (summary) return { status: 'authenticated', session: summary };
  return { status: 'confirmation_required', email: email.trim() };
}

export async function sendPasswordResetEmail(email: string): Promise<void> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado (VITE_SUPABASE_URL / VITE_SUPABASE_ANON_KEY).');
  const { error } = await sb.auth.resetPasswordForEmail(email.trim(), {
    redirectTo: window.location.origin,
  });
  if (error) throw new Error(error.message);
}

export async function signOutAccount(): Promise<void> {
  const sb = getSupabase();
  if (!sb) return;
  await sb.auth.signOut();
}

export async function fetchCatalogJobsRows(): Promise<Array<Record<string, unknown>>> {
  const sb = getSupabase();
  if (!sb) return [];
  const { data, error } = await sb
    .from('jobs')
    .select('*')
    .order('verified_at', { ascending: false, nullsFirst: false })
    .limit(120);
  if (error || !Array.isArray(data)) return [];
  return data as Array<Record<string, unknown>>;
}

export async function fetchOfficialSourcesRows(): Promise<Array<Record<string, unknown>>> {
  const sb = getSupabase();
  if (!sb) return [];
  const { data, error } = await sb
    .from('sources')
    .select('*')
    .in('source_type', ['official_ats', 'company_careers'])
    .eq('status', 'active')
    .eq('official_confirmation_capable', true);
  if (error || !Array.isArray(data)) return [];
  return data as Array<Record<string, unknown>>;
}

function parseMillis(iso: unknown): number {
  if (typeof iso !== 'string' || !iso.trim()) return Date.now();
  const parsed = Date.parse(iso);
  return Number.isFinite(parsed) ? parsed : Date.now();
}

function asStringArray(val: unknown): string[] {
  return Array.isArray(val) ? val.map((v) => String(v).trim()).filter(Boolean) : [];
}

export async function fetchUserSnapshot(userId: string): Promise<RemoteUserSnapshot> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');

  const [
    profRes,
    savedJobsRes,
    savedSearchesRes,
    appsRes,
    docsRes,
    versionsRes,
    sessionsRes,
    notifRes,
    fbRes,
  ] = await Promise.all([
    sb.from('candidate_profiles').select('*').eq('user_id', userId).maybeSingle(),
    sb.from('saved_jobs').select('*').eq('user_id', userId).order('saved_at', { ascending: false }),
    sb.from('saved_searches').select('*').eq('user_id', userId).order('created_at', { ascending: false }),
    sb.from('applications').select('*').eq('user_id', userId).order('updated_at', { ascending: false }),
    sb.from('resume_documents').select('*').eq('user_id', userId).order('created_at', { ascending: false }),
    sb.from('resume_versions').select('*').eq('user_id', userId).order('updated_at', { ascending: false }),
    sb.from('interview_practice_sessions').select('*').eq('user_id', userId).order('saved_at', { ascending: false }),
    sb.from('notifications').select('*').eq('user_id', userId).order('created_at', { ascending: false }),
    sb.from('job_feedback').select('*').eq('user_id', userId),
  ]);

  if (profRes.error) throw new Error(profRes.error.message);

  const p = profRes.data as Record<string, unknown> | null;
  const profile: CandidateProfile | null = p
    ? {
        id: 'local_candidate',
        targetRole: String(p.target_role ?? ''),
        seniority: String(p.seniority ?? 'A definir') || 'A definir',
        skills: asStringArray(p.skills),
        experienceSummary: String(p.experience_summary ?? ''),
        residenceCountry: String(p.residence_country ?? 'Brasil') || 'Brasil',
        eligibleCountries: asStringArray(p.eligible_countries),
        workModes: asStringArray(p.work_modes),
        contractTypes: asStringArray(p.contract_types),
        languages: asStringArray(p.languages),
        timezonePreference: String(p.timezone_preference ?? ''),
        optionalSalaryRange: String(p.optional_salary_range ?? ''),
        portfolioLinks: asStringArray(p.portfolio_links),
        onboardingCompleted: Boolean(p.onboarding_completed),
        aiConsentGranted: Boolean(p.ai_consent_granted),
        alertsEnabled: Boolean(p.alerts_enabled),
        alertFrequency: String(p.alert_frequency ?? 'Diario') || 'Diario',
        updatedAtMillis: parseMillis(p.updated_at),
      }
    : null;

  const savedJobs: SavedJobItem[] = (savedJobsRes.data ?? [])
    .map((row: Record<string, unknown>) => {
      const snap = row.job_snapshot as Job | null;
      if (!snap || !snap.id) return null;
      return { job: snap, savedAtMillis: parseMillis(row.saved_at) };
    })
    .filter((x): x is SavedJobItem => x !== null);

  const savedSearches: SavedSearchItem[] = (savedSearchesRes.data ?? []).map((row: Record<string, unknown>) => ({
    id: Number(row.id),
    name: String(row.name ?? ''),
    filters: { ...createDefaultFilters(), ...((row.filters as Partial<SearchFilters>) ?? {}) },
    alertsEnabled: Boolean(row.alerts_enabled),
    frequency: String(row.frequency ?? 'Diario'),
    createdAtMillis: parseMillis(row.created_at),
  }));

  const applications: JobApplicationItem[] = (appsRes.data ?? []).map((row: Record<string, unknown>) => ({
    id: Number(row.id),
    jobId: String(row.job_id ?? ''),
    jobTitle: String(row.job_title ?? ''),
    company: String(row.company ?? ''),
    applyUrl: String(row.apply_url ?? ''),
    sourceName: String(row.source_name ?? ''),
    status: (String(row.status ?? 'SALVA') as ApplicationStatus) || 'SALVA',
    notes: String(row.notes ?? ''),
    interviewDateTime: String(row.interview_date_time ?? ''),
    interviewTimezone: String(row.interview_timezone ?? ''),
    interviewLink: String(row.interview_link ?? ''),
    interviewNotes: String(row.interview_notes ?? ''),
    interviewReminderEnabled: Boolean(row.interview_reminder_enabled),
    closedReason: String(row.closed_reason ?? ''),
    companyFeedback: String(row.company_feedback ?? ''),
    personalReflection: String(row.personal_reflection ?? ''),
    nextAction: String(row.next_action ?? ''),
    nextActionDone: Boolean(row.next_action_done),
    jobUnavailableNotice: Boolean(row.job_unavailable_notice),
    updatedAtMillis: parseMillis(row.updated_at),
  }));

  const resumeDocuments: ResumeDocumentItem[] = (docsRes.data ?? []).map((row: Record<string, unknown>) => ({
    id: Number(row.id),
    fileName: String(row.file_name ?? ''),
    format: String(row.format ?? 'PDF'),
    storagePath: String(row.storage_path ?? ''),
    fileSizeBytes: Number(row.file_size_bytes ?? 0),
    extractedText: String(row.extracted_text ?? ''),
    processingState: (String(row.processing_state ?? 'READY') as ResumeProcessingState) || 'READY',
    errorDetail: String(row.error_detail ?? ''),
    consentGranted: Boolean(row.consent_granted),
    createdAtMillis: parseMillis(row.created_at),
  }));

  const resumeVersions: ResumeVersionItem[] = (versionsRes.data ?? []).map((row: Record<string, unknown>) => {
    const sec = (row.sections ?? {}) as Partial<ResumeSections>;
    return {
      id: Number(row.id),
      sourceDocumentId: row.source_document_id == null ? null : Number(row.source_document_id),
      title: String(row.title ?? ''),
      language: (row.language === 'en' ? 'en' : 'pt-BR') as ResumeLanguage,
      targetJobId: row.target_job_id ? String(row.target_job_id) : null,
      targetJobTitle: row.target_job_title ? String(row.target_job_title) : null,
      sections: {
        fullName: String(sec.fullName ?? ''),
        headline: String(sec.headline ?? ''),
        contactInfo: String(sec.contactInfo ?? ''),
        summary: String(sec.summary ?? ''),
        experience: String(sec.experience ?? ''),
        skills: String(sec.skills ?? ''),
        education: String(sec.education ?? ''),
        languages: String(sec.languages ?? ''),
      },
      lastExportFormat: String(row.last_export_format ?? ''),
      updatedAtMillis: parseMillis(row.updated_at),
    };
  });

  const interviewSessions: InterviewPracticeSessionItem[] = (sessionsRes.data ?? []).map(
    (row: Record<string, unknown>) => ({
      id: Number(row.id),
      jobId: String(row.job_id ?? ''),
      jobTitle: String(row.job_title ?? ''),
      company: String(row.company ?? ''),
      mode: (row.mode === 'STAR_STRUCTURE' ? 'STAR_STRUCTURE' : 'JOB_QUESTIONS') as InterviewPracticeMode,
      turns: Array.isArray(row.turns) ? (row.turns as InterviewTurn[]) : [],
      summary: String(row.summary ?? ''),
      savedAtMillis: parseMillis(row.saved_at),
    }),
  );

  const notifications: AppNotificationItem[] = (notifRes.data ?? []).map((row: Record<string, unknown>) => ({
    id: Number(row.id),
    type: String(row.type ?? ''),
    referenceId: String(row.reference_id ?? ''),
    title: String(row.title ?? ''),
    subtitle: String(row.subtitle ?? ''),
    createdAtMillis: parseMillis(row.created_at),
    isRead: Boolean(row.is_read),
  }));

  const jobFeedback: Record<string, JobFeedbackType> = {};
  for (const row of fbRes.data ?? []) {
    const r = row as Record<string, unknown>;
    const jobId = String(r.job_id ?? '');
    const fb = String(r.feedback_type ?? '') as JobFeedbackType;
    if (jobId && fb) jobFeedback[jobId] = fb;
  }

  return {
    profile,
    savedJobs,
    savedSearches,
    applications,
    resumeDocuments,
    resumeVersions,
    interviewSessions,
    notifications,
    jobFeedback,
  };
}

export async function upsertProfileRemote(userId: string, profile: CandidateProfile): Promise<void> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { error } = await sb.from('candidate_profiles').upsert(
    {
      user_id: userId,
      target_role: profile.targetRole,
      seniority: profile.seniority,
      skills: profile.skills,
      experience_summary: profile.experienceSummary,
      residence_country: profile.residenceCountry,
      eligible_countries: profile.eligibleCountries,
      work_modes: profile.workModes,
      contract_types: profile.contractTypes,
      languages: profile.languages,
      timezone_preference: profile.timezonePreference,
      optional_salary_range: profile.optionalSalaryRange,
      portfolio_links: profile.portfolioLinks,
      onboarding_completed: profile.onboardingCompleted,
      ai_consent_granted: profile.aiConsentGranted,
      alerts_enabled: profile.alertsEnabled,
      alert_frequency: profile.alertFrequency === 'Resumo semanal' ? 'Resumo semanal' : 'Diario',
    },
    { onConflict: 'user_id' },
  );
  if (error) throw new Error(error.message);
}

export async function upsertSavedJobRemote(userId: string, job: Job): Promise<void> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { error } = await sb.from('saved_jobs').upsert(
    {
      user_id: userId,
      job_id: job.id,
      job_snapshot: job,
    },
    { onConflict: 'user_id,job_id' },
  );
  if (error) throw new Error(error.message);
}

export async function deleteSavedJobRemote(userId: string, jobId: string): Promise<void> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { error } = await sb.from('saved_jobs').delete().eq('user_id', userId).eq('job_id', jobId);
  if (error) throw new Error(error.message);
}

export async function insertSavedSearchRemote(
  userId: string,
  name: string,
  filters: SearchFilters,
  alertsEnabled: boolean,
  frequency: string,
): Promise<number> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { data, error } = await sb
    .from('saved_searches')
    .insert({
      user_id: userId,
      name,
      filters,
      alerts_enabled: alertsEnabled,
      frequency: frequency === 'Resumo semanal' ? 'Resumo semanal' : 'Diario',
    })
    .select('id')
    .single();
  if (error || !data) throw new Error(error?.message ?? 'Erro ao salvar busca.');
  return Number(data.id);
}

export async function updateSearchAlertsRemote(
  userId: string,
  id: number,
  enabled: boolean,
  frequency: string,
): Promise<void> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { error } = await sb
    .from('saved_searches')
    .update({
      alerts_enabled: enabled,
      frequency: frequency === 'Resumo semanal' ? 'Resumo semanal' : 'Diario',
    })
    .eq('id', id)
    .eq('user_id', userId);
  if (error) throw new Error(error.message);
}

export async function deleteSavedSearchRemote(userId: string, id: number): Promise<void> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { error } = await sb.from('saved_searches').delete().eq('id', id).eq('user_id', userId);
  if (error) throw new Error(error.message);
}

export async function upsertApplicationRemote(userId: string, item: JobApplicationItem): Promise<number> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { data, error } = await sb
    .from('applications')
    .upsert(
      {
        user_id: userId,
        job_id: item.jobId,
        job_title: item.jobTitle,
        company: item.company,
        apply_url: item.applyUrl,
        source_name: item.sourceName,
        status: item.status,
        notes: item.notes,
        interview_date_time: item.interviewDateTime,
        interview_timezone: item.interviewTimezone,
        interview_link: item.interviewLink,
        interview_notes: item.interviewNotes,
        interview_reminder_enabled: item.interviewReminderEnabled,
        closed_reason: item.closedReason,
        company_feedback: item.companyFeedback,
        personal_reflection: item.personalReflection,
        next_action: item.nextAction,
        next_action_done: item.nextActionDone,
        job_unavailable_notice: item.jobUnavailableNotice,
      },
      { onConflict: 'user_id,job_id' },
    )
    .select('id')
    .single();
  if (error || !data) throw new Error(error?.message ?? 'Erro ao salvar candidatura.');
  return Number(data.id);
}

export async function deleteApplicationRemote(userId: string, id: number): Promise<void> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { error } = await sb.from('applications').delete().eq('id', id).eq('user_id', userId);
  if (error) throw new Error(error.message);
}

export async function uploadResumeToPrivateBucket(
  userId: string,
  fileName: string,
  mimeType: string,
  bytes: Uint8Array,
): Promise<string> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const safeName = fileName.replace(/[^a-zA-Z0-9._-]/g, '_').slice(0, 80);
  const storagePath = `${userId}/${Date.now()}_${safeName}`;
  const blob = new Blob([bytes.slice().buffer], { type: mimeType });
  const { error } = await sb.storage.from('resumes').upload(storagePath, blob, {
    contentType: mimeType,
    upsert: false,
  });
  if (error) throw new Error(error.message);
  return storagePath;
}

export async function createSignedResumeUrl(storagePath: string, expiresInSec = 120): Promise<string> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { data, error } = await sb.storage.from('resumes').createSignedUrl(storagePath, expiresInSec);
  if (error || !data?.signedUrl) throw new Error(error?.message ?? 'Nao foi possivel gerar URL assinada.');
  return data.signedUrl;
}

export async function insertResumeDocumentRemote(
  userId: string,
  doc: Omit<ResumeDocumentItem, 'id' | 'createdAtMillis'>,
): Promise<number> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { data, error } = await sb
    .from('resume_documents')
    .insert({
      user_id: userId,
      file_name: doc.fileName,
      format: doc.format,
      storage_path: doc.storagePath,
      file_size_bytes: doc.fileSizeBytes,
      extracted_text: doc.extractedText,
      processing_state: doc.processingState,
      error_detail: doc.errorDetail,
      consent_granted: doc.consentGranted,
    })
    .select('id')
    .single();
  if (error || !data) throw new Error(error?.message ?? 'Erro ao salvar registro de curriculo.');
  return Number(data.id);
}

export async function deleteResumeDocumentRemote(userId: string, id: number, storagePath: string): Promise<void> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  if (storagePath) {
    await sb.storage.from('resumes').remove([storagePath]);
  }
  const { error } = await sb.from('resume_documents').delete().eq('id', id).eq('user_id', userId);
  if (error) throw new Error(error.message);
}

export async function upsertResumeVersionRemote(userId: string, version: ResumeVersionItem): Promise<number> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const payload: Record<string, unknown> = {
    user_id: userId,
    source_document_id: version.sourceDocumentId,
    title: version.title,
    language: version.language,
    target_job_id: version.targetJobId,
    target_job_title: version.targetJobTitle,
    sections: version.sections,
    last_export_format: version.lastExportFormat,
  };
  if (version.id > 0) payload.id = version.id;

  const { data, error } = await sb.from('resume_versions').upsert(payload).select('id').single();
  if (error || !data) throw new Error(error?.message ?? 'Erro ao salvar versao de curriculo.');
  return Number(data.id);
}

export async function deleteResumeVersionRemote(userId: string, id: number): Promise<void> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { error } = await sb.from('resume_versions').delete().eq('id', id).eq('user_id', userId);
  if (error) throw new Error(error.message);
}

export async function insertInterviewSessionRemote(
  userId: string,
  item: Omit<InterviewPracticeSessionItem, 'id' | 'savedAtMillis'>,
): Promise<number> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { data, error } = await sb
    .from('interview_practice_sessions')
    .insert({
      user_id: userId,
      job_id: item.jobId,
      job_title: item.jobTitle,
      company: item.company,
      mode: item.mode,
      turns: item.turns,
      summary: item.summary,
    })
    .select('id')
    .single();
  if (error || !data) throw new Error(error?.message ?? 'Erro ao salvar sessao.');
  return Number(data.id);
}

export async function deleteInterviewSessionRemote(userId: string, id: number): Promise<void> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { error } = await sb.from('interview_practice_sessions').delete().eq('id', id).eq('user_id', userId);
  if (error) throw new Error(error.message);
}

export async function insertNotificationRemote(
  userId: string,
  type: string,
  referenceId: string,
  title: string,
  subtitle: string,
): Promise<number> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { data, error } = await sb
    .from('notifications')
    .insert({
      user_id: userId,
      type,
      reference_id: referenceId,
      title,
      subtitle,
    })
    .select('id')
    .single();
  if (error || !data) throw new Error(error?.message ?? 'Erro ao registrar notificacao.');
  return Number(data.id);
}

export async function markNotificationReadRemote(userId: string, id: number): Promise<void> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { error } = await sb.from('notifications').update({ is_read: true }).eq('id', id).eq('user_id', userId);
  if (error) throw new Error(error.message);
}

export async function markAllNotificationsReadRemote(userId: string): Promise<void> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { error } = await sb.from('notifications').update({ is_read: true }).eq('user_id', userId).eq('is_read', false);
  if (error) throw new Error(error.message);
}

export async function upsertJobFeedbackRemote(
  userId: string,
  jobId: string,
  type: JobFeedbackType,
): Promise<void> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { error } = await sb
    .from('job_feedback')
    .upsert({ user_id: userId, job_id: jobId, feedback_type: type }, { onConflict: 'user_id,job_id' });
  if (error) throw new Error(error.message);
}

export async function exportAccountDataJsonRemote(): Promise<string> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const { data, error } = await sb.rpc('export_my_careerhub_data');
  if (error) throw new Error(error.message);
  return JSON.stringify(data, null, 2);
}

export async function deleteAccountDataRemote(storagePaths: string[]): Promise<void> {
  const sb = getSupabase();
  if (!sb) throw new Error('Supabase nao configurado.');
  const validPaths = storagePaths.filter((p) => p.trim().length > 0);
  if (validPaths.length > 0) {
    await sb.storage.from('resumes').remove(validPaths);
  }
  const { error } = await sb.rpc('delete_my_careerhub_data');
  if (error) throw new Error(error.message);
  await sb.auth.signOut();
}
