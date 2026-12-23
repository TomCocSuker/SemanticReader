package com.example.semanticreader.service

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.nio.charset.Charset
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

interface DocumentParser {
    suspend fun parse(uri: Uri, onPageParsed: suspend (Int, Int, String) -> Unit)
}

class EmptyDocumentException(message: String) : IllegalStateException(message)

class PdfParser(private val context: Context) : DocumentParser {
    override suspend fun parse(uri: Uri, onPageParsed: suspend (Int, Int, String) -> Unit) {
        context.contentResolver.openInputStream(uri)?.use { inputStream ->
            PDDocument.load(inputStream).use { document ->
                val stripper = PDFTextStripper()
                val totalPages = document.numberOfPages
                android.util.Log.d("PdfParser", "Total pages: $totalPages")

                if (totalPages == 0) {
                    throw EmptyDocumentException("PDF document is empty")
                }

                for (i in 1..totalPages) {
                    currentCoroutineContext().ensureActive()
                    stripper.startPage = i
                    stripper.endPage = i
                    val text = stripper.getText(document)
                    onPageParsed(i, totalPages, text)
                }
            }
        }
    }
}

class TxtParser(private val context: Context) : DocumentParser {
    override suspend fun parse(uri: Uri, onPageParsed: suspend (Int, Int, String) -> Unit) {
        context.contentResolver.openInputStream(uri)?.use { inputStream ->
            // Detection logic (Simplified: try UTF-8 then Windows-1251)
            val content = inputStream.readBytes()
            val text = try {
                String(content, Charset.forName("UTF-8"))
            } catch (e: Exception) {
                String(content, Charset.forName("Windows-1251"))
            }
            
            // For TXT, we treat the whole thing as one "page" or split by lines/blocks
            // To be consistent with PDF, let's say every 1000 lines is a "page"
            val lines = text.lines()
            val pageSize = 100
            val totalPages = (lines.size + pageSize - 1) / pageSize

            if (totalPages == 0) {
                throw EmptyDocumentException("TXT document is empty")
            }

            for (i in 0 until totalPages) {
                currentCoroutineContext().ensureActive()
                val start = i * pageSize
                val end = minOf((i + 1) * pageSize, lines.size)
                val pageText = lines.subList(start, end).joinToString("\n")
                onPageParsed(i + 1, totalPages, pageText)
            }
        }
    }
}
