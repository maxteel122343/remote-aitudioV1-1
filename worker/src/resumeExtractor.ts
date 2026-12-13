export interface ExtractedResumeResult {
  fileName: string;
  format: 'PDF' | 'DOCX' | 'UNKNOWN';
  state: 'NEEDS_REVIEW' | 'INVALID_FORMAT' | 'NO_EXTRACTABLE_TEXT' | 'RECOVERABLE_ERROR';
  extractedText: string;
  errorDetail: string;
}

const MAX_FILE_BYTES = 10 * 1024 * 1024; // 10 MB

export function validateResumeFileMeta(fileName: string, mimeType: string, byteLength: number): {
  valid: boolean;
  format: 'PDF' | 'DOCX' | 'UNKNOWN';
  errorDetail?: string;
} {
  if (byteLength <= 0) {
    return { valid: false, format: 'UNKNOWN', errorDetail: 'Arquivo vazio.' };
  }
  if (byteLength > MAX_FILE_BYTES) {
    return { valid: false, format: 'UNKNOWN', errorDetail: 'O arquivo excede o limite de 10 MB.' };
  }
  const lower = fileName.toLowerCase();
  const mime = mimeType.toLowerCase();
  const isDocx = lower.endsWith('.docx') || mime.includes('wordprocessingml');
  const isPdf = lower.endsWith('.pdf') || mime === 'application/pdf';
  if (!isDocx && !isPdf) {
    return {
      valid: false,
      format: 'UNKNOWN',
      errorDetail: 'Formato nao suportado. Envie apenas PDF ou DOCX, ou cole o texto manualmente.',
    };
  }
  return { valid: true, format: isPdf ? 'PDF' : 'DOCX' };
}

function readUint16LE(buf: Uint8Array, off: number): number {
  return buf[off] | (buf[off + 1] << 8);
}

function readUint32LE(buf: Uint8Array, off: number): number {
  return (buf[off] | (buf[off + 1] << 8) | (buf[off + 2] << 16) | (buf[off + 3] << 24)) >>> 0;
}

async function inflateBytes(compressed: Uint8Array, format: 'deflate' | 'deflate-raw'): Promise<Uint8Array | null> {
  try {
    const ds = new DecompressionStream(format);
    const writer = ds.writable.getWriter();
    await writer.write(compressed);
    await writer.close();
    const out = await new Response(ds.readable).arrayBuffer();
    return new Uint8Array(out);
  } catch {
    return null;
  }
}

function decodeXmlEntities(str: string): string {
  return str
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&apos;/g, "'");
}

