package com.myu.player.core

/** Pure LRC parsing, no Android deps — JVM-harness testable. */
object LyricsParse {
    data class Line(val timeMs: Long, val text: String)

    private val TAG = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val OFFSET_TAG = Regex("""(?i)\[offset:\s*([+-]?\d+)\s*]""")
    private val META_TAG = Regex("""\[[a-zA-Z#][^\]]*]""")

    fun hasTimestamps(text: String): Boolean = TAG.containsMatchIn(text)

    fun stripTags(text: String): String =
        text.replace(TAG, "").replace(META_TAG, "").trim()

    fun parse(lrc: String): List<Line> {
        val offsetMs = OFFSET_TAG.findAll(lrc).lastOrNull()
            ?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val out = mutableListOf<Line>()
        for (raw in lrc.removePrefix("\uFEFF").lines()) {
            val tags = TAG.findAll(raw).toList()
            if (tags.isEmpty()) continue
            val text = stripTags(raw)
            for (tag in tags) {
                val min = tag.groupValues[1].toLongOrNull() ?: continue
                val sec = tag.groupValues[2].toLongOrNull() ?: continue
                val fracRaw = tag.groupValues[3]
                val fracMs = when (fracRaw.length) {
                    0 -> 0L
                    1 -> fracRaw.toLong() * 100
                    2 -> fracRaw.toLong() * 10
                    else -> fracRaw.take(3).toLong()
                }
                val effective = (min * 60_000 + sec * 1000 + fracMs - offsetMs)
                    .coerceAtLeast(0L)
                out += Line(effective, text)
            }
        }
        return out.sortedBy { it.timeMs }
    }
}
