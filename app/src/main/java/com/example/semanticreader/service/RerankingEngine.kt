package com.example.semanticreader.service

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.example.semanticreader.model.Chunk
import java.io.File
import java.io.FileOutputStream
import java.nio.LongBuffer
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/**
 * RerankingEngine using mMiniLMv2-L12-H384 (XLM-RoBERTa cross-encoder).
 *
 * IMPORTANT: Call close() when done. Do NOT close the shared OrtEnvironment.
 */
class RerankingEngine(context: Context) {

    // Use a DEDICATED environment per instance, not the global singleton.
    // Closing the global env breaks all ORT operations app-wide.
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    val tokenizer: RerankerTokenizer   // internal for SearchEngine cancellation checks

    init {
        val appContext = context.applicationContext
        val resources = ensureResources(appContext)
        session = resources.session
        tokenizer = resources.tokenizer

        android.util.Log.d("RerankingEngine", "Ready. Inputs=${session.inputNames.toList()} Outputs=${session.outputNames.toList()}")
    }

    /**
     * Reranks [chunks] by cross-encoder relevance score to [query].
     * Suspends so the caller's coroutine cancellation propagates between chunks.
     */
    suspend fun rerank(query: String, chunks: List<Chunk>): List<Pair<Chunk, Float>> {
        if (chunks.isEmpty()) return emptyList()

        val scored = ArrayList<Pair<Chunk, Float>>(chunks.size)

        for (chunk in chunks) {
            // Check cancellation between each inference call.
            // This is the key fix: if searchJob is cancelled, we stop immediately.
            coroutineContext.ensureActive()

            val score = try {
                computeScore(query, chunk.text)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e   // always re-throw CancellationException
            } catch (e: Exception) {
                android.util.Log.e("RerankingEngine",
                    "Score error chunk ${chunk.id}: ${e.javaClass.simpleName}: ${e.message}")
                -100f
            }
            scored.add(chunk to score)
        }

        android.util.Log.d("RerankingEngine",
            "Reranked ${scored.size} chunks. Top-3: ${scored.sortedByDescending { it.second }.take(3).map { "%.3f".format(it.second) }}")

        return scored.sortedByDescending { it.second }
    }

    private fun computeScore(query: String, passage: String): Float {
        val (inputIds, attentionMask) = tokenizer.encodePair(query, passage, maxLength = 512)
        val seqLen = inputIds.size.toLong()

        val idsTensor = OnnxTensor.createTensor(
            env, LongBuffer.wrap(inputIds), longArrayOf(1L, seqLen)
        )
        val maskTensor = OnnxTensor.createTensor(
            env, LongBuffer.wrap(attentionMask), longArrayOf(1L, seqLen)
        )

        try {
            val results = session.run(
                mapOf("input_ids" to idsTensor, "attention_mask" to maskTensor)
            )
            return try {
                extractLogit(results)
            } finally {
                results.close()
            }
        } finally {
            idsTensor.close()
            maskTensor.close()
        }
    }

    private fun extractLogit(results: OrtSession.Result): Float {
        return when (val raw = results[0].value) {
            is Array<*> -> when (val row = raw[0]) {
                is FloatArray  -> row[0]
                is DoubleArray -> row[0].toFloat()
                else -> throw IllegalStateException("Unexpected row: ${row?.javaClass?.name}")
            }
            is FloatArray  -> raw[0]
            is DoubleArray -> raw[0].toFloat()
            else -> throw IllegalStateException("Unexpected output: ${raw?.javaClass?.name}")
        }
    }

    /**
     * Closes the OrtSession only. Does NOT close OrtEnvironment (it's a global singleton
     * and must NOT be closed while the app is running).
     */
    fun close() {
        // Shared singleton resources live for the whole app lifetime.
    }

    private fun ensureResources(context: Context): Resources {
        sharedResources?.let { return it }
        synchronized(lock) {
            sharedResources?.let { return it }
            val modelFile = copyAssetToFile(context, "reranker/model.onnx", "reranker-model.onnx")
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
                setInterOpNumThreads(1)
            }
            val resources = Resources(
                session = env.createSession(modelFile.absolutePath, opts),
                tokenizer = RerankerTokenizer(context)
            )
            sharedResources = resources
            return resources
        }
    }

    private fun copyAssetToFile(context: Context, assetPath: String, outputName: String): File {
        val target = File(context.filesDir, outputName)
        val assetLength = runCatching { context.assets.openFd(assetPath).length }.getOrNull()
        if (target.exists() && (assetLength == null || target.length() == assetLength)) {
            return target
        }

        context.assets.open(assetPath).use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output)
            }
        }
        return target
    }

    private data class Resources(
        val session: OrtSession,
        val tokenizer: RerankerTokenizer
    )

    companion object {
        @Volatile
        private var sharedResources: Resources? = null
        private val lock = Any()
    }
}
