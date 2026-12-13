import type {
  CandidateProfile,
  EligibilityStatus,
  Job,
  JobFeedbackType,
  JobMatchEvaluation,
  SearchFilters,
} from './types.ts';

const GLOBAL_KEYWORDS = ['worldwide', 'anywhere', 'global', 'remote anywhere', 'work from anywhere'];
const LATAM_KEYWORDS = ['brazil', 'brasil', 'latam', 'latin america', 'south america', 'americas', 'america'];
const RESTRICTED_OTHER_KEYWORDS = [
  'us only',
  'usa only',
  'united states only',
  'uk only',
  'canada only',
  'eu only',
  'europe only',
  'emea only',
  'apac only',
  'australia only',
];

export function evaluateEligibility(job: Job, profile: CandidateProfile): EligibilityStatus {
  const regions = job.eligibleRegions.map((r) => r.toLowerCase());
  const combined = [...regions, job.eligibilityDisplay.toLowerCase()].join(' ').trim();
  if (!combined || combined === 'nao informado') {
    return 'NOT_INFORMED';
  }

  const residence = profile.residenceCountry.trim().toLowerCase();
  const allowed = profile.eligibleCountries.map((c) => c.trim().toLowerCase());

  const matchesBrazilOrLatam =
    (residence === 'brasil' ||
      residence === 'brazil' ||
      allowed.includes('brasil') ||
      allowed.includes('brazil') ||
      allowed.includes('latam')) &&
    LATAM_KEYWORDS.some((k) => combined.includes(k));
  const matchesGlobal = GLOBAL_KEYWORDS.some((k) => combined.includes(k));
  const matchesSpecific = Boolean(residence) && combined.includes(residence);

  if (matchesBrazilOrLatam || matchesGlobal || matchesSpecific) {
    return 'CONFIRMED';
  }

  if (RESTRICTED_OTHER_KEYWORDS.some((k) => combined.includes(k)) || regions.length > 0) {
    return 'POSSIBLE_MISMATCH';
  }

  return 'NOT_INFORMED';
}

export function evaluateJob(job: Job, profile: CandidateProfile): JobMatchEvaluation {
  const eligibilityStatus = evaluateEligibility(job, profile);
  const matchReasons: string[] = [];
  const knownGaps: string[] = [];
  let relevanceScore = 0;

  if (job.freshnessStatus === 'ACTIVE_CONFIRMED') {
    relevanceScore += 30;
    matchReasons.push('Fonte verificada nos ultimos 7 dias');
  }

  if (eligibilityStatus === 'CONFIRMED') {
    relevanceScore += 25;
    matchReasons.push(`Elegibilidade compativel (${job.eligibilityDisplay})`);
  } else if (eligibilityStatus === 'NOT_INFORMED') {
    knownGaps.push('Elegibilidade geografica nao informada pela fonte');
  } else {
    relevanceScore -= 20;
    knownGaps.push(`Possivel restricao geografica: ${job.eligibilityDisplay}`);
  }

  const roleTokens = profile.targetRole
    .toLowerCase()
    .split(/\s+/)
    .filter((t) => t.length > 2);
  if (roleTokens.length > 0) {
    const titleLower = job.title.toLowerCase();
    const matchedRole = roleTokens.filter((t) => titleLower.includes(t));
    if (matchedRole.length > 0) {
      relevanceScore += 25;
      matchReasons.push(`Titulo alinhado ao cargo (${matchedRole.join(', ')})`);
    } else {
      knownGaps.push(`Titulo nao cita diretamente '${profile.targetRole}'`);
    }
  }

  if (profile.skills.length > 0) {
    const jobBlob = `${job.title} ${job.descriptionSummary} ${job.skills.join(' ')}`.toLowerCase();
    const matchedSkills = profile.skills.filter((s) => jobBlob.includes(s.toLowerCase()));
    if (matchedSkills.length > 0) {
      relevanceScore += Math.min(matchedSkills.length * 10, 30);
      matchReasons.push(`Tecnologias em comum: ${matchedSkills.slice(0, 3).join(', ')}`);
    } else {
      knownGaps.push('Nenhuma das tecnologias principais do perfil aparece no resumo');
    }
  }

  if (profile.seniority && profile.seniority !== 'A definir' && job.seniority !== 'Nao informado') {
    if (job.seniority.toLowerCase() === profile.seniority.toLowerCase()) {
      relevanceScore += 10;
      matchReasons.push(`Nivel compativel (${job.seniority})`);
    } else {
      knownGaps.push(`Nivel informado na vaga: ${job.seniority}`);
    }
  } else if (job.seniority === 'Nao informado') {
    knownGaps.push('Senioridade nao informada no anuncio');
  }

  if (job.salaryDisplay !== 'Nao informado') {
    relevanceScore += 5;
    matchReasons.push('Faixa salarial informada');
  }

  if (matchReasons.length === 0) {
    matchReasons.push(`Vaga remota listada em ${job.sourceName}`);
  }

  return { job, eligibilityStatus, matchReasons, knownGaps, relevanceScore };
}

