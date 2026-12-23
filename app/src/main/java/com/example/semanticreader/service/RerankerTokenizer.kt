package com.example.semanticreader.service

import android.content.Context
import android.util.JsonReader

/**
 * Tokenizer for XLM-RoBERTa (mMiniLMv2).
 *
 * Uses SentencePiece Unigram vocab with ▁ (U+2581) word boundary prefix.
 * Vocabulary: 250002 tokens including full Cyrillic support.
 *
 * Special tokens (XLM-R):
 *   <s>   = 0  (CLS/BOS)
 *   <pad> = 1
 *   </s>  = 2  (SEP/EOS)
 *   <unk> = 3
 */
class RerankerTokenizer(context: Context) {

    private val vocab = mutableMapOf<String, Int>()   // token -> id
    private val addedTokens = mutableMapOf<String, Int>()

    val clsId: Int get() = addedTokens["<s>"]  ?: 0
    val sepId: Int get() = addedTokens["</s>"] ?: 2
    val padId: Int get() = addedTokens["<pad>"] ?: 1
    val unkId: Int get() = addedTokens["<unk>"] ?: 3

    init {
        val t0 = System.currentTimeMillis()
        context.assets.open("reranker/tokenizer.json").use { stream ->
            JsonReader(stream.reader()).use { reader ->
                parseRoot(reader)
            }
        }
        val dt = System.currentTimeMillis() - t0
        android.util.Log.d("RerankerTokenizer",
            "Loaded vocab=${vocab.size} added=${addedTokens.size} in ${dt}ms " +
            "cls=$clsId sep=$sepId")
        // Sanity
        val test = encode("поиск документов")
        android.util.Log.d("RerankerTokenizer", "Sanity 'поиск документов': ${test.take(5)}")
    }

    // ── JSON parsing ──────────────────────────────────────────────────────────

    private fun parseRoot(reader: JsonReader) {
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "model"        -> parseModel(reader)
                "added_tokens" -> parseAddedTokens(reader)
                else           -> reader.skipValue()
            }
        }
        reader.endObject()
    }

    private fun parseModel(reader: JsonReader) {
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "vocab" -> {
                    // Format: list of [token_string, score] — index = id
                    reader.beginArray()
                    var id = 0
                    while (reader.hasNext()) {
                        reader.beginArray()
                        val token = reader.nextString()
                        reader.nextDouble()   // ignore score
                        reader.endArray()
                        vocab[token] = id++
                    }
                    reader.endArray()
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
    }

    private fun parseAddedTokens(reader: JsonReader) {
        reader.beginArray()
        while (reader.hasNext()) {
            reader.beginObject()
            var content = ""; var id = -1
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "id"      -> id = reader.nextInt()
                    "content" -> content = reader.nextString()
                    else      -> reader.skipValue()
                }
            }
            reader.endObject()
            if (id >= 0 && content.isNotEmpty()) addedTokens[content] = id
        }
        reader.endArray()
    }

    // ── Tokenization ──────────────────────────────────────────────────────────

    /**
     * Encodes raw text using greedy max-munch SentencePiece.
     * Word boundary: first character of each word gets ▁ prefix.
     * Returns token IDs (without special tokens).
     */
    fun encode(text: String): List<Int> {
        // Normalize: replace spaces with ▁ prefix on following word
        val normalized = buildString {
            var prevSpace = true  // treat start-of-string as after space
            for (ch in text) {
                when {
                    ch == ' ' -> prevSpace = true
                    prevSpace -> { append('\u2581'); append(ch); prevSpace = false }
                    else      -> append(ch)
                }
            }
        }

        val ids = mutableListOf<Int>()
        var i = 0
        while (i < normalized.length) {
            var matched = false
            val maxLen = minOf(normalized.length - i, 32)
            for (len in maxLen downTo 1) {
                val sub = normalized.substring(i, i + len)
                val id = addedTokens[sub] ?: vocab[sub]
                if (id != null) {
                    ids.add(id)
                    i += len
                    matched = true
                    break
                }
            }
            if (!matched) {
                ids.add(unkId)
                i++
            }
        }
        return ids
    }

    /**
     * Encodes a query-passage pair for cross-encoder scoring:
     *   [CLS] query [SEP] passage [SEP]
     *
     * Truncates passage if total exceeds [maxLength].
     * Returns (input_ids: LongArray, attention_mask: LongArray).
     */
    fun encodePair(query: String, passage: String, maxLength: Int = 512): Pair<LongArray, LongArray> {
        val queryIds = encode(query)
        val passageIds = encode(passage)

        // [CLS] + query + [SEP] + passage + [SEP]
        // Reserve: 1 (CLS) + queryIds + 1 (SEP) + passageIds + 1 (SEP)
        val queryLen = minOf(queryIds.size, maxLength - 3 - 1)   // leave at least 1 passage token
        val passageLen = minOf(passageIds.size, maxLength - queryLen - 3)

        val all = mutableListOf<Long>()
        all.add(clsId.toLong())
        queryIds.take(queryLen).forEach { all.add(it.toLong()) }
        all.add(sepId.toLong())
        passageIds.take(passageLen).forEach { all.add(it.toLong()) }
        all.add(sepId.toLong())

        val inputIds = LongArray(all.size) { all[it] }
        val attentionMask = LongArray(all.size) { 1L }

        return inputIds to attentionMask
    }

    private fun minOf(a: Int, b: Int) = if (a < b) a else b
}
