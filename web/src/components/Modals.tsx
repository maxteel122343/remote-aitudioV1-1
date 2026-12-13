import { useState } from 'react';
import { Bell, Building2, ExternalLink, Flag, ShieldAlert, Sparkles, X } from 'lucide-react';
import {
  ELIGIBILITY_LABELS,
  FRESHNESS_LABELS,
  type AppNotificationItem,
  type CompanyProfile,
  type Job,
  type JobFeedbackType,
  type JobMatchEvaluation,
} from '../domain/types.ts';
import {
  isSupabaseConfigured,
  sendPasswordResetEmail,
  signInWithEmail,
  signUpWithEmail,
} from '../services/supabaseClient.ts';

export function AuthModal({
  initialReason,
  onClose,
}: {
  initialReason?: string;
  onClose: () => void;
}) {
  const [mode, setMode] = useState<'login' | 'signup' | 'reset'>('login');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [info, setInfo] = useState<string | null>(null);

  const configured = isSupabaseConfigured();

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    setInfo(null);
    setLoading(true);
    try {
      if (mode === 'login') {
        await signInWithEmail(email, password);
        onClose();
      } else if (mode === 'signup') {
        const res = await signUpWithEmail(email, password);
        if (res.status === 'authenticated') {
          onClose();
        } else {
          setInfo(`Conta criada para ${res.email}. Verifique seu e-mail para confirmar antes de entrar.`);
        }
      } else {
        await sendPasswordResetEmail(email);
        setInfo('E-mail de recuperacao de senha enviado (verifique sua caixa de entrada).');
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Falha na autenticacao.');
    } finally {
      setLoading(false);
    }
  }

  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label="Conta CareerHub">
      <div className="modal-panel">
        <div className="row-between">
          <h3>{mode === 'login' ? 'Entrar no CareerHub' : mode === 'signup' ? 'Criar conta' : 'Recuperar senha'}</h3>
          <button type="button" className="btn btn-outline btn-sm" onClick={onClose} aria-label="Fechar modal">
            <X size={16} />
          </button>
        </div>

        {initialReason && <p className="muted">{initialReason}</p>}

        {!configured && (
          <div className="card card-warn">
            <strong>Supabase nao configurado neste ambiente</strong>
            <p className="small-note" style={{ margin: '4px 0 0' }}>
              Configure <code>VITE_SUPABASE_URL</code> e <code>VITE_SUPABASE_ANON_KEY</code> no ambiente para ativar login e sincronizacao entre Android e Web.
            </p>
          </div>
        )}

        <div className="row-wrap">
          <button type="button" className={`chip ${mode === 'login' ? 'selected' : ''}`} onClick={() => setMode('login')}>
            Entrar
          </button>
          <button type="button" className={`chip ${mode === 'signup' ? 'selected' : ''}`} onClick={() => setMode('signup')}>
            Cadastro
          </button>
          <button type="button" className={`chip ${mode === 'reset' ? 'selected' : ''}`} onClick={() => setMode('reset')}>
            Recuperar senha
          </button>
        </div>

        <form onSubmit={handleSubmit} className="stack-md">
          <label className="field-label">
            E-mail
            <input
              type="email"
              className="input"
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="seu@email.com"
            />
          </label>
          {mode !== 'reset' && (
            <label className="field-label">
              Senha (minimo 6 caracteres)
              <input
                type="password"
                className="input"
                required
                minLength={6}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
              />
            </label>
          )}
          {error && <div className="card card-error small-note">{error}</div>}
          {info && <div className="card card-accent small-note">{info}</div>}

          <div className="row-wrap">
            <button type="submit" className="btn btn-primary" disabled={loading || !configured}>
              {loading ? 'Enviando...' : mode === 'login' ? 'Entrar' : mode === 'signup' ? 'Criar conta' : 'Enviar link'}
            </button>
            <button type="button" className="btn btn-outline" onClick={onClose}>
              Cancelar
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}

