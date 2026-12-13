import type { ResumeProcessingState, ResumeSections } from './types.ts';

export const MAX_RESUME_BYTES = 10 * 1024 * 1024;

export interface ResumeValidationResult {
  valid: boolean;
  format: 'PDF' | 'DOCX' | 'UNKNOWN';
  mimeType: string;
  state: ResumeProcessingState;
  errorDetail: string;
}

export function validateResumeUpload(fileName: string, mimeType: string, sizeBytes: number): ResumeValidationResult {
  const lower = fileName.toLowerCase();
  const mime = mimeType.toLowerCase();
  const isPdf = lower.endsWith('.pdf') || mime.includes('application/pdf');
  const isDocx = lower.endsWith('.docx') || mime.includes('wordprocessingml');

  if (sizeBytes > MAX_RESUME_BYTES) {
    return {
      valid: false,
      format: isPdf ? 'PDF' : isDocx ? 'DOCX' : 'UNKNOWN',
      mimeType,
      state: 'INVALID_FORMAT',
      errorDetail: 'O arquivo excede o limite de 10 MB.',
    };
  }
  if (!isPdf && !isDocx) {
    return {
      valid: false,
      format: 'UNKNOWN',
      mimeType,
      state: 'INVALID_FORMAT',
      errorDetail: 'Formato nao suportado. Envie um arquivo PDF ou DOCX, ou cole o texto manualmente.',
    };
  }
  return {
    valid: true,
    format: isPdf ? 'PDF' : 'DOCX',
    mimeType: isPdf
      ? 'application/pdf'
      : 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    state: 'PROCESSING',
    errorDetail: '',
  };
}

export function parseExtractedTextToSections(rawText: string, fallbackName: string): ResumeSections {
  const lines = rawText
    .split(/\r?\n/)
    .map((l) => l.trim())
    .filter(Boolean);
  return {
    fullName: (lines[0] ?? fallbackName).slice(0, 80),
    headline: (lines[1] ?? '').slice(0, 120),
    contactInfo: '',
    summary: lines.slice(2, 6).join(' ').slice(0, 500),
    experience: lines.slice(1).join('\n').slice(0, 2500),
    skills: '',
    education: '',
    languages: '',
  };
}

// --- Real PDF 1.4 binary writer ---
function toWinAnsiSafe(text: string): string {
  return text
    .normalize('NFC')
    .replace(/\\/g, '\\\\')
    .replace(/\(/g, '\\(')
    .replace(/\)/g, '\\)')
    .replace(/[^\x20-\xFF]/g, '?');
}

function wrapLines(text: string, maxChars: number): string[] {
  const out: string[] = [];
  for (const rawLine of text.split(/\r?\n/)) {
    const words = rawLine.trim().split(/\s+/).filter(Boolean);
    if (words.length === 0) {
      out.push('');
      continue;
    }
    let current = '';
    for (const w of words) {
      if (!current) current = w;
      else if (current.length + 1 + w.length <= maxChars) current += ` ${w}`;
      else {
        out.push(current);
        current = w;
      }
    }
    if (current) out.push(current);
  }
  return out;
}

