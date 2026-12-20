package app.ytf

import android.net.Uri

object YoutubeHosts {
    const val HOME = "https://m.youtube.com/"
    const val SHORTS = "https://m.youtube.com/shorts"
    const val YOU = "https://m.youtube.com/feed/library"
    const val SIGN_IN =
        "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F&hl=en"

    const val FIREFOX_UA =
        "Mozilla/5.0 (Android 14; Mobile; rv:146.0) Gecko/146.0 Firefox/146.0"

    private val youtubeHosts = setOf(
        "youtube.com",
        "youtu.be",
        "youtube-nocookie.com",
        "youtubekids.com",
        "ytimg.com",
        "ggpht.com",
        "googlevideo.com",
        "youtube.googleapis.com",
        "youtubei.googleapis.com",
    )

    private val signInHosts = setOf(
        "accounts.google.com",
        "accounts.youtube.com",
        "myaccount.google.com",
        "signin.google.com",
        "signin.youtube.com",
        "oauthaccountmanager.googleapis.com",
        "oauth2.googleapis.com",
        "www.googleapis.com",
        "googleapis.com",
        "ssl.gstatic.com",
        "www.gstatic.com",
        "fonts.gstatic.com",
        "apis.google.com",
        "content.googleapis.com",
        "content-autofill.googleapis.com",
        "play.google.com",
        "consent.youtube.com",
        "consent.google.com",
        "ogs.google.com",
        "gds.google.com",
        "www.google.com",
        "google.com",
        "policies.google.com",
        "support.google.com",
        "families.google.com",
        "passwords.google.com",
        "myaccount.youtube.com",
        "googleusercontent.com",
        "gstatic.com",
        "g.co",
        "recaptcha.net",
        "google.cn",
    )

    private val adHosts = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "googletagservices.com",
        "googletagmanager.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "static.doubleclick.net",
        "ad.youtube.com",
        "ads.youtube.com",
        "s.youtube.com",
        "googleads.g.doubleclick.net",
        "tpc.googlesyndication.com",
        "2mdn.net",
        "ads.google.com",
        "ad.doubleclick.net",
        "fundingchoicesmessages.google.com",
    )

    fun isAllowedTopLevel(url: String?): Boolean {
        val host = hostOf(url) ?: return url.isNullOrBlank() || url.startsWith("about:")
        return matches(host, youtubeHosts) || isGoogleHost(host)
    }

    fun isGoogleAuth(url: String?): Boolean {
        val host = hostOf(url) ?: return false
        return isGoogleHost(host)
    }

    private fun isGoogleHost(host: String): Boolean {
        return matches(host, signInHosts) ||
            host == "google.com" ||
            host.endsWith(".google.com") ||
            host.contains(".google.")
    }

    fun isYoutubePage(url: String?): Boolean {
        val host = hostOf(url) ?: return false
        return matches(host, youtubeHosts)
    }

    fun isYoutubeContent(url: String?): Boolean {
        return isYoutubePage(url) && !isGoogleAuth(url)
    }

    fun unwrapAppLink(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val value = raw.trim()
        val lower = value.lowercase()
        val unwrapped = when {
            lower.startsWith("intent:") -> unwrapIntent(value)
            lower.startsWith("vnd.youtube:") || lower.startsWith("youtube:") -> unwrapYoutubeScheme(value)
            lower.startsWith("android-app:") -> unwrapAndroidApp(value)
            else -> null
        } ?: return null
        return if (isYoutubeContent(unwrapped) || isGoogleAuth(unwrapped) || isYoutubePage(unwrapped)) {
            unwrapped
        } else {
            HOME
        }
    }

    private fun unwrapIntent(value: String): String {
        val scheme = Regex("[;?]scheme=([^;]+)", RegexOption.IGNORE_CASE)
            .find(value)
            ?.groupValues
            ?.getOrNull(1)
            ?.ifBlank { null }
            ?: "https"
        val rest = value.substringAfter("intent:", value).substringBefore("#Intent")
        val normalized = when {
            rest.startsWith("//") -> "$scheme:$rest"
            rest.startsWith("/") -> "$scheme:/$rest"
            rest.contains("://") -> rest
            else -> "$scheme://$rest"
        }
        return if (normalized.startsWith("http")) normalized else HOME
    }

    private fun unwrapYoutubeScheme(value: String): String {
        val uri = Uri.parse(value)
        val videoId = uri.getQueryParameter("v")
            ?: uri.host?.takeIf { it.length in 8..15 && !it.contains('.') }
            ?: uri.lastPathSegment?.takeIf { it.length in 8..15 && !it.contains('.') }
        if (!videoId.isNullOrBlank() && videoId != "watch" && videoId != "www.youtube.com") {
            return "https://m.youtube.com/watch?v=$videoId"
        }
        val path = uri.path.orEmpty()
        return if (path.isNotBlank() && path != "/") "https://m.youtube.com$path" else HOME
    }

    private fun unwrapAndroidApp(value: String): String {
        val uri = Uri.parse(value)
        val path = uri.path.orEmpty().trim('/')
        val parts = path.split('/', limit = 2)
        if (parts.size == 2 && (parts[0] == "https" || parts[0] == "http")) {
            val query = uri.encodedQuery?.let { "?$it" }.orEmpty()
            return "${parts[0]}://${parts[1]}$query"
        }
        return HOME
    }

    fun isBlockedAdHost(url: String?): Boolean {
        val host = hostOf(url) ?: return false
        return matches(host, adHosts)
    }

    fun normalizeIncoming(raw: String?): String {
        if (raw.isNullOrBlank()) return HOME
        val uri = Uri.parse(raw)
        val host = uri.host?.lowercase().orEmpty()
        return when {
            host == "youtu.be" || host == "www.youtu.be" -> {
                val id = uri.pathSegments.firstOrNull().orEmpty()
                if (id.isBlank()) HOME else "https://m.youtube.com/watch?v=$id"
            }
            host.endsWith("youtube.com") -> {
                uri.buildUpon().authority("m.youtube.com").scheme("https").build().toString()
            }
            else -> HOME
        }
    }

    fun searchUrl(query: String): String {
        val encoded = Uri.encode(query.trim())
        return "https://m.youtube.com/results?search_query=$encoded"
    }

    private fun hostOf(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return runCatching { Uri.parse(url).host?.lowercase() }.getOrNull()
    }

    private fun matches(host: String, allowed: Set<String>): Boolean {
        return allowed.any { host == it || host.endsWith(".$it") }
    }
}