export function ExternalSiteModal({
  job,
  onConfirmOpen,
  onCancel,
}: {
  job: Job;
  onConfirmOpen: () => void;
  onCancel: () => void;
}) {
  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label="Sair para site externo">
      <div className="modal-panel">
        <div className="row-between">
          <h3>Abrir site externo oficial</h3>
          <button type="button" className="btn btn-outline btn-sm" onClick={onCancel} aria-label="Fechar">
            <X size={16} />
          </button>
        </div>
        <p className="muted">
          Voce esta saindo do CareerHub para se candidatar em <strong>{job.company}</strong> ({job.title}). O envio final da candidatura e feito diretamente no site de destino.
        </p>
        <div className="card stack-sm">
          <span className="small-note">Destino:</span>
          <span className="mono" style={{ fontSize: 12, wordBreak: 'break-all' }}>{job.applyUrl}</span>
          <span className="small-note">Fonte registrada: {job.sourceName}</span>
        </div>
        <div className="row-wrap">
          <button type="button" className="btn btn-primary" onClick={onConfirmOpen}>
            <ExternalLink size={16} /> Abrir vaga no site externo
          </button>
          <button type="button" className="btn btn-outline" onClick={onCancel}>
            Cancelar
          </button>
        </div>
      </div>
    </div>
  );
}

export function ReturnApplyModal({
  job,
  onMarkApplied,
  onSaveOnly,
  onDismiss,
}: {
  job: Job;
  onMarkApplied: () => void;
  onSaveOnly: () => void;
  onDismiss: () => void;
}) {
  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label="Confirmar envio da candidatura">
      <div className="modal-panel">
        <h3>Voce concluiu sua candidatura?</h3>
        <p className="muted">
          O CareerHub nao preenche formularios externos automaticamente. Registre o estado real para <strong>{job.title}</strong> ({job.company}):
        </p>
        <div className="row-wrap">
          <button type="button" className="btn btn-primary" onClick={onMarkApplied}>
            Sim, marquei como enviada
          </button>
          <button type="button" className="btn btn-outline" onClick={onSaveOnly}>
            Ainda nao, manter como salva
          </button>
          <button type="button" className="btn btn-ghost" onClick={onDismiss}>
            Agora nao
          </button>
        </div>
      </div>
    </div>
  );
}

export function SyncConflictModal({
  onKeepCloud,
  onKeepLocalAndPush,
}: {
  onKeepCloud: () => void;
  onKeepLocalAndPush: () => void;
}) {
  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label="Conflito de dados locais">
      <div className="modal-panel">
        <div className="row-wrap">
          <ShieldAlert size={20} color="var(--amber)" />
          <h3>Dados locais encontrados antes do login</h3>
        </div>
        <p className="muted">
          Voce ajustou preferencias neste navegador antes de entrar na conta. Para nao sobrescrever nem descartar nada silenciosamente, escolha como deseja prosseguir:
        </p>
        <div className="row-wrap">
          <button type="button" className="btn btn-primary" onClick={onKeepCloud}>
            Usar meus dados da nuvem
          </button>
          <button type="button" className="btn btn-outline" onClick={onKeepLocalAndPush}>
            Enviar perfil local para a nuvem
          </button>
        </div>
      </div>
    </div>
  );
}

