package com.example.semanticreader.util

import java.util.regex.Pattern

object TextCleaner {
    private val lettersPattern = Pattern.compile("[^\\W\\d_]")
    private val normalLettersPattern = Pattern.compile("\\p{L}") // Matches any letter in any language
    private val hyphenPattern = Pattern.compile("-\\s*\\n\\s*")
    private val dotsPattern = Pattern.compile("(\\.\\s*){4,}")
    private val spacesPattern = Pattern.compile("\\s+")

    fun isGarbage(text: String): Boolean {
        if (text.isEmpty()) return true
        
        val allLettersCount = countMatches(lettersPattern, text)
        if (allLettersCount == 0) return true
        
        val normalLettersCount = countMatches(normalLettersPattern, text)
        return (normalLettersCount.toFloat() / allLettersCount.toFloat()) < 0.7f
    }

    fun clean(text: String): String {
        var t = text
        t = hyphenPattern.matcher(t).replaceAll("")
        t = dotsPattern.matcher(t).replaceAll(" ")
        t = spacesPattern.matcher(t).replaceAll(" ").trim()
        return t
    }

    fun shouldKeep(text: String): Boolean {
        return !isGarbage(text) && text.length > 60
    }

    private fun countMatches(pattern: Pattern, text: String): Int {
        val matcher = pattern.matcher(text)
        var count = 0
        while (matcher.find()) {
            count++
        }
        return count
    }
}
