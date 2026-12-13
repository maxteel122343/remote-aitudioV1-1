import { Bookmark, CheckCircle2, AlertTriangle, XCircle } from 'lucide-react';
import {
  ELIGIBILITY_LABELS,
  FRESHNESS_LABELS,
  type Job,
  type JobMatchEvaluation,
} from '../domain/types.ts';

interface JobCardProps {
  evaluation: JobMatchEvaluation;
  isSaved: boolean;
  onOpenDetail: (job: Job) => void;
  onToggleSave: (job: Job) => void;
}

export function JobCard({ evaluation, isSaved, onOpenDetail, onToggleSave }: JobCardProps) {
  const { job, eligibilityStatus, matchReasons, knownGaps } = evaluation;

  const freshnessClass =
    job.freshnessStatus === 'ACTIVE_CONFIRMED'
      ? 'badge-teal'
      : job.freshnessStatus === 'CLOSED'
      ? 'badge-red'
      : 'badge-amber';

  const eligibilityClass =
    eligibilityStatus === 'CONFIRMED'
      ? 'badge-indigo'
      : eligibilityStatus === 'NOT_INFORMED'
      ? 'badge-neutral'
      : 'badge-amber';

  return (
    <article className="card stack-sm" data-testid={`job-card-${job.id}`}>
      <div className="row-between">
        <div className="stack-sm" style={{ flex: 1, minWidth: 200 }}>
          <button
            type="button"
            onClick={() => onOpenDetail(job)}
            style={{
              background: 'none',
              border: 'none',
              padding: 0,
              textAlign: 'left',
              cursor: 'pointer',
            }}
          >
            <h3 style={{ fontSize: '17px', color: 'var(--text)' }}>{job.title}</h3>
          </button>
          <span className="muted" style={{ fontWeight: 500 }}>
            {job.company} • {job.workMode}
          </span>
        </div>

        <button
          type="button"
          className={`btn btn-sm ${isSaved ? 'btn-primary' : 'btn-outline'}`}
          onClick={() => onToggleSave(job)}
          aria-label={isSaved ? 'Remover vaga salva' : 'Salvar vaga'}
        >
          <Bookmark size={16} />
          {isSaved ? 'Salva' : 'Salvar'}
        </button>
      </div>

      <div className="row-wrap">
        <span className={`badge ${freshnessClass}`}>
          {job.freshnessStatus === 'ACTIVE_CONFIRMED' ? (
            <CheckCircle2 size={13} />
          ) : job.freshnessStatus === 'CLOSED' ? (
            <XCircle size={13} />
          ) : (
            <AlertTriangle size={13} />
          )}
          {FRESHNESS_LABELS[job.freshnessStatus]}
        </span>

        <span className={`badge ${eligibilityClass}`}>
          Elegibilidade: {ELIGIBILITY_LABELS[eligibilityStatus]}
        </span>

        {job.salaryDisplay !== 'Nao informado' && (
          <span className="badge badge-neutral mono">{job.salaryDisplay}</span>
        )}
      </div>

      <p className="muted" style={{ margin: 0 }}>
        {matchReasons[0] ?? `Fonte: ${job.sourceName}`}
        {knownGaps[0] ? ` • Atencao: ${knownGaps[0]}` : ''}
      </p>

      <div className="row-between">
        <a
          href={job.sourceUrl}
          target="_blank"
          rel="noreferrer"
          className="small-note"
          style={{ textDecoration: 'none' }}
        >
          Fonte: {job.sourceName}
        </a>
        <button type="button" className="btn btn-ghost btn-sm" onClick={() => onOpenDetail(job)}>
          Ver detalhes
        </button>
      </div>
    </article>
  );
}
