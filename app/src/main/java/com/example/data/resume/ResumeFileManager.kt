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
                state = ResumeProcessingState.INVALID_FORMAT,
                extractedText = "",
                errorDetail = "Formato nao suportado. Envie um arquivo PDF ou DOCX, ou cole o texto manualmente."
            )
        }

        val bytes = try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext ExtractedResumeFile(
                    fileName = fileName,
                    format = if (isPdf) "PDF" else "DOCX",
                    state = ResumeProcessingState.RECOVERABLE_ERROR,
                    extractedText = "",
                    errorDetail = "Nao foi possivel ler o arquivo selecionado."
                )
        } catch (e: Exception) {
            return@withContext ExtractedResumeFile(
                fileName = fileName,
                format = if (isPdf) "PDF" else "DOCX",
                state = ResumeProcessingState.RECOVERABLE_ERROR,
                extractedText = "",
                errorDetail = e.localizedMessage ?: "Falha ao abrir arquivo."
            )
        }

        if (isDocx) {
            val text = runCatching { extractTextFromDocx(bytes) }.getOrNull().orEmpty().trim()
            return@withContext if (text.isBlank()) {
                ExtractedResumeFile(
                    fileName = fileName,
                    format = "DOCX",
                    state = ResumeProcessingState.NO_EXTRACTABLE_TEXT,
                    extractedText = "",
                    errorDetail = "Nenhum texto extraivel encontrado no DOCX. Voce pode enviar outro arquivo ou colar o texto manualmente."
                )
            } else {
                ExtractedResumeFile(
                    fileName = fileName,
                    format = "DOCX",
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
                    state = ResumeProcessingState.NO_EXTRACTABLE_TEXT,
                    extractedText = "",
                    errorDetail = "Este PDF parece escaneado ou nao possui texto extraivel (OCR nao incluido na V1). Envie um PDF textual/DOCX ou cole o texto manualmente."
                )
            } else {
                ExtractedResumeFile(
                    fileName = fileName,
                    format = "PDF",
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
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 48f
        val maxWidth = pageWidth - margin * 2

        val titlePaint = Paint().apply {
            color = Color.parseColor("#0F172A")
            textSize = 20f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val subtitlePaint = Paint().apply {
            color = Color.parseColor("#0F766E")
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val sectionHeaderPaint = Paint().apply {
            color = Color.parseColor("#0F172A")
            textSize = 13f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#334155")
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            isAntiAlias = true
        }

        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var canvas: Canvas = page.canvas
        var y = margin + 12f

        fun ensureSpace(needed: Float) {
            if (y + needed > pageHeight - margin) {
                doc.finishPage(page)
                pageNumber++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                canvas = page.canvas
                y = margin + 12f
            }
        }

        fun drawWrapped(text: String, paint: Paint, lineHeight: Float) {
            if (text.isBlank()) return
            for (paragraph in text.lines()) {
                val words = paragraph.split(Regex("\\s+"))
                var currentLine = StringBuilder()
                for (w in words) {
                    val candidate = if (currentLine.isEmpty()) w else "$currentLine $w"
                    if (paint.measureText(candidate) > maxWidth && currentLine.isNotEmpty()) {
                        ensureSpace(lineHeight)
                        canvas.drawText(currentLine.toString(), margin, y, paint)
                        y += lineHeight
                        currentLine = StringBuilder(w)
                    } else {
                        currentLine = StringBuilder(candidate)
                    }
                }
                if (currentLine.isNotEmpty()) {
                    ensureSpace(lineHeight)
                    canvas.drawText(currentLine.toString(), margin, y, paint)
                    y += lineHeight
                }
            }
        }

        drawWrapped(sections.fullName.ifBlank { "Curriculo" }, titlePaint, 24f)
        if (sections.headline.isNotBlank()) {
            drawWrapped(sections.headline, subtitlePaint, 16f)
        }
        if (sections.contactInfo.isNotBlank()) {
            drawWrapped(sections.contactInfo, bodyPaint, 15f)
        }
        y += 10f

        val blocks = listOf(
            "RESUMO" to sections.summary,
            "EXPERIENCIA" to sections.experience,
            "COMPETENCIAS" to sections.skills,
            "FORMACAO" to sections.education,
            "IDIOMAS" to sections.languages
        )
        for ((header, body) in blocks) {
            if (body.isBlank()) continue
            ensureSpace(34f)
            y += 6f
            canvas.drawText(header, margin, y, sectionHeaderPaint)
            y += 16f
            drawWrapped(body, bodyPaint, 15f)
            y += 8f
        }

        doc.finishPage(page)
        doc.writeTo(out)
        doc.close()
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
