import {
  deduplicateJobs,
  isValidHttpUrl,
  parseGreenhouseBoardJobs,
  parseHimalayasJobs,
  parseLeverPostingsJobs,
  parseRemotiveJobs,
  parseSupabaseCatalogJobs,
} from '../domain/jobFreshness.ts';
import type { CompanyProfile, Job, JobBoard } from '../domain/types.ts';
import { fetchCatalogJobsRows, fetchOfficialSourcesRows } from './supabaseClient.ts';

export interface CatalogAssets {
  companies: CompanyProfile[];
  jobBoards: JobBoard[];
  attribution: string;
}

let cachedAssets: CatalogAssets | null = null;

export async function loadCatalogAssets(): Promise<CatalogAssets> {
  if (cachedAssets) return cachedAssets;

  const [companiesRes, boardsRes, attrRes] = await Promise.all([
    fetch('/data/companies.json'),
    fetch('/data/job_boards.json'),
    fetch('/data/ATTRIBUTION.txt'),
  ]);

  const companies = companiesRes.ok ? ((await companiesRes.json()) as CompanyProfile[]) : [];
  const jobBoards = boardsRes.ok ? ((await boardsRes.json()) as JobBoard[]) : [];
  const attribution = attrRes.ok ? await attrRes.text() : '';

  cachedAssets = { companies, jobBoards, attribution };
  return cachedAssets;
}

export interface LiveJobsLoadResult {
  jobs: Job[];
  warnings: string[];
}

async function fetchRegisteredOfficialAtsJobs(
  now: number,
  companyLookup: Map<string, CompanyProfile>,
): Promise<{ jobs: Job[]; deactivatedSourceUrls: string[] }> {
  const sources = await fetchOfficialSourcesRows();
  if (sources.length === 0) return { jobs: [], deactivatedSourceUrls: [] };

  const collected: Job[] = [];
  const deactivatedSourceUrls: string[] = [];

  for (const src of sources) {
    const url = String(src.url ?? '').trim();
    const name = String(src.name ?? 'ATS Oficial').trim() || 'ATS Oficial';
    const method = String(src.allowed_collection_method ?? 'api').trim().toLowerCase();
    if (!isValidHttpUrl(url) || (method !== 'api' && method !== 'feed')) continue;

    const lower = url.toLowerCase();
    const isGreenhouse = lower.includes('boards-api.greenhouse.io') && lower.includes('/jobs');
    const isLever = lower.includes('api.lever.co') && lower.includes('/v0/postings/');
    if (!isGreenhouse && !isLever) continue;

    try {
      const res = await fetch(url, { headers: { Accept: 'application/json' } });
      if (res.status === 404 || res.status === 410) {
        deactivatedSourceUrls.push(url);
        continue;
      }
      if (!res.ok) continue;
      const json = (await res.json()) as unknown;
      if (isGreenhouse && json && typeof json === 'object' && !Array.isArray(json)) {
        collected.push(
          ...parseGreenhouseBoardJobs(
            json as { jobs?: Array<Record<string, unknown>> },
            name,
            url,
            now,
            companyLookup,
          ),
        );
      } else if (isLever && Array.isArray(json)) {
        collected.push(
          ...parseLeverPostingsJobs(
            json as Array<Record<string, unknown>>,
            name,
            url,
            now,
            companyLookup,
          ),
        );
      }
    } catch {
      // Falha transitoria de rede nao fabrica vagas
    }
  }

  return { jobs: collected, deactivatedSourceUrls };
}

export async function fetchAllLiveJobs(companies: CompanyProfile[]): Promise<LiveJobsLoadResult> {
  const companyLookup = new Map<string, CompanyProfile>();
  for (const c of companies) {
    companyLookup.set(c.name.toLowerCase(), c);
  }
  const now = Date.now();
  const warnings: string[] = [];

  const [catalogResult, officialResult, remotiveResult, himalayasResult] = await Promise.allSettled([
    fetchCatalogJobsRows(),
    fetchRegisteredOfficialAtsJobs(now, companyLookup),
    fetch('https://remotive.com/api/remote-jobs?limit=60').then(async (res) => {
      if (!res.ok) throw new Error(`Remotive HTTP ${res.status}`);
      return (await res.json()) as { jobs?: Array<Record<string, unknown>> };
    }),
    fetch('https://himalayas.app/jobs/api?limit=40').then(async (res) => {
      if (!res.ok) throw new Error(`Himalayas HTTP ${res.status}`);
      return (await res.json()) as { jobs?: Array<Record<string, unknown>> };
    }),
  ]);

  const collected: Job[] = [];
  const deactivatedUrls = officialResult.status === 'fulfilled' ? officialResult.value.deactivatedSourceUrls : [];

  if (officialResult.status === 'fulfilled' && officialResult.value.jobs.length > 0) {
    collected.push(...officialResult.value.jobs);
  }

  if (catalogResult.status === 'fulfilled' && catalogResult.value.length > 0) {
    const parsedCatalog = parseSupabaseCatalogJobs(catalogResult.value, now, companyLookup).map((job) => {
      const dead = deactivatedUrls.some(
        (deadUrl) =>
          job.sourceUrl.toLowerCase() === deadUrl.toLowerCase() ||
          job.sourceUrl.toLowerCase().startsWith(deadUrl.split('?')[0].toLowerCase()),
      );
      return dead ? { ...job, officialOpenConfirmed: false, freshnessStatus: 'CLOSED' as const } : job;
    });
    collected.push(...parsedCatalog);
  }

  if (remotiveResult.status === 'fulfilled') {
    collected.push(...parseRemotiveJobs(remotiveResult.value, now, companyLookup));
  } else {
    warnings.push('Falha ao consultar Remotive API.');
  }
  if (himalayasResult.status === 'fulfilled') {
    collected.push(...parseHimalayasJobs(himalayasResult.value, now, companyLookup));
  } else {
    warnings.push('Falha ao consultar Himalayas API.');
  }

  if (collected.length === 0 && warnings.length >= 2) {
    throw new Error('Nao foi possivel consultar as fontes de vagas no momento. Verifique sua conexao.');
  }

  return {
    jobs: deduplicateJobs(collected),
    warnings,
  };
}
