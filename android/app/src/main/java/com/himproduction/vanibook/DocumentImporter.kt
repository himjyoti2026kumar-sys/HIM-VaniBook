package com.himproduction.vanibook

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

object DocumentImporter {

    private const val BATCH_SIZE = 150

    suspend fun importPlainText(
        context: Context,
        titleInput: String,
        rawText: String,
        onProgress: (String) -> Unit = {}
    ): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val trimmed = rawText.trim()
            if (trimmed.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Text is empty"))
            }
            onProgress("Formatting book chapters…")
            val autoTitle = titleInput.trim().ifEmpty {
                trimmed.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(48)
                    ?: "Pasted Book"
            }
            val db = BookDatabase.get(context)
            val bookId = db.createEmptyBook(autoTitle, "TEXT")

            val paragraphs = TextChunker.normalizeToParagraphs(trimmed)
            var totalWords = 0
            val batch = ArrayList<Pair<String, Int>>(BATCH_SIZE)
            var nextIdx = 0

            for (para in paragraphs) {
                totalWords += TextChunker.countWords(para)
                batch.add(para to 0)
                if (batch.size >= BATCH_SIZE) {
                    db.insertParagraphBatch(bookId, nextIdx, batch)
                    nextIdx += batch.size
                    batch.clear()
                }
            }
            if (batch.isNotEmpty()) {
                db.insertParagraphBatch(bookId, nextIdx, batch)
                nextIdx += batch.size
            }
            if (nextIdx == 0) {
                db.deleteBook(bookId)
                return@withContext Result.failure(IllegalStateException("No readable text found"))
            }
            db.finalizeBookMeta(bookId, nextIdx, totalWords)
            Result.success(bookId)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun importDocumentUri(
        context: Context,
        uri: Uri,
        onProgress: (String) -> Unit = {}
    ): Result<Long> = withContext(Dispatchers.IO) {
        val db = BookDatabase.get(context)
        var bookId = -1L
        try {
            val fileName = queryFilename(context, uri)
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
            val lower = fileName.lowercase()
            val cleanTitle = fileName.substringBeforeLast('.').ifBlank { fileName }

            val sourceType = when {
                lower.endsWith(".pdf") || mime.contains("pdf") -> "PDF"
                lower.endsWith(".docx") || mime.contains("wordprocessingml") -> "DOCX"
                lower.endsWith(".doc") || mime.contains("msword") -> "DOC"
                else -> "TXT"
            }

            bookId = db.createEmptyBook(cleanTitle, sourceType)
            var nextIdx = 0
            var totalWords = 0
            val batch = ArrayList<Pair<String, Int>>(BATCH_SIZE)

            fun flushBatch() {
                if (batch.isNotEmpty()) {
                    db.insertParagraphBatch(bookId, nextIdx, batch)
                    nextIdx += batch.size
                    batch.clear()
                }
            }

            fun pushParagraphs(text: String, pageNum: Int) {
                val paras = TextChunker.normalizeToParagraphs(text)
                for (p in paras) {
                    totalWords += TextChunker.countWords(p)
                    batch.add(p to pageNum)
                    if (batch.size >= BATCH_SIZE) flushBatch()
                }
            }

            when (sourceType) {
                "PDF" -> {
                    onProgress("Opening PDF…")
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        PDDocument.load(stream).use { doc ->
                            val totalPages = doc.numberOfPages
                            val stripper = PDFTextStripper()
                            for (page in 1..totalPages) {
                                if (page == 1 || page % 5 == 0 || page == totalPages) {
                                    onProgress("Reading PDF page $page of $totalPages…")
                                }
                                stripper.startPage = page
                                stripper.endPage = page
                                val pageText = stripper.getText(doc).orEmpty()
                                if (pageText.isNotBlank()) {
                                    pushParagraphs(pageText, page)
                                }
                            }
                        }
                    } ?: throw IllegalStateException("Cannot open PDF file")
                }

                "DOCX" -> {
                    onProgress("Extracting Word (.docx) paragraphs…")
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        extractDocxStreaming(stream) { para ->
                            pushParagraphs(para, 0)
                        }
                    } ?: throw IllegalStateException("Cannot open DOCX file")
                }

                "DOC" -> {
                    onProgress("Extracting Word (.doc) document…")
                    val text = extractLegacyDoc(context, uri)
                    if (text.isNotBlank()) {
                        pushParagraphs(text, 0)
                    }
                }

                else -> {
                    onProgress("Reading text file…")
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                            val sb = StringBuilder()
                            var line: String?
                            while (reader.readLine().also { line = it } != null) {
                                val l = line.orEmpty()
                                if (l.isBlank()) {
                                    if (sb.isNotEmpty()) {
                                        pushParagraphs(sb.toString(), 0)
                                        sb.setLength(0)
                                    }
                                } else {
                                    if (sb.isNotEmpty()) sb.append(' ')
                                    sb.append(l.trim())
                                    if (sb.length > 900) {
                                        pushParagraphs(sb.toString(), 0)
                                        sb.setLength(0)
                                    }
                                }
                            }
                            if (sb.isNotEmpty()) {
                                pushParagraphs(sb.toString(), 0)
                            }
                        }
                    } ?: throw IllegalStateException("Cannot open text file")
                }
            }

            flushBatch()
            if (nextIdx == 0) {
                db.deleteBook(bookId)
                val hint = if (sourceType == "PDF") {
                    "No selectable text found in this PDF (it may be a scanned image PDF)."
                } else {
                    "No readable text found in this document."
                }
                return@withContext Result.failure(IllegalStateException(hint))
            }

            db.finalizeBookMeta(bookId, nextIdx, totalWords)
            Result.success(bookId)
        } catch (e: Exception) {
            if (bookId > 0L) {
                try { db.deleteBook(bookId) } catch (_: Exception) {}
            }
            Result.failure(e)
        }
    }

    /**
     * Streams word/document.xml directly via ZipInputStream + XmlPullParser.
     * Handles massive .docx books cleanly with full Devanagari UTF-8 support.
     */
    private fun extractDocxStreaming(inputStream: InputStream, onParagraph: (String) -> Unit) {
        ZipInputStream(inputStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    val parser = Xml.newPullParser()
                    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                    parser.setInput(zis, "UTF-8")

                    val currentPara = StringBuilder()
                    var eventType = parser.eventType
                    while (eventType != XmlPullParser.END_DOCUMENT) {
                        when (eventType) {
                            XmlPullParser.START_TAG -> {
                                val tag = parser.name
                                if (tag == "w:t" || tag == "t") {
                                    currentPara.append(parser.nextText())
                                } else if (tag == "w:tab" || tag == "tab") {
                                    currentPara.append(' ')
                                } else if (tag == "w:br" || tag == "br") {
                                    currentPara.append('\n')
                                }
                            }
                            XmlPullParser.END_TAG -> {
                                val tag = parser.name
                                if (tag == "w:p" || tag == "p") {
                                    val txt = currentPara.toString().trim()
                                    if (txt.isNotEmpty()) {
                                        onParagraph(txt)
                                    }
                                    currentPara.setLength(0)
                                }
                            }
                        }
                        eventType = parser.next()
                    }
                    break
                }
                entry = zis.nextEntry
            }
        }
    }

    /**
     * Extracts binary .doc via Apache POI HWPFDocument, with automatic fallback for
     * DOCX/RTF/HTML/plain-text files that were saved with a .doc extension.
     */
    private fun extractLegacyDoc(context: Context, uri: Uri): String {
        // 1. Try true binary Word 97-2003 (.doc)
        try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val doc = HWPFDocument(stream)
                var extractor: WordExtractor? = null
                try {
                    extractor = WordExtractor(doc)
                    val text = extractor.text.orEmpty().trim()
                    if (text.isNotEmpty()) return text
                } finally {
                    try { extractor?.close() } catch (_: Exception) {}
                    try { doc.close() } catch (_: Exception) {}
                }
            }
        } catch (_: Throwable) {
            // Fall through to format fallbacks
        }

        // 2. Fallback: some ".doc" files are actually zipped .docx
        try {
            val sb = StringBuilder()
            context.contentResolver.openInputStream(uri)?.use { stream ->
                extractDocxStreaming(stream) { p ->
                    sb.append(p).append("\n\n")
                }
            }
            if (sb.isNotBlank()) return sb.toString()
        } catch (_: Throwable) {}

        // 3. Fallback: RTF or HTML or plain text saved with .doc extension
        val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.readBytes().toString(Charsets.UTF_8)
        }.orEmpty()

        return if (raw.trimStart().startsWith("{\\rtf")) {
            stripBasicRtf(raw)
        } else if (raw.contains("<html", ignoreCase = true) || raw.contains("<p>", ignoreCase = true)) {
            raw.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
        } else {
            raw
        }
    }

    private fun stripBasicRtf(rtf: String): String {
        return rtf
            .replace(Regex("\\\\par[d]?"), "\n")
            .replace(Regex("\\\\[a-zA-Z]+-?\\d* ?"), "")
            .replace("{", "")
            .replace("}", "")
            .trim()
    }

    private fun queryFilename(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) {
                val name = c.getString(idx)
                if (!name.isNullOrBlank()) return name
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "Document"
    }
}