export function buildResumePdfBytes(sections: ResumeSections): Uint8Array {
  const pageWidth = 595;
  const pageHeight = 842;
  const margin = 48;
  const maxChars = 84;

  type Line = { text: string; font: 'F1' | 'F2'; size: number; leading: number };
  const allLines: Line[] = [];

  for (const l of wrapLines(sections.fullName.trim() || 'Curriculo', 52)) {
    allLines.push({ text: l, font: 'F2', size: 18, leading: 24 });
  }
  if (sections.headline.trim()) {
    for (const l of wrapLines(sections.headline.trim(), 72)) {
      allLines.push({ text: l, font: 'F2', size: 12, leading: 16 });
    }
  }
  if (sections.contactInfo.trim()) {
    for (const l of wrapLines(sections.contactInfo.trim(), maxChars)) {
      allLines.push({ text: l, font: 'F1', size: 10, leading: 14 });
    }
  }
  allLines.push({ text: '', font: 'F1', size: 10, leading: 10 });

  const blocks: Array<[string, string]> = [
    ['RESUMO', sections.summary],
    ['EXPERIENCIA', sections.experience],
    ['COMPETENCIAS', sections.skills],
    ['FORMACAO', sections.education],
    ['IDIOMAS', sections.languages],
  ];
  for (const [header, body] of blocks) {
    if (!body.trim()) continue;
    allLines.push({ text: header, font: 'F2', size: 12, leading: 18 });
    for (const l of wrapLines(body, maxChars)) {
      allLines.push({ text: l, font: 'F1', size: 10, leading: 14 });
    }
    allLines.push({ text: '', font: 'F1', size: 10, leading: 8 });
  }

  const pagesContent: string[] = [];
  let stream = '';
  let y = pageHeight - margin - 12;
  for (const line of allLines) {
    if (y - line.leading < margin) {
      pagesContent.push(stream);
      stream = '';
      y = pageHeight - margin - 12;
    }
    if (line.text.trim()) {
      stream += `BT /${line.font} ${line.size} Tf ${margin} ${y} Td (${toWinAnsiSafe(line.text)}) Tj ET\n`;
    }
    y -= line.leading;
  }
  if (stream || pagesContent.length === 0) pagesContent.push(stream);

  const objects: string[] = [];
  const pageIds = pagesContent.map((_, idx) => 5 + idx * 2);
  objects.push('1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n');
  objects.push(`2 0 obj\n<< /Type /Pages /Kids [${pageIds.map((id) => `${id} 0 R`).join(' ')}] /Count ${pageIds.length} >>\nendobj\n`);
  objects.push('3 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>\nendobj\n');
  objects.push('4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>\nendobj\n');

  pagesContent.forEach((contentStr, idx) => {
    const pageId = 5 + idx * 2;
    const contentId = pageId + 1;
    objects.push(
      `${pageId} 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${pageWidth} ${pageHeight}] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents ${contentId} 0 R >>\nendobj\n`,
    );
    objects.push(`${contentId} 0 obj\n<< /Length ${contentStr.length} >>\nstream\n${contentStr}\nendstream\nendobj\n`);
  });

  const chunks: number[] = [];
  const pushLatin1 = (s: string) => {
    for (let i = 0; i < s.length; i++) chunks.push(s.charCodeAt(i) & 0xff);
  };
  pushLatin1('%PDF-1.4\n');
  const offsets: number[] = [];
  for (const obj of objects) {
    offsets.push(chunks.length);
    pushLatin1(obj);
  }
  const xrefOffset = chunks.length;
  pushLatin1(`xref\n0 ${objects.length + 1}\n0000000000 65535 f \n`);
  for (const off of offsets) {
    pushLatin1(`${String(off).padStart(10, '0')} 00000 n \n`);
  }
  pushLatin1(`trailer\n<< /Size ${objects.length + 1} /Root 1 0 R >>\nstartxref\n${xrefOffset}\n%%EOF\n`);
  return new Uint8Array(chunks);
}

// --- Real DOCX (OpenXML ZIP) binary writer ---
const CRC_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) {
      c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    }
    table[n] = c >>> 0;
  }
  return table;
})();

function crc32(bytes: Uint8Array): number {
  let c = 0xffffffff;
  for (let i = 0; i < bytes.length; i++) {
    c = CRC_TABLE[(c ^ bytes[i]) & 0xff] ^ (c >>> 8);
  }
  return (c ^ 0xffffffff) >>> 0;
}

