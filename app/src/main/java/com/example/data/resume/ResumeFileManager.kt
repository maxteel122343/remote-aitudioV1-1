package com.example.data.resume

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.ResumeProcessingState
import com.example.model.ResumeSections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.zip.Inflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ExtractedResumeFile(
    val fileName: String,
    val format: String,
    val mimeType: String = "",
    val fileSizeBytes: Long = 0L,
    val rawBytes: ByteArray? = null,
    val state: ResumeProcessingState,
    val extractedText: String,
    val errorDetail: String = ""
)

class ResumeFileManager(private val context: Context) {

    companion object {
        private const val MAX_FILE_BYTES = 10L * 1024L * 1024L // 10 MB limit
    }

    suspend fun importResumeFile(uri: Uri): ExtractedResumeFile = withContext(Dispatchers.IO) {
        val (fileName, size) = queryFileMeta(uri)
        if (size > MAX_FILE_BYTES) {
            return@withContext ExtractedResumeFile(
                fileName = fileName,
                format = "",
                fileSizeBytes = size,
                state = ResumeProcessingState.INVALID_FORMAT,
                extractedText = "",
                errorDetail = "O arquivo excede o limite de 10 MB."
            )
        }
        val lower = fileName.lowercase()
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
        val isDocx = lower.endsWith(".docx") || "wordprocessingml" in mime
        val isPdf = lower.endsWith(".pdf") || "application/pdf" in mime

        if (!isDocx && !isPdf) {
            return@withContext ExtractedResumeFile(
                fileName = fileName,
                format = "desconhecido",
                fileSizeBytes = size,
                state = ResumeProcessingState.INVALID_FORMAT,
                extractedText = "",
                errorDetail = "Formato nao suportado. Envie um arquivo PDF ou DOCX, ou cole o texto manualmente."
            )
        }

        val canonicalMime = if (isPdf) "application/pdf" else "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

        val bytes = try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext ExtractedResumeFile(
                    fileName = fileName,
                    format = if (isPdf) "PDF" else "DOCX",
                    mimeType = canonicalMime,
                    state = ResumeProcessingState.RECOVERABLE_ERROR,
                    extractedText = "",
                    errorDetail = "Nao foi possivel ler o arquivo selecionado."
                )
        } catch (e: Exception) {
            return@withContext ExtractedResumeFile(
                fileName = fileName,
                format = if (isPdf) "PDF" else "DOCX",
                mimeType = canonicalMime,
                state = ResumeProcessingState.RECOVERABLE_ERROR,
                extractedText = "",
                errorDetail = e.localizedMessage ?: "Falha ao abrir arquivo."
            )
        }

        if (bytes.size.toLong() > MAX_FILE_BYTES) {
            return@withContext ExtractedResumeFile(
                fileName = fileName,
                format = if (isPdf) "PDF" else "DOCX",
                mimeType = canonicalMime,
                fileSizeBytes = bytes.size.toLong(),
                state = ResumeProcessingState.INVALID_FORMAT,
                extractedText = "",
                errorDetail = "O arquivo excede o limite de 10 MB."
            )
        }