export function NotificationsModal({
  notifications,
  onMarkRead,
  onMarkAllRead,
  onClose,
}: {
  notifications: AppNotificationItem[];
  onMarkRead: (id: number) => void;
  onMarkAllRead: () => void;
  onClose: () => void;
}) {
  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label="Central de notificacoes">
      <div className="modal-panel">
        <div className="row-between">
          <div className="row-wrap">
            <Bell size={18} />
            <h3>Notificacoes e alertas internos</h3>
          </div>
          <div className="row-wrap">
            {notifications.some((n) => !n.isRead) && (
              <button type="button" className="btn btn-ghost btn-sm" onClick={onMarkAllRead}>
                Marcar todas como lidas
              </button>
            )}
            <button type="button" className="btn btn-outline btn-sm" onClick={onClose}>
              <X size={16} />
            </button>
          </div>
        </div>
        {notifications.length === 0 ? (
          <p className="muted">Nenhum alerta interno registrado ainda.</p>
        ) : (
          <div className="stack-sm">
            {notifications.map((n) => (
              <div key={n.id} className={`card ${n.isRead ? '' : 'card-accent'}`}>
                <div className="row-between">
                  <strong>{n.title}</strong>
                  {!n.isRead && (
                    <button type="button" className="btn btn-ghost btn-sm" onClick={() => onMarkRead(n.id)}>
                      Marcar lida
                    </button>
                  )}
                </div>
                <p className="muted" style={{ margin: '4px 0 0' }}>{n.subtitle}</p>
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}

export function JobDetailModal({
  evaluation,
  isSaved,
  currentFeedback,
  onToggleSave,
  onApplyExternal,
  onOpenCompany,
  onPracticeInterview,
  onPrepareResume,
  onAskAssistant,
  onSendFeedback,
  onClose,
}: {
  evaluation: JobMatchEvaluation;
  isSaved: boolean;
  currentFeedback?: JobFeedbackType;
  onToggleSave: (job: Job) => void;
  onApplyExternal: (job: Job) => void;
  onOpenCompany: (slug: string) => void;
  onPracticeInterview: (job: Job) => void;
  onPrepareResume: (job: Job) => void;
  onAskAssistant: (job: Job) => void;
  onSendFeedback: (jobId: string, type: JobFeedbackType) => void;
  onClose: () => void;
}) {
  const { job, eligibilityStatus, matchReasons, knownGaps } = evaluation;
  const verifiedDate = job.verifiedAtMillis ? new Date(job.verifiedAtMillis).toLocaleString('pt-BR') : 'Nao verificada';

  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label={`Detalhes de ${job.title}`}>
      <div className="modal-panel">
        <div className="row-between">
          <div>
            <h2>{job.title}</h2>
            <p className="muted" style={{ margin: '4px 0 0' }}>
              {job.company} • {job.workMode} • {job.contractType}
            </p>
          </div>
          <button type="button" className="btn btn-outline btn-sm" onClick={onClose} aria-label="Fechar detalhes">
            <X size={16} />
          </button>
        </div>

        <div className="row-wrap">
          <span className={`badge ${job.freshnessStatus === 'ACTIVE_CONFIRMED' ? 'badge-teal' : 'badge-amber'}`}>
            {FRESHNESS_LABELS[job.freshnessStatus]}
          </span>
          <span className="badge badge-indigo">Elegibilidade: {ELIGIBILITY_LABELS[eligibilityStatus]}</span>
          <span className="badge badge-neutral">Senioridade: {job.seniority}</span>
        </div>

        <div className="card card-accent stack-sm">
          <strong>Por que apareceu na sua busca & lacunas</strong>
          {matchReasons.map((r, i) => (
            <span key={i} className="small-note" style={{ color: 'var(--primary-ink)' }}>• {r}</span>
          ))}
          {knownGaps.map((g, i) => (
            <span key={i} className="small-note" style={{ color: 'var(--amber)' }}>! {g}</span>
          ))}
        </div>

        <div className="card stack-sm">
          <strong>Resumo publicado</strong>
          <p className="muted" style={{ margin: 0 }}>{job.descriptionSummary}</p>
          {job.requirements.length > 0 && (
            <ul style={{ margin: '6px 0 0', paddingLeft: 18 }} className="small-note">
              {job.requirements.map((req, idx) => (
                <li key={idx}>{req}</li>
              ))}
            </ul>
          )}
        </div>

        <div className="card stack-sm">
          <strong>Dados factuais e transparencia da fonte</strong>
          <span className="small-note">Regioes elegiveis: {job.eligibilityDisplay}</span>
          <span className="small-note">Idioma: {job.languageRequirement} • Fuso: {job.timezoneRequirement}</span>
          <span className="small-note">Salario: {job.salaryDisplay} (Origem: {job.salarySource})</span>
          <span className="small-note">Fonte primaria: {job.sourceName}</span>
          <span className="small-note">Ultima verificacao oficial: {verifiedDate}</span>
          <a href={job.sourceUrl} target="_blank" rel="noreferrer" className="small-note mono" style={{ wordBreak: 'break-all' }}>
            {job.sourceUrl}
          </a>
        </div>

        <div className="row-wrap">
          <button type="button" className="btn btn-primary" onClick={() => onApplyExternal(job)}>
            <ExternalLink size={16} /> Candidatar-se no site oficial
          </button>
          <button type="button" className="btn btn-outline" onClick={() => onToggleSave(job)}>
            {isSaved ? 'Remover dos salvos' : 'Salvar vaga'}
          </button>
          {job.companySlug && (
            <button type="button" className="btn btn-outline" onClick={() => onOpenCompany(job.companySlug!)}>
              <Building2 size={16} /> Perfil da empresa
            </button>
          )}
        </div>

        <div className="row-wrap">
          <button type="button" className="btn btn-secondary btn-sm" onClick={() => onPrepareResume(job)}>
            Adaptar curriculo
          </button>
          <button type="button" className="btn btn-secondary btn-sm" onClick={() => onPracticeInterview(job)}>
            Simular entrevista
          </button>
          <button type="button" className="btn btn-outline btn-sm" onClick={() => onAskAssistant(job)}>
            <Sparkles size={14} /> Perguntar ao Assistente
          </button>
        </div>

        <div className="row-wrap" style={{ borderTop: '1px solid var(--border)', paddingTop: 10 }}>
          <span className="small-note">Feedback da vaga:</span>
          <button
            type="button"
            className={`chip ${currentFeedback === 'RELEVANT' ? 'selected' : ''}`}
            onClick={() => onSendFeedback(job.id, 'RELEVANT')}
          >
            Relevante
          </button>
          <button
            type="button"
            className={`chip ${currentFeedback === 'NOT_INTERESTED' ? 'selected' : ''}`}
            onClick={() => onSendFeedback(job.id, 'NOT_INTERESTED')}
          >
            Nao tenho interesse
          </button>
          <button
            type="button"
            className={`chip ${currentFeedback === 'INCORRECT_DATA' ? 'selected' : ''}`}
            onClick={() => onSendFeedback(job.id, 'INCORRECT_DATA')}
          >
            <Flag size={13} /> Dados incorretos
          </button>
        </div>
      </div>
    </div>
  );
}

export function CompanyDetailModal({
  company,
  matchingJobs,
  onOpenJob,
  onClose,
}: {
  company: CompanyProfile;
  matchingJobs: Job[];
  onOpenJob: (job: Job) => void;
  onClose: () => void;
}) {
  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label={`Empresa ${company.name}`}>
      <div className="modal-panel">
        <div className="row-between">
          <div>
            <h2>{company.name}</h2>
            <p className="muted" style={{ margin: '4px 0 0' }}>
              Politica remota: {company.remotePolicy} • Regiao: {company.region || 'Nao informada'}
            </p>
          </div>
          <button type="button" className="btn btn-outline btn-sm" onClick={onClose}>
            <X size={16} />
          </button>
        </div>

        <p className="muted">{company.description || company.remoteDetails}</p>
        {company.techSummary && (
          <div className="card stack-sm">
            <strong>Stack / Tecnologias citadas</strong>
            <span className="small-note">{company.techSummary}</span>
          </div>
        )}

        <div className="row-wrap">
          {company.careersUrl && (
            <a href={company.careersUrl} target="_blank" rel="noreferrer" className="btn btn-primary btn-sm">
              <ExternalLink size={15} /> Pagina oficial de carreiras
            </a>
          )}
          {company.website && (
            <a href={company.website} target="_blank" rel="noreferrer" className="btn btn-outline btn-sm">
              Site institucional
            </a>
          )}
        </div>

        <p className="small-note">
          Fonte do diretorio: {company.sourceName} (Atualizado em {company.updatedAt || 'nao informado'}). Esse cadastro nao confirma vagas abertas no momento.
        </p>

        {matchingJobs.length > 0 && (
          <div className="stack-sm">
            <strong>Vagas listadas nas fontes ao vivo para {company.name}:</strong>
            {matchingJobs.map((j) => (
              <button key={j.id} type="button" className="btn btn-outline btn-sm" onClick={() => onOpenJob(j)}>
                {j.title} ({FRESHNESS_LABELS[j.freshnessStatus]})
              </button>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}
