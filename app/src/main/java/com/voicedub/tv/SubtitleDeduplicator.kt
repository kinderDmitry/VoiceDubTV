package com.voicedub.tv

/** Filters repeated OCR frames so the same on-screen subtitle is not spoken continuously. */
class SubtitleDeduplicator(private val repeatWindowMs: Long = 4_000L) {
    private var lastNormalized = ""
    private var lastAcceptedAt = Long.MIN_VALUE

    fun shouldAccept(text: String, nowMs: Long): Boolean {
        val normalized = normalize(text)
        if (normalized.isBlank()) return false
        if (normalized == lastNormalized && nowMs - lastAcceptedAt < repeatWindowMs) return false
        lastNormalized = normalized
        lastAcceptedAt = nowMs
        return true
    }

    private fun normalize(text: String): String = text
        .lowercase()
        .replace(Regex("\\s+"), " ")
        .trim()
}
