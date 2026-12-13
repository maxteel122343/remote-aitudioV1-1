import { useState } from 'react';
import { Calendar, Edit, ExternalLink, MessageSquare, Sparkles, Trash2, X } from 'lucide-react';
import {
  APPLICATION_STATUS_LABELS,
  type AiReflectionResponse,
  type ApplicationStatus,
  type CandidateProfile,
  type Job,
  type JobApplicationItem,
} from '../domain/types.ts';
import { generatePostApplicationReflection } from '../services/aiService.ts';

interface CandidaturasViewProps {
  applications: JobApplicationItem[];
  jobs: Job[];
  profile: CandidateProfile;
  onSaveApplication: (item: JobApplicationItem) => void;
  onDeleteApplication: (id: number) => void;
  onOpenInterviewPractice: (job: Job) => void;
  onRequestConsent: () => void;
}

const ALL_STATUSES: ApplicationStatus[] = ['SALVA', 'ENVIADA', 'EM_ANALISE', 'ENTREVISTA', 'OFERTA', 'ENCERRADA'];

export function CandidaturasView({
  applications,
  jobs,
  profile,
  onSaveApplication,
  onDeleteApplication,
  onOpenInterviewPractice,
  onRequestConsent,
}: CandidaturasViewProps) {
  const [statusFilter, setStatusFilter] = useState<'ALL' | ApplicationStatus>('ALL');
  const [editing, setEditing] = useState<JobApplicationItem | null>(null);
  const [reflectionTarget, setReflectionTarget] = useState<JobApplicationItem | null>(null);
  const [reflectionResult, setReflectionResult] = useState<AiReflectionResponse | null>(null);
  const [reflectionLoading, setReflectionLoading] = useState(false);
  const [reflectionError, setReflectionError] = useState<string | null>(null);

  const visibleApps =
    statusFilter === 'ALL' ? applications : applications.filter((a) => a.status === statusFilter);

  function resolveJobForApp(app: JobApplicationItem): Job {
    return (
      jobs.find((j) => j.id === app.jobId) ?? {
        id: app.jobId,
        title: app.jobTitle,
        company: app.company,
        descriptionSummary: '',
        requirements: [],
        workMode: '100% Remoto',
        contractType: 'Nao informado',
        seniority: 'Nao informado',
        eligibleRegions: [],
        eligibilityDisplay: 'Nao informado',
        languageRequirement: 'Nao informado',
        timezoneRequirement: 'Nao informado',
        skills: [],
        salaryDisplay: 'Nao informado',
        salarySource: 'Nao informado',
        applyUrl: app.applyUrl,
        sourceName: app.sourceName,
        sourceUrl: app.applyUrl,
        additionalSources: [],
        publishedAtMillis: null,
        verifiedAtMillis: null,
        officialOpenConfirmed: false,
        freshnessStatus: 'UNCONFIRMED',
        dedupKey: '',
      }
    );
  }

  async function runReflection(app: JobApplicationItem) {
    if (!profile.aiConsentGranted) {
      onRequestConsent();
      return;
    }
    setReflectionLoading(true);
    setReflectionError(null);
    setReflectionResult(null);
    try {
      const res = await generatePostApplicationReflection({
        application: app,
        job: resolveJobForApp(app),
        profile,
        consentGranted: true,
      });
      setReflectionResult(res);
    } catch (err) {
      setReflectionError(err instanceof Error ? err.message : 'Erro ao consultar IA.');
    } finally {
      setReflectionLoading(false);
    }
  }

  return (
    <div className="stack-md">
      <div>
        <h1 style={{ fontSize: 24 }}>Candidaturas</h1>
        <p className="muted" style={{ margin: '2px 0 0' }}>
          Acompanhamento manual do seu funil, entrevistas, notas e reflexao pos-candidatura
        </p>
      </div>

      <div className="row-wrap">
        <button
          type="button"
          className={`chip ${statusFilter === 'ALL' ? 'selected' : ''}`}
          onClick={() => setStatusFilter('ALL')}
        >
          Todas ({applications.length})
        </button>
        {ALL_STATUSES.map((st) => (
          <button
            key={st}
            type="button"
            className={`chip ${statusFilter === st ? 'selected' : ''}`}
            onClick={() => setStatusFilter(st)}
          >
            {APPLICATION_STATUS_LABELS[st]} ({applications.filter((a) => a.status === st).length})
          </button>
        ))}
      </div>

      {visibleApps.length === 0 ? (
        <div className="card stack-sm">
          <strong>Nenhuma candidatura registrada nesta etapa</strong>
          <span className="muted">
            Salve uma vaga na aba Buscar ou abra o link externo oficial e marque seu envio manualmente.
          </span>
        </div>
      ) : (
        <div className="stack-md">
          {visibleApps.map((app) => (
            <article key={app.id} className="card stack-sm">
              <div className="row-between">
                <div>
                  <h3 style={{ fontSize: 17 }}>{app.jobTitle}</h3>
                  <span className="muted">
                    {app.company} • {app.sourceName || 'Fonte externa'}
                  </span>
                </div>
                <span className={`badge ${app.status === 'ENCERRADA' ? 'badge-red' : 'badge-teal'}`}>
                  {APPLICATION_STATUS_LABELS[app.status]}
                </span>
              </div>

              {app.interviewDateTime && (
                <div className="card card-accent row-wrap">
                  <Calendar size={15} />
                  <span className="small-note">
                    Entrevista: {app.interviewDateTime} {app.interviewTimezone ? `(${app.interviewTimezone})` : ''}
                    {app.interviewReminderEnabled ? ' • Lembrete ativo' : ''}
                  </span>
                </div>
              )}

              {app.notes && <p className="small-note" style={{ margin: 0 }}>Notas: {app.notes}</p>}

              <div className="row-wrap">
                <button type="button" className="btn btn-outline btn-sm" onClick={() => setEditing({ ...app })}>
                  <Edit size={14} /> Editar / Detalhes
                </button>
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  onClick={() => onOpenInterviewPractice(resolveJobForApp(app))}
                >
                  <MessageSquare size={14} /> Praticar entrevista
                </button>
                <button
                  type="button"
                  className="btn btn-outline btn-sm"
                  onClick={() => {
                    setReflectionTarget({ ...app });
                    setReflectionResult(null);
                    setReflectionError(null);
                  }}
                >
                  <Sparkles size={14} /> Reflexao
                </button>
                {app.applyUrl && (
                  <a href={app.applyUrl} target="_blank" rel="noreferrer" className="btn btn-ghost btn-sm">
                    <ExternalLink size={14} /> Link
                  </a>
                )}
              </div>
            </article>
          ))}
        </div>
      )}

      {editing && (
        <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label="Editar candidatura">
          <div className="modal-panel">
            <div className="row-between">
              <h3>{editing.jobTitle} — {editing.company}</h3>
              <button type="button" className="btn btn-outline btn-sm" onClick={() => setEditing(null)}>
                <X size={16} />
              </button>
            </div>

            <label className="field-label">
              Etapa do pipeline
              <select
                className="select"
                value={editing.status}
                onChange={(e) => setEditing({ ...editing, status: e.target.value as ApplicationStatus })}
              >
                {ALL_STATUSES.map((st) => (
                  <option key={st} value={st}>
                    {APPLICATION_STATUS_LABELS[st]}
                  </option>
                ))}
              </select>
            </label>

            <label className="field-label">
              Notas gerais
              <textarea
                className="textarea"
                value={editing.notes}
                onChange={(e) => setEditing({ ...editing, notes: e.target.value })}
              />
            </label>

            <div className="grid-2">
              <label className="field-label">
                Data e hora da entrevista
                <input
                  className="input"
                  value={editing.interviewDateTime}
                  onChange={(e) => setEditing({ ...editing, interviewDateTime: e.target.value })}
                  placeholder="Ex: 2026-04-20 15:00"
                />
              </label>
              <label className="field-label">
                Fuso horario da entrevista
                <input
                  className="input"
                  value={editing.interviewTimezone}
                  onChange={(e) => setEditing({ ...editing, interviewTimezone: e.target.value })}
                  placeholder="Ex: America/Sao_Paulo"
                />
              </label>
            </div>

            <label className="field-label">
              Link da reuniao
              <input
                className="input"
                value={editing.interviewLink}
                onChange={(e) => setEditing({ ...editing, interviewLink: e.target.value })}
              />
            </label>

            <label className="field-label">
              Anotacoes da entrevista
              <textarea
                className="textarea"
                value={editing.interviewNotes}
                onChange={(e) => setEditing({ ...editing, interviewNotes: e.target.value })}
                placeholder="Pontos discutidos, perguntas tecnicas, impressoes..."
              />
            </label>

            <label className="row-wrap" style={{ cursor: 'pointer' }}>
              <input
                type="checkbox"
                checked={editing.interviewReminderEnabled}
                onChange={(e) => setEditing({ ...editing, interviewReminderEnabled: e.target.checked })}
              />
              <span>Ativar lembrete interno de entrevista</span>
            </label>

            {editing.status === 'ENCERRADA' && (
              <label className="field-label">
                Motivo do encerramento (opcional)
                <input
                  className="input"
                  value={editing.closedReason}
                  onChange={(e) => setEditing({ ...editing, closedReason: e.target.value })}
                  placeholder="Ex: Sem retorno / Vaga fechada / Desisti"
                />
              </label>
            )}

            <label className="field-label">
              Proxima acao pessoal (aparece em Hoje somente apos salvar)
              <input
                className="input"
                value={editing.nextAction}
                onChange={(e) => setEditing({ ...editing, nextAction: e.target.value, nextActionDone: false })}
                placeholder="Ex: Revisar experiencia com SQL antes da entrevista"
              />
            </label>

            <div className="row-between">
              <button
                type="button"
                className="btn btn-primary"
                onClick={() => {
                  onSaveApplication(editing);
                  setEditing(null);
                }}
              >
                Salvar alteracoes
              </button>
              <button
                type="button"
                className="btn btn-danger btn-sm"
                onClick={() => {
                  onDeleteApplication(editing.id);
                  setEditing(null);
                }}
              >
                <Trash2 size={14} /> Excluir
              </button>
            </div>
          </div>
        </div>
      )}

      {reflectionTarget && (
        <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label="Reflexao pos-candidatura">
          <div className="modal-panel">
            <div className="row-between">
              <h3>Reflexao pos-candidatura</h3>
              <button type="button" className="btn btn-outline btn-sm" onClick={() => setReflectionTarget(null)}>
                <X size={16} />
              </button>
            </div>
            <p className="muted" style={{ margin: 0 }}>
              {reflectionTarget.jobTitle} ({reflectionTarget.company})
            </p>
            <label className="field-label">
              Retorno real recebido da empresa (opcional)
              <textarea
                className="textarea"
                value={reflectionTarget.companyFeedback}
                onChange={(e) => setReflectionTarget({ ...reflectionTarget, companyFeedback: e.target.value })}
                placeholder="Deixe em branco se a empresa nao informou o motivo."
              />
            </label>
            <label className="field-label">
              Sua reflexao pessoal
              <textarea
                className="textarea"
                value={reflectionTarget.personalReflection}
                onChange={(e) => setReflectionTarget({ ...reflectionTarget, personalReflection: e.target.value })}
                placeholder="O que percebeu sobre o processo ou sobre seu preparo?"
              />
            </label>

            <div className="row-wrap">
              <button
                type="button"
                className="btn btn-outline"
                onClick={() => onSaveApplication(reflectionTarget)}
              >
                Salvar notas
              </button>
              <button
                type="button"
                className="btn btn-primary"
                disabled={reflectionLoading}
                onClick={() => runReflection(reflectionTarget)}
              >
                <Sparkles size={15} /> {reflectionLoading ? 'Analisando...' : 'Analisar com Assistente IA'}
              </button>
            </div>

            {reflectionError && <div className="card card-error small-note">{reflectionError}</div>}

            {reflectionResult && (
              <div className="card card-accent stack-sm">
                <strong>Analise estruturada (rascunho para revisao)</strong>
                <p className="muted" style={{ margin: 0 }}>{reflectionResult.summary}</p>
                {reflectionResult.evidenceBreakdown.map((eb, idx) => (
                  <span key={idx} className="small-note">• {eb}</span>
                ))}
                {reflectionResult.suggestedActions.map((act, idx) => (
                  <div key={idx} className="card row-between">
                    <div>
                      <strong style={{ fontSize: 13 }}>{act.title}</strong>
                      <div className="small-note">Origem: {act.evidenceSource}</div>
                    </div>
                    <button
                      type="button"
                      className="btn btn-primary btn-sm"
                      onClick={() => {
                        const updated = { ...reflectionTarget, nextAction: act.title, nextActionDone: false };
                        setReflectionTarget(updated);
                        onSaveApplication(updated);
                      }}
                    >
                      Aprovar para Hoje
                    </button>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
