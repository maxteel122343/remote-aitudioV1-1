import { useState } from 'react';
import { Bell, Check, Edit3, Search, Sparkles, User, X } from 'lucide-react';
import type {
  AppNotificationItem,
  CandidateProfile,
  Job,
  JobApplicationItem,
  JobMatchEvaluation,
} from '../domain/types.ts';
import { JobCard } from './JobCard.tsx';

interface HojeViewProps {
  profile: CandidateProfile;
  authEmail: string | null;
  jobsStatus: 'loading' | 'ready' | 'error';
  jobsError: string | null;
  recommendations: JobMatchEvaluation[];
  savedJobIds: Set<string>;
  applications: JobApplicationItem[];
  notifications: AppNotificationItem[];
  onQuickSearch: (query: string) => void;
  onOpenOnboarding: () => void;
  onOpenProfile: () => void;
  onOpenAuth: () => void;
  onOpenNotifications: () => void;
  onOpenJobDetail: (job: Job) => void;
  onToggleSaveJob: (job: Job) => void;
  onOpenCandidaturas: () => void;
  onCompleteNextAction: (app: JobApplicationItem, done: boolean) => void;
  onDismissNextAction: (app: JobApplicationItem) => void;
  onRetryFetch: () => void;
}

export function HojeView({
  profile,
  authEmail,
  jobsStatus,
  jobsError,
  recommendations,
  savedJobIds,
  applications,
  notifications,
  onQuickSearch,
  onOpenOnboarding,
  onOpenProfile,
  onOpenAuth,
  onOpenNotifications,
  onOpenJobDetail,
  onToggleSaveJob,
  onOpenCandidaturas,
  onCompleteNextAction,
  onDismissNextAction,
  onRetryFetch,
}: HojeViewProps) {
  const [quickQuery, setQuickQuery] = useState('');
  const unreadCount = notifications.filter((n) => !n.isRead).length;
  const activeApps = applications.filter((a) => a.status !== 'ENCERRADA' && a.status !== 'OFERTA');
  const pendingActionApp = applications.find((a) => a.nextAction.trim() && !a.nextActionDone);

  return (
    <div className="stack-md">
      <div className="row-between">
        <div>
          <h1 style={{ fontSize: 26 }}>Ola, candidato(a)</h1>
          <p className="muted" style={{ margin: '4px 0 0' }}>
            Vagas remotas verificadas, candidaturas manuais e proximos passos
          </p>
        </div>

        <div className="row-wrap">
          <button
            type="button"
            className="btn btn-outline btn-sm"
            onClick={onOpenNotifications}
            aria-label="Abrir notificacoes"
          >
            <Bell size={16} />
            Notificacoes {unreadCount > 0 ? `(${unreadCount})` : ''}
          </button>
          {authEmail ? (
            <button type="button" className="btn btn-outline btn-sm" onClick={onOpenProfile}>
              <User size={16} /> {authEmail}
            </button>
          ) : (
            <button type="button" className="btn btn-primary btn-sm" onClick={onOpenAuth}>
              Entrar para salvar
            </button>
          )}
        </div>
      </div>

      <section className="hero-card">
        <div className="hero-banner">
          <h2 style={{ fontSize: 20 }}>Carreira remota sem promessas vazias</h2>
          <p>
            Cada vaga exibe origem, elegibilidade conhecida e status de confirmacao oficial nos ultimos 7 dias.
          </p>
        </div>
        <form
          className="hero-search-row"
          onSubmit={(e) => {
            e.preventDefault();
            onQuickSearch(quickQuery);
          }}
        >
          <input
            type="text"
            className="input"
            style={{ flex: 1, minWidth: 200 }}
            value={quickQuery}
            onChange={(e) => setQuickQuery(e.target.value)}
            placeholder="Buscar cargo, tecnologia ou empresa..."
            aria-label="Busca rapida de vagas"
          />
          <button type="submit" className="btn btn-primary">
            <Search size={16} /> Buscar vagas
          </button>
        </form>
      </section>

      <section className="card stack-sm">
        <div className="row-between">
          <h3>Resumo da sua busca</h3>
          <button type="button" className="btn btn-ghost btn-sm" onClick={onOpenOnboarding}>
            <Edit3 size={15} /> {profile.onboardingCompleted ? 'Editar perfil' : 'Configurar busca'}
          </button>
        </div>
        <span className="muted">
          Cargo: <strong>{profile.targetRole || 'Nao informado'}</strong> ({profile.seniority})
        </span>
        <span className="small-note">
          Residencia: {profile.residenceCountry || 'Nao informado'} • Modalidade:{' '}
          {profile.workModes.join(', ') || 'Nao informado'} • Fuso: {profile.timezonePreference || 'Flexivel'}
        </span>
      </section>

      {pendingActionApp && (
        <section className="card card-accent stack-sm">
          <span className="badge badge-teal" style={{ alignSelf: 'flex-start' }}>
            <Sparkles size={13} /> Proxima acao aprovada
          </span>
          <strong>{pendingActionApp.nextAction}</strong>
          <span className="small-note">
            Vinculada a: {pendingActionApp.jobTitle} ({pendingActionApp.company})
          </span>
          <div className="row-wrap">
            <button
              type="button"
              className="btn btn-primary btn-sm"
              onClick={() => onCompleteNextAction(pendingActionApp, true)}
            >
              <Check size={15} /> Concluir
            </button>
            <button type="button" className="btn btn-outline btn-sm" onClick={onOpenCandidaturas}>
              Editar
            </button>
            <button
              type="button"
              className="btn btn-ghost btn-sm"
              onClick={() => onDismissNextAction(pendingActionApp)}
            >
              <X size={15} /> Dispensar
            </button>
          </div>
        </section>
      )}

      {activeApps.length > 0 && (
        <section className="card row-between">
          <div>
            <strong>Candidaturas em andamento</strong>
            <p className="small-note" style={{ margin: '2px 0 0' }}>
              {activeApps.length} processo(s) ativo(s) no seu acompanhamento manual
            </p>
          </div>
          <button type="button" className="btn btn-outline btn-sm" onClick={onOpenCandidaturas}>
            Abrir pipeline
          </button>
        </section>
      )}

      <div className="row-between">
        <h2>Recomendacoes verificadas (ate 3)</h2>
        <button type="button" className="btn btn-ghost btn-sm" onClick={() => onQuickSearch('')}>
          Explorar todas
        </button>
      </div>

      {jobsStatus === 'loading' && (
        <div className="card">
          <p className="muted" style={{ margin: 0 }}>
            Consultando fontes oficiais e diretorios remotos...
          </p>
        </div>
      )}

      {jobsStatus === 'error' && (
        <div className="card card-error stack-sm">
          <strong>Falha ao carregar vagas ao vivo</strong>
          <span className="small-note">{jobsError}</span>
          <div className="row-wrap">
            <button type="button" className="btn btn-primary btn-sm" onClick={onRetryFetch}>
              Tentar novamente
            </button>
            <button type="button" className="btn btn-outline btn-sm" onClick={() => onQuickSearch('')}>
              Ver diretorio de empresas
            </button>
          </div>
        </div>
      )}

      {jobsStatus === 'ready' && recommendations.length === 0 && (
        <div className="card stack-sm">
          <h3>Nenhuma recomendacao confirmada no momento</h3>
          <p className="muted" style={{ margin: 0 }}>
            O CareerHub exibe em recomendacoes principais apenas vagas com confirmacao oficial aberta nos ultimos 7 dias. Agregadores sem confirmacao oficial ficam ocultos por padrao, mas podem ser explorados na aba Buscar.
          </p>
          <div className="row-wrap">
            <button type="button" className="btn btn-primary btn-sm" onClick={onOpenOnboarding}>
              Configurar minha busca
            </button>
            <button type="button" className="btn btn-outline btn-sm" onClick={() => onQuickSearch('')}>
              Explorar em Buscar
            </button>
          </div>
        </div>
      )}

      {jobsStatus === 'ready' && recommendations.length > 0 && (
        <div className="stack-md">
          {recommendations.map((evalItem) => (
            <JobCard
              key={evalItem.job.id}
              evaluation={evalItem}
              isSaved={savedJobIds.has(evalItem.job.id)}
              onOpenDetail={onOpenJobDetail}
              onToggleSave={onToggleSaveJob}
            />
          ))}
        </div>
      )}
    </div>
  );
}
