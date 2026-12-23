package com.example.semanticreader.util

data class TextChunk(
    val text: String,
    val pageNumber: Int,
    val startLine: Int = 0
)

class TextChunker(private val chunkSize: Int = 300, private val overlap: Int = 75) {

    fun chunkText(text: String, pageNumber: Int): List<TextChunk> {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val chunks = mutableListOf<TextChunk>()
        
        var start = 0
        while (start < words.size) {
            val end = minOf(start + chunkSize, words.size)
            val chunkWords = words.subList(start, end)
            chunks.add(TextChunk(chunkWords.joinToString(" "), pageNumber))
            
            if (end == words.size) break
            start += (chunkSize - overlap)
        }
        
        return chunks
    }
}
