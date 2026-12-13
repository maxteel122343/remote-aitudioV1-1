import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import {
  evaluateFreshness,
  isValidHttpUrl,
  parseGreenhouseBoardJobs,
  parseLeverPostingsJobs,
  parseJobicyJobs,
  parseRemotiveJobs,
  parseHimalayasJobs,
  parseRemoteOkJobs,
  parseSupabaseCatalogJobs,
  deduplicateJobs,
} from './jobFreshness.ts';
import { evaluateEligibility, filterAndSortJobs } from './matchingEngine.ts';
import {
  buildResumeDocxBytes,
  buildResumePdfBytes,
  MAX_RESUME_BYTES,
  validateResumeUpload,
} from './resumeFormats.ts';
import { createDefaultFilters, createDefaultProfile } from './types.ts';

const NOW = Date.parse('2026-12-10T12:00:00Z');
const DAY_MS = 24 * 60 * 60 * 1000;

describe('Web Job Freshness & Official Verification Rules', () => {
  it('marks jobs missing verifiedAtMillis or older than 7 days as UNCONFIRMED', () => {
    assert.equal(
      evaluateFreshness(
        {
          sourceKind: 'OFFICIAL_ATS',
          officialOpenConfirmed: true,
          isExplicitlyClosed: false,
          verifiedAtMillis: null,
          publishedAtMillis: NOW - DAY_MS,
          applyUrl: 'https://boards.greenhouse.io/acme/jobs/1',
          sourceUrl: 'https://boards.greenhouse.io/acme/jobs/1',
        },
        NOW,
      ),
      'UNCONFIRMED',
    );

    assert.equal(
      evaluateFreshness(
        {
          sourceKind: 'OFFICIAL_ATS',
          officialOpenConfirmed: true,
          isExplicitlyClosed: false,
          verifiedAtMillis: NOW - 8 * DAY_MS,
          publishedAtMillis: NOW - 8 * DAY_MS,
          applyUrl: 'https://boards.greenhouse.io/acme/jobs/1',
          sourceUrl: 'https://boards.greenhouse.io/acme/jobs/1',
        },
        NOW,
      ),
      'UNCONFIRMED',
    );
  });

  it('rejects invalid URLs and never marks aggregators ACTIVE_CONFIRMED', () => {
    assert.equal(isValidHttpUrl('javascript:alert(1)'), false);
    assert.equal(isValidHttpUrl('https://localhost/job'), false);
    assert.equal(isValidHttpUrl('https://careers.acme.com/jobs/1'), true);

    assert.equal(
      evaluateFreshness(
        {
          sourceKind: 'AGGREGATOR',
          officialOpenConfirmed: false,
          isExplicitlyClosed: false,
          verifiedAtMillis: NOW,
          publishedAtMillis: NOW,
          applyUrl: 'https://remotive.com/remote-jobs/1',
          sourceUrl: 'https://remotive.com/remote-jobs/1',
        },
        NOW,
      ),
      'UNCONFIRMED',
    );
  });

  it('parses Remotive and Himalayas without fabricating verifiedAtMillis', () => {
    const rem = parseRemotiveJobs(
      {
        jobs: [
          {
            id: 10,
            title: 'React Developer',
            company_name: 'RemoteCorp',
            url: 'https://remotive.com/remote-jobs/10',
            publication_date: '2026-12-10T10:00:00Z',
            candidate_required_location: 'Worldwide',
          },
        ],
      },
      NOW,
      new Map(),
    );
    assert.equal(rem.length, 1);
    assert.equal(rem[0].verifiedAtMillis, null);
    assert.equal(rem[0].freshnessStatus, 'UNCONFIRMED');

    const him = parseHimalayasJobs(
      {
        jobs: [
          {
            title: 'Fullstack TS',
            companyName: 'LatamCo',
            applicationLink: 'https://himalayas.app/jobs/ts',
            pubDate: Math.floor((NOW - DAY_MS) / 1000),
            locationRestrictions: ['Brazil'],
          },
        ],
      },
      NOW,
      new Map(),
    );
    assert.equal(him.length, 1);
    assert.equal(him[0].verifiedAtMillis, null);
    assert.equal(him[0].freshnessStatus, 'UNCONFIRMED');
  });

  it('marks official ATS Supabase catalog rows <= 7 days as ACTIVE_CONFIRMED and expired rows as CLOSED', () => {
    const rows = parseSupabaseCatalogJobs(
      [
        {
          id: 'ats_1',
          title: 'Staff Frontend Engineer',
          company: 'VerifiedCo',
          apply_url: 'https://boards.greenhouse.io/verified/jobs/1',
          source_url: 'https://boards.greenhouse.io/verified/jobs/1',
          official_open_confirmed: true,
          is_explicitly_closed: false,
          verified_at: new Date(NOW - 2 * DAY_MS).toISOString(),
          published_at: new Date(NOW - 3 * DAY_MS).toISOString(),
          expires_at: new Date(NOW + 10 * DAY_MS).toISOString(),
          eligibility_display: 'LATAM',
          eligible_regions: ['Brazil', 'LATAM'],
        },
        {
          id: 'ats_expired',
          title: 'Expired Role',
          company: 'VerifiedCo',
          apply_url: 'https://boards.greenhouse.io/verified/jobs/2',
          source_url: 'https://boards.greenhouse.io/verified/jobs/2',
          official_open_confirmed: true,
          is_explicitly_closed: false,
          verified_at: new Date(NOW - DAY_MS).toISOString(),
          published_at: new Date(NOW - 3 * DAY_MS).toISOString(),
          expires_at: new Date(NOW - 1000).toISOString(),
        },
      ],
      NOW,
      new Map(),
    );
    assert.equal(rows[0].freshnessStatus, 'ACTIVE_CONFIRMED');
    assert.equal(rows[1].freshnessStatus, 'CLOSED');
  });

  it('parses Greenhouse and Lever official ATS feeds with expiration and source tracking', () => {
    const gh = parseGreenhouseBoardJobs(
      {
        jobs: [
          {
            id: 77,
            title: 'Senior TypeScript Engineer',
            absolute_url: 'https://boards.greenhouse.io/acme/jobs/77',
            updated_at: '2026-12-09T10:00:00Z',
            expires_at: new Date(NOW + 5 * DAY_MS).toISOString(),
            location: { name: 'Remote - LATAM' },
            content: '<p>TypeScript and React role</p>',
          },
          {
            id: 78,
            title: 'Expired GH Role',
            absolute_url: 'https://boards.greenhouse.io/acme/jobs/78',
            updated_at: '2026-12-01T10:00:00Z',
            expires_at: new Date(NOW - DAY_MS).toISOString(),
            location: { name: 'Remote' },
          },
        ],
      },
      'Acme',
      'https://boards-api.greenhouse.io/v1/boards/acme/jobs?content=true',
      NOW,
      new Map(),
    );
    assert.equal(gh.length, 2);
    assert.equal(gh[0].freshnessStatus, 'ACTIVE_CONFIRMED');
    assert.equal(gh[0].sourceUrl, 'https://boards-api.greenhouse.io/v1/boards/acme/jobs?content=true');
    assert.equal(gh[1].freshnessStatus, 'CLOSED');

    const lever = parseLeverPostingsJobs(
      [
        {
          id: 'lev-1',
          text: 'Backend Engineer',
          hostedUrl: 'https://jobs.lever.co/globex/lev-1',
          applyUrl: 'https://jobs.lever.co/globex/lev-1/apply',
          createdAt: NOW - DAY_MS,
          workplaceType: 'remote',
          categories: { location: 'Brazil', commitment: 'full-time' },
          descriptionPlain: 'Go and PostgreSQL role',
        },
      ],
      'Globex',
      'https://api.lever.co/v0/postings/globex?mode=json',
      NOW,
      new Map(),
    );
    assert.equal(lever.length, 1);
    assert.equal(lever[0].freshnessStatus, 'ACTIVE_CONFIRMED');
    assert.match(lever[0].sourceName, /Lever ATS oficial/);
  });

  it('parses Jobicy listings, preserves attribution, and marks expired listings closed', () => {
    const jobs = parseJobicyJobs(
      {
        jobs: [
          {
            id: 501,
            jobTitle: 'Senior React Engineer',
            companyName: 'LatamCo',
            url: 'https://jobicy.com/jobs/501',
            jobGeo: 'Brazil',
            jobIndustry: ['Engineering'],
            jobTypeSlugs: ['full-time'],
            jobLevel: 'Senior',
            jobDescription: '<p>Build React and TypeScript products.</p>',
            pubDate: new Date(NOW - DAY_MS).toISOString(),
            expiryDate: new Date(NOW + 7 * DAY_MS).toISOString(),
            salaryMin: 100000,
            salaryMax: 120000,
            salaryCurrency: 'USD',
            salaryPeriod: 'yearly',
          },
          {
            id: 502,
            jobTitle: 'Expired Engineer',
            companyName: 'LatamCo',
            url: 'https://jobicy.com/jobs/502',
            expiryDate: new Date(NOW - DAY_MS).toISOString(),
          },
        ],
      },
      NOW,
      new Map(),
    );

    assert.equal(jobs.length, 2);
    assert.equal(jobs[0].freshnessStatus, 'UNCONFIRMED');
    assert.equal(jobs[0].sourceUrl, 'https://jobicy.com/jobs/501');
    assert.equal(jobs[0].contractType, 'Tempo integral');
    assert.equal(jobs[0].salaryDisplay, 'USD 100000 - 120000 / yearly');
    assert.equal(jobs[1].freshnessStatus, 'CLOSED');
  });

  it('parses Remote OK listings while skipping the API attribution metadata row', () => {
    const jobs = parseRemoteOkJobs(
      [
        { legal: 'Please credit Remote OK.' },
        {
          id: 'remote-123',
          position: 'Remote React Engineer',
          company: 'RemoteCo',
          url: 'https://remoteok.com/remote-jobs/remote-react-engineer-remote-co-123',
          location: 'US Only',
          tags: ['react', 'typescript'],
          description: '<p>Build React applications.</p>',
          date: '2026-12-09T10:00:00Z',
          salary_min: 100000,
          salary_max: 120000,
        },
      ],
      NOW,
      new Map(),
    );

    assert.equal(jobs.length, 1);
    assert.equal(jobs[0].freshnessStatus, 'UNCONFIRMED');
    assert.equal(jobs[0].sourceName, 'Remote OK API (agregador - sem confirmacao oficial)');
    assert.equal(jobs[0].eligibilityDisplay, 'US Only');
    assert.equal(jobs[0].sourceUrl, jobs[0].applyUrl);
  });
});

