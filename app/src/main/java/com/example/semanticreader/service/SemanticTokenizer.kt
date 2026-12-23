package com.example.semanticreader.service

import android.content.Context
import android.util.JsonReader
import java.io.InputStreamReader

class SemanticTokenizer(context: Context) {
    private val vocab = mutableMapOf<String, Int>()
    private var unkId = 3
    private var bosId = 0
    private var eosId = 2

    init {
        val start = System.currentTimeMillis()
        context.assets.open("tokenizer.json").use { inputStream ->
            val reader = JsonReader(InputStreamReader(inputStream, "UTF-8"))
            parseJson(reader)
        }
        val duration = System.currentTimeMillis() - start
        android.util.Log.d("SemanticTokenizer", "Loaded vocab with ${vocab.size} entries in ${duration}ms")
    }

    private fun parseJson(reader: JsonReader) {
        try {
            reader.beginObject()
            while (reader.hasNext()) {
                val name = reader.nextName()
                if (name == "model") {
                    parseModel(reader)
                } else {
                    reader.skipValue()
                }
            }
            reader.endObject()
        } catch (e: Exception) {
            android.util.Log.e("SemanticTokenizer", "JSON Parse error: ${e.message}")
            e.printStackTrace()
        }
    }

    private fun parseModel(reader: JsonReader) {
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "unk_id" -> unkId = reader.nextInt()
                "vocab" -> {
                    vocab.clear()
                    reader.beginArray()
                    var id = 0
                    while (reader.hasNext()) {
                        reader.beginArray()
                        val token = reader.nextString()
                        reader.nextDouble() // skip score
                        vocab[token] = id
                        id++
                        reader.endArray()
                        if (id % 50000 == 0) {
                            android.util.Log.d("SemanticTokenizer", "Loaded $id tokens...")
                        }
                    }
                    reader.endArray()
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
    }

    fun encode(text: String, maxLength: Int): LongArray {
        val start = System.currentTimeMillis()
        val metaspace = "\u2581"
        // E5 models expect a metaspace before the first word if it's the start of the sequence
        val normalized = metaspace + text.replace(" ", metaspace)
        val tokens = mutableListOf<Int>()
        tokens.add(bosId)

        var i = 0
        while (i < normalized.length && tokens.size < maxLength - 1) {
            var found = false
            // Check for longest possible match in vocab (up to 32 chars)
            val maxMatch = minOf(normalized.length - i, 32)
            for (len in maxMatch downTo 1) {
                val sub = normalized.substring(i, i + len)
                val id = vocab[sub]
                if (id != null) {
                    tokens.add(id)
                    i += len
                    found = true
                    break
                }
            }
            if (!found) {
                // If not found, skip 1 char and use UNK
                tokens.add(unkId)
                i++
            }
        }
        
        tokens.add(eosId)
        
        val result = LongArray(maxLength) { 1L } // Default to PAD (1)
        for (idx in 0 until minOf(tokens.size, maxLength)) {
            result[idx] = tokens[idx].toLong()
        }
        val duration = System.currentTimeMillis() - start
        android.util.Log.d("SemanticTokenizer", "Encoded ${text.length} chars to ${tokens.size} tokens in ${duration}ms")
        return result
    }
}
