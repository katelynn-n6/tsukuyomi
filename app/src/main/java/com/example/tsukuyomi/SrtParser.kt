package com.example.tsukuyomi

data class SubtitleCue(val startMs: Long, val endMs: Long, val text: String)

object SrtParser {
    private val timeRegex =
        Regex("""(\d{2}):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{2}):(\d{2}):(\d{2})[,.](\d{3})""")

    fun parse(raw: String): List<SubtitleCue> =
        raw.replace("\r\n", "\n")
            .split(Regex("\n\\s*\n"))
            .mapNotNull { block ->
                val m = timeRegex.find(block) ?: return@mapNotNull null
                fun ms(i: Int) = m.groupValues[i].toLong() * 3_600_000 +
                    m.groupValues[i + 1].toLong() * 60_000 +
                    m.groupValues[i + 2].toLong() * 1_000 +
                    m.groupValues[i + 3].toLong()
                val text = block.lineSequence()
                    .dropWhile { !timeRegex.containsMatchIn(it) }
                    .drop(1)
                    .joinToString(" ")
                    .trim()
                if (text.isEmpty()) null else SubtitleCue(ms(1), ms(5), text)
            }
}

fun formatTime(ms: Long): String {
    val total = ms / 1000
    return "%02d:%02d".format(total / 60, total % 60)
}
