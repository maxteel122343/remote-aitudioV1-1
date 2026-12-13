export type JobFreshnessStatus = 'ACTIVE_CONFIRMED' | 'UNCONFIRMED' | 'CLOSED';
export type EligibilityStatus = 'CONFIRMED' | 'NOT_INFORMED' | 'POSSIBLE_MISMATCH';
export type JobSortOrder = 'RELEVANCE' | 'NEWEST';
export type JobFeedbackType = 'RELEVANT' | 'NOT_INTERESTED' | 'INCORRECT_DATA';
export type ApplicationStatus = 'SALVA' | 'ENVIADA' | 'EM_ANALISE' | 'ENTREVISTA' | 'OFERTA' | 'ENCERRADA';
export type ResumeLanguage = 'pt-BR' | 'en';
export type ResumeProcessingState =
  | 'WAITING_UPLOAD'
  | 'PROCESSING'
  | 'NEEDS_REVIEW'
  | 'READY'
  | 'INVALID_FORMAT'
  | 'NO_EXTRACTABLE_TEXT'
  | 'RECOVERABLE_ERROR';
export type InterviewPracticeMode = 'JOB_QUESTIONS' | 'STAR_STRUCTURE';

export interface Job {
  id: string;
  title: string;
  company: string;
  companySlug?: string | null;
  descriptionSummary: string;
  requirements: string[];
  workMode: string;
  contractType: string;
  seniority: string;
  eligibleRegions: string[];
  eligibilityDisplay: string;
  languageRequirement: string;
  timezoneRequirement: string;
  skills: string[];
  salaryDisplay: string;
  salarySource: string;
  applyUrl: string;
  sourceName: string;
  sourceUrl: string;
  additionalSources: string[];
  publishedAtMillis: number | null;
  verifiedAtMillis: number | null;
  expiresAtMillis?: number | null;
  officialOpenConfirmed: boolean;
  freshnessStatus: JobFreshnessStatus;
  dedupKey: string;
}

export interface JobMatchEvaluation {
  job: Job;
  eligibilityStatus: EligibilityStatus;
  matchReasons: string[];
  knownGaps: string[];
  relevanceScore: number;
}

export interface CompanyProfile {
  slug: string;
  name: string;
  website: string;
  careersUrl: string;
  region: string;
  regionDetails: string;
  remotePolicy: string;
  remoteDetails: string;
  companySize: string;
  technologies: string[];
  techSummary: string;
  description: string;
  updatedAt: string;
  sourceName: string;
  sourceUrl: string;
}

export interface JobBoard {
  name: string;
  url: string;
  description: string;
  categories: string[];
}

export interface CandidateProfile {
  id: string;
  targetRole: string;
  seniority: string;
  skills: string[];
  experienceSummary: string;
  residenceCountry: string;
  eligibleCountries: string[];
  workModes: string[];
  contractTypes: string[];
  languages: string[];
  timezonePreference: string;
  optionalSalaryRange: string;
  portfolioLinks: string[];
  onboardingCompleted: boolean;
  aiConsentGranted: boolean;
  alertsEnabled: boolean;
  alertFrequency: string;
  updatedAtMillis: number;
}

export interface SearchFilters {
  query: string;
  eligibleCountry: string;
  workMode: string;
  contractType: string;
  seniority: string;
  technology: string;
  language: string;
  timezone: string;
  onlyWithSalary: boolean;
  includeUnconfirmed: boolean;
  sortOrder: JobSortOrder;
}

export interface SavedJobItem {
  job: Job;
  savedAtMillis: number;
}

export interface SavedSearchItem {
  id: number;
  name: string;
  filters: SearchFilters;
  alertsEnabled: boolean;
  frequency: string;
  createdAtMillis: number;
}

export interface JobApplicationItem {
  id: number;
  jobId: string;
  jobTitle: string;
  company: string;
  applyUrl: string;
  sourceName: string;
  status: ApplicationStatus;
  notes: string;
  interviewDateTime: string;
  interviewTimezone: string;
  interviewLink: string;
  interviewNotes: string;
  interviewReminderEnabled: boolean;
  closedReason: string;
  companyFeedback: string;
  personalReflection: string;
  nextAction: string;
  nextActionDone: boolean;
  jobUnavailableNotice: boolean;
  updatedAtMillis: number;
}

