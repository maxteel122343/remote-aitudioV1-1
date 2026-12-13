import { useCallback, useEffect, useMemo, useState } from 'react';
import { Briefcase, Home, Search, Sparkles, User } from 'lucide-react';
import { evaluateJob, filterAndSortJobs } from './domain/matchingEngine.ts';
import {
  createDefaultFilters,
  createDefaultProfile,
  type AppNotificationItem,
  type CandidateProfile,
  type CompanyProfile,
  type InterviewPracticeSessionItem,
  type Job,
  type JobApplicationItem,
  type JobBoard,
  type JobFeedbackType,
  type ResumeDocumentItem,
  type ResumeVersionItem,
  type SavedJobItem,
  type SavedSearchItem,
  type SearchFilters,
} from './domain/types.ts';
import { fetchAllLiveJobs, loadCatalogAssets } from './services/jobsService.ts';
import {
  deleteAccountDataRemote,
  deleteApplicationRemote,
  deleteInterviewSessionRemote,
  deleteResumeDocumentRemote,
  deleteResumeVersionRemote,
  deleteSavedJobRemote,
  deleteSavedSearchRemote,
  exportAccountDataJsonRemote,
  fetchUserSnapshot,
  getCurrentAuthSession,
  insertInterviewSessionRemote,
  insertNotificationRemote,
  insertResumeDocumentRemote,
  insertSavedSearchRemote,
  markAllNotificationsReadRemote,
  markNotificationReadRemote,
  signOutAccount,
  subscribeAuthState,
  uploadResumeToPrivateBucket,
  upsertApplicationRemote,
  upsertJobFeedbackRemote,
  upsertProfileRemote,
  upsertResumeVersionRemote,
  upsertSavedJobRemote,
  updateSearchAlertsRemote,
  type AuthSessionSummary,
  type RemoteUserSnapshot,
} from './services/supabaseClient.ts';
import { AssistenteView } from './components/AssistenteView.tsx';
import { BuscarView } from './components/BuscarView.tsx';
import { CandidaturasView } from './components/CandidaturasView.tsx';
import { HojeView } from './components/HojeView.tsx';
import {
  AuthModal,
  CompanyDetailModal,
  ExternalSiteModal,
  JobDetailModal,
  NotificationsModal,
  ReturnApplyModal,
  SyncConflictModal,
} from './components/Modals.tsx';
import { PerfilView } from './components/PerfilView.tsx';

type NavTab = 'hoje' | 'buscar' | 'candidaturas' | 'assistente' | 'perfil';

const NAV_ITEMS: Array<{ id: NavTab; label: string; icon: typeof Home }> = [
  { id: 'hoje', label: 'Hoje', icon: Home },
  { id: 'buscar', label: 'Buscar', icon: Search },
  { id: 'candidaturas', label: 'Candidaturas', icon: Briefcase },
  { id: 'assistente', label: 'Assistente', icon: Sparkles },
  { id: 'perfil', label: 'Perfil', icon: User },
];

