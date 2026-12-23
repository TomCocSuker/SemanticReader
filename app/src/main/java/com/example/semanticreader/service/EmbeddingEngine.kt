package com.example.semanticreader.service

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.io.FileOutputStream
import java.nio.LongBuffer

class EmbeddingEngine(private val context: Context) {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val tokenizer: SemanticTokenizer

    init {
        val appContext = context.applicationContext
        val resources = ensureResources(appContext)
        session = resources.session
        tokenizer = resources.tokenizer
    }

    fun getEmbedding(text: String, isQuery: Boolean = false): FloatArray {
        val prefix = if (isQuery) "query: " else "passage: "
        val fullText = prefix + text

        val maxLen = 512
        val inputIds = tokenizer.encode(fullText, maxLen)
        val attentionMask = LongArray(maxLen) { if (it < inputIds.size && inputIds[it] != 1L) 1L else 0L }
        val tokenTypeIds = LongArray(maxLen) { 0L }

        val inputTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(inputIds), longArrayOf(1, maxLen.toLong()))
        val maskTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(attentionMask), longArrayOf(1, maxLen.toLong()))
        val typeTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(tokenTypeIds), longArrayOf(1, maxLen.toLong()))

        // Guarantee tensor cleanup even if session.run() or value extraction throws
        try {
            val results = session.run(mapOf(
                "input_ids" to inputTensor,
                "attention_mask" to maskTensor,
                "token_type_ids" to typeTensor
            ))

            return try {
                val outputs = results[0].value as Array<Array<FloatArray>>
                val lastHiddenState = outputs[0] // [seq_len, hidden_dim]

                val seqLen = lastHiddenState.size
                val dim = lastHiddenState[0].size
                val embedding = FloatArray(dim) { 0f }

                var validCount = 0
                for (i in 0 until minOf(seqLen, maxLen)) {
                    if (attentionMask[i] == 1L) {
                        validCount++
                        for (j in 0 until dim) {
                            embedding[j] += lastHiddenState[i][j]
                        }
                    }
                }

                if (validCount > 0) {
                    for (j in 0 until dim) {
                        embedding[j] /= validCount.toFloat()
                    }
                }

                android.util.Log.d("EmbeddingEngine", "Embedding generated, valid tokens: $validCount, text: \"${text.take(20)}...\"")
                normalize(embedding)
            } finally {
                // Always close inference results
                results.close()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            android.util.Log.e("EmbeddingEngine", "Embedding error: ${e.message}")
            return FloatArray(384) { 0f }
        } finally {
            // Always release input tensors
            inputTensor.close()
            maskTensor.close()
            typeTensor.close()
        }
    }

    private fun normalize(v: FloatArray): FloatArray {
        val norm = Math.sqrt(v.map { (it * it).toDouble() }.sum()).toFloat()
        return if (norm > 0) v.map { it / norm }.toFloatArray() else v
    }

    private fun minOf(a: Int, b: Int): Int = if (a < b) a else b

    fun close() {
        // Shared singleton resources live for the whole app lifetime.
    }

    private fun ensureResources(context: Context): Resources {
        sharedResources?.let { return it }
        synchronized(lock) {
            sharedResources?.let { return it }
            val modelFile = copyAssetToFile(context, "model.onnx", "embedding-model.onnx")
            val resources = Resources(
                session = env.createSession(modelFile.absolutePath),
                tokenizer = SemanticTokenizer(context)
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
        val tokenizer: SemanticTokenizer
    )

    companion object {
        @Volatile
        private var sharedResources: Resources? = null
        private val lock = Any()
    }
}