export function filterAndSortJobs(
  jobs: Job[],
  filters: SearchFilters,
  profile: CandidateProfile,
  feedbackMap: Record<string, JobFeedbackType>,
): JobMatchEvaluation[] {
  const q = filters.query.trim().toLowerCase();
  const country = filters.eligibleCountry.trim().toLowerCase();
  const tech = filters.technology.trim().toLowerCase();
  const sen = filters.seniority.trim().toLowerCase();
  const contract = filters.contractType.trim().toLowerCase();
  const lang = filters.language.trim().toLowerCase();
  const tz = filters.timezone.trim().toLowerCase();
  const mode = filters.workMode.trim().toLowerCase();

  const filtered = jobs
    .filter((job) => {
      if (job.freshnessStatus === 'CLOSED') return false;
      if (!filters.includeUnconfirmed && job.freshnessStatus !== 'ACTIVE_CONFIRMED') return false;
      if (feedbackMap[job.id] === 'NOT_INTERESTED') return false;

      if (q) {
        const blob = `${job.title} ${job.company} ${job.skills.join(' ')} ${job.descriptionSummary}`.toLowerCase();
        if (!blob.includes(q)) return false;
      }
      if (country) {
        const eligBlob = `${job.eligibilityDisplay} ${job.eligibleRegions.join(' ')}`.trim().toLowerCase();
        const isUnknown = !eligBlob || eligBlob === 'nao informado';
        const matchesBrazil =
          (country === 'brasil' || country === 'brazil') &&
          (LATAM_KEYWORDS.some((k) => eligBlob.includes(k)) || GLOBAL_KEYWORDS.some((k) => eligBlob.includes(k)));
        const matchesExact = eligBlob.includes(country) || GLOBAL_KEYWORDS.some((k) => eligBlob.includes(k));
        if (!isUnknown && !matchesBrazil && !matchesExact) return false;
      }
      if (tech) {
        const techBlob = `${job.skills.join(' ')} ${job.title} ${job.descriptionSummary}`.toLowerCase();
        if (!techBlob.includes(tech)) return false;
      }
      if (sen && job.seniority !== 'Nao informado' && !job.seniority.toLowerCase().includes(sen)) return false;
      if (contract && job.contractType !== 'Nao informado' && !job.contractType.toLowerCase().includes(contract)) return false;
      if (lang && job.languageRequirement !== 'Nao informado' && !job.languageRequirement.toLowerCase().includes(lang)) return false;
      if (tz && job.timezoneRequirement !== 'Nao informado' && !job.timezoneRequirement.toLowerCase().includes(tz)) return false;
      if (mode && !job.workMode.toLowerCase().includes(mode)) return false;
      if (filters.onlyWithSalary && job.salaryDisplay === 'Nao informado') return false;
      return true;
    })
    .map((job) => evaluateJob(job, profile));

  if (filters.sortOrder === 'NEWEST') {
    return filtered.sort((a, b) => (b.job.publishedAtMillis ?? 0) - (a.job.publishedAtMillis ?? 0));
  }
  return filtered.sort((a, b) => {
    const scoreA = feedbackMap[a.job.id] === 'RELEVANT' ? a.relevanceScore + 15 : a.relevanceScore;
    const scoreB = feedbackMap[b.job.id] === 'RELEVANT' ? b.relevanceScore + 15 : b.relevanceScore;
    if (scoreB !== scoreA) return scoreB - scoreA;
    return (b.job.publishedAtMillis ?? 0) - (a.job.publishedAtMillis ?? 0);
  });
}