export function App() {
  const [activeTab, setActiveTab] = useState<NavTab>('hoje');
  const [assistantSection, setAssistantSection] = useState<'chat' | 'interview' | 'resume'>('chat');

  const [authSession, setAuthSession] = useState<AuthSessionSummary | null>(null);
  const [authModalReason, setAuthModalReason] = useState<string | null>(null);
  const [showAuthModal, setShowAuthModal] = useState(false);

  const [profile, setProfile] = useState<CandidateProfile>(createDefaultProfile);
  const [hasLocalGuestEdit, setHasLocalGuestEdit] = useState(false);
  const [pendingCloudSnapshot, setPendingCloudSnapshot] = useState<RemoteUserSnapshot | null>(null);

  const [jobs, setJobs] = useState<Job[]>([]);
  const [jobsStatus, setJobsStatus] = useState<'loading' | 'ready' | 'error'>('loading');
  const [jobsError, setJobsError] = useState<string | null>(null);
  const [jobsWarnings, setJobsWarnings] = useState<string[]>([]);
  const [companies, setCompanies] = useState<CompanyProfile[]>([]);
  const [jobBoards, setJobBoards] = useState<JobBoard[]>([]);
  const [attributionText, setAttributionText] = useState('');

  const [filters, setFilters] = useState<SearchFilters>(createDefaultFilters);
  const [savedJobs, setSavedJobs] = useState<SavedJobItem[]>([]);
  const [savedSearches, setSavedSearches] = useState<SavedSearchItem[]>([]);
  const [applications, setApplications] = useState<JobApplicationItem[]>([]);
  const [resumeDocs, setResumeDocs] = useState<ResumeDocumentItem[]>([]);
  const [resumeVersions, setResumeVersions] = useState<ResumeVersionItem[]>([]);
  const [interviewSessions, setInterviewSessions] = useState<InterviewPracticeSessionItem[]>([]);
  const [notifications, setNotifications] = useState<AppNotificationItem[]>([]);
  const [jobFeedback, setJobFeedback] = useState<Record<string, JobFeedbackType>>({});

  const [detailJob, setDetailJob] = useState<Job | null>(null);
  const [detailCompany, setDetailCompany] = useState<CompanyProfile | null>(null);
  const [focusedJob, setFocusedJob] = useState<Job | null>(null);
  const [externalApplyJob, setExternalApplyJob] = useState<Job | null>(null);
  const [returnApplyJob, setReturnApplyJob] = useState<Job | null>(null);
  const [showNotifications, setShowNotifications] = useState(false);
  const [onboardingOpen, setOnboardingOpen] = useState(false);
  const [actionBanner, setActionBanner] = useState<string | null>(null);

  const applyRemoteSnapshot = useCallback((snap: RemoteUserSnapshot) => {
    if (snap.profile) setProfile(snap.profile);
    setSavedJobs(snap.savedJobs);
    setSavedSearches(snap.savedSearches);
    setApplications(snap.applications);
    setResumeDocs(snap.resumeDocuments);
    setResumeVersions(snap.resumeVersions);
    setInterviewSessions(snap.interviewSessions);
    setNotifications(snap.notifications);
    setJobFeedback(snap.jobFeedback);
  }, []);

  const syncUserFromCloud = useCallback(
    async (session: AuthSessionSummary) => {
      try {
        const snap = await fetchUserSnapshot(session.userId);
        if (hasLocalGuestEdit && snap.profile) {
          setPendingCloudSnapshot(snap);
        } else {
          applyRemoteSnapshot(snap);
          setHasLocalGuestEdit(false);
        }
      } catch (err) {
        setActionBanner(err instanceof Error ? err.message : 'Falha ao sincronizar dados da conta.');
      }
    },
    [applyRemoteSnapshot, hasLocalGuestEdit],
  );

  const loadJobs = useCallback(async () => {
    setJobsStatus('loading');
    setJobsError(null);
    setJobsWarnings([]);
    try {
      const assets = await loadCatalogAssets();
      setCompanies(assets.companies);
      setJobBoards(assets.jobBoards);
      setAttributionText(assets.attribution);

      const live = await fetchAllLiveJobs(assets.companies);
      setJobs(live.jobs);
      setJobsWarnings(live.warnings);
      setJobsStatus('ready');
    } catch (err) {
      setJobsError(err instanceof Error ? err.message : 'Erro ao carregar vagas.');
      setJobsStatus('error');
    }
  }, []);

  useEffect(() => {
    void loadJobs();
  }, [loadJobs]);

  useEffect(() => {
    void getCurrentAuthSession().then((sess) => {
      setAuthSession(sess);
      if (sess) void syncUserFromCloud(sess);
    });
    return subscribeAuthState((sess) => {
      setAuthSession(sess);
      if (sess) {
        void syncUserFromCloud(sess);
      } else {
        setSavedJobs([]);
        setSavedSearches([]);
        setApplications([]);
        setResumeDocs([]);
        setResumeVersions([]);
        setInterviewSessions([]);
        setNotifications([]);
        setJobFeedback({});
      }
    });
  }, [syncUserFromCloud]);

  function requireAuth(reason: string): boolean {
    if (authSession) return true;
    setAuthModalReason(reason);
    setShowAuthModal(true);
    return false;
  }

  const verifiedRecommendations = useMemo(() => {
    return filterAndSortJobs(
      jobs,
      { ...createDefaultFilters(), includeUnconfirmed: false, sortOrder: 'RELEVANCE' },
      profile,
      jobFeedback,
    ).slice(0, 3);
  }, [jobs, profile, jobFeedback]);

  const searchEvaluations = useMemo(
    () => filterAndSortJobs(jobs, filters, profile, jobFeedback),
    [jobs, filters, profile, jobFeedback],
  );

  const savedJobIds = useMemo(() => new Set(savedJobs.map((s) => s.job.id)), [savedJobs]);

  async function handleSaveProfile(next: CandidateProfile) {
    setProfile(next);
    if (!authSession) {
      setHasLocalGuestEdit(true);
      setActionBanner('Preferencias aplicadas localmente para exploracao. Entre na conta para salvar na nuvem.');
      return;
    }
    try {
      await upsertProfileRemote(authSession.userId, next);
    } catch (err) {
      setActionBanner(err instanceof Error ? err.message : 'Falha ao salvar perfil.');
    }
  }

  async function handleToggleSaveJob(job: Job) {
    if (!requireAuth('Entre na sua conta para salvar vagas e sincroniza-las entre Android e Web.')) return;
    const exists = savedJobIds.has(job.id);
    try {
      if (exists) {
        await deleteSavedJobRemote(authSession!.userId, job.id);
        setSavedJobs((prev) => prev.filter((s) => s.job.id !== job.id));
      } else {
        await upsertSavedJobRemote(authSession!.userId, job);
        setSavedJobs((prev) => [{ job, savedAtMillis: Date.now() }, ...prev]);
      }
    } catch (err) {
      setActionBanner(err instanceof Error ? err.message : 'Erro ao atualizar vaga salva.');
    }
  }

  async function handleSaveSearch(name: string, alertsEnabled: boolean, frequency: string) {
    if (!requireAuth('Entre na sua conta para salvar buscas e configurar alertas.')) return;
    try {
      const id = await insertSavedSearchRemote(authSession!.userId, name, filters, alertsEnabled, frequency);
      setSavedSearches((prev) => [
        { id, name, filters, alertsEnabled, frequency, createdAtMillis: Date.now() },
        ...prev,
      ]);
      if (alertsEnabled) {
        const matchCount = searchEvaluations.length;
        const nId = await insertNotificationRemote(
          authSession!.userId,
          'saved_search_alert',
          String(id),
          `Alerta criado: ${name}`,
          `${matchCount} vaga(s) correspondem aos filtros atuais (${frequency}).`,
        );
        setNotifications((prev) => [
          {
            id: nId,
            type: 'saved_search_alert',
            referenceId: String(id),
            title: `Alerta criado: ${name}`,
            subtitle: `${matchCount} vaga(s) correspondem aos filtros atuais (${frequency}).`,
            createdAtMillis: Date.now(),
            isRead: false,
          },
          ...prev,
        ]);
      }
    } catch (err) {
      setActionBanner(err instanceof Error ? err.message : 'Erro ao salvar busca.');
    }
  }

  async function handleSaveApplication(item: JobApplicationItem) {
    if (!requireAuth('Entre na sua conta para registrar candidaturas no funil manual.')) return;
    try {
      const id = await upsertApplicationRemote(authSession!.userId, item);
      const updated = { ...item, id, updatedAtMillis: Date.now() };
      setApplications((prev) => {
        const others = prev.filter((a) => a.jobId !== item.jobId && a.id !== id);
        return [updated, ...others];
      });
      if (item.interviewReminderEnabled && item.interviewDateTime.trim()) {
        const nId = await insertNotificationRemote(
          authSession!.userId,
          'interview_reminder',
          item.jobId,
          `Lembrete de entrevista: ${item.jobTitle}`,
          `${item.company} • ${item.interviewDateTime} ${item.interviewTimezone}`,
        );
        setNotifications((prev) => [
          {
            id: nId,
            type: 'interview_reminder',
            referenceId: item.jobId,
            title: `Lembrete de entrevista: ${item.jobTitle}`,
            subtitle: `${item.company} • ${item.interviewDateTime} ${item.interviewTimezone}`,
            createdAtMillis: Date.now(),
            isRead: false,
          },
          ...prev,
        ]);
      }
    } catch (err) {
      setActionBanner(err instanceof Error ? err.message : 'Erro ao salvar candidatura.');
    }
  }

  async function handleExportData() {
    let jsonStr = '';
    if (authSession) {
      try {
        jsonStr = await exportAccountDataJsonRemote();
      } catch (err) {
        setActionBanner(err instanceof Error ? err.message : 'Erro ao exportar da conta.');
        return;
      }
    } else {
      jsonStr = JSON.stringify({ exported_at: new Date().toISOString(), profile, mode: 'guest' }, null, 2);
    }
    const blob = new Blob([jsonStr], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'careerhub_export.json';
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  async function handleDeleteAllData() {
    if (authSession) {
      try {
        await deleteAccountDataRemote(resumeDocs.map((d) => d.storagePath));
      } catch (err) {
        setActionBanner(err instanceof Error ? err.message : 'Erro ao excluir dados na conta.');
        return;
      }
    }
    setProfile(createDefaultProfile());
    setSavedJobs([]);
    setSavedSearches([]);
    setApplications([]);
    setResumeDocs([]);
    setResumeVersions([]);
    setInterviewSessions([]);
    setNotifications([]);
    setJobFeedback({});
    setHasLocalGuestEdit(false);
    setActionBanner('Todos os dados do CareerHub foram excluidos.');
  }

  return (
    <div className="app-shell">
      <aside className="sidebar-rail" aria-label="Navegacao principal">
        <div className="brand-row">
          <div className="brand-mark">CH</div>
          <div>
            <strong style={{ fontSize: 16 }}>CareerHub</strong>
            <div className="small-note">Vagas remotas V1</div>
          </div>
        </div>

        <nav className="rail-nav">
          {NAV_ITEMS.map((item) => {
            const Icon = item.icon;
            return (
              <button
                key={item.id}
                type="button"
                className={`rail-nav-btn ${activeTab === item.id ? 'active' : ''}`}
                onClick={() => setActiveTab(item.id)}
              >
                <Icon size={18} />
                <span>{item.label}</span>
              </button>
            );
          })}
        </nav>

        <div className="card stack-sm" style={{ padding: 12 }}>
          <span className="small-note">
            {authSession ? authSession.email : 'Visitante (login opcional para explorar)'}
          </span>
          {!authSession && (
            <button
              type="button"
              className="btn btn-primary btn-sm"
              onClick={() => {
                setAuthModalReason('Entre ou crie uma conta para sincronizar seus dados entre Android e Web.');
                setShowAuthModal(true);
              }}
            >
              Entrar / Criar conta
            </button>
          )}
        </div>
      </aside>

      <main className="main-content">
        <div className="content-container">
          {jobsWarnings.length > 0 && (
            <div className="card card-warn stack-sm" role="status">
              <strong>Algumas fontes de vagas nao responderam</strong>
              <span className="small-note">{jobsWarnings.join(' ')}</span>
            </div>
          )}
          {actionBanner && (
            <div className="card card-warn row-between">
              <span className="small-note">{actionBanner}</span>
              <button type="button" className="btn btn-ghost btn-sm" onClick={() => setActionBanner(null)}>
                Fechar
              </button>
            </div>
          )}

          {activeTab === 'hoje' && (
            <HojeView
              profile={profile}
              authEmail={authSession?.email ?? null}
              jobsStatus={jobsStatus}
              jobsError={jobsError}
              recommendations={verifiedRecommendations}
              savedJobIds={savedJobIds}
              applications={applications}
              notifications={notifications}
              onQuickSearch={(q) => {
                setFilters((prev) => ({ ...prev, query: q }));
                setActiveTab('buscar');
              }}
              onOpenOnboarding={() => {
                setOnboardingOpen(true);
                setActiveTab('perfil');
              }}
              onOpenProfile={() => setActiveTab('perfil')}
              onOpenAuth={() => {
                setAuthModalReason('Entre para salvar vagas, candidaturas e curriculos.');
                setShowAuthModal(true);
              }}
              onOpenNotifications={() => setShowNotifications(true)}
              onOpenJobDetail={(job) => setDetailJob(job)}
              onToggleSaveJob={handleToggleSaveJob}
              onOpenCandidaturas={() => setActiveTab('candidaturas')}
              onCompleteNextAction={(app, done) => handleSaveApplication({ ...app, nextActionDone: done })}
              onDismissNextAction={(app) => handleSaveApplication({ ...app, nextAction: '', nextActionDone: false })}
              onRetryFetch={loadJobs}
            />
          )}

          {activeTab === 'buscar' && (
            <BuscarView
              filters={filters}
              evaluations={searchEvaluations}
              savedJobs={savedJobs}
              savedSearches={savedSearches}
              companies={companies}
              jobBoards={jobBoards}
              attributionText={attributionText}
              onUpdateFilters={setFilters}
              onSaveSearch={handleSaveSearch}
              onToggleSearchAlert={async (id, enabled, freq) => {
                if (!authSession) return;
                await updateSearchAlertsRemote(authSession.userId, id, enabled, freq);
                setSavedSearches((prev) => prev.map((s) => (s.id === id ? { ...s, alertsEnabled: enabled } : s)));
              }}
              onDeleteSearch={async (id) => {
                if (!authSession) return;
                await deleteSavedSearchRemote(authSession.userId, id);
                setSavedSearches((prev) => prev.filter((s) => s.id !== id));
              }}
              onOpenJobDetail={(job) => setDetailJob(job)}
              onToggleSaveJob={handleToggleSaveJob}
              onOpenCompany={(company) => setDetailCompany(company)}
            />
          )}

          {activeTab === 'candidaturas' && (
            <CandidaturasView
              applications={applications}
              jobs={jobs}
              profile={profile}
              onSaveApplication={handleSaveApplication}
              onDeleteApplication={async (id) => {
                if (!authSession) return;
                await deleteApplicationRemote(authSession.userId, id);
                setApplications((prev) => prev.filter((a) => a.id !== id));
              }}
              onOpenInterviewPractice={(job) => {
                setFocusedJob(job);
                setAssistantSection('interview');
                setActiveTab('assistente');
              }}
              onRequestConsent={() => setActiveTab('assistente')}
            />
          )}

          {activeTab === 'assistente' && (
            <AssistenteView
              key={assistantSection}
              initialSection={assistantSection}
              profile={profile}
              jobs={jobs}
              focusedJob={focusedJob}
              resumeDocs={resumeDocs}
              resumeVersions={resumeVersions}
              interviewSessions={interviewSessions}
              isAuthenticated={Boolean(authSession)}
              onGrantAiConsent={(granted) => handleSaveProfile({ ...profile, aiConsentGranted: granted })}
              onApplyProposedFilters={(proposed) => {
                setFilters(proposed);
                setActiveTab('buscar');
              }}
              onOpenJobById={(jobId) => {
                const found = jobs.find((j) => j.id === jobId);
                if (found) setDetailJob(found);
              }}
              onSaveResumeUpload={async ({ fileName, format, mimeType, bytes, extractedText, state, errorDetail }) => {
                if (!authSession) return null;
                const storagePath = await uploadResumeToPrivateBucket(authSession.userId, fileName, mimeType, bytes);
                const docPayload: Omit<ResumeDocumentItem, 'id' | 'createdAtMillis'> = {
                  fileName,
                  format,
                  storagePath,
                  fileSizeBytes: bytes.byteLength,
                  extractedText,
                  processingState: state,
                  errorDetail,
                  consentGranted: profile.aiConsentGranted,
                };
                const id = await insertResumeDocumentRemote(authSession.userId, docPayload);
                const created: ResumeDocumentItem = { ...docPayload, id, createdAtMillis: Date.now() };
                setResumeDocs((prev) => [created, ...prev]);
                return created;
              }}
              onDeleteResumeDoc={async (doc) => {
                if (!authSession) return;
                await deleteResumeDocumentRemote(authSession.userId, doc.id, doc.storagePath);
                setResumeDocs((prev) => prev.filter((d) => d.id !== doc.id));
              }}
              onSaveResumeVersion={async (version) => {
                if (!requireAuth('Entre na sua conta para salvar versoes revisadas do curriculo.')) return null;
                const id = await upsertResumeVersionRemote(authSession!.userId, version);
                const saved = { ...version, id, updatedAtMillis: Date.now() };
                setResumeVersions((prev) => [saved, ...prev.filter((v) => v.id !== id)]);
                return saved;
              }}
              onDeleteResumeVersion={async (id) => {
                if (!authSession) return;
                await deleteResumeVersionRemote(authSession.userId, id);
                setResumeVersions((prev) => prev.filter((v) => v.id !== id));
              }}
              onSaveInterviewSession={async (session) => {
                if (!requireAuth('Entre na sua conta para salvar sua sessao de pratica.')) return;
                const id = await insertInterviewSessionRemote(authSession!.userId, session);
                setInterviewSessions((prev) => [{ ...session, id, savedAtMillis: Date.now() }, ...prev]);
              }}
              onDeleteInterviewSession={async (id) => {
                if (!authSession) return;
                await deleteInterviewSessionRemote(authSession.userId, id);
                setInterviewSessions((prev) => prev.filter((s) => s.id !== id));
              }}
              onRequireAuth={(reason) => {
                setAuthModalReason(reason);
                setShowAuthModal(true);
              }}
            />
          )}

          {activeTab === 'perfil' && (
            <PerfilView
              profile={profile}
              authEmail={authSession?.email ?? null}
              onboardingOpen={onboardingOpen}
              onSetOnboardingOpen={setOnboardingOpen}
              onSaveProfile={handleSaveProfile}
              onOpenAuth={() => {
                setAuthModalReason('Entre ou crie uma conta para sincronizar seus dados.');
                setShowAuthModal(true);
              }}
              onSignOut={signOutAccount}
              onExportData={handleExportData}
              onDeleteAllData={handleDeleteAllData}
            />
          )}
        </div>
      </main>

      <nav className="bottom-nav" aria-label="Navegacao inferior">
        {NAV_ITEMS.map((item) => {
          const Icon = item.icon;
          return (
            <button
              key={item.id}
              type="button"
              className={`bottom-nav-btn ${activeTab === item.id ? 'active' : ''}`}
              onClick={() => setActiveTab(item.id)}
            >
              <Icon size={18} />
              <span>{item.label}</span>
            </button>
          );
        })}
      </nav>

      {detailJob && (
        <JobDetailModal
          evaluation={evaluateJob(detailJob, profile)}
          isSaved={savedJobIds.has(detailJob.id)}
          currentFeedback={jobFeedback[detailJob.id]}
          onToggleSave={handleToggleSaveJob}
          onApplyExternal={(job) => setExternalApplyJob(job)}
          onOpenCompany={(slug) => {
            const comp = companies.find((c) => c.slug === slug);
            if (comp) {
              setDetailJob(null);
              setDetailCompany(comp);
            }
          }}
          onPracticeInterview={(job) => {
            setDetailJob(null);
            setFocusedJob(job);
            setAssistantSection('interview');
            setActiveTab('assistente');
          }}
          onPrepareResume={(job) => {
            setDetailJob(null);
            setFocusedJob(job);
            setAssistantSection('resume');
            setActiveTab('assistente');
          }}
          onAskAssistant={(job) => {
            setDetailJob(null);
            setFocusedJob(job);
            setAssistantSection('chat');
            setActiveTab('assistente');
          }}
          onSendFeedback={async (jobId, type) => {
            if (!requireAuth('Entre na conta para registrar feedback de vagas.')) return;
            await upsertJobFeedbackRemote(authSession!.userId, jobId, type);
            setJobFeedback((prev) => ({ ...prev, [jobId]: type }));
          }}
          onClose={() => setDetailJob(null)}
        />
      )}

      {detailCompany && (
        <CompanyDetailModal
          company={detailCompany}
          matchingJobs={jobs.filter(
            (j) =>
              j.companySlug === detailCompany.slug ||
              j.company.toLowerCase() === detailCompany.name.toLowerCase(),
          )}
          onOpenJob={(job) => {
            setDetailCompany(null);
            setDetailJob(job);
          }}
          onClose={() => setDetailCompany(null)}
        />
      )}

      {externalApplyJob && (
        <ExternalSiteModal
          job={externalApplyJob}
          onConfirmOpen={() => {
            window.open(externalApplyJob.applyUrl, '_blank', 'noopener,noreferrer');
            setReturnApplyJob(externalApplyJob);
            setExternalApplyJob(null);
          }}
          onCancel={() => setExternalApplyJob(null)}
        />
      )}

      {returnApplyJob && (
        <ReturnApplyModal
          job={returnApplyJob}
          onMarkApplied={() => {
            const job = returnApplyJob;
            setReturnApplyJob(null);
            void handleSaveApplication({
              id: 0,
              jobId: job.id,
              jobTitle: job.title,
              company: job.company,
              applyUrl: job.applyUrl,
              sourceName: job.sourceName,
              status: 'ENVIADA',
              notes: '',
              interviewDateTime: '',
              interviewTimezone: '',
              interviewLink: '',
              interviewNotes: '',
              interviewReminderEnabled: false,
              closedReason: '',
              companyFeedback: '',
              personalReflection: '',
              nextAction: '',
              nextActionDone: false,
              jobUnavailableNotice: false,
              updatedAtMillis: Date.now(),
            });
          }}
          onSaveOnly={() => {
            const job = returnApplyJob;
            setReturnApplyJob(null);
            void handleSaveApplication({
              id: 0,
              jobId: job.id,
              jobTitle: job.title,
              company: job.company,
              applyUrl: job.applyUrl,
              sourceName: job.sourceName,
              status: 'SALVA',
              notes: '',
              interviewDateTime: '',
              interviewTimezone: '',
              interviewLink: '',
              interviewNotes: '',
              interviewReminderEnabled: false,
              closedReason: '',
              companyFeedback: '',
              personalReflection: '',
              nextAction: '',
              nextActionDone: false,
              jobUnavailableNotice: false,
              updatedAtMillis: Date.now(),
            });
          }}
          onDismiss={() => setReturnApplyJob(null)}
        />
      )}

      {showAuthModal && (
        <AuthModal
          initialReason={authModalReason ?? undefined}
          onClose={() => {
            setShowAuthModal(false);
            setAuthModalReason(null);
          }}
        />
      )}

      {pendingCloudSnapshot && authSession && (
        <SyncConflictModal
          onKeepCloud={() => {
            applyRemoteSnapshot(pendingCloudSnapshot);
            setHasLocalGuestEdit(false);
            setPendingCloudSnapshot(null);
          }}
          onKeepLocalAndPush={async () => {
            const localProf = profile;
            applyRemoteSnapshot(pendingCloudSnapshot);
            setProfile(localProf);
            setHasLocalGuestEdit(false);
            setPendingCloudSnapshot(null);
            await upsertProfileRemote(authSession.userId, localProf);
          }}
        />
      )}

      {showNotifications && (
        <NotificationsModal
          notifications={notifications}
          onMarkRead={async (id) => {
            if (!authSession) return;
            await markNotificationReadRemote(authSession.userId, id);
            setNotifications((prev) => prev.map((n) => (n.id === id ? { ...n, isRead: true } : n)));
          }}
          onMarkAllRead={async () => {
            if (!authSession) return;
            await markAllNotificationsReadRemote(authSession.userId);
            setNotifications((prev) => prev.map((n) => ({ ...n, isRead: true })));
          }}
          onClose={() => setShowNotifications(false)}
        />
      )}
    </div>
  );
}
export default App;
