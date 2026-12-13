import { useState } from 'react';
import { Check, Download, LogOut, Shield, Trash2, User } from 'lucide-react';
import type { CandidateProfile } from '../domain/types.ts';

interface PerfilViewProps {
  profile: CandidateProfile;
  authEmail: string | null;
  onboardingOpen: boolean;
  onSetOnboardingOpen: (open: boolean) => void;
  onSaveProfile: (next: CandidateProfile) => Promise<void>;
  onOpenAuth: () => void;
  onSignOut: () => Promise<void>;
  onExportData: () => Promise<void>;
  onDeleteAllData: () => Promise<void>;
}

const SUGGESTED_SKILLS = ['Kotlin', 'Android', 'TypeScript', 'React', 'Python', 'Go', 'SQL', 'AWS', 'Docker'];
const WORK_MODES = ['100% Remoto', 'Hibrido', 'Assincrono'];
const CONTRACT_TYPES = ['CLT', 'PJ / Contractor', 'Full-time internacional', 'Estagio'];

export function PerfilView({
  profile,
  authEmail,
  onboardingOpen,
  onSetOnboardingOpen,
  onSaveProfile,
  onOpenAuth,
  onSignOut,
  onExportData,
  onDeleteAllData,
}: PerfilViewProps) {
  const [draft, setDraft] = useState<CandidateProfile>(profile);
  const [step, setStep] = useState(1);
  const [skillsInput, setSkillsInput] = useState(profile.skills.join(', '));
  const [countriesInput, setCountriesInput] = useState(profile.eligibleCountries.join(', '));
  const [languagesInput, setLanguagesInput] = useState(profile.languages.join(', '));
  const [linksInput, setLinksInput] = useState(profile.portfolioLinks.join(', '));
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [statusMsg, setStatusMsg] = useState<string | null>(null);

  function syncDraftArrays(base: CandidateProfile): CandidateProfile {
    return {
      ...base,
      skills: skillsInput.split(',').map((s) => s.trim()).filter(Boolean),
      eligibleCountries: countriesInput.split(',').map((s) => s.trim()).filter(Boolean),
      languages: languagesInput.split(',').map((s) => s.trim()).filter(Boolean),
      portfolioLinks: linksInput.split(',').map((s) => s.trim()).filter(Boolean),
      updatedAtMillis: Date.now(),
    };
  }

  function toggleListItem(list: string[], item: string): string[] {
    return list.includes(item) ? list.filter((x) => x !== item) : [...list, item];
  }

  async function commitProfile(completedOnboarding: boolean) {
    const ready = { ...syncDraftArrays(draft), onboardingCompleted: completedOnboarding };
    await onSaveProfile(ready);
    setStatusMsg('Perfil atualizado.');
    onSetOnboardingOpen(false);
  }

  if (onboardingOpen) {
    return (
      <div className="card stack-md">
        <div className="row-between">
          <h2>Configurar perfil profissional ({step}/8)</h2>
          <button type="button" className="btn btn-outline btn-sm" onClick={() => onSetOnboardingOpen(false)}>
            Fechar
          </button>
        </div>

        <p className="small-note" style={{ margin: 0 }}>
          Etapa {step} de 7 + resumo final. Voce pode pular etapas opcionais ou editar depois.
        </p>

        {step === 1 && (
          <label className="field-label">
            1. Cargo desejado
            <input
              className="input"
              value={draft.targetRole}
              onChange={(e) => setDraft({ ...draft, targetRole: e.target.value })}
              placeholder="Ex: Desenvolvedor Android / Engenheiro Full-Stack"
            />
          </label>
        )}

        {step === 2 && (
          <div className="stack-sm">
            <strong>2. Senioridade</strong>
            <div className="row-wrap">
              {['A definir', 'Junior', 'Pleno', 'Senior', 'Staff / Principal', 'Lideranca / Lead'].map((s) => (
                <button
                  key={s}
                  type="button"
                  className={`chip ${draft.seniority === s ? 'selected' : ''}`}
                  onClick={() => setDraft({ ...draft, seniority: s })}
                >
                  {s}
                </button>
              ))}
            </div>
          </div>
        )}

        {step === 3 && (
          <div className="stack-sm">
            <strong>3. Principais tecnologias / competencias</strong>
            <input
              className="input"
              value={skillsInput}
              onChange={(e) => setSkillsInput(e.target.value)}
              placeholder="Separe por virgula: Kotlin, TypeScript, SQL"
            />
            <div className="row-wrap">
              {SUGGESTED_SKILLS.map((sk) => {
                const active = skillsInput.toLowerCase().includes(sk.toLowerCase());
                return (
                  <button
                    key={sk}
                    type="button"
                    className={`chip ${active ? 'selected' : ''}`}
                    onClick={() => {
                      const current = skillsInput.split(',').map((x) => x.trim()).filter(Boolean);
                      const next = current.includes(sk) ? current.filter((x) => x !== sk) : [...current, sk];
                      setSkillsInput(next.join(', '));
                    }}
                  >
                    {sk}
                  </button>
                );
              })}
            </div>
          </div>
        )}

        {step === 4 && (
          <div className="stack-sm">
            <label className="field-label">
              4. Pais de residencia
              <input
                className="input"
                value={draft.residenceCountry}
                onChange={(e) => setDraft({ ...draft, residenceCountry: e.target.value })}
              />
            </label>
            <label className="field-label">
              Regioes/paises elegiveis (separados por virgula)
              <input className="input" value={countriesInput} onChange={(e) => setCountriesInput(e.target.value)} />
            </label>
          </div>
        )}

        {step === 5 && (
          <div className="stack-md">
            <div className="stack-sm">
              <strong>5. Modalidade remota e tipo de contrato</strong>
              <div className="row-wrap">
                {WORK_MODES.map((m) => (
                  <button
                    key={m}
                    type="button"
                    className={`chip ${draft.workModes.includes(m) ? 'selected' : ''}`}
                    onClick={() => setDraft({ ...draft, workModes: toggleListItem(draft.workModes, m) })}
                  >
                    {m}
                  </button>
                ))}
              </div>
            </div>
            <div className="row-wrap">
              {CONTRACT_TYPES.map((c) => (
                <button
                  key={c}
                  type="button"
                  className={`chip ${draft.contractTypes.includes(c) ? 'selected' : ''}`}
                  onClick={() => setDraft({ ...draft, contractTypes: toggleListItem(draft.contractTypes, c) })}
                >
                  {c}
                </button>
              ))}
            </div>
          </div>
        )}

        {step === 6 && (
          <div className="stack-sm">
            <label className="field-label">
              6. Idiomas (separados por virgula)
              <input className="input" value={languagesInput} onChange={(e) => setLanguagesInput(e.target.value)} />
            </label>
            <label className="field-label">
              Preferencia de fuso horario
              <input
                className="input"
                value={draft.timezonePreference}
                onChange={(e) => setDraft({ ...draft, timezonePreference: e.target.value })}
              />
            </label>
          </div>
        )}

        {step === 7 && (
          <div className="stack-sm">
            <label className="field-label">
              7. Resumo factual da experiencia
              <textarea
                className="textarea"
                value={draft.experienceSummary}
                onChange={(e) => setDraft({ ...draft, experienceSummary: e.target.value })}
              />
            </label>
            <label className="field-label">
              Links de portfolio / GitHub / LinkedIn (separados por virgula, opcional)
              <input className="input" value={linksInput} onChange={(e) => setLinksInput(e.target.value)} />
            </label>
          </div>
        )}

        {step === 8 && (
          <div className="card card-accent stack-sm">
            <strong>Resumo antes de salvar</strong>
            <span className="small-note">Cargo: {draft.targetRole || 'Nao informado'} ({draft.seniority})</span>
            <span className="small-note">Tecnologias: {skillsInput || 'Nao informado'}</span>
            <span className="small-note">Residencia: {draft.residenceCountry} • Elegibilidade: {countriesInput}</span>
            <span className="small-note">Modalidade: {draft.workModes.join(', ')} • Contrato: {draft.contractTypes.join(', ') || 'Qualquer'}</span>
            <span className="small-note">Idiomas: {languagesInput} • Fuso: {draft.timezonePreference}</span>
          </div>
        )}

        <div className="row-between">
          <button
            type="button"
            className="btn btn-outline"
            disabled={step === 1}
            onClick={() => setStep((s) => Math.max(1, s - 1))}
          >
            Voltar
          </button>
          {step < 8 ? (
            <button type="button" className="btn btn-primary" onClick={() => setStep((s) => s + 1)}>
              Proximo
            </button>
          ) : (
            <button type="button" className="btn btn-primary" onClick={() => commitProfile(true)}>
              <Check size={15} /> Concluir e salvar
            </button>
          )}
        </div>
      </div>
    );
  }

  return (
    <div className="stack-md">
      <div>
        <h1 style={{ fontSize: 24 }}>Perfil & Privacidade</h1>
        <p className="muted" style={{ margin: '2px 0 0' }}>
          Conta Supabase sincronizada entre Android e Web, preferencias e controle dos seus dados
        </p>
      </div>

      <section className="card row-between">
        <div className="row-wrap">
          <User size={20} />
          <div>
            <strong>{authEmail ? `Conectado como ${authEmail}` : 'Modo visitante (somente exploracao)'}</strong>
            <p className="small-note" style={{ margin: '2px 0 0' }}>
              {authEmail
                ? 'Seus dados salvos sao sincronizados via RLS por usuario.'
                : 'Entre ou crie uma conta para salvar vagas, candidaturas, perfil e curriculos.'}
            </p>
          </div>
        </div>
        {authEmail ? (
          <button type="button" className="btn btn-outline btn-sm" onClick={onSignOut}>
            <LogOut size={15} /> Sair da conta
          </button>
        ) : (
          <button type="button" className="btn btn-primary btn-sm" onClick={onOpenAuth}>
            Entrar / Criar conta
          </button>
        )}
      </section>

      <section className="card stack-md">
        <div className="row-between">
          <h3>Preferencias profissionais</h3>
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={() => {
              setStep(1);
              onSetOnboardingOpen(true);
            }}
          >
            Assistente guiado (7 passos)
          </button>
        </div>

        <div className="grid-2">
          <label className="field-label">
            Cargo desejado
            <input
              className="input"
              value={draft.targetRole}
              onChange={(e) => setDraft({ ...draft, targetRole: e.target.value })}
            />
          </label>
          <label className="field-label">
            Senioridade
            <select
              className="select"
              value={draft.seniority}
              onChange={(e) => setDraft({ ...draft, seniority: e.target.value })}
            >
              {['A definir', 'Junior', 'Pleno', 'Senior', 'Staff / Principal', 'Lideranca / Lead'].map((s) => (
                <option key={s} value={s}>{s}</option>
              ))}
            </select>
          </label>
          <label className="field-label">
            Pais de residencia
            <input
              className="input"
              value={draft.residenceCountry}
              onChange={(e) => setDraft({ ...draft, residenceCountry: e.target.value })}
            />
          </label>
          <label className="field-label">
            Fuso horario preferido
            <input
              className="input"
              value={draft.timezonePreference}
              onChange={(e) => setDraft({ ...draft, timezonePreference: e.target.value })}
            />
          </label>
        </div>

        <label className="field-label">
          Competencias / Stack (separadas por virgula)
          <input className="input" value={skillsInput} onChange={(e) => setSkillsInput(e.target.value)} />
        </label>

        <div className="stack-sm">
          <span className="small-note" style={{ fontWeight: 600 }}>Tipos de contrato desejados</span>
          <div className="row-wrap">
            {CONTRACT_TYPES.map((c) => (
              <button
                key={c}
                type="button"
                className={`chip ${draft.contractTypes.includes(c) ? 'selected' : ''}`}
                onClick={() => setDraft({ ...draft, contractTypes: toggleListItem(draft.contractTypes, c) })}
              >
                {c}
              </button>
            ))}
          </div>
        </div>

        <label className="field-label">
          Resumo de experiencia
          <textarea
            className="textarea"
            value={draft.experienceSummary}
            onChange={(e) => setDraft({ ...draft, experienceSummary: e.target.value })}
          />
        </label>

        <div className="row-wrap">
          <label className="chip">
            <input
              type="checkbox"
              checked={draft.aiConsentGranted}
              onChange={(e) => setDraft({ ...draft, aiConsentGranted: e.target.checked })}
            />
            Permitir envio minimizado de dados ao Assistente IA
          </label>
          <label className="chip">
            <input
              type="checkbox"
              checked={draft.alertsEnabled}
              onChange={(e) => setDraft({ ...draft, alertsEnabled: e.target.checked })}
            />
            Alertas de buscas salvas
          </label>
        </div>

        {statusMsg && <div className="card card-accent small-note">{statusMsg}</div>}

        <div>
          <button type="button" className="btn btn-primary" onClick={() => commitProfile(true)}>
            <Check size={15} /> Salvar perfil
          </button>
        </div>
      </section>

      <section className="card stack-sm">
        <div className="row-wrap">
          <Shield size={18} />
          <h3>Privacidade, exportacao e exclusao de dados</h3>
        </div>
        <p className="small-note" style={{ margin: 0 }}>
          Seus dados nunca sao enviados para IA sem consentimento explicito, e seus curriculos ficam em bucket privado acessado apenas por URL assinada de curta duracao.
        </p>
        <div className="row-wrap">
          <button type="button" className="btn btn-outline btn-sm" onClick={onExportData}>
            <Download size={14} /> Exportar meus dados (JSON)
          </button>
          <button type="button" className="btn btn-danger btn-sm" onClick={() => setConfirmDelete(true)}>
            <Trash2 size={14} /> Excluir todos os meus dados
          </button>
        </div>
      </section>

      {confirmDelete && (
        <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label="Confirmar exclusao">
          <div className="modal-panel">
            <h3>Excluir todos os dados da conta?</h3>
            <p className="muted">
              Isso apaga perfil, vagas salvas, buscas, candidaturas, sessoes de entrevista, curriculos (inclusive arquivos no Storage) e notificacoes de forma definitiva.
            </p>
            <div className="row-wrap">
              <button
                type="button"
                className="btn btn-danger"
                onClick={async () => {
                  setConfirmDelete(false);
                  await onDeleteAllData();
                }}
              >
                Sim, excluir tudo
              </button>
              <button type="button" className="btn btn-outline" onClick={() => setConfirmDelete(false)}>
                Cancelar
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
