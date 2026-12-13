import type { CompanyProfile, Job, JobFreshnessStatus } from './types.ts';

export type JobSourceKind = 'OFFICIAL_ATS' | 'AGGREGATOR';

export interface FreshnessCheckInput {
  sourceKind: JobSourceKind;
  officialOpenConfirmed: boolean;
  isExplicitlyClosed: boolean;
  verifiedAtMillis: number | null;
  publishedAtMillis: number | null;
  expiresAtMillis?: number | null;
  applyUrl: string;
  sourceUrl: string;
}

const SEVEN_DAYS_MS = 7 * 24 * 60 * 60 * 1000;
const CLOCK_SKEW_MS = 60 * 60 * 1000;

export function isValidHttpUrl(raw: string | null | undefined): boolean {
  const trimmed = (raw ?? '').trim();
  if (!trimmed) return false;
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') return false;
    const host = parsed.hostname.toLowerCase();
    if (!host || host === 'localhost' || host === '127.0.0.1' || !host.includes('.')) return false;
    return true;
  } catch {
    return false;
  }
}

export function evaluateFreshness(
  input: FreshnessCheckInput,
  nowMillis: number = Date.now(),
): JobFreshnessStatus {
  if (input.isExplicitlyClosed) return 'CLOSED';
  if (input.expiresAtMillis != null) {
    if (input.expiresAtMillis <= nowMillis) return 'CLOSED';
    if (input.publishedAtMillis != null && input.expiresAtMillis < input.publishedAtMillis) {
      return 'CLOSED';
    }
  }
  if (!isValidHttpUrl(input.applyUrl) || !isValidHttpUrl(input.sourceUrl)) return 'UNCONFIRMED';
  if (input.sourceKind !== 'OFFICIAL_ATS' || !input.officialOpenConfirmed) return 'UNCONFIRMED';
  if (input.verifiedAtMillis == null || input.verifiedAtMillis <= 0) return 'UNCONFIRMED';
  if (input.verifiedAtMillis > nowMillis + CLOCK_SKEW_MS) return 'UNCONFIRMED';
  if (nowMillis - input.verifiedAtMillis > SEVEN_DAYS_MS) return 'UNCONFIRMED';
  if (input.publishedAtMillis != null && input.publishedAtMillis > nowMillis + CLOCK_SKEW_MS) {
    return 'UNCONFIRMED';
  }
  return 'ACTIVE_CONFIRMED';
}

