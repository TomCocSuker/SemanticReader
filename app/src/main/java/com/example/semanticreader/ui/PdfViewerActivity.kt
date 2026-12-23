package com.example.semanticreader.ui

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import com.example.semanticreader.databinding.ActivityPdfViewerBinding
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.core.view.children
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.semanticreader.model.Chunk
import com.example.semanticreader.model.Chunk_
import com.example.semanticreader.model.Document
import com.example.semanticreader.R
import com.example.semanticreader.service.AppDatabase
import com.example.semanticreader.service.DocumentParser
import com.example.semanticreader.service.EmptyDocumentException
import com.example.semanticreader.service.EmbeddingEngine
import com.example.semanticreader.service.ObjectBox
import com.example.semanticreader.service.RerankingEngine
import com.example.semanticreader.service.SearchEngine
import com.example.semanticreader.service.TxtParser
import com.example.semanticreader.util.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PdfViewerActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPdfViewerBinding
    private lateinit var searchEngine: SearchEngine
    private lateinit var searchAdapter: SearchAdapter
    private var documentId: Long = 0L
    private var documentType: String = "pdf"
    private var isAdvancedSearch: Boolean = false
    private var searchJob: Job? = null

    data class TextPage(
        val pageNumber: Int,
        val text: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        AppSettings.applySavedLanguage(this)
        AppSettings.applySavedTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityPdfViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ObjectBox.init(this)
        
        // Hide status and navigation bars for immersive reading
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.WindowInsetsControllerCompat(window, binding.root).let { controller ->
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.statusBars() or androidx.core.view.WindowInsetsCompat.Type.navigationBars())
            controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val fileUri = intent.getStringExtra("file_uri")
        val pageNumber = intent.getIntExtra("page_number", 1)
        documentId = intent.getLongExtra("document_id", 0L)
        documentType = resolveDocumentType(
            explicitType = intent.getStringExtra("document_type"),
            fallbackUri = fileUri
        )
        
        // Hide search chrome initially
        binding.searchBarShell.visibility = android.view.View.GONE
        binding.searchSheetOverlay.visibility = View.GONE
        binding.searchBar.setOnClickListener {
            showSearchOverlay()
        }
        binding.closeSearchButton.setOnClickListener { hideSearchOverlay() }
        if (fileUri != null) {
            val uri = Uri.parse(fileUri)
            if (documentType == "pdf") {
                showPdfDocument(uri, pageNumber)
            } else {
                showTextDocument(pageNumber)
            }
        }

        setupSearch()
        styleSearchOverlay()

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.searchSheetOverlay.visibility == View.VISIBLE) {
                    hideSearchOverlay()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
    }

    private fun resolveDocumentType(explicitType: String?, fallbackUri: String?): String {
        if (!explicitType.isNullOrBlank()) {
            return explicitType
        }
        if (documentId > 0L) {
            val document = ObjectBox.store.boxFor(Document::class.java).get(documentId)
            if (!document?.type.isNullOrBlank()) {
                return document!!.type
            }
        }
        val uriLower = fallbackUri?.lowercase().orEmpty()
        return when {
            uriLower.endsWith(".pdf") -> "pdf"
            uriLower.endsWith(".docx") -> "docx"
            uriLower.endsWith(".doc") -> "doc"
            else -> "txt"
        }
    }

    private fun showPdfDocument(uri: Uri, pageNumber: Int) {
        binding.searchBarShell.visibility = View.GONE
        binding.searchSheetOverlay.visibility = View.GONE
        binding.pdfView.visibility = View.VISIBLE
        binding.textScrollView.visibility = View.GONE
        binding.emptyStateText.visibility = View.GONE
        binding.pdfView.fromUri(uri)
            .defaultPage(pageNumber - 1)
            .enableSwipe(true)
            .swipeHorizontal(false)
            .enableDoubletap(true)
            .onTap {
                toggleSearchBar()
                true
            }
            .spacing(10)
            .scrollHandle(com.github.barteksc.pdfviewer.scroll.DefaultScrollHandle(this))
            .load()
    }

    private fun showTextDocument(pageNumber: Int) {
        binding.searchBarShell.visibility = View.VISIBLE
        binding.searchSheetOverlay.visibility = View.GONE
        binding.pdfView.visibility = View.GONE
        binding.textScrollView.visibility = View.GONE
        binding.emptyStateText.visibility = View.VISIBLE
        binding.emptyStateText.text = getString(R.string.loading_text)

        lifecycleScope.launch(Dispatchers.IO) {
            val pagesFromChunks = loadPagesFromChunks()
            val pages = if (pagesFromChunks.isNotEmpty()) {
                pagesFromChunks
            } else {
                loadPagesDirectlyFromFile()
            }

            withContext(Dispatchers.Main) {
                val hasPages = pages.isNotEmpty()
                renderTextPages(pages)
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
        val inflater = layoutInflater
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
            binding.textScrollView.smoothScrollTo(0, target.top)
        } else {
            binding.textScrollView.scrollTo(0, 0)
        }
    }

    private fun loadPagesFromChunks(): List<TextPage> {
        val chunkBox = ObjectBox.store.boxFor(Chunk::class.java)
        val pages = if (documentId > 0L) {
            chunkBox.query()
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
        } else {
            emptyList()
        }
        return pages
    }

    private suspend fun loadPagesDirectlyFromFile(): List<TextPage> {
        val fileUri = intent.getStringExtra("file_uri") ?: return emptyList()
        val pages = mutableListOf<TextPage>()
        val parser = createTextParser() ?: return emptyList()
        return try {
            parser.parse(Uri.parse(fileUri)) { pageIdx, _, text ->
                val normalized = text.trim()
                if (normalized.isNotEmpty()) {
                    pages += TextPage(pageIdx, normalized)
                }
            }
            pages
        } catch (e: EmptyDocumentException) {
            android.util.Log.w("PdfViewerActivity", "No text in viewer fallback: ${e.message}")
            emptyList()
        } catch (e: Exception) {
            android.util.Log.e("PdfViewerActivity", "Fallback parsing failed: ${e.message}", e)
            emptyList()
        }
    }

    private fun createTextParser(): DocumentParser? {
        return if (documentType == "txt") TxtParser(this) else null
    }

    private fun toggleSearchBar() {
        if (binding.searchBarShell.visibility == android.view.View.VISIBLE) {
            hideSearchOverlay()
            binding.searchBarShell.animate()
                .alpha(0f)
                .translationY(-binding.searchBarShell.height.toFloat())
                .withEndAction { 
                    binding.searchBarShell.visibility = android.view.View.GONE
                }
                .duration = 200
        } else {
            binding.searchBarShell.visibility = android.view.View.VISIBLE
            binding.searchBarShell.alpha = 0f
            binding.searchBarShell.translationY = -binding.searchBarShell.height.toFloat()
            binding.searchBarShell.animate()
                .alpha(1f)
                .translationY(0f)
                .duration = 200
        }
    }

    private fun setupSearch() {
        searchAdapter = SearchAdapter(emptyList()) { result ->
            if (documentType == "pdf") {
                binding.pdfView.jumpTo(result.chunk.pageNumber - 1)
            } else {
                binding.textScrollView.post {
                    scrollToTextPage(result.chunk.pageNumber)
                }
            }
            hideSearchOverlay()
        }
        binding.searchResultsRecycler.layoutManager = LinearLayoutManager(this)
        binding.searchResultsRecycler.adapter = searchAdapter

        binding.searchModeToggle.check(R.id.btn_mode_vector)
        binding.searchModeToggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            isAdvancedSearch = checkedId == R.id.btn_mode_advanced
        }

        binding.searchInput.setOnEditorActionListener { _, _, _ ->
            val query = binding.searchInput.text?.toString().orEmpty()
            hideKeyboard(binding.searchInput)
            binding.searchInput.clearFocus()
            performInDocSearch(query)
            true
        }
    }

    private fun styleSearchOverlay() {
        binding.searchBar.setBackgroundColor(Color.TRANSPARENT)
        binding.searchSheetOverlay.setOnClickListener { }
        binding.searchSheetContainer.setOnClickListener { }
        binding.searchInput.apply {
            setTextColor(AppSettings.resolveThemeColor(context, R.attr.colorGlassTextPrimary))
            setHintTextColor(AppSettings.resolveThemeColor(context, R.attr.colorGlassTextSecondary))
            highlightColor = AppSettings.resolveThemeColor(context, R.attr.colorGlassStrokeSoft)
        }
        styleModeButton(binding.btnModeVector)
        styleModeButton(binding.btnModeAdvanced)
    }

    private fun styleModeButton(button: com.google.android.material.button.MaterialButton) {
        button.backgroundTintList = AppCompatResources.getColorStateList(this, R.color.search_mode_button_bg)
        button.strokeColor = AppCompatResources.getColorStateList(this, R.color.search_mode_button_stroke)
        button.setTextColor(AppCompatResources.getColorStateList(this, R.color.search_mode_button_text))
    }

    private fun showSearchOverlay() {
        binding.searchBarShell.visibility = View.INVISIBLE
        binding.searchSheetOverlay.visibility = View.VISIBLE
        binding.searchInput.requestFocus()
        showKeyboard(binding.searchInput)
    }

    private fun hideSearchOverlay() {
        hideKeyboard(binding.searchInput)
        binding.searchInput.clearFocus()
        binding.searchSheetOverlay.visibility = View.GONE
        if (documentType == "txt" || binding.searchBarShell.visibility != View.GONE) {
            binding.searchBarShell.visibility = View.VISIBLE
        }
    }

    private fun showKeyboard(view: View) {
        val imm = getSystemService(InputMethodManager::class.java)
        imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard(view: View) {
        val imm = getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun performInDocSearch(query: String) {
        searchJob?.cancel()
        searchJob = lifecycleScope.launch(Dispatchers.IO) {
            if (!ensureSearchEngine()) {
                return@launch
            }
            val results = if (isAdvancedSearch) {
                searchEngine.hybridSearch(query, docId = documentId, topK = 15)
            } else {
                searchEngine.vectorSearch(query, docId = documentId, topK = 15)
            }
            withContext(Dispatchers.Main) {
                searchAdapter.updateData(results)
            }
        }
    }

    private suspend fun ensureSearchEngine(): Boolean {
        if (::searchEngine.isInitialized) return true
        return try {
            val embeddingEngine = EmbeddingEngine(this@PdfViewerActivity)
            val rerankingEngine = RerankingEngine(this@PdfViewerActivity)
            val ftsDao = AppDatabase.getDatabase(this@PdfViewerActivity).ftsDao()
            searchEngine = SearchEngine(
                ObjectBox.store.boxFor(Chunk::class.java),
                ftsDao,
                embeddingEngine,
                rerankingEngine
            )
            true
        } catch (e: Exception) {
            android.util.Log.e("PdfViewerActivity", "Search initialization failed", e)
            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(
                    this@PdfViewerActivity,
                    getString(R.string.search_init_failed, e.message ?: e.javaClass.simpleName),
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
            false
        }
    }

    override fun onDestroy() {
        searchJob?.cancel()
        super.onDestroy()
    }
}