function buildStoredZip(entries: Array<{ name: string; data: Uint8Array }>): Uint8Array {
  const encoder = new TextEncoder();
  const localParts: Uint8Array[] = [];
  const centralParts: Uint8Array[] = [];
  let offset = 0;

  for (const entry of entries) {
    const nameBytes = encoder.encode(entry.name);
    const data = entry.data;
    const crc = crc32(data);

    const local = new Uint8Array(30 + nameBytes.length + data.length);
    const lv = new DataView(local.buffer);
    lv.setUint32(0, 0x04034b50, true);
    lv.setUint16(4, 20, true);
    lv.setUint16(6, 0x0800, true);
    lv.setUint16(8, 0, true); // stored
    lv.setUint16(10, 0, true);
    lv.setUint16(12, 0, true);
    lv.setUint32(14, crc, true);
    lv.setUint32(18, data.length, true);
    lv.setUint32(22, data.length, true);
    lv.setUint16(26, nameBytes.length, true);
    lv.setUint16(28, 0, true);
    local.set(nameBytes, 30);
    local.set(data, 30 + nameBytes.length);
    localParts.push(local);

    const central = new Uint8Array(46 + nameBytes.length);
    const cv = new DataView(central.buffer);
    cv.setUint32(0, 0x02014b50, true);
    cv.setUint16(4, 20, true);
    cv.setUint16(6, 20, true);
    cv.setUint16(8, 0x0800, true);
    cv.setUint16(10, 0, true);
    cv.setUint16(12, 0, true);
    cv.setUint16(14, 0, true);
    cv.setUint32(16, crc, true);
    cv.setUint32(20, data.length, true);
    cv.setUint32(24, data.length, true);
    cv.setUint16(28, nameBytes.length, true);
    cv.setUint16(30, 0, true);
    cv.setUint16(32, 0, true);
    cv.setUint16(34, 0, true);
    cv.setUint16(36, 0, true);
    cv.setUint32(38, 0, true);
    cv.setUint32(42, offset, true);
    central.set(nameBytes, 46);
    centralParts.push(central);

    offset += local.length;
  }

  const centralSize = centralParts.reduce((s, p) => s + p.length, 0);
  const eocd = new Uint8Array(22);
  const ev = new DataView(eocd.buffer);
  ev.setUint32(0, 0x06054b50, true);
  ev.setUint16(4, 0, true);
  ev.setUint16(6, 0, true);
  ev.setUint16(8, entries.length, true);
  ev.setUint16(10, entries.length, true);
  ev.setUint32(12, centralSize, true);
  ev.setUint32(16, offset, true);
  ev.setUint16(20, 0, true);

  const total = new Uint8Array(offset + centralSize + eocd.length);
  let pos = 0;
  for (const p of localParts) {
    total.set(p, pos);
    pos += p.length;
  }
  for (const p of centralParts) {
    total.set(p, pos);
    pos += p.length;
  }
  total.set(eocd, pos);
  return total;
}

export function buildResumeDocxBytes(sections: ResumeSections): Uint8Array {
  const esc = (s: string) =>
    s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
  const para = (text: string, bold = false) => {
    const rPr = bold ? '<w:rPr><w:b/></w:rPr>' : '';
    return `<w:p><w:r>${rPr}<w:t xml:space="preserve">${esc(text)}</w:t></w:r></w:p>`;
  };

  let body = '';
  body += para(sections.fullName.trim() || 'Curriculo', true);
  if (sections.headline.trim()) body += para(sections.headline.trim(), true);
  if (sections.contactInfo.trim()) body += para(sections.contactInfo.trim());

  const blocks: Array<[string, string]> = [
    ['RESUMO', sections.summary],
    ['EXPERIENCIA', sections.experience],
    ['COMPETENCIAS', sections.skills],
    ['FORMACAO', sections.education],
    ['IDIOMAS', sections.languages],
  ];
  for (const [header, content] of blocks) {
    if (!content.trim()) continue;
    body += para('');
    body += para(header, true);
    for (const line of content.split(/\r?\n/)) {
      body += para(line);
    }
  }

  const encoder = new TextEncoder();
  const contentTypes = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>`;

  const rels = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>`;

  const documentXml = `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
    ${body}
    <w:sectPr/>
  </w:body>
</w:document>`;

  return buildStoredZip([
    { name: '[Content_Types].xml', data: encoder.encode(contentTypes) },
    { name: '_rels/.rels', data: encoder.encode(rels) },
    { name: 'word/document.xml', data: encoder.encode(documentXml) },
  ]);
}
