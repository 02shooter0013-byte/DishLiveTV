package com.dishlive.tv

import java.net.URL

data class TvChannel(
    val dthNumber: Int,
    val name: String,
    val category: String,
    val url: String
)

fun fetchAndCategorizeM3u(urlStr: String): List<TvChannel> {
    return try {
        val lines = URL(urlStr).readText().lines()
        val raw = ArrayList<Triple<String, String, String>>()
        var pendingName = ""
        var pendingGroup = "General"
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#EXTINF:")) {
                val match = Regex("group-title=\"([^\"]*)\"").find(trimmed)
                pendingGroup = match?.groupValues?.get(1)?.ifBlank { "General" } ?: "General"
                pendingName = trimmed.substringAfterLast(",").trim().ifBlank { "Channel" }
            } else if (trimmed.startsWith("http")) {
                raw.add(Triple(pendingName, pendingGroup, trimmed))
            }
        }
        val counters = mutableMapOf(
            "Entertainment" to 101,
            "Movies" to 201,
            "News" to 301,
            "Sports" to 401,
            "Music" to 501,
            "Kids" to 601
        )
        var other = 701
        raw.map { (name, group, link) ->
            val key = counters.keys.firstOrNull { group.contains(it, ignoreCase = true) }
            val num = if (key != null) {
                val n = counters[key]!!
                counters[key] = n + 1
                n
            } else {
                other++
            }
            TvChannel(num, name, group, link)
        }.sortedBy { it.dthNumber }
    } catch (_: Exception) {
        emptyList()
    }
}
