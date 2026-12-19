package app.ytf

import android.net.Uri
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

object YoutubeSuggest {
    fun fetch(query: String): List<String> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()
        return fetchFrom(
            "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&q=" +
                Uri.encode(trimmed),
        ).ifEmpty {
            fetchFrom(
                "https://suggestqueries.google.com/complete/search?client=youtube&ds=yt&q=" +
                    Uri.encode(trimmed),
            )
        }
    }

    private fun fetchFrom(rawUrl: String): List<String> {
        val connection = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000
            readTimeout = 4000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json, text/javascript, */*")
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Android 14; Mobile; rv:146.0) Gecko/146.0 Firefox/146.0",
            )
        }
        return try {
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            parse(body)
        } catch (_: Exception) {
            emptyList()
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(body: String): List<String> {
        val json = body.substringAfter("(", body).substringBeforeLast(")", body).trim()
        val root = JSONArray(json)
        if (root.length() < 2) return emptyList()
        val items = root.optJSONArray(1) ?: return emptyList()
        return buildList {
            for (index in 0 until items.length()) {
                val value = when (val item = items.opt(index)) {
                    is JSONArray -> item.optString(0)
                    else -> items.optString(index)
                }.trim()
                if (value.isNotEmpty()) add(value)
            }
        }.distinct().take(8)
    }
}
