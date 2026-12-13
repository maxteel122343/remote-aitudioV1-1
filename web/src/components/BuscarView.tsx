import { useMemo, useState } from 'react';
import { Bell, Building2, ExternalLink, Filter, Plus, Search, Trash2 } from 'lucide-react';
import type {
  CompanyProfile,
  Job,
  JobBoard,
  JobMatchEvaluation,
  SavedJobItem,
  SavedSearchItem,
  SearchFilters,
} from '../domain/types.ts';
import { createDefaultFilters } from '../domain/types.ts';
import { JobCard } from './JobCard.tsx';

interface BuscarViewProps {
  filters: SearchFilters;
  evaluations: JobMatchEvaluation[];
  savedJobs: SavedJobItem[];
  savedSearches: SavedSearchItem[];
  companies: CompanyProfile[];
  jobBoards: JobBoard[];
  attributionText: string;
  onUpdateFilters: (next: SearchFilters) => void;
  onSaveSearch: (name: string, alertsEnabled: boolean, frequency: string) => void;
  onToggleSearchAlert: (id: number, enabled: boolean, frequency: string) => void;
  onDeleteSearch: (id: number) => void;
  onOpenJobDetail: (job: Job) => void;
  onToggleSaveJob: (job: Job) => void;
  onOpenCompany: (company: CompanyProfile) => void;
}

