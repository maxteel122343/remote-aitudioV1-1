import { useState } from 'react';
import {
  AlertCircle,
  Check,
  Download,
  ExternalLink,
  FileText,
  MessageSquare,
  Send,
  Sparkles,
  Trash2,
  Upload,
  X,
} from 'lucide-react';
import {
  buildResumeDocxBytes,
  buildResumePdfBytes,
  parseExtractedTextToSections,
} from '../domain/resumeFormats.ts';
import type {
  AiChatMessage,
  AiResumeSuggestion,
  CandidateProfile,
  InterviewPracticeMode,
  InterviewPracticeSessionItem,
  InterviewTurn,
  Job,
  ResumeDocumentItem,
  ResumeLanguage,
  ResumeSections,
  ResumeVersionItem,
  SearchFilters,
} from '../domain/types.ts';
import {
  askCareerChat,
  evaluateInterviewAnswer,
  extractResumeFile,
  generateInterviewQuestion,
  generateResumeSuggestions,
  isAiEndpointConfigured,
  summarizeInterviewSession,
} from '../services/aiService.ts';
import { createSignedResumeUrl } from '../services/supabaseClient.ts';

interface AssistenteViewProps {
  initialSection: 'chat' | 'interview' | 'resume';
  profile: CandidateProfile;
  jobs: Job[];
  focusedJob: Job | null;
  resumeDocs: ResumeDocumentItem[];
  resumeVersions: ResumeVersionItem[];
  interviewSessions: InterviewPracticeSessionItem[];
  isAuthenticated: boolean;
  onGrantAiConsent: (granted: boolean) => void;
  onApplyProposedFilters: (filters: SearchFilters) => void;
  onOpenJobById: (jobId: string) => void;
  onSaveResumeUpload: (params: {
    fileName: string;
    format: string;
    mimeType: string;
    bytes: Uint8Array;
    extractedText: string;
    state: ResumeDocumentItem['processingState'];
    errorDetail: string;
  }) => Promise<ResumeDocumentItem | null>;
  onDeleteResumeDoc: (doc: ResumeDocumentItem) => Promise<void>;
  onSaveResumeVersion: (version: ResumeVersionItem) => Promise<ResumeVersionItem | null>;
  onDeleteResumeVersion: (id: number) => Promise<void>;
  onSaveInterviewSession: (session: Omit<InterviewPracticeSessionItem, 'id' | 'savedAtMillis'>) => Promise<void>;
  onDeleteInterviewSession: (id: number) => Promise<void>;
  onRequireAuth: (reason: string) => void;
}