describe('Web Matching Engine & Resume Export', () => {
  it('hides UNCONFIRMED by default and preserves unknown fields', () => {
    const profile = createDefaultProfile();
    const jobs = parseSupabaseCatalogJobs(
      [
        {
          id: '1',
          title: 'TypeScript Engineer',
          company: 'A',
          apply_url: 'https://boards.greenhouse.io/a/jobs/1',
          source_url: 'https://boards.greenhouse.io/a/jobs/1',
          official_open_confirmed: true,
          verified_at: new Date(NOW).toISOString(),
          eligibility_display: 'Nao informado',
          eligible_regions: [],
        },
        {
          id: '2',
          title: 'Unconfirmed Engineer',
          company: 'B',
          apply_url: 'https://remotive.com/jobs/2',
          source_url: 'https://remotive.com/jobs/2',
          official_open_confirmed: false,
          verified_at: null,
        },
      ],
      NOW,
      new Map(),
    );

    const def = filterAndSortJobs(
      jobs,
      { ...createDefaultFilters(), eligibleCountry: 'Brasil' },
      profile,
      {},
    );
    assert.equal(def.length, 1);
    assert.equal(def[0].job.id, '1');
    assert.equal(evaluateEligibility(def[0].job, profile), 'NOT_INFORMED');

    const deduped = deduplicateJobs(jobs);
    assert.equal(deduped.length, 2);
  });

  it('validates upload format/size and builds valid PDF & DOCX bytes', () => {
    assert.equal(validateResumeUpload('cv.exe', 'application/octet-stream', 500).state, 'INVALID_FORMAT');
    assert.equal(validateResumeUpload('cv.pdf', 'application/pdf', MAX_RESUME_BYTES + 1).state, 'INVALID_FORMAT');
    assert.equal(validateResumeUpload('cv.docx', '', 2048).valid, true);

    const sections = {
      fullName: 'Maria Souza',
      headline: 'Senior React Developer',
      contactInfo: 'Brasil',
      summary: 'Experiencia com TypeScript e React.',
      experience: 'Tech Lead na Empresa X',
      skills: 'TypeScript, React, SQL',
      education: 'Ciencia da Computacao',
      languages: 'Portugues, Ingles',
    };

    const pdf = buildResumePdfBytes(sections);
    const pdfStr = new TextDecoder('latin1').decode(pdf);
    assert.ok(pdfStr.startsWith('%PDF-1.4'));
    assert.ok(pdfStr.includes('Maria Souza'));

    const docx = buildResumeDocxBytes(sections);
    assert.equal(docx[0], 0x50); // 'P'
    assert.equal(docx[1], 0x4b); // 'K'
    const docxStr = new TextDecoder('utf-8').decode(docx);
    assert.ok(docxStr.includes('word/document.xml'));
    assert.ok(docxStr.includes('Maria Souza'));
  });
});
