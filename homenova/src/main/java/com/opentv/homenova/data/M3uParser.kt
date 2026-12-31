package com.opentv.homenova.data

/** Canal leído de una lista M3U. PURO (se puede probar sin Android). */
data class M3uChannel(val name: String, val url: String, val group: String?)

object M3uParser {
    private val groupRegex = Regex("group-title=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
    private val tvgNameRegex = Regex("tvg-name=\"([^\"]*)\"", RegexOption.IGNORE_CASE)

    fun parse(text: String, max: Int = 3000): List<M3uChannel> {
        val out = ArrayList<M3uChannel>()
        var name: String? = null
        var group: String? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF", ignoreCase = true)) {
                val afterComma = line.substringAfterLast(',', "").trim()
                name = afterComma.ifEmpty { tvgNameRegex.find(line)?.groupValues?.get(1)?.trim() }
                group = groupRegex.find(line)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
            } else if (!line.startsWith("#")) {
                val ok = line.startsWith("http://", ignoreCase = true) || line.startsWith("https://", ignoreCase = true)
                if (ok) {
                    out.add(M3uChannel(name?.takeIf { it.isNotEmpty() } ?: line, line, group))
                    if (out.size >= max) break
                }
                name = null
                group = null
            }
        }
        return out
    }
}
