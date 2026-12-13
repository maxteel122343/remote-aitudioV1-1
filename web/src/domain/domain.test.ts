import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import {
  evaluateFreshness,
  isValidHttpUrl,
  parseRemotiveJobs,
  parseHimalayasJobs,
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

  it('marks official ATS Supabase catalog rows <= 7 days as ACTIVE_CONFIRMED', () => {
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
          eligibility_display: 'LATAM',
          eligible_regions: ['Brazil', 'LATAM'],
        },
      ],
      NOW,
      new Map(),
    );
    assert.equal(rows[0].freshnessStatus, 'ACTIVE_CONFIRMED');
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
