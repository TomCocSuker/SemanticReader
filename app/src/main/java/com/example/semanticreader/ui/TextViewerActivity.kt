package com.example.semanticreader.ui

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import androidx.lifecycle.lifecycleScope
import com.example.semanticreader.R
import com.example.semanticreader.databinding.ActivityTextViewerBinding
import com.example.semanticreader.model.Chunk
import com.example.semanticreader.model.Chunk_
import com.example.semanticreader.model.Document
import com.example.semanticreader.service.DocumentParser
import com.example.semanticreader.service.EmptyDocumentException
import com.example.semanticreader.service.ObjectBox
import com.example.semanticreader.service.TxtParser
import com.example.semanticreader.util.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TextViewerActivity : AppCompatActivity() {
    private lateinit var binding: ActivityTextViewerBinding
    private var documentId: Long = 0L
    private var documentType: String = "txt"

    data class TextPage(
        val pageNumber: Int,
        val text: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        AppSettings.applySavedLanguage(this)
        AppSettings.applySavedTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityTextViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ObjectBox.init(this)

        documentId = intent.getLongExtra("document_id", 0L)
        val fileUri = intent.getStringExtra("file_uri")
        val pageNumber = intent.getIntExtra("page_number", 1)
        documentType = resolveDocumentType(
            explicitType = intent.getStringExtra("document_type"),
            fallbackUri = fileUri
        )

        loadDocument(pageNumber)
    }

    private fun resolveDocumentType(explicitType: String?, fallbackUri: String?): String {
        if (!explicitType.isNullOrBlank()) return explicitType
        if (documentId > 0L) {
            val document = ObjectBox.store.boxFor(Document::class.java).get(documentId)
            if (!document?.type.isNullOrBlank()) return document!!.type
        }
        val uriLower = fallbackUri?.lowercase().orEmpty()
        return if (uriLower.endsWith(".txt")) "txt" else "unsupported"
    }

    private fun loadDocument(pageNumber: Int) {
        binding.progressText.visibility = View.VISIBLE
        binding.progressText.text = getString(R.string.loading_text)
        binding.textScrollView.visibility = View.GONE
        binding.emptyStateText.visibility = View.GONE

        lifecycleScope.launch(Dispatchers.IO) {
            val pagesFromChunks = loadPagesFromChunks()
            val pages = if (pagesFromChunks.isNotEmpty()) {
                pagesFromChunks
            } else {
                loadPagesDirectlyFromFile()
            }

            withContext(Dispatchers.Main) {
                renderTextPages(pages)
                val hasPages = pages.isNotEmpty()
                binding.progressText.visibility = View.GONE
                binding.textScrollView.visibility = if (hasPages) View.VISIBLE else View.GONE
                binding.emptyStateText.visibility = if (hasPages) View.GONE else View.VISIBLE
                binding.emptyStateText.text = if (hasPages) "" else getString(R.string.document_text_not_found)
                if (hasPages) {
                    binding.textScrollView.post {
                        scrollToTextPage(pageNumber)
                    }
                }
            }
        }
    }

    private fun renderTextPages(pages: List<TextPage>) {
        binding.textPageContainer.removeAllViews()
        val inflater = LayoutInflater.from(this)
        for (page in pages) {
            val pageView = inflater.inflate(R.layout.item_text_page, binding.textPageContainer, false)
            pageView.tag = page.pageNumber
            pageView.findViewById<TextView>(R.id.page_title).text = getString(R.string.page_title, page.pageNumber)
            pageView.findViewById<TextView>(R.id.page_body).text = page.text
            binding.textPageContainer.addView(pageView)
        }
    }

    private fun scrollToTextPage(pageNumber: Int) {
        val target = binding.textPageContainer.children.firstOrNull { it.tag == pageNumber }
        if (target != null) {
            binding.textScrollView.scrollTo(0, target.top)
        } else {
            binding.textScrollView.scrollTo(0, 0)
        }
    }

    private fun loadPagesFromChunks(): List<TextPage> {
        if (documentId <= 0L) return emptyList()
        return ObjectBox.store.boxFor(Chunk::class.java)
            .query()
            .equal(Chunk_.documentId, documentId)
            .build()
            .find()
            .groupBy { it.pageNumber }
            .toSortedMap()
            .mapNotNull { (page, chunks) ->
                val mergedText = chunks
                    .sortedBy { it.id }
                    .joinToString("\n\n") { it.text.trim() }
                    .trim()
                if (mergedText.isBlank()) null else TextPage(page, mergedText)
            }
    }

    private suspend fun loadPagesDirectlyFromFile(): List<TextPage> {
        val fileUri = intent.getStringExtra("file_uri") ?: return emptyList()
        val parser = createTextParser() ?: return emptyList()
        val pages = mutableListOf<TextPage>()
        return try {
            parser.parse(Uri.parse(fileUri)) { pageIdx, _, text ->
                val normalized = text.trim()
                if (normalized.isNotEmpty()) {
                    pages += TextPage(pageIdx, normalized)
                }
            }
            pages
        } catch (_: EmptyDocumentException) {
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun createTextParser(): DocumentParser? {
        return if (documentType == "txt") TxtParser(this) else null
    }
}