function stripHtml(html: string): string {
  if (!html) return '';
  return html
    .replace(/<[^>]+>/g, ' ')
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&nbsp;/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function parseIsoMillis(raw: string | null | undefined): number | null {
  if (!raw || !raw.trim()) return null;
  const ms = Date.parse(raw.trim());
  return Number.isFinite(ms) ? ms : null;
}

function inferSeniority(title: string): string {
  const t = title.toLowerCase();
  if (t.includes('staff') || t.includes('principal')) return 'Staff / Principal';
  if (t.includes('senior') || t.includes('sr.') || t.includes('sr ') || t.includes('sênior')) return 'Senior';
  if (t.includes('lead') || t.includes('manager')) return 'Lideranca / Lead';
  if (t.includes('junior') || t.includes('jr') || t.includes('entry')) return 'Junior';
  if (t.includes('mid') || t.includes('pleno')) return 'Pleno';
  return 'Nao informado';
}

function inferLanguage(desc: string, loc: string): string {
  const text = `${desc} ${loc}`.toLowerCase();
  if (text.includes('portuguese') || text.includes('português')) return 'Portugues e Ingles';
  if (text.includes('spanish') || text.includes('latam')) return 'Ingles / Espanhol ou Portugues';
  if (text.includes('fluent english') || text.includes('english')) return 'Ingles';
  return 'Nao informado';
}

function inferTimezone(desc: string, loc: string): string {
  const text = `${desc} ${loc}`.toLowerCase();
  if (text.includes('async') || text.includes('anywhere') || text.includes('worldwide')) {
    return 'Flexivel / Assincrono (conforme anuncio)';
  }
  if (text.includes('americas') || text.includes('est') || text.includes('pst') || text.includes('latam')) {
    return 'Fusos das Americas';
  }
  if (text.includes('cet') || text.includes('emea') || text.includes('europe')) {
    return 'Fuso Europa / EMEA';
  }
  return 'Nao informado';
}

function inferTechSkills(text: string): string[] {
  const lower = text.toLowerCase();
  const known = [
    'Kotlin', 'Android', 'TypeScript', 'JavaScript', 'React', 'Python', 'Go',
    'Java', 'Node.js', 'SQL', 'PostgreSQL', 'AWS', 'Docker', 'Kubernetes',
    'Ruby', 'Rust', 'Flutter', 'Swift', 'GraphQL', 'Terraform', 'AI', 'Product',
  ];
  return known
    .filter((skill) => {
      const escaped = skill.toLowerCase().replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
      return new RegExp(`\\b${escaped}\\b`).test(lower);
    })
    .slice(0, 6);
}

function extractRequirements(desc: string): string[] {
  if (!desc) return [];
  return desc
    .split(/[.•\n]/)
    .map((s) => s.trim())
    .filter((s) => s.length >= 24 && s.length <= 180)
    .slice(0, 5);
}

function mapContractType(raw: string): string {
  const t = (raw || '').toLowerCase().trim();
  if (t === 'full_time' || t === 'full time' || t === 'full-time') return 'Tempo integral';
  if (t === 'part_time' || t === 'part time' || t === 'part-time') return 'Meio periodo';
  if (t === 'contract' || t === 'contractor' || t === 'freelance') return 'Contrato / PJ';
  if (t === 'internship') return 'Estagio';
  return raw ? raw : 'Nao informado';
}

export function buildDedupKey(url: string, company: string, title: string): string {
  const cleanUrl = url.split('?')[0].split('#')[0].replace(/\/+$/, '').toLowerCase();
  const normCompany = company.toLowerCase().replace(/[^a-z0-9]/g, '');
  const normTitle = title.toLowerCase().replace(/[^a-z0-9]/g, '');
  let hash = 0;
  for (let i = 0; i < cleanUrl.length; i++) {
    hash = (Math.imul(31, hash) + cleanUrl.charCodeAt(i)) | 0;
  }
  return `${normCompany}:${normTitle}|${hash}`;
}

export function parseRemotiveJobs(
  payload: { jobs?: Array<Record<string, unknown>> },
  nowMillis: number,
  companyLookup: Map<string, CompanyProfile>,
): Job[] {
  const arr = Array.isArray(payload.jobs) ? payload.jobs : [];
  const out: Job[] = [];
  for (let i = 0; i < arr.length; i++) {
    const obj = arr[i];
    const title = String(obj.title ?? '').trim();
    const company = String(obj.company_name ?? '').trim();
    const url = String(obj.url ?? '').trim();
    if (!title || !company || !isValidHttpUrl(url)) continue;

    const pubMillis = parseIsoMillis(String(obj.publication_date ?? ''));
    // Aggregator: never fabricate verifiedAtMillis = nowMillis or officialOpenConfirmed = true.
    const verifiedAtMillis = null;
    const freshnessStatus = evaluateFreshness(
      {
        sourceKind: 'AGGREGATOR',
        officialOpenConfirmed: false,
        isExplicitlyClosed: false,
        verifiedAtMillis,
        publishedAtMillis: pubMillis,
        applyUrl: url,
        sourceUrl: url,
      },
      nowMillis,
    );

    const rawLoc = String(obj.candidate_required_location ?? '').trim();
    const eligibleRegions = rawLoc ? rawLoc.split(/[,/;]/).map((s) => s.trim()).filter(Boolean) : [];
    const rawSalary = String(obj.salary ?? '').trim();
    const rawDesc = stripHtml(String(obj.description ?? ''));
    const tags = Array.isArray(obj.tags) ? obj.tags.map((t) => String(t).trim()).filter(Boolean).slice(0, 8) : [];

    out.push({
      id: `remotive_${String(obj.id ?? i)}`,
      title,
      company,
      companySlug: companyLookup.get(company.toLowerCase())?.slug ?? null,
      descriptionSummary: (rawDesc.length > 520 ? `${rawDesc.slice(0, 520)}...` : rawDesc) || 'Descricao detalhada disponivel no link oficial da vaga.',
      requirements: extractRequirements(rawDesc),
      workMode: '100% Remoto',
      contractType: mapContractType(String(obj.job_type ?? '')),
      seniority: inferSeniority(title),
      eligibleRegions,
      eligibilityDisplay: rawLoc || 'Nao informado',
      languageRequirement: inferLanguage(rawDesc, rawLoc),
      timezoneRequirement: inferTimezone(rawDesc, rawLoc),
      skills: tags.length > 0 ? tags : inferTechSkills(`${title} ${rawDesc}`),
      salaryDisplay: rawSalary || 'Nao informado',
      salarySource: rawSalary ? 'Remotive (anuncio original)' : 'Nao informado',
      applyUrl: url,
      sourceName: 'Remotive API (agregador — sem confirmacao oficial)',
      sourceUrl: url,
      additionalSources: [],
      publishedAtMillis: pubMillis,
      verifiedAtMillis,
      officialOpenConfirmed: false,
      freshnessStatus,
      dedupKey: buildDedupKey(url, company, title),
    });
  }
  return out;
}

export function parseHimalayasJobs(
  payload: { jobs?: Array<Record<string, unknown>> },
  nowMillis: number,
  companyLookup: Map<string, CompanyProfile>,
): Job[] {
  const arr = Array.isArray(payload.jobs) ? payload.jobs : [];
  const out: Job[] = [];
  for (let i = 0; i < arr.length; i++) {
    const obj = arr[i];
    const title = String(obj.title ?? '').trim();
    const company = String(obj.companyName ?? '').trim();
    const applyUrl = String(obj.applicationLink ?? '').trim() || String(obj.guid ?? '').trim();
    const sourceUrl = String(obj.guid ?? '').trim() || applyUrl;
    if (!title || !company || !isValidHttpUrl(applyUrl)) continue;

    const pubSec = Number(obj.pubDate ?? 0);
    const pubMillis = Number.isFinite(pubSec) && pubSec > 0 ? pubSec * 1000 : null;
    const verifiedAtMillis = null;
    const freshnessStatus = evaluateFreshness(
      {
        sourceKind: 'AGGREGATOR',
        officialOpenConfirmed: false,
        isExplicitlyClosed: false,
        verifiedAtMillis,
        publishedAtMillis: pubMillis,
        applyUrl,
        sourceUrl,
      },
      nowMillis,
    );

    const eligibleRegions = Array.isArray(obj.locationRestrictions)
      ? obj.locationRestrictions.map((l) => String(l).trim()).filter(Boolean)
      : [];
    const eligibilityDisplay = eligibleRegions.length > 0 ? eligibleRegions.join(', ') : 'Nao informado';
    const minSal = Number(obj.minSalary);
    const maxSal = Number(obj.maxSalary);
    const currency = String(obj.currency ?? 'USD').trim() || 'USD';
    let salaryDisplay = 'Nao informado';
    if (Number.isFinite(minSal) && minSal > 0 && Number.isFinite(maxSal) && maxSal > 0) {
      salaryDisplay = `${currency} ${Math.round(minSal)} - ${Math.round(maxSal)}`;
    } else if (Number.isFinite(minSal) && minSal > 0) {
      salaryDisplay = `${currency} ${Math.round(minSal)}+`;
    }
    const rawDesc = stripHtml(String(obj.description ?? obj.excerpt ?? ''));
    const senArr = Array.isArray(obj.seniority) ? obj.seniority : [];
    const catArr = Array.isArray(obj.categories) ? obj.categories.map((c) => String(c).trim()).filter(Boolean).slice(0, 6) : [];

    out.push({
      id: `himalayas_${i}_${Math.abs(buildDedupKey(applyUrl, company, title).length)}`,
      title,
      company,
      companySlug: companyLookup.get(company.toLowerCase())?.slug ?? null,
      descriptionSummary: (rawDesc.length > 520 ? `${rawDesc.slice(0, 520)}...` : rawDesc) || 'Descricao detalhada disponivel no link oficial da vaga.',
      requirements: extractRequirements(rawDesc),
      workMode: '100% Remoto',
      contractType: mapContractType(String(obj.employmentType ?? '')),
      seniority: senArr[0] ? String(senArr[0]).trim() : inferSeniority(title),
      eligibleRegions,
      eligibilityDisplay,
      languageRequirement: inferLanguage(rawDesc, eligibilityDisplay),
      timezoneRequirement: inferTimezone(rawDesc, eligibilityDisplay),
      skills: Array.from(new Set([...catArr, ...inferTechSkills(`${title} ${rawDesc}`)])).slice(0, 8),
      salaryDisplay,
      salarySource: salaryDisplay === 'Nao informado' ? 'Nao informado' : 'Himalayas (anuncio original)',
      applyUrl,
      sourceName: 'Himalayas API (agregador — sem confirmacao oficial)',
      sourceUrl,
      additionalSources: [],
      publishedAtMillis: pubMillis,
      verifiedAtMillis,
      officialOpenConfirmed: false,
      freshnessStatus,
      dedupKey: buildDedupKey(applyUrl, company, title),
    });
  }
  return out;
}

export function parseJobicyJobs(
  payload: { jobs?: Array<Record<string, unknown>> },
  nowMillis: number,
  companyLookup: Map<string, CompanyProfile>,
): Job[] {
  const arr = Array.isArray(payload.jobs) ? payload.jobs : [];
  const out: Job[] = [];

  for (let i = 0; i < arr.length; i++) {
    const obj = arr[i];
    const title = String(obj.jobTitle ?? '').trim();
    const company = String(obj.companyName ?? '').trim();
    const url = String(obj.url ?? '').trim();
    if (!title || !company || !isValidHttpUrl(url)) continue;

    const publishedAtMillis = parseIsoMillis(String(obj.pubDate ?? ''));
    const expiresAtMillis = parseIsoMillis(String(obj.expiryDate ?? ''));
    const eligibleRegion = String(obj.jobGeo ?? '').trim();
    const rawDescription = stripHtml(String(obj.jobDescription ?? obj.jobExcerpt ?? ''));
    const jobTypes = Array.isArray(obj.jobTypeSlugs)
      ? obj.jobTypeSlugs
      : Array.isArray(obj.jobType)
        ? obj.jobType
        : [];
    const industries = Array.isArray(obj.jobIndustry)
      ? obj.jobIndustry.map((value) => String(value).trim()).filter(Boolean)
      : [];
    const salaryMin = Number(obj.salaryMin);
    const salaryMax = Number(obj.salaryMax);
    const currency = String(obj.salaryCurrency ?? 'USD').trim() || 'USD';
    const salaryPeriod = String(obj.salaryPeriod ?? '').trim();
    let salaryDisplay = 'Nao informado';
    if (Number.isFinite(salaryMin) && salaryMin > 0 && Number.isFinite(salaryMax) && salaryMax > 0) {
      salaryDisplay = `${currency} ${Math.round(salaryMin)} - ${Math.round(salaryMax)}${salaryPeriod ? ` / ${salaryPeriod}` : ''}`;
    } else if (Number.isFinite(salaryMin) && salaryMin > 0) {
      salaryDisplay = `${currency} ${Math.round(salaryMin)}+${salaryPeriod ? ` / ${salaryPeriod}` : ''}`;
    }

    const freshnessStatus = evaluateFreshness(
      {
        sourceKind: 'AGGREGATOR',
        officialOpenConfirmed: false,
        isExplicitlyClosed: false,
        verifiedAtMillis: null,
        publishedAtMillis,
        expiresAtMillis,
        applyUrl: url,
        sourceUrl: url,
      },
      nowMillis,
    );

    out.push({
      id: `jobicy_${String(obj.id ?? i)}`,
      title,
      company,
      companySlug: companyLookup.get(company.toLowerCase())?.slug ?? null,
      descriptionSummary:
        (rawDescription.length > 520 ? `${rawDescription.slice(0, 520)}...` : rawDescription) ||
        'Descricao detalhada disponivel no link da fonte.',
      requirements: extractRequirements(rawDescription),
      workMode: 'Remoto (conforme anuncio)',
      contractType: mapContractType(String(jobTypes[0] ?? '')),
      seniority: String(obj.jobLevel ?? '').trim() || inferSeniority(title),
      eligibleRegions: eligibleRegion ? [eligibleRegion] : [],
      eligibilityDisplay: eligibleRegion || 'Nao informado',
      languageRequirement: inferLanguage(rawDescription, eligibleRegion),
      timezoneRequirement: inferTimezone(rawDescription, eligibleRegion),
      skills: industries,
      salaryDisplay,
      salarySource: salaryDisplay === 'Nao informado' ? 'Nao informado' : 'Jobicy (anuncio original)',
      applyUrl: url,
      sourceName: 'Jobicy API (agregador - sem confirmacao oficial)',
      sourceUrl: url,
      additionalSources: [],
      publishedAtMillis,
      verifiedAtMillis: null,
      expiresAtMillis,
      officialOpenConfirmed: false,
      freshnessStatus,
      dedupKey: buildDedupKey(url, company, title),
    });
  }

  return out;
}

export function parseRemoteOkJobs(
  payload: Array<Record<string, unknown>>,
  nowMillis: number,
  companyLookup: Map<string, CompanyProfile>,
): Job[] {
  const out: Job[] = [];

  for (const obj of payload) {
    const title = String(obj.position ?? '').trim();
    const company = String(obj.company ?? '').trim();
    const url = String(obj.url ?? obj.apply_url ?? '').trim();
    if (!title || !company || !isValidHttpUrl(url)) continue;

    const location = String(obj.location ?? '').trim();
    const eligibleRegions = location
      ? location.split(/[,/;]/).map((region) => region.trim()).filter(Boolean)
      : [];
    const publishedAtMillis = parseIsoMillis(String(obj.date ?? ''));
    const description = stripHtml(String(obj.description ?? ''));
    const tags = Array.isArray(obj.tags)
      ? obj.tags.map((tag) => String(tag).trim()).filter(Boolean).slice(0, 8)
      : [];
    const salaryMin = Number(obj.salary_min);
    const salaryMax = Number(obj.salary_max);
    let salaryDisplay = 'Nao informado';
    if (Number.isFinite(salaryMin) && salaryMin > 0 && Number.isFinite(salaryMax) && salaryMax > 0) {
      salaryDisplay = `${Math.round(salaryMin)} - ${Math.round(salaryMax)}`;
    } else if (Number.isFinite(salaryMin) && salaryMin > 0) {
      salaryDisplay = `${Math.round(salaryMin)}+`;
    }

    const freshnessStatus = evaluateFreshness(
      {
        sourceKind: 'AGGREGATOR',
        officialOpenConfirmed: false,
        isExplicitlyClosed: false,
        verifiedAtMillis: null,
        publishedAtMillis,
        applyUrl: url,
        sourceUrl: url,
      },
      nowMillis,
    );

    out.push({
      id: `remoteok_${String(obj.id ?? buildDedupKey(url, company, title))}`,
      title,
      company,
      companySlug: companyLookup.get(company.toLowerCase())?.slug ?? null,
      descriptionSummary:
        (description.length > 520 ? `${description.slice(0, 520)}...` : description) ||
        'Descricao detalhada disponivel no link da fonte.',
      requirements: extractRequirements(description),
      workMode: 'Remoto (conforme anuncio)',
      contractType: 'Nao informado',
      seniority: inferSeniority(title),
      eligibleRegions,
      eligibilityDisplay: location || 'Nao informado',
      languageRequirement: inferLanguage(description, location),
      timezoneRequirement: inferTimezone(description, location),
      skills: tags.length > 0 ? tags : inferTechSkills(`${title} ${description}`),
      salaryDisplay,
      salarySource: salaryDisplay === 'Nao informado' ? 'Nao informado' : 'Remote OK (anuncio original)',
      applyUrl: url,
      sourceName: 'Remote OK API (agregador - sem confirmacao oficial)',
      sourceUrl: url,
      additionalSources: [],
      publishedAtMillis,
      verifiedAtMillis: null,
      officialOpenConfirmed: false,
      freshnessStatus,
      dedupKey: buildDedupKey(url, company, title),
    });
  }

  return out;
}

export function parseGreenhouseBoardJobs(
  payload: { jobs?: Array<Record<string, unknown>> },
  sourceName: string,
  sourceUrl: string,
  nowMillis: number,
  companyLookup: Map<string, CompanyProfile>,
  defaultCompanyName = sourceName,
): Job[] {
  const arr = Array.isArray(payload.jobs) ? payload.jobs : [];
  const companyName = defaultCompanyName.replace(/\(ATS oficial\)/i, '').trim() || 'Empresa (Greenhouse)';
  const out: Job[] = [];

  for (let i = 0; i < arr.length; i++) {
    const obj = arr[i];
    const title = String(obj.title ?? '').trim();
    const applyUrl = String(obj.absolute_url ?? '').trim();
    if (!title || !isValidHttpUrl(applyUrl) || !isValidHttpUrl(sourceUrl)) continue;

    const updatedAtMillis =
      parseIsoMillis(obj.updated_at ? String(obj.updated_at) : null) ??
      parseIsoMillis(obj.first_published ? String(obj.first_published) : null);
    const expiresAtMillis = parseIsoMillis(obj.expires_at ? String(obj.expires_at) : null);
    const isClosed = Boolean(obj.is_closed);

    const freshnessStatus = evaluateFreshness(
      {
        sourceKind: 'OFFICIAL_ATS',
        officialOpenConfirmed: !isClosed,
        isExplicitlyClosed: isClosed,
        verifiedAtMillis: nowMillis,
        publishedAtMillis: updatedAtMillis,
        expiresAtMillis,
        applyUrl,
        sourceUrl,
      },
      nowMillis,
    );

    const locObj = obj.location as Record<string, unknown> | undefined;
    const locName = String(locObj?.name ?? '').trim();
    const rawDesc = stripHtml(String(obj.content ?? ''));

    out.push({
      id: `gh_${String(obj.id ?? i)}`,
      title,
      company: companyName,
      companySlug: companyLookup.get(companyName.toLowerCase())?.slug ?? null,
      descriptionSummary:
        (rawDesc.length > 520 ? `${rawDesc.slice(0, 520)}...` : rawDesc) ||
        'Descricao disponivel na pagina oficial da vaga.',
      requirements: extractRequirements(rawDesc),
      workMode: locName.toLowerCase().includes('remote') || locName.toLowerCase().includes('remoto') ? '100% Remoto' : 'Nao informado',
      contractType: 'Nao informado',
      seniority: inferSeniority(title),
      eligibleRegions: locName ? locName.split(/[,/;]/).map((s) => s.trim()).filter(Boolean) : [],
      eligibilityDisplay: locName || 'Nao informado',
      languageRequirement: inferLanguage(rawDesc, locName),
      timezoneRequirement: inferTimezone(rawDesc, locName),
      skills: inferTechSkills(`${title} ${rawDesc}`),
      salaryDisplay: 'Nao informado',
      salarySource: 'Nao informado',
      applyUrl,
      sourceName: `${sourceName} (Greenhouse ATS oficial)`,
      sourceUrl,
      additionalSources: [],
      publishedAtMillis: updatedAtMillis,
      verifiedAtMillis: nowMillis,
      expiresAtMillis,
      officialOpenConfirmed: !isClosed,
      freshnessStatus,
      dedupKey: buildDedupKey(applyUrl, companyName, title),
    });
  }
  return out;
}

export function parseLeverPostingsJobs(
  payload: Array<Record<string, unknown>>,
  sourceName: string,
  sourceUrl: string,
  nowMillis: number,
  companyLookup: Map<string, CompanyProfile>,
  defaultCompanyName = sourceName,
): Job[] {
  const arr = Array.isArray(payload) ? payload : [];
  const companyName = defaultCompanyName.replace(/\(ATS oficial\)/i, '').trim() || 'Empresa (Lever)';
  const out: Job[] = [];

  for (let i = 0; i < arr.length; i++) {
    const obj = arr[i];
    const title = String(obj.text ?? '').trim();
    const applyUrl = String(obj.applyUrl ?? '').trim() || String(obj.hostedUrl ?? '').trim();
    const officialPostingUrl = String(obj.hostedUrl ?? '').trim() || sourceUrl;
    if (!title || !isValidHttpUrl(applyUrl) || !isValidHttpUrl(officialPostingUrl)) continue;

    const createdAtRaw = Number(obj.createdAt ?? 0);
    const createdAtMillis = Number.isFinite(createdAtRaw) && createdAtRaw > 0 ? createdAtRaw : null;
    const expiresAtNum = Number(obj.expiresAt ?? 0);
    const expiresAtMillis =
      Number.isFinite(expiresAtNum) && expiresAtNum > 0
        ? expiresAtNum
        : parseIsoMillis(obj.expires_at ? String(obj.expires_at) : null);
    const stateStr = String(obj.state ?? '').trim().toLowerCase();
    const isClosed = stateStr === 'closed' || stateStr === 'archived';

    const freshnessStatus = evaluateFreshness(
      {
        sourceKind: 'OFFICIAL_ATS',
        officialOpenConfirmed: !isClosed,
        isExplicitlyClosed: isClosed,
        verifiedAtMillis: nowMillis,
        publishedAtMillis: createdAtMillis,
        expiresAtMillis,
        applyUrl,
        sourceUrl: officialPostingUrl,
      },
      nowMillis,
    );

    const categories = obj.categories as Record<string, unknown> | undefined;
    const locName = String(categories?.location ?? '').trim();
    const commitment = String(categories?.commitment ?? '').trim();
    const workplaceType = String(obj.workplaceType ?? '').trim().toLowerCase();
    const rawDesc = String(obj.descriptionPlain ?? '').trim() || stripHtml(String(obj.description ?? ''));

    out.push({
      id: `lever_${String(obj.id ?? i)}`,
      title,
      company: companyName,
      companySlug: companyLookup.get(companyName.toLowerCase())?.slug ?? null,
      descriptionSummary:
        (rawDesc.length > 520 ? `${rawDesc.slice(0, 520)}...` : rawDesc) ||
        'Descricao disponivel na pagina oficial da vaga.',
      requirements: extractRequirements(rawDesc),
      workMode:
        workplaceType === 'remote' || locName.toLowerCase().includes('remote')
          ? '100% Remoto'
          : workplaceType === 'hybrid'
            ? 'Hibrido'
            : 'Nao informado',
      contractType: mapContractType(commitment),
      seniority: inferSeniority(title),
      eligibleRegions: locName ? locName.split(/[,/;]/).map((s) => s.trim()).filter(Boolean) : [],
      eligibilityDisplay: locName || 'Nao informado',
      languageRequirement: inferLanguage(rawDesc, locName),
      timezoneRequirement: inferTimezone(rawDesc, locName),
      skills: inferTechSkills(`${title} ${rawDesc}`),
      salaryDisplay: 'Nao informado',
      salarySource: 'Nao informado',
      applyUrl,
      sourceName: `${sourceName} (Lever ATS oficial)`,
      sourceUrl: officialPostingUrl,
      additionalSources: [],
      publishedAtMillis: createdAtMillis,
      verifiedAtMillis: nowMillis,
      expiresAtMillis,
      officialOpenConfirmed: !isClosed,
      freshnessStatus,
      dedupKey: buildDedupKey(applyUrl, companyName, title),
    });
  }
  return out;
}

export function parseSupabaseCatalogJobs(
  rows: Array<Record<string, unknown>>,
  nowMillis: number,
  companyLookup: Map<string, CompanyProfile>,
): Job[] {
  const out: Job[] = [];
  for (const row of rows) {
    const title = String(row.title ?? '').trim();
    const company = String(row.company ?? '').trim();
    const applyUrl = String(row.apply_url ?? '').trim();
    const sourceUrl = String(row.source_url ?? '').trim();
    if (!title || !company) continue;

    const officialOpenConfirmed = Boolean(row.official_open_confirmed);
    const isExplicitlyClosed = Boolean(row.is_explicitly_closed);
    const verifiedAtMillis = parseIsoMillis(row.verified_at ? String(row.verified_at) : null);
    const publishedAtMillis = parseIsoMillis(row.published_at ? String(row.published_at) : null);
    const expiresAtMillis = parseIsoMillis(row.expires_at ? String(row.expires_at) : null);

    const freshnessStatus = evaluateFreshness(
      {
        sourceKind: officialOpenConfirmed ? 'OFFICIAL_ATS' : 'AGGREGATOR',
        officialOpenConfirmed,
        isExplicitlyClosed,
        verifiedAtMillis,
        publishedAtMillis,
        expiresAtMillis,
        applyUrl,
        sourceUrl,
      },
      nowMillis,
    );

    out.push({
      id: String(row.id ?? ''),
      title,
      company,
      companySlug: (row.company_slug ? String(row.company_slug) : null) ?? companyLookup.get(company.toLowerCase())?.slug ?? null,
      descriptionSummary: String(row.description_summary ?? '') || 'Nao informado',
      requirements: Array.isArray(row.requirements) ? row.requirements.map(String) : [],
      workMode: String(row.work_mode ?? '') || '100% Remoto',
      contractType: String(row.contract_type ?? '') || 'Nao informado',
      seniority: String(row.seniority ?? '') || 'Nao informado',
      eligibleRegions: Array.isArray(row.eligible_regions) ? row.eligible_regions.map(String) : [],
      eligibilityDisplay: String(row.eligibility_display ?? '') || 'Nao informado',
      languageRequirement: String(row.language_requirement ?? '') || 'Nao informado',
      timezoneRequirement: String(row.timezone_requirement ?? '') || 'Nao informado',
      skills: Array.isArray(row.skills) ? row.skills.map(String) : [],
      salaryDisplay: String(row.salary_display ?? '') || 'Nao informado',
      salarySource: String(row.salary_source ?? '') || 'Nao informado',
      applyUrl,
      sourceName: String(row.source_name ?? '') || 'Catalogo oficial',
      sourceUrl,
      additionalSources: Array.isArray(row.additional_sources) ? row.additional_sources.map(String) : [],
      publishedAtMillis,
      verifiedAtMillis,
      expiresAtMillis,
      officialOpenConfirmed,
      freshnessStatus,
      dedupKey: String(row.dedup_key ?? '') || buildDedupKey(applyUrl, company, title),
    });
  }
  return out;
}

export function deduplicateJobs(jobs: Job[]): Job[] {
  const byKey = new Map<string, Job>();
  for (const job of jobs) {
    const key = job.dedupKey || `${job.company.toLowerCase()}|${job.title.toLowerCase()}`;
    const existing = byKey.get(key);
    if (!existing) {
      byKey.set(key, job);
    } else {
      const merged = Array.from(new Set([...existing.additionalSources, existing.sourceName, job.sourceName]));
      const preferred = existing.freshnessStatus === 'ACTIVE_CONFIRMED' ? existing : job;
      byKey.set(key, {
        ...preferred,
        additionalSources: merged.filter((s) => s !== preferred.sourceName),
      });
    }
  }
  return Array.from(byKey.values());
}