export interface ResumeSections {
  fullName: string;
  headline: string;
  contactInfo: string;
  summary: string;
  experience: string;
  skills: string;
  education: string;
  languages: string;
}

export interface ResumeDocumentItem {
  id: number;
  fileName: string;
  format: string;
  storagePath: string;
  fileSizeBytes: number;
  extractedText: string;
  processingState: ResumeProcessingState;
  errorDetail: string;
  consentGranted: boolean;
  createdAtMillis: number;
}

export interface ResumeVersionItem {
  id: number;
  sourceDocumentId: number | null;
  title: string;
  language: ResumeLanguage;
  targetJobId: string | null;
  targetJobTitle: string | null;
  sections: ResumeSections;
  lastExportFormat: string;
  updatedAtMillis: number;
}

export interface InterviewTurn {
  question: string;
  answer: string;
  feedback: string;
  skipped: boolean;
}

export interface InterviewPracticeSessionItem {
  id: number;
  jobId: string;
  jobTitle: string;
  company: string;
  mode: InterviewPracticeMode;
  turns: InterviewTurn[];
  summary: string;
  savedAtMillis: number;
}

export interface AppNotificationItem {
  id: number;
  type: string;
  referenceId: string;
  title: string;
  subtitle: string;
  createdAtMillis: number;
  isRead: boolean;
}

export interface AiChatMessage {
  id: string;
  isUser: boolean;
  text: string;
  proposedFilters?: SearchFilters;
  referencedJobId?: string;
  referencedJobTitle?: string;
  sourceUrl?: string;
  isError?: boolean;
}

export interface AiInterviewFeedback {
  clarityNote: string;
  specificityNote: string;
  requirementAlignmentNote: string;
  starTip: string;
}

export interface AiResumeSuggestion {
  sectionName: string;
  suggestedText: string;
  rationale: string;
}

export interface AiReflectionResponse {
  summary: string;
  evidenceBreakdown: string[];
  suggestedActions: Array<{ title: string; evidenceSource: string }>;
}

export function createDefaultProfile(): CandidateProfile {
  return {
    id: 'local_candidate',
    targetRole: '',
    seniority: 'A definir',
    skills: [],
    experienceSummary: '',
    residenceCountry: 'Brasil',
    eligibleCountries: ['Brasil', 'LATAM', 'Global'],
    workModes: ['100% Remoto'],
    contractTypes: [],
    languages: ['Portugues'],
    timezonePreference: 'America/Sao_Paulo (UTC-3)',
    optionalSalaryRange: '',
    portfolioLinks: [],
    onboardingCompleted: false,
    aiConsentGranted: false,
    alertsEnabled: false,
    alertFrequency: 'Diario',
    updatedAtMillis: Date.now(),
  };
}

export function createDefaultFilters(): SearchFilters {
  return {
    query: '',
    eligibleCountry: '',
    workMode: '',
    contractType: '',
    seniority: '',
    technology: '',
    language: '',
    timezone: '',
    onlyWithSalary: false,
    includeUnconfirmed: false,
    sortOrder: 'RELEVANCE',
  };
}

export const APPLICATION_STATUS_LABELS: Record<ApplicationStatus, string> = {
  SALVA: 'Salva',
  ENVIADA: 'Candidatura enviada',
  EM_ANALISE: 'Em analise',
  ENTREVISTA: 'Entrevista',
  OFERTA: 'Oferta',
  ENCERRADA: 'Encerrada',
};

export const FRESHNESS_LABELS: Record<JobFreshnessStatus, string> = {
  ACTIVE_CONFIRMED: 'Ativa confirmada',
  UNCONFIRMED: 'Disponibilidade nao confirmada',
  CLOSED: 'Encerrada',
};

export const ELIGIBILITY_LABELS: Record<EligibilityStatus, string> = {
  CONFIRMED: 'Confirmado',
  NOT_INFORMED: 'Nao informado',
  POSSIBLE_MISMATCH: 'Possivel incompatibilidade',
};