function extractTextFromWordXml(xml: string): string {
  const withBreaks = xml
    .replace(/<\/w:p>/g, '\n')
    .replace(/<w:tab\s*\/>/g, ' ')
    .replace(/<w:br\s*\/>/g, '\n')
    .replace(/<[^>]+>/g, '');
  return decodeXmlEntities(withBreaks)
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

export async function extractTextFromDocxBytes(bytes: Uint8Array): Promise<string> {
  // Parse ZIP local file headers or central directory
  let offset = 0;
  const decoder = new TextDecoder('utf-8', { fatal: false });
  while (offset + 30 <= bytes.length) {
    const sig = readUint32LE(bytes, offset);
    if (sig !== 0x04034b50) break;
    const flags = readUint16LE(bytes, offset + 6);
    const method = readUint16LE(bytes, offset + 8);
    let compSize = readUint32LE(bytes, offset + 18);
    const nameLen = readUint16LE(bytes, offset + 26);
    const extraLen = readUint16LE(bytes, offset + 28);
    const nameStart = offset + 30;
    const nameEnd = nameStart + nameLen;
    const entryName = decoder.decode(bytes.subarray(nameStart, nameEnd));
    const dataStart = nameEnd + extraLen;

    // Handle streaming ZIPs with bit 3 data descriptor if compSize is 0
    if ((flags & 0x08) !== 0 && compSize === 0) {
      let scan = dataStart;
      while (scan + 4 <= bytes.length && readUint32LE(bytes, scan) !== 0x04034b50 && readUint32LE(bytes, scan) !== 0x02014b50) {
        if (readUint32LE(bytes, scan) === 0x08074b50 && scan + 16 <= bytes.length) {
          compSize = readUint32LE(bytes, scan + 8);
          break;
        }
        scan++;
      }
      if (compSize === 0) {
        compSize = scan - dataStart;
      }
    }

    const dataEnd = Math.min(bytes.length, dataStart + compSize);
    if (entryName === 'word/document.xml') {
      const slice = bytes.subarray(dataStart, dataEnd);
      if (method === 0) {
        return extractTextFromWordXml(decoder.decode(slice));
      }
      if (method === 8) {
        const inflated = await inflateBytes(slice, 'deflate-raw');
        if (!inflated) return '';
        return extractTextFromWordXml(decoder.decode(inflated));
      }
      return '';
    }
    offset = dataEnd + ((flags & 0x08) !== 0 ? 16 : 0);
  }
  return '';
}

function unescapePdfString(s: string): string {
  return s
    .replace(/\\\(/g, '(')
    .replace(/\\\)/g, ')')
    .replace(/\\n/g, '\n')
    .replace(/\\r/g, '')
    .replace(/\\\\/g, '\\');
}

function extractPdfOperators(content: string, out: string[]) {
  const tjRegex = /\(([^()\\]*(?:\\.[^()\\]*)*)\)\s*Tj/g;
  for (const m of content.matchAll(tjRegex)) {
    const clean = unescapePdfString(m[1]);
    if (/[a-zA-Z0-9]/.test(clean)) out.push(clean);
  }
  const tjArrRegex = /\[(.*?)\]\s*TJ/gs;
  const innerParen = /\(([^()\\]*(?:\\.[^()\\]*)*)\)/g;
  for (const arr of content.matchAll(tjArrRegex)) {
    let joined = '';
    for (const p of arr[1].matchAll(innerParen)) {
      joined += unescapePdfString(p[1]);
    }
    if (/[a-zA-Z0-9]/.test(joined)) out.push(joined);
  }
}

export async function extractTextFromPdfBytes(bytes: Uint8Array): Promise<string> {
  const latin = new TextDecoder('latin1').decode(bytes);
  const chunks: string[] = [];
  let searchFrom = 0;

  while (true) {
    const streamIdx = latin.indexOf('stream', searchFrom);
    if (streamIdx < 0) break;
    let start = streamIdx + 6;
    if (latin[start] === '\r') start++;
    if (latin[start] === '\n') start++;
    const end = latin.indexOf('endstream', start);
    if (end < 0) break;

    const headerSlice = latin.slice(Math.max(0, streamIdx - 220), streamIdx);
    const rawSlice = bytes.subarray(start, end);
    let decoded = '';
    if (headerSlice.includes('FlateDecode')) {
      const inflated = await inflateBytes(rawSlice, 'deflate');
      if (inflated) {
        decoded = new TextDecoder('latin1').decode(inflated);
      }
    } else {
      decoded = new TextDecoder('latin1').decode(rawSlice);
    }
    if (decoded.trim()) {
      extractPdfOperators(decoded, chunks);
    }
    searchFrom = end + 9;
  }

  if (chunks.length === 0) {
    extractPdfOperators(latin, chunks);
  }

  return chunks.join(' ').replace(/\s+/g, ' ').trim();
}

export async function processResumeUpload(
  fileName: string,
  mimeType: string,
  bytes: Uint8Array
): Promise<ExtractedResumeResult> {
  const meta = validateResumeFileMeta(fileName, mimeType, bytes.byteLength);
  if (!meta.valid) {
    return {
      fileName,
      format: meta.format,
      state: 'INVALID_FORMAT',
      extractedText: '',
      errorDetail: meta.errorDetail || 'Formato invalido.',
    };
  }

  if (meta.format === 'DOCX') {
    const text = (await extractTextFromDocxBytes(bytes)).trim();
    if (!text) {
      return {
        fileName,
        format: 'DOCX',
        state: 'NO_EXTRACTABLE_TEXT',
        extractedText: '',
        errorDetail: 'Nenhum texto extraivel encontrado no DOCX. Envie outro arquivo ou cole o texto manualmente.',
      };
    }
    return { fileName, format: 'DOCX', state: 'NEEDS_REVIEW', extractedText: text, errorDetail: '' };
  }

  const pdfText = (await extractTextFromPdfBytes(bytes)).trim();
  if (pdfText.length < 20) {
    return {
      fileName,
      format: 'PDF',
      state: 'NO_EXTRACTABLE_TEXT',
      extractedText: '',
      errorDetail:
        'Este PDF parece escaneado ou nao possui texto extraivel (OCR nao incluido na V1). Envie um PDF textual/DOCX ou cole o texto manualmente.',
    };
  }
  return { fileName, format: 'PDF', state: 'NEEDS_REVIEW', extractedText: pdfText, errorDetail: '' };
}