function triggerDownload(filename: string, bytes: Uint8Array, mimeType: string) {
  const blob = new Blob([bytes.slice().buffer], { type: mimeType });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export function AssistenteView({
  initialSection,
  profile,
  jobs,
  focusedJob,
  resumeDocs,
  resumeVersions,
  interviewSessions,
  isAuthenticated,
  onGrantAiConsent,
  onApplyProposedFilters,
  onOpenJobById,
  onSaveResumeUpload,
  onDeleteResumeDoc,
  onSaveResumeVersion,
  onDeleteResumeVersion,
  onSaveInterviewSession,
  onDeleteInterviewSession,
  onRequireAuth,
}: AssistenteViewProps) {
  const [section, setSection] = useState<'chat' | 'interview' | 'resume'>(initialSection);
  const aiConfigured = isAiEndpointConfigured();

  // --- Chat State ---
  const [messages, setMessages] = useState<AiChatMessage[]>([]);
  const [chatInput, setChatInput] = useState('');
  const [chatLoading, setChatLoading] = useState(false);

  // --- Interview State ---
  const [selectedJobId, setSelectedJobId] = useState<string>(focusedJob?.id ?? jobs[0]?.id ?? '');
  const [practiceMode, setPracticeMode] = useState<InterviewPracticeMode>('JOB_QUESTIONS');
  const [currentQuestion, setCurrentQuestion] = useState<string>('');
  const [answerDraft, setAnswerDraft] = useState<string>('');
  const [turns, setTurns] = useState<InterviewTurn[]>([]);
  const [sessionSummary, setSessionSummary] = useState<string>('');
  const [interviewBusy, setInterviewBusy] = useState(false);
  const [interviewError, setInterviewError] = useState<string | null>(null);

  // --- Resume State ---
  const [uploadError, setUploadError] = useState<string | null>(null);
  const [uploadBusy, setUploadBusy] = useState(false);
  const [pastedText, setPastedText] = useState('');
  const [activeVersion, setActiveVersion] = useState<ResumeVersionItem | null>(null);
  const [showPreview, setShowPreview] = useState(false);
  const [suggestions, setSuggestions] = useState<AiResumeSuggestion[]>([]);
  const [suggestBusy, setSuggestBusy] = useState(false);
  const [suggestError, setSuggestError] = useState<string | null>(null);
  const [signedUrlError, setSignedUrlError] = useState<string | null>(null);

  const selectedJob = jobs.find((j) => j.id === selectedJobId) ?? focusedJob ?? jobs[0] ?? null;

  async function sendChat(text: string) {
    const trimmed = text.trim();
    if (!trimmed) return;
    if (!profile.aiConsentGranted) {
      setMessages((prev) => [
        ...prev,
        {
          id: `err_${Date.now()}`,
          isUser: false,
          isError: true,
          text: 'Conceda consentimento explicito acima antes de enviar perguntas e dados do perfil ao Assistente.',
        },
      ]);
      return;
    }
    const userMsg: AiChatMessage = { id: `u_${Date.now()}`, isUser: true, text: trimmed };
    setMessages((prev) => [...prev, userMsg]);
    setChatInput('');
    setChatLoading(true);
    try {
      const reply = await askCareerChat({
        question: trimmed,
        profile,
        availableJobs: jobs,
        focusedJob,
        consentGranted: true,
      });
      setMessages((prev) => [...prev, reply]);
    } catch (err) {
      setMessages((prev) => [
        ...prev,
        {
          id: `err_${Date.now()}`,
          isUser: false,
          isError: true,
          text: err instanceof Error ? err.message : 'Falha ao consultar servico de IA.',
        },
      ]);
    } finally {
      setChatLoading(false);
    }
  }

  async function startOrNextQuestion() {
    if (!selectedJob) return;
    if (!profile.aiConsentGranted) {
      setInterviewError('Conceda consentimento explicito de IA antes de iniciar a simulacao.');
      return;
    }
    setInterviewBusy(true);
    setInterviewError(null);
    try {
      const q = await generateInterviewQuestion({
        job: selectedJob,
        profile,
        mode: practiceMode,
        turnIndex: turns.length,
        consentGranted: true,
      });
      setCurrentQuestion(q);
      setAnswerDraft('');
    } catch (err) {
      setInterviewError(err instanceof Error ? err.message : 'Falha ao gerar pergunta.');
    } finally {
      setInterviewBusy(false);
    }
  }

  async function submitAnswer() {
    if (!selectedJob || !currentQuestion || !answerDraft.trim()) return;
    setInterviewBusy(true);
    setInterviewError(null);
    try {
      const fb = await evaluateInterviewAnswer({
        job: selectedJob,
        question: currentQuestion,
        answer: answerDraft.trim(),
        mode: practiceMode,
        consentGranted: profile.aiConsentGranted,
      });
      const formattedFeedback = [
        `Clareza: ${fb.clarityNote}`,
        `Especificidade: ${fb.specificityNote}`,
        `Aderencia a vaga: ${fb.requirementAlignmentNote}`,
        `Dica STAR: ${fb.starTip}`,
      ].join('\n');
      setTurns((prev) => [
        ...prev,
        { question: currentQuestion, answer: answerDraft.trim(), feedback: formattedFeedback, skipped: false },
      ]);
      setCurrentQuestion('');
      setAnswerDraft('');
    } catch (err) {
      setInterviewError(err instanceof Error ? err.message : 'Falha ao avaliar resposta.');
    } finally {
      setInterviewBusy(false);
    }
  }

  function skipCurrentQuestion() {
    if (!currentQuestion) return;
    setTurns((prev) => [
      ...prev,
      { question: currentQuestion, answer: '', feedback: 'Pergunta pulada pelo candidato.', skipped: true },
    ]);
    setCurrentQuestion('');
    setAnswerDraft('');
  }

  async function finishInterview() {
    if (!selectedJob || turns.length === 0) return;
    setInterviewBusy(true);
    setInterviewError(null);
    try {
      const sum = await summarizeInterviewSession({
        job: selectedJob,
        turns,
        consentGranted: profile.aiConsentGranted,
      });
      setSessionSummary(sum);
    } catch (err) {
      setInterviewError(err instanceof Error ? err.message : 'Falha ao gerar resumo.');
    } finally {
      setInterviewBusy(false);
    }
  }

  async function handleFileSelect(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    if (!isAuthenticated) {
      onRequireAuth('Entre na sua conta para enviar e armazenar seu curriculo com seguranca.');
      return;
    }
    setUploadError(null);
    setUploadBusy(true);
    try {
      const extracted = await extractResumeFile(file, { consentGranted: profile.aiConsentGranted });
      if (extracted.state === 'INVALID_FORMAT' || extracted.state === 'NO_EXTRACTABLE_TEXT') {
        setUploadError(extracted.errorDetail);
        return;
      }
      const savedDoc = await onSaveResumeUpload({
        fileName: file.name,
        format: extracted.format,
        mimeType: extracted.mimeType,
        bytes: extracted.bytes,
        extractedText: extracted.extractedText,
        state: extracted.state,
        errorDetail: extracted.errorDetail,
      });
      if (savedDoc) {
        const parsedSections = parseExtractedTextToSections(extracted.extractedText, file.name.replace(/\.(pdf|docx)$/i, ''));
        setActiveVersion({
          id: 0,
          sourceDocumentId: savedDoc.id,
          title: `Versao revisada — ${file.name}`,
          language: 'pt-BR',
          targetJobId: focusedJob?.id ?? null,
          targetJobTitle: focusedJob?.title ?? null,
          sections: parsedSections,
          lastExportFormat: '',
          updatedAtMillis: Date.now(),
        });
      }
    } catch (err) {
      setUploadError(err instanceof Error ? err.message : 'Erro ao processar arquivo.');
    } finally {
      setUploadBusy(false);
    }
  }

  async function handleOpenSignedOriginal(doc: ResumeDocumentItem) {
    setSignedUrlError(null);
    try {
      const url = await createSignedResumeUrl(doc.storagePath, 120);
      window.open(url, '_blank', 'noopener,noreferrer');
    } catch (err) {
      setSignedUrlError(err instanceof Error ? err.message : 'Falha ao gerar URL assinada temporaria.');
    }
  }

  async function requestAiResumeDrafts() {
    if (!activeVersion) return;
    if (!profile.aiConsentGranted) {
      setSuggestError('Conceda consentimento explicito de IA antes de enviar secoes do curriculo.');
      return;
    }
    setSuggestBusy(true);
    setSuggestError(null);
    try {
      const list = await generateResumeSuggestions({
        sections: activeVersion.sections,
        targetJob: focusedJob,
        profile,
        language: activeVersion.language,
        consentGranted: true,
      });
      setSuggestions(list);
    } catch (err) {
      setSuggestError(err instanceof Error ? err.message : 'Erro ao solicitar sugestoes de IA.');
    } finally {
      setSuggestBusy(false);
    }
  }

  function applySuggestion(s: AiResumeSuggestion) {
    if (!activeVersion) return;
    const key = s.sectionName.toLowerCase();
    const sec = { ...activeVersion.sections };
    if (key.includes('resumo') || key.includes('summary')) sec.summary = s.suggestedText;
    else if (key.includes('compet') || key.includes('skill')) sec.skills = s.suggestedText;
    else sec.experience = s.suggestedText;
    setActiveVersion({ ...activeVersion, sections: sec });
    setSuggestions((prev) => prev.filter((item) => item !== s));
  }

  return (
    <div className="stack-md">
      <div className="row-between">
        <div>
          <h1 style={{ fontSize: 24 }}>Assistente, Entrevista & Curriculos</h1>
          <p className="muted" style={{ margin: '2px 0 0' }}>
            Orientacao factual via Cloudflare Workers AI (somente com seu consentimento)
          </p>
        </div>
      </div>

      <section className={`card row-between ${profile.aiConsentGranted ? 'card-accent' : 'card-warn'}`}>
        <div style={{ flex: 1, minWidth: 220 }}>
          <strong>
            {profile.aiConsentGranted
              ? 'Consentimento de IA concedido (dados minimizados enviados sob demanda)'
              : 'Consentimento de IA necessario antes de enviar textos'}
          </strong>
          <p className="small-note" style={{ margin: '2px 0 0' }}>
            {aiConfigured
              ? 'Endpoint Cloudflare Workers AI conectado.'
              : 'Endpoint VITE_AI_ENDPOINT_URL nao configurado neste ambiente (nenhuma resposta simulada sera exibida).'}
          </p>
        </div>
        <button
          type="button"
          className={`btn btn-sm ${profile.aiConsentGranted ? 'btn-outline' : 'btn-primary'}`}
          onClick={() => onGrantAiConsent(!profile.aiConsentGranted)}
        >
          {profile.aiConsentGranted ? 'Revogar consentimento' : 'Permitir uso com dados minimizados'}
        </button>
      </section>

      <div className="tabs-row">
        <button type="button" className={`tab-btn ${section === 'chat' ? 'active' : ''}`} onClick={() => setSection('chat')}>
          <Sparkles size={14} /> Chat
        </button>
        <button type="button" className={`tab-btn ${section === 'interview' ? 'active' : ''}`} onClick={() => setSection('interview')}>
          <MessageSquare size={14} /> Pratica de entrevista
        </button>
        <button type="button" className={`tab-btn ${section === 'resume' ? 'active' : ''}`} onClick={() => setSection('resume')}>
          <FileText size={14} /> Curriculos PDF/DOCX
        </button>
      </div>

      {section === 'chat' && (
        <div className="card stack-md">
          <div className="row-wrap">
            {[
              'Quais vagas confirmadas combinam com meu perfil?',
              'Sugira filtros para vagas remotas no Brasil/LATAM',
              'Explique lacunas de elegibilidade da vaga em foco',
            ].map((q) => (
              <button key={q} type="button" className="chip" onClick={() => sendChat(q)}>
                {q}
              </button>
            ))}
          </div>

          <div className="stack-sm" style={{ minHeight: 180 }}>
            {messages.length === 0 ? (
              <p className="muted">
                Pergunte sobre vagas, filtros ou requisitos. O assistente cita a fonte e nunca inventa dados do seu perfil.
              </p>
            ) : (
              messages.map((m) => (
                <div key={m.id} className={`chat-bubble ${m.isUser ? 'user' : m.isError ? 'error' : 'ai'}`}>
                  <div>{m.text}</div>
                  {m.proposedFilters && (
                    <button
                      type="button"
                      className="btn btn-secondary btn-sm"
                      style={{ marginTop: 8 }}
                      onClick={() => onApplyProposedFilters(m.proposedFilters!)}
                    >
                      Aplicar filtros sugeridos em Buscar
                    </button>
                  )}
                  {m.referencedJobId && (
                    <button
                      type="button"
                      className="btn btn-outline btn-sm"
                      style={{ marginTop: 8, marginLeft: 6 }}
                      onClick={() => onOpenJobById(m.referencedJobId!)}
                    >
                      Abrir {m.referencedJobTitle ?? 'vaga'}
                    </button>
                  )}
                </div>
              ))
            )}
            {chatLoading && <span className="small-note">Consultando Workers AI...</span>}
          </div>

          <form
            className="row-wrap"
            onSubmit={(e) => {
              e.preventDefault();
              sendChat(chatInput);
            }}
          >
            <input
              type="text"
              className="input"
              style={{ flex: 1 }}
              value={chatInput}
              onChange={(e) => setChatInput(e.target.value)}
              placeholder="Digite sua pergunta..."
              aria-label="Pergunta ao assistente"
            />
            <button type="submit" className="btn btn-primary" disabled={chatLoading || !chatInput.trim()}>
              <Send size={15} /> Enviar
            </button>
          </form>
        </div>
      )}

      {section === 'interview' && (
        <div className="card stack-md">
          <div className="card card-warn small-note">
            Aviso de transparencia: simulacao textual de preparo. Nao preve as perguntas reais da empresa e nao substitui entrevistas reais.
          </div>

          <div className="grid-2">
            <label className="field-label">
              Vaga alvo da simulacao
              <select
                className="select"
                value={selectedJob?.id ?? ''}
                onChange={(e) => setSelectedJobId(e.target.value)}
              >
                {jobs.slice(0, 40).map((j) => (
                  <option key={j.id} value={j.id}>
                    {j.title} — {j.company}
                  </option>
                ))}
              </select>
            </label>
            <label className="field-label">
              Modalidade
              <select
                className="select"
                value={practiceMode}
                onChange={(e) => setPracticeMode(e.target.value as InterviewPracticeMode)}
              >
                <option value="JOB_QUESTIONS">Perguntas praticas da vaga</option>
                <option value="STAR_STRUCTURE">Estruturar respostas (STAR)</option>
              </select>
            </label>
          </div>

          <div className="row-wrap">
            <button
              type="button"
              className="btn btn-primary btn-sm"
              disabled={!selectedJob || interviewBusy}
              onClick={startOrNextQuestion}
            >
              {turns.length === 0 ? 'Iniciar simulacao' : 'Proxima pergunta'}
            </button>
            {turns.length > 0 && (
              <button
                type="button"
                className="btn btn-outline btn-sm"
                disabled={interviewBusy}
                onClick={finishInterview}
              >
                Encerrar e resumir sessao
              </button>
            )}
          </div>

          {interviewError && <div className="card card-error small-note">{interviewError}</div>}

          {currentQuestion && (
            <div className="card card-accent stack-sm">
              <strong>Pergunta {turns.length + 1}:</strong>
              <p style={{ margin: 0 }}>{currentQuestion}</p>
              <textarea
                className="textarea"
                value={answerDraft}
                onChange={(e) => setAnswerDraft(e.target.value)}
                placeholder="Digite sua resposta real em texto..."
              />
              <div className="row-wrap">
                <button
                  type="button"
                  className="btn btn-primary btn-sm"
                  disabled={interviewBusy || !answerDraft.trim()}
                  onClick={submitAnswer}
                >
                  Enviar resposta para feedback
                </button>
                <button type="button" className="btn btn-outline btn-sm" onClick={skipCurrentQuestion}>
                  Pular pergunta
                </button>
              </div>
            </div>
          )}

          {turns.map((t, idx) => (
            <div key={idx} className="card stack-sm">
              <strong>P{idx + 1}: {t.question}</strong>
              <span className="small-note">Sua resposta: {t.skipped ? '(Pulada)' : t.answer}</span>
              <pre className="small-note" style={{ whiteSpace: 'pre-wrap', margin: 0, color: 'var(--primary-ink)' }}>
                {t.feedback}
              </pre>
            </div>
          ))}

          {sessionSummary && selectedJob && (
            <div className="card card-accent stack-sm">
              <strong>Resumo da sessao</strong>
              <p className="muted" style={{ margin: 0 }}>{sessionSummary}</p>
              <button
                type="button"
                className="btn btn-primary btn-sm"
                onClick={() =>
                  onSaveInterviewSession({
                    jobId: selectedJob.id,
                    jobTitle: selectedJob.title,
                    company: selectedJob.company,
                    mode: practiceMode,
                    turns,
                    summary: sessionSummary,
                  })
                }
              >
                Salvar sessao na minha conta
              </button>
            </div>
          )}

          {interviewSessions.length > 0 && (
            <div className="stack-sm">
              <h4>Sessoes salvas ({interviewSessions.length})</h4>
              {interviewSessions.map((s) => (
                <div key={s.id} className="card row-between">
                  <div>
                    <strong>{s.jobTitle} ({s.company})</strong>
                    <p className="small-note" style={{ margin: '2px 0 0' }}>{s.summary}</p>
                  </div>
                  <button
                    type="button"
                    className="btn btn-outline btn-sm"
                    onClick={() => onDeleteInterviewSession(s.id)}
                    aria-label="Excluir sessao"
                  >
                    <Trash2 size={14} />
                  </button>
                </div>
              ))}
            </div>
          )}
        </div>
      )}

      {section === 'resume' && (
        <div className="stack-md">
          <div className="card stack-sm">
            <h3>1. Enviar curriculo (PDF ou DOCX ate 10 MB) ou colar texto</h3>
            <p className="small-note" style={{ margin: 0 }}>
              O arquivo original e armazenado em bucket privado (URL assinada temporaria) e nunca e sobrescrito pela revisao. PDFs escaneados sem texto extraivel (OCR fora da V1) informam o motivo e permitem colar o texto manualmente.
            </p>
            <div className="row-wrap">
              <label className="btn btn-primary btn-sm" style={{ cursor: 'pointer' }}>
                <Upload size={15} /> {uploadBusy ? 'Processando...' : 'Selecionar PDF ou DOCX'}
                <input
                  type="file"
                  accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                  style={{ display: 'none' }}
                  onChange={handleFileSelect}
                />
              </label>
              <button
                type="button"
                className="btn btn-outline btn-sm"
                onClick={() =>
                  setActiveVersion({
                    id: 0,
                    sourceDocumentId: null,
                    title: 'Nova versao revisada',
                    language: 'pt-BR',
                    targetJobId: focusedJob?.id ?? null,
                    targetJobTitle: focusedJob?.title ?? null,
                    sections: {
                      fullName: '',
                      headline: profile.targetRole,
                      contactInfo: '',
                      summary: profile.experienceSummary,
                      experience: '',
                      skills: profile.skills.join(', '),
                      education: '',
                      languages: profile.languages.join(', '),
                    },
                    lastExportFormat: '',
                    updatedAtMillis: Date.now(),
                  })
                }
              >
                Criar do zero / pelo perfil
              </button>
            </div>

            {uploadError && (
              <div className="card card-error row-wrap">
                <AlertCircle size={16} />
                <span className="small-note">{uploadError}</span>
              </div>
            )}

            <div className="stack-sm" style={{ marginTop: 8 }}>
              <textarea
                className="textarea"
                value={pastedText}
                onChange={(e) => setPastedText(e.target.value)}
                placeholder="Ou cole aqui o texto do seu curriculo para revisar em secoes..."
              />
              {pastedText.trim() && (
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  onClick={() => {
                    const sec = parseExtractedTextToSections(pastedText, 'Curriculo colado');
                    setActiveVersion({
                      id: 0,
                      sourceDocumentId: null,
                      title: 'Curriculo revisado (texto colado)',
                      language: 'pt-BR',
                      targetJobId: focusedJob?.id ?? null,
                      targetJobTitle: focusedJob?.title ?? null,
                      sections: sec,
                      lastExportFormat: '',
                      updatedAtMillis: Date.now(),
                    });
                    setPastedText('');
                  }}
                >
                  Revisar texto colado nas secoes
                </button>
              )}
            </div>
          </div>

          {signedUrlError && <div className="card card-error small-note">{signedUrlError}</div>}

          {resumeDocs.length > 0 && (
            <div className="card stack-sm">
              <h3>Arquivos originais privados ({resumeDocs.length})</h3>
              {resumeDocs.map((doc) => (
                <div key={doc.id} className="card row-between">
                  <div>
                    <strong>{doc.fileName}</strong>
                    <div className="small-note">
                      {doc.format} • {(doc.fileSizeBytes / 1024).toFixed(1)} KB • Estado: {doc.processingState}
                    </div>
                  </div>
                  <div className="row-wrap">
                    {doc.storagePath && (
                      <button
                        type="button"
                        className="btn btn-outline btn-sm"
                        onClick={() => handleOpenSignedOriginal(doc)}
                      >
                        <ExternalLink size={14} /> Abrir original (URL assinada)
                      </button>
                    )}
                    <button
                      type="button"
                      className="btn btn-outline btn-sm"
                      onClick={() =>
                        setActiveVersion({
                          id: 0,
                          sourceDocumentId: doc.id,
                          title: `Revisao de ${doc.fileName}`,
                          language: 'pt-BR',
                          targetJobId: focusedJob?.id ?? null,
                          targetJobTitle: focusedJob?.title ?? null,
                          sections: parseExtractedTextToSections(doc.extractedText, doc.fileName),
                          lastExportFormat: '',
                          updatedAtMillis: Date.now(),
                        })
                      }
                    >
                      Revisar dados extraidos
                    </button>
                    <button
                      type="button"
                      className="btn btn-outline btn-sm"
                      onClick={() => onDeleteResumeDoc(doc)}
                      aria-label={`Excluir ${doc.fileName}`}
                    >
                      <Trash2 size={14} />
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}

          {activeVersion && (
            <div className="card stack-md">
              <div className="row-between">
                <h3>2. Revisao estruturada e versao editavel</h3>
                <button type="button" className="btn btn-outline btn-sm" onClick={() => setShowPreview((v) => !v)}>
                  {showPreview ? 'Editar campos' : 'Pre-visualizar documento'}
                </button>
              </div>

              <div className="grid-2">
                <label className="field-label">
                  Titulo da versao
                  <input
                    className="input"
                    value={activeVersion.title}
                    onChange={(e) => setActiveVersion({ ...activeVersion, title: e.target.value })}
                  />
                </label>
                <label className="field-label">
                  Idioma do curriculo
                  <select
                    className="select"
                    value={activeVersion.language}
                    onChange={(e) =>
                      setActiveVersion({ ...activeVersion, language: e.target.value as ResumeLanguage })
                    }
                  >
                    <option value="pt-BR">Portugues (pt-BR)</option>
                    <option value="en">Ingles (en)</option>
                  </select>
                </label>
              </div>

              {showPreview ? (
                <div className="resume-preview-paper">
                  <h2 style={{ fontSize: 22 }}>{activeVersion.sections.fullName || 'Seu Nome'}</h2>
                  {activeVersion.sections.headline && <strong>{activeVersion.sections.headline}</strong>}
                  {activeVersion.sections.contactInfo && <span className="small-note">{activeVersion.sections.contactInfo}</span>}
                  {(['summary', 'experience', 'skills', 'education', 'languages'] as Array<keyof ResumeSections>).map((k) =>
                    activeVersion.sections[k].trim() ? (
                      <div key={k} style={{ marginTop: 8 }}>
                        <strong style={{ fontSize: 12, textTransform: 'uppercase' }}>{k}</strong>
                        <p style={{ margin: '4px 0 0', whiteSpace: 'pre-wrap', fontSize: 14 }}>
                          {activeVersion.sections[k]}
                        </p>
                      </div>
                    ) : null,
                  )}
                </div>
              ) : (
                <div className="stack-sm">
                  {(
                    [
                      ['fullName', 'Nome completo'],
                      ['headline', 'Titulo profissional'],
                      ['contactInfo', 'Contato (cidade, e-mail, LinkedIn/GitHub)'],
                      ['summary', 'Resumo profissional'],
                      ['experience', 'Experiencias (empresas, cargos, datas e entregas)'],
                      ['skills', 'Competencias e tecnologias'],
                      ['education', 'Formacao'],
                      ['languages', 'Idiomas'],
                    ] as Array<[keyof ResumeSections, string]>
                  ).map(([field, label]) => (
                    <label key={field} className="field-label">
                      {label}
                      {field === 'summary' || field === 'experience' ? (
                        <textarea
                          className="textarea"
                          value={activeVersion.sections[field]}
                          onChange={(e) =>
                            setActiveVersion({
                              ...activeVersion,
                              sections: { ...activeVersion.sections, [field]: e.target.value },
                            })
                          }
                        />
                      ) : (
                        <input
                          className="input"
                          value={activeVersion.sections[field]}
                          onChange={(e) =>
                            setActiveVersion({
                              ...activeVersion,
                              sections: { ...activeVersion.sections, [field]: e.target.value },
                            })
                          }
                        />
                      )}
                    </label>
                  ))}
                </div>
              )}

              <div className="row-wrap">
                <button
                  type="button"
                  className="btn btn-primary btn-sm"
                  onClick={async () => {
                    const saved = await onSaveResumeVersion(activeVersion);
                    if (saved) setActiveVersion(saved);
                  }}
                >
                  Salvar versao na conta
                </button>
                <button
                  type="button"
                  className="btn btn-outline btn-sm"
                  onClick={() => {
                    const bytes = buildResumePdfBytes(activeVersion.sections);
                    triggerDownload('curriculo_careerhub.pdf', bytes, 'application/pdf');
                  }}
                >
                  <Download size={14} /> Exportar PDF real
                </button>
                <button
                  type="button"
                  className="btn btn-outline btn-sm"
                  onClick={() => {
                    const bytes = buildResumeDocxBytes(activeVersion.sections);
                    triggerDownload(
                      'curriculo_careerhub.docx',
                      bytes,
                      'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
                    );
                  }}
                >
                  <Download size={14} /> Exportar DOCX real
                </button>
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  disabled={suggestBusy}
                  onClick={requestAiResumeDrafts}
                >
                  <Sparkles size={14} /> {suggestBusy ? 'Gerando...' : 'Sugerir melhorias (IA)'}
                </button>
              </div>

              {suggestError && <div className="card card-error small-note">{suggestError}</div>}

              {suggestions.length > 0 && (
                <div className="stack-sm">
                  <strong>Rascunhos sugeridos pela IA (aceite ou rejeite manualmente)</strong>
                  {suggestions.map((s, idx) => (
                    <div key={idx} className="card card-accent stack-sm">
                      <strong>Secao: {s.sectionName}</strong>
                      <p style={{ margin: 0, fontSize: 14, whiteSpace: 'pre-wrap' }}>{s.suggestedText}</p>
                      <span className="small-note">{s.rationale}</span>
                      <div className="row-wrap">
                        <button type="button" className="btn btn-primary btn-sm" onClick={() => applySuggestion(s)}>
                          <Check size={14} /> Aceitar rascunho
                        </button>
                        <button
                          type="button"
                          className="btn btn-outline btn-sm"
                          onClick={() => setSuggestions((prev) => prev.filter((item) => item !== s))}
                        >
                          <X size={14} /> Rejeitar
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>
          )}

          {resumeVersions.length > 0 && (
            <div className="card stack-sm">
              <h3>Versoes salvas ({resumeVersions.length})</h3>
              {resumeVersions.map((v) => (
                <div key={v.id} className="card row-between">
                  <div>
                    <strong>{v.title}</strong>
                    <div className="small-note">Idioma: {v.language}</div>
                  </div>
                  <div className="row-wrap">
                    <button type="button" className="btn btn-outline btn-sm" onClick={() => setActiveVersion(v)}>
                      Abrir
                    </button>
                    <button
                      type="button"
                      className="btn btn-outline btn-sm"
                      onClick={() => onDeleteResumeVersion(v.id)}
                      aria-label={`Excluir versao ${v.title}`}
                    >
                      <Trash2 size={14} />
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
