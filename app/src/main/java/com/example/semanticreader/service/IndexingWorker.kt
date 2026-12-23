package com.example.semanticreader.service

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

import android.content.Context
import android.net.Uri
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.semanticreader.model.Chunk
import com.example.semanticreader.model.Chunk_
import com.example.semanticreader.model.Document
import com.example.semanticreader.model.Document_
import com.example.semanticreader.util.TextChunker
import com.example.semanticreader.util.TextCleaner
import io.objectbox.query.QueryBuilder.StringOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class IndexingWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val embeddingEngine by lazy {
        EmbeddingEngine(context)
    }
    private val chunker = TextChunker()
    private val NOTIFICATION_ID = 101
    private val CHANNEL_ID = "indexing_channel"

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val fileUriString = inputData.getString(KEY_FILE_URI) ?: return@withContext Result.failure()
        val fileUri = Uri.parse(fileUriString)
        val fileName = inputData.getString(KEY_FILE_NAME) ?: applicationContext.getString(com.example.semanticreader.R.string.unknown_file_name)
        val groupId = inputData.getLong(KEY_GROUP_ID, 0L)
        val documentId = inputData.getLong(KEY_DOCUMENT_ID, 0L)
        val fileNameLower = fileName.lowercase()
        val isPdf  = fileNameLower.endsWith(".pdf")
        val isTxt = fileNameLower.endsWith(".txt")

        ObjectBox.init(applicationContext)
        PDFBoxResourceLoader.init(applicationContext)

        val docBox = ObjectBox.store.boxFor(Document::class.java)
        val chunkBox = ObjectBox.store.boxFor(Chunk::class.java)
        val ftsDao = AppDatabase.getDatabase(applicationContext).ftsDao()

        val document = resolveDocument(
            docBox = docBox,
            documentId = documentId,
            fileName = fileName,
            fileUriString = fileUriString,
            groupId = groupId,
            isPdf = isPdf,
            isTxt = isTxt
        )

        if (!isPdf && !isTxt) {
            android.util.Log.w("IndexingWorker", "Unsupported document type: $fileName")
            document.status = STATUS_ERROR
            document.progress = 0
            docBox.put(document)
            return@withContext Result.success()
        }

        try {
            cleanupDuplicateDocuments(
                docBox = docBox,
                chunkBox = chunkBox,
                ftsDao = ftsDao,
                fileUriString = fileUriString,
                keepDocumentId = document.id
            )
            cleanupDocumentData(chunkBox, ftsDao, document.id)
            ensureNotStopped()

            document.status = STATUS_PARSING
            document.progress = 0
            docBox.put(document)

            val parser: DocumentParser = when {
                isPdf  -> PdfParser(applicationContext)
                else   -> TxtParser(applicationContext)
            }

            android.util.Log.d("IndexingWorker", "Starting Phase 1 (Parsing): $fileName")
            var keptChunkCount = 0
            parser.parse(fileUri) { pageIdx, totalPages, text ->
                ensureNotStopped()
                val cleanedText = TextCleaner.clean(text)
                if (TextCleaner.shouldKeep(cleanedText)) {
                    val chunks = chunker.chunkText(cleanedText, pageIdx)
                    val chunkEntities = chunks.map { c ->
                        Chunk().apply {
                            this.text = c.text
                            this.embedding = floatArrayOf()
                            this.pageNumber = pageIdx
                            this.document.targetId = document.id
                            this.filePath = fileUriString
                        }
                    }

                    if (chunkEntities.isNotEmpty()) {
                        chunkBox.put(chunkEntities)
                        keptChunkCount += chunkEntities.size
                        for (entity in chunkEntities) {
                            ftsDao.insert(FtsChunk(entity.id, entity.text))
                        }
                    }
                }

                document.progress = if (totalPages > 0) {
                    (pageIdx * 100) / totalPages
                } else {
                    0
                }
                docBox.put(document)
            }

            if (keptChunkCount == 0) {
                throw EmptyDocumentException("No readable text extracted from $fileName")
            }

            android.util.Log.d("IndexingWorker", "Starting Phase 2 (Vectorization): $fileName")
            document.status = STATUS_VECTORIZING
            document.progress = 0
            docBox.put(document)

            val pendingChunks = chunkBox.query()
                .equal(Chunk_.documentId, document.id)
                .build()
                .find()

            val total = pendingChunks.size
            android.util.Log.d("IndexingWorker", "Found $total chunks to vectorize")

            if (total > 0) {
                setForeground(createForegroundInfo(fileName, 0))

                pendingChunks.forEachIndexed { index, chunk ->
                    ensureNotStopped()
                    val embedding = embeddingEngine.getEmbedding(chunk.text)
                    chunk.embedding = embedding
                    chunkBox.put(chunk)

                    val progress = ((index + 1) * 100) / total
                    if (progress % 5 == 0 || index == total - 1) {
                        document.progress = progress
                        docBox.put(document)
                        setForeground(createForegroundInfo(fileName, progress))
                    }
                }
            }

            android.util.Log.d("IndexingWorker", "Vectorization complete: $fileName")
            document.status = STATUS_READY
            document.progress = 100
            docBox.put(document)
            Result.success()
        } catch (_: CancellationException) {
            android.util.Log.d("IndexingWorker", "Indexing cancelled: $fileName")
            cleanupDocumentData(chunkBox, ftsDao, document.id)
            document.status = STATUS_CANCELLED
            document.progress = 0
            docBox.put(document)
            Result.success()
        } catch (e: Exception) {
            android.util.Log.e("IndexingWorker", "Error indexing $fileName", e)
            cleanupDocumentData(chunkBox, ftsDao, document.id)
            document.status = STATUS_ERROR
            document.progress = 0
            docBox.put(document)
            Result.success()
        }
    }

    private suspend fun cleanupDuplicateDocuments(
        docBox: io.objectbox.Box<Document>,
        chunkBox: io.objectbox.Box<Chunk>,
        ftsDao: FtsDao,
        fileUriString: String,
        keepDocumentId: Long
    ) {
        val duplicates = docBox.query()
            .equal(Document_.filePath, fileUriString, StringOrder.CASE_SENSITIVE)
            .build()
            .find()
            .filter { it.id != keepDocumentId }

        duplicates.forEach { duplicate ->
            cleanupDocumentData(chunkBox, ftsDao, duplicate.id)
            docBox.remove(duplicate.id)
        }
    }

    private suspend fun cleanupDocumentData(
        chunkBox: io.objectbox.Box<Chunk>,
        ftsDao: FtsDao,
        documentId: Long
    ) {
        if (documentId <= 0L) return

        val chunksToDelete = chunkBox.query()
            .equal(Chunk_.documentId, documentId)
            .build()
            .find()

        if (chunksToDelete.isEmpty()) {
            return
        }

        val chunkIds = chunksToDelete.map { it.id }
        ftsDao.deleteByIds(chunkIds)
        chunkBox.remove(*chunkIds.toLongArray())
    }

    private fun resolveDocument(
        docBox: io.objectbox.Box<Document>,
        documentId: Long,
        fileName: String,
        fileUriString: String,
        groupId: Long,
        isPdf: Boolean,
        isTxt: Boolean
    ): Document {
        val existingDocument = if (documentId > 0L) {
            docBox.get(documentId)
        } else {
            null
        }

        val document = existingDocument ?: Document()
        document.fileName = fileName
        document.filePath = fileUriString
        document.type = when {
            isPdf -> "pdf"
            isTxt -> "txt"
            else -> document.type
        }
        document.groupId = groupId
        document.toGroup.targetId = groupId
        if (document.id == 0L) {
            document.status = STATUS_QUEUED
            document.progress = 0
        }
        docBox.put(document)
        return document
    }

    private suspend fun ensureNotStopped() {
        currentCoroutineContext().ensureActive()
        if (isStopped) {
            throw CancellationException("Indexing was cancelled")
        }
    }

    private fun createForegroundInfo(fileName: String, progress: Int): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        
        val channel = NotificationChannel(CHANNEL_ID, "Indexing", NotificationManager.IMPORTANCE_LOW)
        manager.createNotificationChannel(channel)

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("Векторизация: $fileName")
            .setContentText("$progress%")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setProgress(100, progress, false)
            .setOngoing(true)
            .build()

        return if (android.os.Build.VERSION.SDK_INT >= 34) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }
}
