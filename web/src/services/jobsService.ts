import {
  deduplicateJobs,
  parseHimalayasJobs,
  parseRemotiveJobs,
  parseSupabaseCatalogJobs,
} from '../domain/jobFreshness.ts';
import type { CompanyProfile, Job, JobBoard } from '../domain/types.ts';
import { fetchCatalogJobsRows } from './supabaseClient.ts';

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

export async function fetchAllLiveJobs(companies: CompanyProfile[]): Promise<LiveJobsLoadResult> {
  const companyLookup = new Map<string, CompanyProfile>();
  for (const c of companies) {
    companyLookup.set(c.name.toLowerCase(), c);
  }
  const now = Date.now();
  const warnings: string[] = [];

  const [catalogResult, remotiveResult, himalayasResult] = await Promise.allSettled([
    fetchCatalogJobsRows(),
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

  if (catalogResult.status === 'fulfilled' && catalogResult.value.length > 0) {
    collected.push(...parseSupabaseCatalogJobs(catalogResult.value, now, companyLookup));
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