export function BuscarView({
  filters,
  evaluations,
  savedJobs,
  savedSearches,
  companies,
  jobBoards,
  attributionText,
  onUpdateFilters,
  onSaveSearch,
  onToggleSearchAlert,
  onDeleteSearch,
  onOpenJobDetail,
  onToggleSaveJob,
  onOpenCompany,
}: BuscarViewProps) {
  const [subTab, setSubTab] = useState<'results' | 'saved' | 'directory'>('results');
  const [showFilters, setShowFilters] = useState(false);
  const [saveDialog, setSaveDialog] = useState(false);
  const [searchName, setSearchName] = useState('');
  const [searchAlerts, setSearchAlerts] = useState(true);
  const [searchFreq, setSearchFreq] = useState('Diario');
  const [companyQuery, setCompanyQuery] = useState('');

  const savedJobIds = useMemo(() => new Set(savedJobs.map((s) => s.job.id)), [savedJobs]);

  const filteredCompanies = useMemo(() => {
    const q = companyQuery.trim().toLowerCase();
    if (!q) return companies.slice(0, 40);
    return companies
      .filter(
        (c) =>
          c.name.toLowerCase().includes(q) ||
          c.techSummary.toLowerCase().includes(q) ||
          c.region.toLowerCase().includes(q),
      )
      .slice(0, 60);
  }, [companies, companyQuery]);

  return (
    <div className="stack-md">
      <div className="row-between">
        <div>
          <h1 style={{ fontSize: 24 }}>Buscar oportunidades</h1>
          <p className="muted" style={{ margin: '2px 0 0' }}>
            Vagas verificadas, buscas salvas e diretorio de empresas remotas
          </p>
        </div>
        <button type="button" className="btn btn-outline btn-sm" onClick={() => setShowFilters((v) => !v)}>
          <Filter size={15} /> {showFilters ? 'Ocultar filtros' : 'Filtros avancados'}
        </button>
      </div>

      <div className="tabs-row">
        <button type="button" className={`tab-btn ${subTab === 'results' ? 'active' : ''}`} onClick={() => setSubTab('results')}>
          Resultados ({evaluations.length})
        </button>
        <button type="button" className={`tab-btn ${subTab === 'saved' ? 'active' : ''}`} onClick={() => setSubTab('saved')}>
          Salvas ({savedJobs.length + savedSearches.length})
        </button>
        <button type="button" className={`tab-btn ${subTab === 'directory' ? 'active' : ''}`} onClick={() => setSubTab('directory')}>
          Empresas & Boards ({companies.length})
        </button>
      </div>

      {subTab === 'results' && (
        <div className="stack-md">
          <div className="card stack-sm">
            <div className="row-wrap">
              <div style={{ flex: 1, minWidth: 220 }}>
                <input
                  type="text"
                  className="input"
                  value={filters.query}
                  onChange={(e) => onUpdateFilters({ ...filters, query: e.target.value })}
                  placeholder="Cargo, empresa, stack ou palavra-chave..."
                  aria-label="Pesquisar vagas"
                />
              </div>
              <button
                type="button"
                className="btn btn-secondary btn-sm"
                onClick={() => {
                  setSearchName(filters.query || 'Busca personalizada');
                  setSaveDialog(true);
                }}
              >
                <Plus size={15} /> Salvar busca
              </button>
            </div>

            <div className="row-wrap">
              <label className="chip">
                <input
                  type="checkbox"
                  checked={filters.includeUnconfirmed}
                  onChange={(e) => onUpdateFilters({ ...filters, includeUnconfirmed: e.target.checked })}
                />
                Incluir nao confirmadas oficialmente
              </label>
              <label className="chip">
                <input
                  type="checkbox"
                  checked={filters.onlyWithSalary}
                  onChange={(e) => onUpdateFilters({ ...filters, onlyWithSalary: e.target.checked })}
                />
                Apenas com faixa salarial
              </label>
              <select
                className="select"
                style={{ width: 'auto', minHeight: 36 }}
                value={filters.sortOrder}
                onChange={(e) =>
                  onUpdateFilters({ ...filters, sortOrder: e.target.value as SearchFilters['sortOrder'] })
                }
                aria-label="Ordenacao"
              >
                <option value="RELEVANCE">Ordenar: Relevancia</option>
                <option value="NEWEST">Ordenar: Mais recentes</option>
              </select>
            </div>

            {showFilters && (
              <div className="grid-2" style={{ borderTop: '1px solid var(--border)', paddingTop: 12 }}>
                <label className="field-label">
                  Pais / Regiao elegivel
                  <input
                    className="input"
                    value={filters.eligibleCountry}
                    onChange={(e) => onUpdateFilters({ ...filters, eligibleCountry: e.target.value })}
                    placeholder="Ex: Brasil, LATAM, Global"
                  />
                </label>
                <label className="field-label">
                  Tecnologia
                  <input
                    className="input"
                    value={filters.technology}
                    onChange={(e) => onUpdateFilters({ ...filters, technology: e.target.value })}
                    placeholder="Ex: Kotlin, React, Python"
                  />
                </label>
                <label className="field-label">
                  Senioridade
                  <input
                    className="input"
                    value={filters.seniority}
                    onChange={(e) => onUpdateFilters({ ...filters, seniority: e.target.value })}
                    placeholder="Ex: Junior, Pleno, Senior"
                  />
                </label>
                <label className="field-label">
                  Modalidade
                  <input
                    className="input"
                    value={filters.workMode}
                    onChange={(e) => onUpdateFilters({ ...filters, workMode: e.target.value })}
                    placeholder="Ex: 100% Remoto"
                  />
                </label>
                <label className="field-label">
                  Idioma
                  <input
                    className="input"
                    value={filters.language}
                    onChange={(e) => onUpdateFilters({ ...filters, language: e.target.value })}
                    placeholder="Ex: Portugues, Ingles"
                  />
                </label>
                <label className="field-label">
                  Fuso horario
                  <input
                    className="input"
                    value={filters.timezone}
                    onChange={(e) => onUpdateFilters({ ...filters, timezone: e.target.value })}
                    placeholder="Ex: Americas, Assincrono"
                  />
                </label>
                <div className="row-wrap">
                  <button type="button" className="btn btn-outline btn-sm" onClick={() => onUpdateFilters(createDefaultFilters())}>
                    Limpar filtros
                  </button>
                </div>
              </div>
            )}
          </div>

          {!filters.includeUnconfirmed && (
            <div className="card card-warn row-between">
              <span className="small-note" style={{ color: 'var(--amber)' }}>
                Ocultando vagas de agregadores sem confirmacao oficial nos ultimos 7 dias.
              </span>
              <button
                type="button"
                className="btn btn-outline btn-sm"
                onClick={() => onUpdateFilters({ ...filters, includeUnconfirmed: true })}
              >
                Mostrar nao confirmadas
              </button>
            </div>
          )}

          {evaluations.length === 0 ? (
            <div className="card stack-sm">
              <strong>Nenhuma vaga encontrada com os filtros atuais</strong>
              <span className="muted">
                Tente limpar os filtros ou ativar "Incluir nao confirmadas oficialmente" para visualizar listagens de agregadores com aviso de status.
              </span>
            </div>
          ) : (
            <div className="stack-md">
              {evaluations.map((ev) => (
                <JobCard
                  key={ev.job.id}
                  evaluation={ev}
                  isSaved={savedJobIds.has(ev.job.id)}
                  onOpenDetail={onOpenJobDetail}
                  onToggleSave={onToggleSaveJob}
                />
              ))}
            </div>
          )}
        </div>
      )}

      {subTab === 'saved' && (
        <div className="stack-md">
          <div className="card stack-sm">
            <h3>Buscas salvas e alertas ({savedSearches.length})</h3>
            {savedSearches.length === 0 ? (
              <p className="muted">Nenhuma busca salva ainda. Use "Salvar busca" na aba Resultados.</p>
            ) : (
              savedSearches.map((ss) => (
                <div key={ss.id} className="card row-between">
                  <div>
                    <strong>{ss.name}</strong>
                    <p className="small-note" style={{ margin: '2px 0 0' }}>
                      Query: "{ss.filters.query || 'todas'}" • {ss.alertsEnabled ? `Alertas (${ss.frequency})` : 'Alertas pausados'}
                    </p>
                  </div>
                  <div className="row-wrap">
                    <button
                      type="button"
                      className="btn btn-outline btn-sm"
                      onClick={() => {
                        onUpdateFilters(ss.filters);
                        setSubTab('results');
                      }}
                    >
                      <Search size={14} /> Aplicar
                    </button>
                    <button
                      type="button"
                      className={`btn btn-sm ${ss.alertsEnabled ? 'btn-primary' : 'btn-outline'}`}
                      onClick={() => onToggleSearchAlert(ss.id, !ss.alertsEnabled, ss.frequency)}
                    >
                      <Bell size={14} /> {ss.alertsEnabled ? 'Alerta ativo' : 'Ativar alerta'}
                    </button>
                    <button
                      type="button"
                      className="btn btn-outline btn-sm"
                      onClick={() => onDeleteSearch(ss.id)}
                      aria-label={`Excluir busca ${ss.name}`}
                    >
                      <Trash2 size={14} />
                    </button>
                  </div>
                </div>
              ))
            )}
          </div>

          <div className="card stack-sm">
            <h3>Vagas salvas ({savedJobs.length})</h3>
            {savedJobs.length === 0 ? (
              <p className="muted">Voce ainda nao salvou nenhuma vaga.</p>
            ) : (
              savedJobs.map((s) => (
                <div key={s.job.id} className="card row-between">
                  <div>
                    <strong>{s.job.title}</strong>
                    <p className="small-note" style={{ margin: '2px 0 0' }}>
                      {s.job.company} • {s.job.sourceName}
                    </p>
                  </div>
                  <div className="row-wrap">
                    <button type="button" className="btn btn-outline btn-sm" onClick={() => onOpenJobDetail(s.job)}>
                      Abrir
                    </button>
                    <button type="button" className="btn btn-ghost btn-sm" onClick={() => onToggleSaveJob(s.job)}>
                      Remover
                    </button>
                  </div>
                </div>
              ))
            )}
          </div>
        </div>
      )}

      {subTab === 'directory' && (
        <div className="stack-md">
          <div className="card card-warn stack-sm">
            <strong>Diretorio comunitario (nao comprova vaga aberta)</strong>
            <span className="small-note">
              Perfis compilados a partir de repositorios comunitarios com licenca preservada. Sempre confira o status atual na pagina oficial de carreiras da empresa.
            </span>
          </div>

          <input
            type="text"
            className="input"
            value={companyQuery}
            onChange={(e) => setCompanyQuery(e.target.value)}
            placeholder="Filtrar empresas por nome, regiao ou tecnologia..."
            aria-label="Filtrar empresas"
          />

          <div className="grid-2">
            {filteredCompanies.map((c) => (
              <div key={c.slug} className="card stack-sm">
                <div className="row-between">
                  <strong>{c.name}</strong>
                  <span className="badge badge-neutral">{c.remotePolicy}</span>
                </div>
                <span className="small-note">{c.techSummary || c.description.slice(0, 120)}</span>
                <div className="row-between">
                  <span className="small-note">{c.region || 'Regiao nao informada'}</span>
                  <button type="button" className="btn btn-outline btn-sm" onClick={() => onOpenCompany(c)}>
                    <Building2 size={14} /> Ver perfil
                  </button>
                </div>
              </div>
            ))}
          </div>

          <div className="card stack-sm">
            <h3>Portais e Job Boards ({jobBoards.length})</h3>
            <div className="row-wrap">
              {jobBoards.map((b) => (
                <a key={b.name} href={b.url} target="_blank" rel="noreferrer" className="chip" style={{ textDecoration: 'none' }}>
                  <ExternalLink size={13} /> {b.name}
                </a>
              ))}
            </div>
          </div>

          {attributionText && (
            <div className="card stack-sm">
              <strong>Atribuicao e Licencas (sources/)</strong>
              <pre className="small-note mono" style={{ whiteSpace: 'pre-wrap', margin: 0 }}>
                {attributionText}
              </pre>
            </div>
          )}
        </div>
      )}

      {saveDialog && (
        <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label="Salvar busca">
          <div className="modal-panel">
            <h3>Salvar busca e alerta</h3>
            <label className="field-label">
              Nome da busca
              <input className="input" value={searchName} onChange={(e) => setSearchName(e.target.value)} />
            </label>
            <label className="row-wrap" style={{ cursor: 'pointer' }}>
              <input type="checkbox" checked={searchAlerts} onChange={(e) => setSearchAlerts(e.target.checked)} />
              <span>Ativar alertas internos para novas vagas compativeis</span>
            </label>
            <label className="field-label">
              Frequencia
              <select className="select" value={searchFreq} onChange={(e) => setSearchFreq(e.target.value)}>
                <option value="Diario">Diario</option>
                <option value="Resumo semanal">Resumo semanal</option>
              </select>
            </label>
            <div className="row-wrap">
              <button
                type="button"
                className="btn btn-primary"
                onClick={() => {
                  onSaveSearch(searchName.trim() || 'Busca salva', searchAlerts, searchFreq);
                  setSaveDialog(false);
                }}
              >
                Salvar busca
              </button>
              <button type="button" className="btn btn-outline" onClick={() => setSaveDialog(false)}>
                Cancelar
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
