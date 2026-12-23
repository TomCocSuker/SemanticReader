package com.example.semanticreader.service

import com.example.semanticreader.model.Chunk
import com.example.semanticreader.model.Chunk_
import com.example.semanticreader.model.Document
import com.example.semanticreader.model.Document_
import io.objectbox.Box
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

class SearchEngine(
    private val chunkBox: Box<Chunk>,
    private val ftsDao: FtsDao,
    private val embeddingEngine: EmbeddingEngine,
    private val rerankingEngine: RerankingEngine
) {

    /**
     * Fast vector search: semantic retrieval + FTS + RRF fusion.
     * No reranker — suitable for quick lookups.
     */
    suspend fun vectorSearch(
        queryStr: String,
        groupId: Long? = null,
        docId: Long? = null,
        topK: Int = 20
    ): List<SearchResult> = withContext(Dispatchers.IO) {
        try {
            val candidates = retrieveAndFuse(queryStr, groupId, docId, candidateCount = 50)
            android.util.Log.d("SearchEngine", "[Vector] returning top ${minOf(topK, candidates.size)} of ${candidates.size} fused results")

            candidates.take(topK).map { (chunk, score) -> SearchResult(chunk, score) }
        } catch (e: Exception) {
            e.printStackTrace()
            android.util.Log.e("SearchEngine", "[Vector] error: ${e.message}")
            emptyList()
        }
    }

    /**
     * Advanced hybrid search: semantic + FTS + RRF + neural Reranker.
     * Higher quality but slower (~1-3s extra per query).
     */
    suspend fun hybridSearch(
        queryStr: String,
        groupId: Long? = null,
        docId: Long? = null,
        topK: Int = 20
    ): List<SearchResult> = withContext(Dispatchers.IO) {
        try {
            val candidates = retrieveAndFuse(queryStr, groupId, docId, candidateCount = 50)
            coroutineContext.ensureActive()   // stop if cancelled after retrieval
            android.util.Log.d("SearchEngine", "[Hybrid] reranking ${candidates.size} candidates")

            val reranked = rerankingEngine.rerank(queryStr, candidates.map { it.first })
            coroutineContext.ensureActive()   // stop if cancelled after reranking
            val finalResults = reranked.take(topK).map { (chunk, score) -> SearchResult(chunk, score) }

            android.util.Log.d("SearchEngine", "[Hybrid] returning ${finalResults.size} reranked results")
            finalResults
        } catch (e: kotlinx.coroutines.CancellationException) {
            android.util.Log.d("SearchEngine", "[Hybrid] cancelled")
            throw e   // must re-throw so coroutine machinery cleans up
        } catch (e: Exception) {
            e.printStackTrace()
            android.util.Log.e("SearchEngine", "[Hybrid] error: ${e.message}")
            emptyList()
        }
    }

    /**
     * Shared retrieval + RRF fusion pipeline used by both search modes.
     * Returns up to [candidateCount] (chunk, rrfScore) pairs sorted by score descending.
     */
    private suspend fun retrieveAndFuse(
        queryStr: String,
        groupId: Long?,
        docId: Long?,
        candidateCount: Int
    ): List<Pair<Chunk, Float>> {
        val queryVector = embeddingEngine.getEmbedding(queryStr, isQuery = true)
        android.util.Log.d("SearchEngine", "Query vector size: ${queryVector.size}")

        // 1. Semantic search (top 100 candidates)
        val queryBuilder = chunkBox.query(Chunk_.embedding.nearestNeighbors(queryVector, 100))
        if (groupId != null && groupId > 0) {
            queryBuilder.link(Chunk_.document).equal(Document_.groupId, groupId)
        }
        if (docId != null && docId > 0) {
            queryBuilder.link(Chunk_.document).equal(Document_.id, docId)
        }
        val query = queryBuilder.build()
        val semanticResults = try {
            query.findWithScores()
        } finally {
            query.close()
        }
        android.util.Log.d("SearchEngine", "Semantic results: ${semanticResults.size}")

        // 2. Keyword search via FTS5 / BM25 (top 100 candidates)
        val sanitizedFtsQuery = queryStr.replace(Regex("[^\\p{L}\\p{N}\\s]"), " ").trim()
        val ftsResults = if (sanitizedFtsQuery.isNotEmpty()) ftsDao.search(sanitizedFtsQuery, 100) else emptyList()
        android.util.Log.d("SearchEngine", "FTS results: ${ftsResults.size}")

        // 3. Reciprocal Rank Fusion
        val k = 60f
        val scores = mutableMapOf<Long, Float>()

        semanticResults.forEachIndexed { index, result ->
            val chunk = result.get()
            scores[chunk.id] = (scores[chunk.id] ?: 0f) + 1f / (k + index + 1f)
        }

        ftsResults.forEachIndexed { index, ftsRes ->
            val chunk = chunkBox.get(ftsRes.rowid) ?: return@forEachIndexed
            val doc = chunk.document.target
            val matchesGroup = groupId == null || groupId <= 0L || doc?.groupId == groupId
            val matchesDoc = docId == null || docId <= 0L || chunk.document.targetId == docId
            if (matchesGroup && matchesDoc) {
                scores[ftsRes.rowid] = (scores[ftsRes.rowid] ?: 0f) + 1f / (k + index + 1f)
            }
        }

        return scores.entries
            .sortedByDescending { it.value }
            .take(candidateCount)
            .mapNotNull { (id, score) -> chunkBox.get(id)?.let { it to score } }
    }

    private fun minOf(a: Int, b: Int) = if (a < b) a else b
}

data class SearchResult(
    val chunk: Chunk,
    val score: Float
)
