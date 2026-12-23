package com.example.semanticreader.ui

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.view.children
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.semanticreader.R
import com.example.semanticreader.databinding.ActivityMainBinding
import com.example.semanticreader.model.Chunk
import com.example.semanticreader.model.Chunk_
import com.example.semanticreader.model.DocGroup
import com.example.semanticreader.model.DocGroup_
import com.example.semanticreader.model.Document
import com.example.semanticreader.model.Document_
import com.example.semanticreader.service.AppDatabase
import com.example.semanticreader.service.INDEXING_QUEUE_WORK_NAME
import com.example.semanticreader.service.KEY_DOCUMENT_ID
import com.example.semanticreader.service.KEY_FILE_NAME
import com.example.semanticreader.service.KEY_FILE_URI
import com.example.semanticreader.service.KEY_GROUP_ID
import com.example.semanticreader.service.EmbeddingEngine
import com.example.semanticreader.service.IndexingWorker
import com.example.semanticreader.service.ObjectBox
import com.example.semanticreader.service.RerankingEngine
import com.example.semanticreader.service.SearchEngine
import com.example.semanticreader.service.STATUS_CANCELLED
import com.example.semanticreader.service.STATUS_PARSING
import com.example.semanticreader.service.STATUS_QUEUED
import com.example.semanticreader.service.STATUS_READY
import com.example.semanticreader.service.STATUS_VECTORIZING
import com.example.semanticreader.service.isIndexingActiveStatus
import com.example.semanticreader.util.AppSettings
import com.example.semanticreader.util.AppTheme
import io.objectbox.Box
import io.objectbox.android.AndroidScheduler
import io.objectbox.query.QueryBuilder.StringOrder
import io.objectbox.reactive.DataSubscription
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var docBox: Box<Document>
    private lateinit var groupBox: Box<DocGroup>
    private lateinit var docAdapter: DocumentAdapter
    private lateinit var searchAdapter: SearchAdapter
    private var groupTileAdapter: GroupTileAdapter? = null
    private lateinit var searchEngine: SearchEngine
    private var embeddingEngine: EmbeddingEngine? = null
    private var rerankingEngine: RerankingEngine? = null
    private var docSubscription: DataSubscription? = null
    private var groupSubscription: DataSubscription? = null
    private var currentGroupId: Long? = null
    private var openedFolderId: Long? = null
    private var searchJob: Job? = null
    private var isAdvancedSearch: Boolean = false
    private var isTileView: Boolean = false
    private var tileDocSubscription: DataSubscription? = null  // reactive tile count updates

    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@registerForActivityResult
        val uniqueUris = uris.distinctBy { it.toString() }
        uniqueUris.forEach { uri ->
            try {
                contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // Ignore if we can't take persistable permissions
            }
        }
        enqueueIndexing(uniqueUris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppSettings.applySavedLanguage(this)
        AppSettings.applySavedTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(this)
        ObjectBox.init(this)
        requestNotificationPermission()
        docBox = ObjectBox.store.boxFor(Document::class.java)
        groupBox = ObjectBox.store.boxFor(com.example.semanticreader.model.DocGroup::class.java)

        setupUI()
        loadDocuments()
        refreshGroups()
    }

    private fun setupUI() {
        docAdapter = DocumentAdapter(emptyList(), { doc ->
            openDocumentAtPage(doc.filePath, 1, doc.id, doc.type)
        }, { doc ->
            showDocumentOptionsDialog(doc)
        })
        binding.documentListRecycler.layoutManager = LinearLayoutManager(this)
        binding.documentListRecycler.adapter = docAdapter

        searchAdapter = SearchAdapter(emptyList()) { result ->
            openDocumentAtPage(
                result.chunk.filePath,
                result.chunk.pageNumber,
                result.chunk.document.targetId,
                result.chunk.document.target?.type
            )
        }
        binding.searchResultsRecycler.layoutManager = LinearLayoutManager(this)
        binding.searchResultsRecycler.adapter = searchAdapter
        styleSearchOverlay()

        binding.addDocFab.setOnClickListener {
            if (isTileView && openedFolderId == null) {
                showCreateGroupDialog()
            } else {
                launchDocumentPicker()
            }
        }

        // Search mode toggle: Fast (vector) vs Advanced (vector + reranker)
        binding.searchModeToggle.check(R.id.btn_mode_vector)
        binding.searchModeToggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            isAdvancedSearch = checkedId == R.id.btn_mode_advanced
            if (isAdvancedSearch) {
                android.widget.Toast.makeText(
                    this,
                    getString(R.string.advanced_search_toast),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }

        binding.searchBar.setOnClickListener {
            showSearchOverlay()
        }

        binding.closeSearchButton.setOnClickListener {
            hideSearchOverlay()
        }

        binding.searchInput.setOnEditorActionListener { _, _, _ ->
            val query = binding.searchInput.text?.toString().orEmpty()
            hideKeyboard(binding.searchInput)
            binding.searchInput.clearFocus()
            performSearch(query)
            true
        }

        binding.groupChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            val selectedChipId = checkedIds.firstOrNull()
            if (selectedChipId == binding.chipAddGroup.id) {
                showCreateGroupDialog()
                binding.chipAll.isChecked = true
                currentGroupId = null
            } else if (selectedChipId == binding.chipAll.id) {
                currentGroupId = null
                loadDocuments()
            } else {
                val chip = findViewById<com.google.android.material.chip.Chip>(selectedChipId ?: -1)
                currentGroupId = chip?.tag as? Long
                loadDocuments()
            }
        }

        // View toggle: list ↔ tile grid
        binding.btnViewToggle.setOnClickListener {
            if (openedFolderId != null) return@setOnClickListener
            isTileView = !isTileView
            applyViewMode()
        }

        binding.btnBackToFolders.setOnClickListener {
            closeFolderContent()
        }

        binding.btnCancelIndexing.setOnClickListener {
            cancelIndexingQueue()
        }

        binding.btnCancelIndexingFolder.setOnClickListener {
            cancelIndexingQueue()
        }

        binding.btnSettings.setOnClickListener {
            showSettingsDialog()
        }

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.searchSheetOverlay.visibility == View.VISIBLE) {
                    hideSearchOverlay()
                } else if (openedFolderId != null) {
                    closeFolderContent()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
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
        styleGroupChip(binding.chipAll)
        styleGroupChip(binding.chipAddGroup)
    }

    private fun showSearchOverlay() {
        binding.searchBarShell.visibility = View.INVISIBLE
        binding.searchSheetOverlay.visibility = View.VISIBLE
        binding.searchSheetOverlay.alpha = 1f
        binding.addDocFab.hide()
        binding.searchInput.requestFocus()
        showKeyboard(binding.searchInput)
    }

    private fun hideSearchOverlay() {
        hideKeyboard(binding.searchInput)
        binding.searchInput.clearFocus()
        binding.searchSheetOverlay.visibility = View.GONE
        binding.searchBarShell.visibility = View.VISIBLE
        binding.addDocFab.show()
    }

    private fun styleModeButton(button: com.google.android.material.button.MaterialButton) {
        button.backgroundTintList = AppCompatResources.getColorStateList(this, R.color.search_mode_button_bg)
        button.strokeColor = AppCompatResources.getColorStateList(this, R.color.search_mode_button_stroke)
        button.setTextColor(AppCompatResources.getColorStateList(this, R.color.search_mode_button_text))
    }

    private fun styleGroupChip(chip: com.google.android.material.chip.Chip) {
        chip.chipBackgroundColor = AppCompatResources.getColorStateList(this, R.color.chip_glass_bg)
        chip.chipStrokeColor = AppCompatResources.getColorStateList(this, R.color.chip_glass_stroke)
        chip.setTextColor(AppCompatResources.getColorStateList(this, R.color.chip_glass_text))
        chip.chipStrokeWidth = resources.displayMetrics.density
    }

    private fun showKeyboard(view: View) {
        val imm = getSystemService(InputMethodManager::class.java)
        imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard(view: View) {
        val imm = getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun launchDocumentPicker() {
        filePicker.launch(arrayOf(
            "application/pdf",
            "text/plain"           // .txt
        ))
    }

    /** Switches between list view and tile grid view.
     *  Only the chip scroll area animates — the action buttons (end-anchored) never move.
     */
    private fun applyViewMode() {
        val chipBar = binding.groupScrollView
        if (isTileView) {
            openedFolderId = null
            currentGroupId = null
            // Chips slide up + fade out
            chipBar.animate()
                .translationY(-chipBar.height.toFloat().coerceAtLeast(48f))
                .alpha(0f)
                .setDuration(200)
                .withEndAction { chipBar.visibility = View.INVISIBLE }
                .start()

            binding.documentListRecycler.visibility = View.GONE
            binding.folderContentHeader.visibility = View.GONE
            binding.headerRow.visibility = View.VISIBLE
            binding.groupTileRecycler.visibility = View.VISIBLE
            binding.groupTileRecycler.alpha = 0f
            binding.groupTileRecycler.animate().alpha(1f).setDuration(180).start()

            // Show "list" icon to indicate pressing returns to list mode
            binding.btnViewToggle.setImageResource(R.drawable.ic_list_view)
            binding.addDocFab.contentDescription = getString(R.string.create_folder)
            subscribeTileUpdates()
        } else {
            openedFolderId = null
            currentGroupId = null
            // Chips slide down + fade in
            binding.headerRow.visibility = View.VISIBLE
            binding.folderContentHeader.visibility = View.GONE
            chipBar.translationY = -chipBar.height.toFloat().coerceAtLeast(48f)
            chipBar.alpha = 0f
            chipBar.visibility = View.VISIBLE
            chipBar.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(200)
                .start()

            binding.groupTileRecycler.animate()
                .alpha(0f)
                .setDuration(140)
                .withEndAction { binding.groupTileRecycler.visibility = View.GONE }
                .start()
            binding.documentListRecycler.visibility = View.VISIBLE
            binding.documentListRecycler.alpha = 0f
            binding.documentListRecycler.animate().alpha(1f).setDuration(180).start()

            // Show "grid" icon to indicate pressing switches to tile mode
            binding.btnViewToggle.setImageResource(R.drawable.ic_grid_view)
            binding.addDocFab.contentDescription = getString(R.string.add_document)
            tileDocSubscription?.cancel()
            tileDocSubscription = null
            binding.chipAll.isChecked = true
            loadDocuments()
        }
    }

    /**
     * Subscribes to ALL document changes reactively so tile counts stay fresh.
     * Called when entering tile mode; cancelled when leaving.
     */
    private fun subscribeTileUpdates() {
        tileDocSubscription?.cancel()
        tileDocSubscription = docBox.query().build()
            .subscribe()
            .on(AndroidScheduler.mainThread())
            .observer { _ ->
                // Any doc change — recompute counts and refresh tiles
                if (isTileView && openedFolderId == null) {
                    refreshTileCounts()
                }
            }
    }

    /** Recomputes doc counts per group and notifies tile adapter. */
    private fun refreshTileCounts() {
        val groups = groupBox.query()
            .order(DocGroup_.sortOrder)
            .build()
            .find()

        val counts = groups.associate { group ->
            group.id to docBox.query()
                .equal(Document_.groupId, group.id)
                .build()
                .find()
                .count { isSupportedDocumentType(it.type) }
        }

        if (groupTileAdapter == null) {
            setupTileAdapter(groups, counts)
        } else {
            groupTileAdapter!!.updateData(groups, counts)
        }
    }

    /** Creates the tile adapter and attaches it to the RecyclerView (once). */
    private fun setupTileAdapter(groups: List<DocGroup>, counts: Map<Long, Int>) {
        groupTileAdapter = GroupTileAdapter(
            groups = groups,
            docCounts = counts,
            onClick = { group ->
                openFolderContent(group)
            },
            onLongClick = { _ ->
                openGroupManager()
            }
        )
        binding.groupTileRecycler.layoutManager = GridLayoutManager(this, 2)
        binding.groupTileRecycler.adapter = groupTileAdapter
    }

    private fun openFolderContent(group: DocGroup) {
        openedFolderId = group.id
        currentGroupId = group.id
        isTileView = true
        binding.folderContentTitle.text = group.name
        binding.headerRow.visibility = View.GONE
        binding.groupTileRecycler.visibility = View.GONE
        binding.folderContentHeader.visibility = View.VISIBLE
        binding.documentListRecycler.visibility = View.VISIBLE
        binding.documentListRecycler.alpha = 0f
        binding.documentListRecycler.animate().alpha(1f).setDuration(180).start()
        binding.addDocFab.contentDescription = getString(R.string.add_document)
        loadDocuments()
    }

    private fun closeFolderContent() {
        openedFolderId = null
        currentGroupId = null
        binding.folderContentHeader.visibility = View.GONE
        binding.documentListRecycler.visibility = View.GONE
        binding.headerRow.visibility = View.VISIBLE
        binding.groupScrollView.visibility = View.INVISIBLE
        binding.groupTileRecycler.visibility = View.VISIBLE
        binding.groupTileRecycler.alpha = 0f
        binding.groupTileRecycler.animate().alpha(1f).setDuration(180).start()
        binding.addDocFab.contentDescription = getString(R.string.create_folder)
        subscribeTileUpdates()
        refreshTileCounts()
    }

    private fun loadDocuments() {
        docSubscription?.cancel()
        docSubscription = docBox.query().build()
            .subscribe()
            .on(AndroidScheduler.mainThread())
            .observer { docs ->
                val visibleDocs = docs.filter { document ->
                    isSupportedDocumentType(document.type) &&
                        (currentGroupId == null || currentGroupId == 0L || document.groupId == currentGroupId)
                }
                docAdapter.updateData(visibleDocs)
                updateIndexingUi(docs)
            }
    }

    private fun updateIndexingUi(documents: List<Document>) {
        val hasActiveQueue = documents.any { isIndexingActiveStatus(it.status) }
        binding.btnCancelIndexing.visibility = if (hasActiveQueue) View.VISIBLE else View.GONE
        binding.btnCancelIndexingFolder.visibility = if (hasActiveQueue) View.VISIBLE else View.GONE
    }

    private fun openDocumentAtPage(
        filePath: String,
        page: Int,
        docId: Long = 0L,
        documentType: String? = null
    ) {
        val uri = Uri.parse(filePath)
        val normalizedType = normalizeDocumentType(documentType, filePath)
        if (!isSupportedDocumentType(normalizedType)) {
            android.widget.Toast.makeText(
                this,
                getString(R.string.unsupported_document_type),
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }
        val targetActivity = if (normalizedType == "pdf") {
            PdfViewerActivity::class.java
        } else {
            TextViewerActivity::class.java
        }
        val intent = android.content.Intent(this, targetActivity).apply {
            data = uri
            putExtra("file_uri", filePath)
            putExtra("page_number", page)
            putExtra("document_id", docId)
            putExtra("document_type", normalizedType)
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (e: SecurityException) {
            android.widget.Toast.makeText(this, getString(R.string.permission_lost_readd_file), android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun normalizeDocumentType(documentType: String?, filePath: String): String {
        if (!documentType.isNullOrBlank()) {
            return documentType
        }
        val lower = filePath.lowercase()
        return when {
            lower.endsWith(".pdf") -> "pdf"
            else -> "txt"
        }
    }

    private fun isSupportedDocumentType(documentType: String): Boolean {
        return documentType == "pdf" || documentType == "txt"
    }

    private fun performSearch(query: String) {
        // Cancel any in-flight search before starting a new one.
        // Previous coroutine will stop at the next ensureActive() checkpoint.
        searchJob?.cancel()
        searchJob = null

        searchJob = lifecycleScope.launch(Dispatchers.IO) {
            try {
                if (!ensureSearchEngine()) {
                    return@launch
                }
                val results = if (isAdvancedSearch) {
                    searchEngine.hybridSearch(query, groupId = currentGroupId)
                } else {
                    searchEngine.vectorSearch(query, groupId = currentGroupId)
                }
                withContext(Dispatchers.Main) {
                    searchAdapter.updateData(
                        results.filter { result ->
                            isSupportedDocumentType(result.chunk.document.target?.type ?: "")
                        }
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Normal — new query superseded this one
            } catch (e: Exception) {
                android.util.Log.e("MainActivity", "Search error: ${e.message}")
            }
        }
    }

    private suspend fun ensureSearchEngine(): Boolean {
        if (::searchEngine.isInitialized) return true
        return try {
            val emb = embeddingEngine ?: EmbeddingEngine(this@MainActivity).also { embeddingEngine = it }
            val rer = rerankingEngine ?: RerankingEngine(this@MainActivity).also { rerankingEngine = it }
            val ftsDao = AppDatabase.getDatabase(this@MainActivity).ftsDao()
            searchEngine = SearchEngine(
                ObjectBox.store.boxFor(com.example.semanticreader.model.Chunk::class.java),
                ftsDao,
                emb,
                rer
            )
            android.util.Log.d("MainActivity", "SearchEngine ready")
            true
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Search initialization failed", e)
            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(
                    this@MainActivity,
                    getString(R.string.search_init_failed, e.message ?: e.javaClass.simpleName),
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
            false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        searchJob?.cancel()
        searchJob = null
        docSubscription?.cancel()
        groupSubscription?.cancel()
        tileDocSubscription?.cancel()
        lifecycleScope.launch(Dispatchers.IO) {
            try { rerankingEngine?.close() } catch (_: Exception) {}
            try { embeddingEngine?.close() } catch (_: Exception) {}
        }
    }

    private fun refreshGroups() {
        groupSubscription?.cancel()
        groupSubscription = groupBox.query()
            .order(DocGroup_.sortOrder)
            .build()
            .subscribe()
            .on(AndroidScheduler.mainThread())
            .observer { groups ->
                updateGroupChips(groups)
                if (isTileView && openedFolderId == null) {
                    refreshTileCounts()
                }
                // Tile counts are kept fresh by tileDocSubscription; no need to reload here
            }
    }

    private fun updateGroupChips(groups: List<DocGroup>) {
        val chipsToRemove = mutableListOf<android.view.View>()
        for (i in 0 until binding.groupChipGroup.childCount) {
            val child = binding.groupChipGroup.getChildAt(i)
            if (child.id != binding.chipAll.id && child.id != binding.chipAddGroup.id) {
                chipsToRemove.add(child)
            }
        }
        chipsToRemove.forEach { binding.groupChipGroup.removeView(it) }

        groups.forEach { group ->
            val chip = com.google.android.material.chip.Chip(this).apply {
                text = group.name
                isCheckable = true
                tag = group.id
                setOnLongClickListener {
                    openGroupManager()
                    true
                }
            }
            styleGroupChip(chip)
            binding.groupChipGroup.addView(chip, binding.groupChipGroup.childCount - 1)
        }
    }

    private fun openGroupManager() {
        startActivity(android.content.Intent(this, GroupManagerActivity::class.java))
    }

    private fun showCreateGroupDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_group_create, null)
        val input = dialogView.findViewById<AppCompatEditText>(R.id.group_name_input).apply {
            highlightColor = AppSettings.resolveThemeColor(this@MainActivity, R.attr.colorGlassStrokeSoft)
        }

        val dialog = createMatteDialog(dialogView)

        fun createAndClose() {
            val name = input.text?.toString()?.trim().orEmpty()
            if (name.isNotEmpty()) {
                val maxOrder = groupBox.all.maxOfOrNull { it.sortOrder } ?: -1
                val group = DocGroup().apply {
                    this.name = name
                    this.sortOrder = maxOrder + 1
                }
                groupBox.put(group)
                dialog.dismiss()
            }
        }

        input.setOnEditorActionListener { _, _, _ ->
            createAndClose()
            true
        }
        dialogView.findViewById<View>(R.id.cancel_button).setOnClickListener {
            dialog.dismiss()
        }
        dialogView.findViewById<View>(R.id.create_button).setOnClickListener {
            createAndClose()
        }
        dialog.show()
    }

    private fun enqueueIndexing(uris: List<Uri>) {
        lifecycleScope.launch(Dispatchers.IO) {
            val workManager = WorkManager.getInstance(this@MainActivity)
            val targetGroupId = currentGroupId ?: 0L

            uris.forEach { uri ->
                val fileName = getFileName(uri)
                val fileType = normalizeDocumentType(null, fileName)
                if (!isSupportedDocumentType(fileType)) {
                    return@forEach
                }

                val document = prepareDocumentForIndexing(
                    uri = uri,
                    fileName = fileName,
                    fileType = fileType,
                    groupId = targetGroupId
                )

                val inputData = workDataOf(
                    KEY_FILE_URI to uri.toString(),
                    KEY_FILE_NAME to fileName,
                    KEY_GROUP_ID to document.groupId,
                    KEY_DOCUMENT_ID to document.id
                )

                val workRequest = OneTimeWorkRequestBuilder<IndexingWorker>()
                    .setInputData(inputData)
                    .build()

                workManager.enqueueUniqueWork(
                    INDEXING_QUEUE_WORK_NAME,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    workRequest
                )
            }
        }
    }

    private fun prepareDocumentForIndexing(
        uri: Uri,
        fileName: String,
        fileType: String,
        groupId: Long
    ): Document {
        val existingDocument = docBox.query()
            .equal(Document_.filePath, uri.toString(), StringOrder.CASE_SENSITIVE)
            .build()
            .findFirst()

        val document = existingDocument ?: Document()
        document.fileName = fileName
        document.filePath = uri.toString()
        document.type = fileType
        document.groupId = groupId
        document.toGroup.targetId = groupId
        document.status = STATUS_QUEUED
        document.progress = 0
        docBox.put(document)
        return document
    }

    private fun cancelIndexingQueue() {
        WorkManager.getInstance(this).cancelUniqueWork(INDEXING_QUEUE_WORK_NAME)
        lifecycleScope.launch(Dispatchers.IO) {
            docBox.all
                .filter { isIndexingActiveStatus(it.status) }
                .forEach { document ->
                    document.status = STATUS_CANCELLED
                    document.progress = 0
                    docBox.put(document)
                }

            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(
                    this@MainActivity,
                    getString(R.string.indexing_cancelled),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun showDocumentOptionsDialog(doc: Document) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_document_actions, null)
        dialogView.findViewById<TextView>(R.id.dialog_file_name).text = doc.fileName

        val dialog = createMatteDialog(dialogView)

        dialogView.findViewById<View>(R.id.action_move).setOnClickListener {
            dialog.dismiss()
            showMoveToGroupDialog(doc)
        }

        dialogView.findViewById<View>(R.id.action_delete).setOnClickListener {
            dialog.dismiss()
            confirmDelete(doc)
        }

        dialogView.findViewById<View>(R.id.cancel_button).setOnClickListener {
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun confirmDelete(doc: Document) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_document_delete, null)
        dialogView.findViewById<TextView>(R.id.document_name).text = doc.fileName
        val dialog = createMatteDialog(dialogView)
        dialogView.findViewById<View>(R.id.cancel_button).setOnClickListener {
            dialog.dismiss()
        }
        dialogView.findViewById<View>(R.id.delete_button).setOnClickListener {
            dialog.dismiss()
            deleteDocument(doc)
        }
        dialog.show()
    }

    private fun showMoveToGroupDialog(doc: Document) {
        val groups = groupBox.all
        if (groups.isEmpty()) {
            android.widget.Toast.makeText(this, getString(R.string.create_group_first), android.widget.Toast.LENGTH_SHORT).show()
            return
        }

        val dialogView = layoutInflater.inflate(R.layout.dialog_move_to_group, null)
        dialogView.findViewById<TextView>(R.id.dialog_file_name).text = doc.fileName
        val groupList = dialogView.findViewById<android.widget.LinearLayout>(R.id.group_list)

        val dialog = createMatteDialog(dialogView)

        groups.forEach { group ->
            val row = layoutInflater.inflate(R.layout.item_move_group_row, groupList, false)
            row.findViewById<TextView>(R.id.group_icon).text = group.icon.takeIf { it.isNotEmpty() } ?: "📁"
            row.findViewById<TextView>(R.id.group_name).text = group.name
            row.setOnClickListener {
                doc.groupId = group.id
                doc.toGroup.targetId = group.id
                docBox.put(doc)
                dialog.dismiss()
            }
            groupList.addView(row)
        }

        dialogView.findViewById<View>(R.id.cancel_button).setOnClickListener {
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun showSettingsDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_settings, null)
        val themeChipGroup = dialogView.findViewById<com.google.android.material.chip.ChipGroup>(R.id.theme_chip_group)
        val languageToggle = dialogView.findViewById<com.google.android.material.button.MaterialButtonToggleGroup>(R.id.language_toggle)
        val englishButton = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_language_english)
        val russianButton = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_language_russian)
        val currentTheme = AppSettings.getSavedTheme(this)
        val currentLanguage = AppSettings.getSavedLanguage(this)

        styleModeButton(englishButton)
        styleModeButton(russianButton)

        AppTheme.entries.forEach { theme ->
            val chip = com.google.android.material.chip.Chip(this).apply {
                id = View.generateViewId()
                text = getString(theme.labelRes)
                tag = theme
                isCheckable = true
            }
            styleGroupChip(chip)
            themeChipGroup.addView(chip)
            if (theme == currentTheme) {
                chip.isChecked = true
            }
        }

        languageToggle.check(
            if (currentLanguage == "ru") R.id.btn_language_russian else R.id.btn_language_english
        )

        val dialog = createMatteDialog(dialogView)

        dialogView.findViewById<View>(R.id.cancel_button).setOnClickListener {
            dialog.dismiss()
        }

        dialogView.findViewById<View>(R.id.apply_button).setOnClickListener {
            val selectedTheme = themeChipGroup.children
                .mapNotNull { child -> (child as? com.google.android.material.chip.Chip)?.takeIf { it.isChecked }?.tag as? AppTheme }
                .firstOrNull() ?: currentTheme
            val selectedLanguage = if (languageToggle.checkedButtonId == R.id.btn_language_russian) "ru" else "en"

            var changed = false
            if (selectedTheme != currentTheme) {
                AppSettings.saveTheme(this, selectedTheme)
                changed = true
            }
            if (selectedLanguage != currentLanguage) {
                AppSettings.saveLanguage(this, selectedLanguage)
                AppSettings.applySavedLanguage(this)
                changed = true
            }

            dialog.dismiss()
            if (changed) {
                recreate()
            }
        }
        dialog.show()
    }

    private fun deleteDocument(doc: Document) {
        lifecycleScope.launch(Dispatchers.IO) {
            val chunkBox = ObjectBox.store.boxFor(Chunk::class.java)
            val ftsDao = AppDatabase.getDatabase(this@MainActivity).ftsDao()
            
            // 1. Get all chunks of this document
            // When using ToOne<Document> document, ObjectBox generates Chunk_.documentId
            val chunks = chunkBox.query()
                .equal(Chunk_.documentId, doc.id)
                .build()
                .find()
            val chunkIds = chunks.map { it.id }
            
            // 2. Delete from FTS
            ftsDao.deleteByIds(chunkIds)
            
            // 3. Delete from ObjectBox
            chunkBox.remove(*chunkIds.toLongArray())
            docBox.remove(doc.id)
        }
    }

    private fun requestNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            val permission = android.Manifest.permission.POST_NOTIFICATIONS
            if (checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(permission), 102)
            }
        }
    }

    private fun getFileName(uri: Uri): String {
        var name = getString(R.string.unknown_file_name)
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0 && cursor.moveToFirst()) {
                name = cursor.getString(nameIndex)
            }
        }
        return name
    }
}