        if (isDocx) {
            val text = runCatching { extractTextFromDocx(bytes) }.getOrNull().orEmpty().trim()
            return@withContext if (text.isBlank()) {
                ExtractedResumeFile(
                    fileName = fileName,
                    format = "DOCX",
                    mimeType = canonicalMime,
                    fileSizeBytes = bytes.size.toLong(),
                    rawBytes = bytes,
                    state = ResumeProcessingState.NO_EXTRACTABLE_TEXT,
                    extractedText = "",
                    errorDetail = "Nenhum texto extraivel encontrado no DOCX. Voce pode enviar outro arquivo ou colar o texto manualmente."
                )
            } else {
                ExtractedResumeFile(
                    fileName = fileName,
                    format = "DOCX",
                    mimeType = canonicalMime,
                    fileSizeBytes = bytes.size.toLong(),
                    rawBytes = bytes,
                    state = ResumeProcessingState.NEEDS_REVIEW,
                    extractedText = text
                )
            }
        } else {
            val text = runCatching { extractTextFromPdfBytes(bytes) }.getOrNull().orEmpty().trim()
            return@withContext if (text.length < 20) {
                ExtractedResumeFile(
                    fileName = fileName,
                    format = "PDF",
                    mimeType = canonicalMime,
                    fileSizeBytes = bytes.size.toLong(),
                    rawBytes = bytes,
                    state = ResumeProcessingState.NO_EXTRACTABLE_TEXT,
                    extractedText = "",
                    errorDetail = "Este PDF parece escaneado ou nao possui texto extraivel (OCR nao incluido na V1). Envie um PDF textual/DOCX ou cole o texto manualmente."
                )
            } else {
                ExtractedResumeFile(
                    fileName = fileName,
                    format = "PDF",
                    mimeType = canonicalMime,
                    fileSizeBytes = bytes.size.toLong(),
                    rawBytes = bytes,
                    state = ResumeProcessingState.NEEDS_REVIEW,
                    extractedText = text
                )
            }
        }
    }

    private fun queryFileMeta(uri: Uri): Pair<String, Long> {
        var name = "curriculo"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        return name to size
    }

    private fun extractTextFromDocx(bytes: ByteArray): String {
        val sb = StringBuilder()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    val factory = XmlPullParserFactory.newInstance()
                    factory.isNamespaceAware = true
                    val parser = factory.newPullParser()
                    parser.setInput(zis, "UTF-8")
                    var eventType = parser.eventType
                    while (eventType != XmlPullParser.END_DOCUMENT) {
                        when (eventType) {
                            XmlPullParser.TEXT -> sb.append(parser.text)
                            XmlPullParser.END_TAG -> {
                                if (parser.name == "p") sb.append("\n")
                                else if (parser.name == "tab") sb.append(" ")
                            }
                        }
                        eventType = parser.next()
                    }
                    break
                }
                entry = zis.nextEntry
            }
        }
        return sb.toString().replace(Regex("\n{3,}"), "\n\n").trim()
    }

    /**
     * Lightweight pure-Kotlin PDF text extraction for uncompressed & FlateDecode content streams.
     * Scanned/image-only PDFs return empty string so the UI cleanly offers manual paste fallback.
     */
    private fun extractTextFromPdfBytes(bytes: ByteArray): String {
        val latin = String(bytes, Charsets.ISO_8859_1)
        val chunks = mutableListOf<String>()

        // 1. Scan literal stream blocks (both uncompressed and FlateDecode)
        var searchFrom = 0
        while (true) {
            val streamIdx = latin.indexOf("stream", searchFrom)
            if (streamIdx < 0) break
            var start = streamIdx + 6
            if (start < latin.length && latin[start] == '\r') start++
            if (start < latin.length && latin[start] == '\n') start++
            val end = latin.indexOf("endstream", start)
            if (end < 0) break
            val headerSlice = latin.substring(maxOf(0, streamIdx - 220), streamIdx)
            val rawSlice = bytes.copyOfRange(start, end)
            val decoded = if ("FlateDecode" in headerSlice) {
                decompressFlate(rawSlice)
            } else {
                String(rawSlice, Charsets.ISO_8859_1)
            }
            if (!decoded.isNullOrBlank()) {
                extractPdfOperators(decoded, chunks)
            }
            searchFrom = end + 9
        }

        if (chunks.isEmpty()) {
            extractPdfOperators(latin, chunks)
        }

        return chunks.joinToString(" ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun decompressFlate(input: ByteArray): String? {
        return runCatching {
            val inflater = Inflater()
            inflater.setInput(input)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count == 0) break
                out.write(buf, 0, count)
            }
            inflater.end()
            out.toString("ISO-8859-1")
        }.getOrNull()
    }

    private fun extractPdfOperators(content: String, out: MutableList<String>) {
        // Match (...) Tj and [(...) ...] TJ
        val tjRegex = Regex("\\(([^()\\\\]*(?:\\\\.[^()\\\\]*)*)\\)\\s*Tj")
        tjRegex.findAll(content).forEach { match ->
            val clean = unescapePdfString(match.groupValues[1])
            if (clean.any { it.isLetterOrDigit() }) out.add(clean)
        }
        val tjArrRegex = Regex("\\[(.*?)\\]\\s*TJ", setOf(RegexOption.DOT_MATCHES_ALL))
        val innerParen = Regex("\\(([^()\\\\]*(?:\\\\.[^()\\\\]*)*)\\)")
        tjArrRegex.findAll(content).forEach { arrMatch ->
            val joined = innerParen.findAll(arrMatch.groupValues[1])
                .joinToString("") { unescapePdfString(it.groupValues[1]) }
            if (joined.any { it.isLetterOrDigit() }) out.add(joined)
        }
    }

    private fun unescapePdfString(s: String): String {
        return s.replace("\\(", "(")
            .replace("\\)", ")")
            .replace("\\n", "\n")
            .replace("\\r", "")
            .replace("\\\\", "\\")
            .filter { it == '\n' || it.code in 32..255 }
    }

    fun parseExtractedTextToSections(rawText: String, fallbackName: String): ResumeSections {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        val firstLine = lines.firstOrNull() ?: fallbackName
        val rest = lines.drop(1).joinToString("\n")
        return ResumeSections(
            fullName = firstLine.take(80),
            headline = lines.getOrNull(1).orEmpty().take(120),
            summary = lines.drop(2).take(4).joinToString(" ").take(500),
            experience = rest.take(2500)
        )
    }

    suspend fun exportPdfToUri(uri: Uri, sections: ResumeSections): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                writePdfDocument(out, sections)
            } ?: error("Nao foi possivel abrir destino para gravacao do PDF.")
        }
    }

    suspend fun exportPdfToCacheFile(fileName: String, sections: ResumeSections): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, "$fileName.pdf")
            FileOutputStream(file).use { out ->
                writePdfDocument(out, sections)
            }
            file
        }
    }

    private fun writePdfDocument(out: OutputStream, sections: ResumeSections) {
        val pageWidth = 595
        val pageHeight = 842
        val margin = 48
        val maxCharsPerLine = 84

        fun toWinAnsiSafe(text: String): String {
            val normalized = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC)
            return normalized
                .replace("\\", "\\\\")
                .replace("(", "\\(")
                .replace(")", "\\)")
                .map { ch -> if (ch.code in 32..255) ch else '?' }
                .joinToString("")
        }

        fun wrapText(text: String, maxChars: Int): List<String> {
            val outLines = mutableListOf<String>()
            for (rawLine in text.lines()) {
                val words = rawLine.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                if (words.isEmpty()) {
                    outLines.add("")
                    continue
                }
                var current = StringBuilder()
                for (w in words) {
                    if (current.isEmpty()) {
                        current.append(w)
                    } else if (current.length + 1 + w.length <= maxChars) {
                        current.append(' ').append(w)
                    } else {
                        outLines.add(current.toString())
                        current = StringBuilder(w)
                    }
                }
                if (current.isNotEmpty()) outLines.add(current.toString())
            }
            return outLines
        }

        data class PdfLine(val text: String, val font: String, val size: Int, val leading: Int)

        val allLines = mutableListOf<PdfLine>()
        wrapText(sections.fullName.ifBlank { "Curriculo" }, 52).forEach {
            allLines.add(PdfLine(it, "F2", 18, 24))
        }
        if (sections.headline.isNotBlank()) {
            wrapText(sections.headline, 72).forEach {
                allLines.add(PdfLine(it, "F2", 12, 16))
            }
        }
        if (sections.contactInfo.isNotBlank()) {
            wrapText(sections.contactInfo, maxCharsPerLine).forEach {
                allLines.add(PdfLine(it, "F1", 10, 14))
            }
        }
        allLines.add(PdfLine("", "F1", 10, 10))

        val blocks = listOf(
            "RESUMO" to sections.summary,
            "EXPERIENCIA" to sections.experience,
            "COMPETENCIAS" to sections.skills,
            "FORMACAO" to sections.education,
            "IDIOMAS" to sections.languages
        )
        for ((header, body) in blocks) {
            if (body.isBlank()) continue
            allLines.add(PdfLine(header, "F2", 12, 18))
            wrapText(body, maxCharsPerLine).forEach {
                allLines.add(PdfLine(it, "F1", 10, 14))
            }
            allLines.add(PdfLine("", "F1", 10, 8))
        }

        // Paginate
        val pagesContent = mutableListOf<String>()
        var currentStream = StringBuilder()
        var y = pageHeight - margin - 12
        for (line in allLines) {
            if (y - line.leading < margin) {
                pagesContent.add(currentStream.toString())
                currentStream = StringBuilder()
                y = pageHeight - margin - 12
            }
            if (line.text.isNotBlank()) {
                currentStream.append("BT /${line.font} ${line.size} Tf $margin $y Td (${toWinAnsiSafe(line.text)}) Tj ET\n")
            }
            y -= line.leading
        }
        if (currentStream.isNotEmpty() || pagesContent.isEmpty()) {
            pagesContent.add(currentStream.toString())
        }

        // Build PDF objects: 1=Catalog, 2=Pages, 3=Helvetica, 4=Helvetica-Bold, then pairs (Page, Content)
        val objects = mutableListOf<String>()
        val pageObjIds = mutableListOf<Int>()
        val firstDynamicId = 5
        pagesContent.forEachIndexed { idx, _ ->
            pageObjIds.add(firstDynamicId + idx * 2)
        }
        objects.add("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        objects.add("2 0 obj\n<< /Type /Pages /Kids [${pageObjIds.joinToString(" ") { "$it 0 R" }}] /Count ${pageObjIds.size} >>\nendobj\n")
        objects.add("3 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>\nendobj\n")
        objects.add("4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>\nendobj\n")

        pagesContent.forEachIndexed { idx, streamStr ->
            val pageId = firstDynamicId + idx * 2
            val contentId = pageId + 1
            val streamBytes = streamStr.toByteArray(Charsets.ISO_8859_1)
            objects.add(
                "$pageId 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $pageWidth $pageHeight] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents $contentId 0 R >>\nendobj\n"
            )
            objects.add(
                "$contentId 0 obj\n<< /Length ${streamBytes.size} >>\nstream\n$streamStr\nendstream\nendobj\n"
            )
        }

        val baos = ByteArrayOutputStream()
        fun writeAscii(s: String) = baos.write(s.toByteArray(Charsets.ISO_8859_1))
        writeAscii("%PDF-1.4\n")
        val offsets = mutableListOf<Int>()
        for (obj in objects) {
            offsets.add(baos.size())
            writeAscii(obj)
        }
        val xrefOffset = baos.size()
        writeAscii("xref\n0 ${objects.size + 1}\n")
        writeAscii("0000000000 65535 f \n")
        for (off in offsets) {
            writeAscii(String.format(java.util.Locale.US, "%010d 00000 n \n", off))
        }
        writeAscii("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
        out.write(baos.toByteArray())
    }

    suspend fun exportDocxToUri(uri: Uri, sections: ResumeSections): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                writeDocxArchive(out, sections)
            } ?: error("Nao foi possivel abrir destino para gravacao do DOCX.")
        }
    }

    suspend fun exportDocxToCacheFile(fileName: String, sections: ResumeSections): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, "$fileName.docx")
            FileOutputStream(file).use { out ->
                writeDocxArchive(out, sections)
            }
            file
        }
    }

    private fun writeDocxArchive(out: OutputStream, sections: ResumeSections) {
        fun esc(s: String): String = s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

        fun p(text: String, bold: Boolean = false): String {
            val rPr = if (bold) "<w:rPr><w:b/></w:rPr>" else ""
            return "<w:p><w:r>$rPr<w:t xml:space=\"preserve\">${esc(text)}</w:t></w:r></w:p>"
        }

        val bodyXml = buildString {
            append(p(sections.fullName.ifBlank { "Curriculo" }, bold = true))
            if (sections.headline.isNotBlank()) append(p(sections.headline, bold = true))
            if (sections.contactInfo.isNotBlank()) append(p(sections.contactInfo))
            val blocks = listOf(
                "RESUMO" to sections.summary,
                "EXPERIENCIA" to sections.experience,
                "COMPETENCIAS" to sections.skills,
                "FORMACAO" to sections.education,
                "IDIOMAS" to sections.languages
            )
            for ((header, body) in blocks) {
                if (body.isBlank()) continue
                append(p(""))
                append(p(header, bold = true))
                body.lines().forEach { line -> append(p(line)) }
            }
        }

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

        val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
    $bodyXml
    <w:sectPr/>
  </w:body>
</w:document>"""

        ZipOutputStream(out).use { zos ->
            fun addEntry(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            addEntry("[Content_Types].xml", contentTypes)
            addEntry("_rels/.rels", rels)
            addEntry("word/document.xml", documentXml)
        }
    }
}
