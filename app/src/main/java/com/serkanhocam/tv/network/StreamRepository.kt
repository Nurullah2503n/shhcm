package com.serkanhocam.tv.network

import com.serkanhocam.tv.model.ChannelItem
import com.serkanhocam.tv.model.CustomSource
import com.serkanhocam.tv.model.SectionType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit

object StreamRepository {

    const val LIVE_BROADCAST_SOURCE = "https://tiviyo.lxi.be"
    const val MOVIES_SERIES_SOURCE = "https://raw.githubusercontent.com/GitLatte/patr0n/refs/heads/site/lists/power-sinema.m3u"
    const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * 1. LIVE BROADCAST SECTION: Pulls exclusively from https://tiviyo.lxi.be
     * Parses M3U if returned directly, or scrapes web channel cards & embedded M3U8/EXO links.
     */
    suspend fun fetchLiveBroadcasts(): List<ChannelItem> = withContext(Dispatchers.IO) {
        val results = mutableListOf<ChannelItem>()
        try {
            val body = fetchUrlText(LIVE_BROADCAST_SOURCE, LIVE_BROADCAST_SOURCE)
            if (body.isBlank()) return@withContext emptyList()

            if (body.contains("#EXTM3U") || body.contains("#EXTINF")) {
                results.addAll(parseM3uContent(body, SectionType.LIVE_TV, "Canlı TV", LIVE_BROADCAST_SOURCE))
            } else {
                val doc = Jsoup.parse(body, LIVE_BROADCAST_SOURCE)
                val m3uRegex = Regex("""(https?://[^\s"'<>]+\.(?:m3u8|m3u|ts|mpd)(?:\?[^\s"'<>]*)?)""", RegexOption.IGNORE_CASE)
                val foundRawStreams = m3uRegex.findAll(body).map { it.groupValues[1] }.distinct().toList()

                val elements = doc.select("a[href], [data-stream], [data-url], [data-src], .channel, .kanal, .tv-item, li")
                val seenUrls = mutableSetOf<String>()

                for (el in elements) {
                    val rawHref = el.attr("data-stream")
                        .ifBlank { el.attr("data-url") }
                        .ifBlank { el.attr("data-src") }
                        .ifBlank { el.absUrl("href") }
                        .trim()

                    if (rawHref.isBlank() || rawHref == LIVE_BROADCAST_SOURCE || rawHref == "$LIVE_BROADCAST_SOURCE/") continue
                    if (rawHref.startsWith("javascript:") || rawHref.startsWith("mailto:") || rawHref.endsWith("#")) continue
                    if (!seenUrls.add(rawHref)) continue

                    val title = el.attr("title")
                        .ifBlank { el.attr("data-name") }
                        .ifBlank { el.selectFirst("img")?.attr("alt").orEmpty() }
                        .ifBlank { el.text() }
                        .trim()

                    if (title.length < 2 || title.length > 65) continue

                    val category = el.attr("data-category")
                        .ifBlank { el.attr("data-group") }
                        .ifBlank { inferLiveCategory(title) }

                    val logo = el.selectFirst("img")?.absUrl("src")?.takeIf { it.isNotBlank() }

                    val isDirectExo = isDirectPlayableUrl(rawHref)
                    results.add(
                        ChannelItem(
                            id = UUID.randomUUID().toString(),
                            title = title,
                            streamUrl = rawHref,
                            category = category,
                            logoUrl = logo,
                            section = SectionType.LIVE_TV,
                            referer = LIVE_BROADCAST_SOURCE,
                            userAgent = DEFAULT_USER_AGENT,
                            requiresWebResolve = !isDirectExo
                        )
                    )
                }

                if (results.isEmpty() && foundRawStreams.isNotEmpty()) {
                    foundRawStreams.forEachIndexed { idx, stream ->
                        results.add(
                            ChannelItem(
                                id = UUID.randomUUID().toString(),
                                title = "Canlı Yayın ${idx + 1}",
                                streamUrl = stream,
                                category = "Canlı TV",
                                section = SectionType.LIVE_TV,
                                referer = LIVE_BROADCAST_SOURCE,
                                userAgent = DEFAULT_USER_AGENT,
                                requiresWebResolve = false
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        results.distinctBy { "${it.title}_${it.streamUrl}" }
    }

    /**
     * 2. MOVIES & SERIES SECTION: Pulls exclusively from power-sinema.m3u
     * Completely isolated from Live Broadcasts.
     */
    suspend fun fetchMoviesAndSeries(): List<ChannelItem> = withContext(Dispatchers.IO) {
        try {
            val body = fetchUrlText(MOVIES_SERIES_SOURCE, null)
            if (body.isBlank()) return@withContext emptyList()
            parseM3uContent(body, SectionType.MOVIES_SERIES, "Film & Dizi", null)
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    /**
     * 3. USER CUSTOM LINKS SECTION: Loads user-added M3U/M3U8 playlists and single Stream URLs.
     */
    suspend fun fetchCustomSources(sources: List<CustomSource>): List<ChannelItem> = withContext(Dispatchers.IO) {
        val allItems = mutableListOf<ChannelItem>()
        for (src in sources) {
            try {
                if (src.isSingleStream || isDirectPlayableUrl(src.url)) {
                    allItems.add(
                        ChannelItem(
                            id = src.id,
                            title = src.name,
                            streamUrl = src.url,
                            category = src.category,
                            section = SectionType.CUSTOM_PLAYLIST,
                            userAgent = DEFAULT_USER_AGENT,
                            requiresWebResolve = false
                        )
                    )
                } else {
                    val content = fetchUrlText(src.url, null)
                    if (content.contains("#EXTM3U") || content.contains("#EXTINF")) {
                        val parsed = parseM3uContent(content, SectionType.CUSTOM_PLAYLIST, src.category, null)
                        allItems.addAll(parsed)
                    } else {
                        allItems.add(
                            ChannelItem(
                                id = src.id,
                                title = src.name,
                                streamUrl = src.url,
                                category = src.category,
                                section = SectionType.CUSTOM_PLAYLIST,
                                referer = src.url,
                                userAgent = DEFAULT_USER_AGENT,
                                requiresWebResolve = !isDirectPlayableUrl(src.url)
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        allItems
    }

    /**
     * Converts a website channel page (e.g., from tiviyo.lxi.be) into a direct EXO-compatible
     * M3U8 / M3U / TS / MP4 stream URL by inspecting HTML, iframes, and player scripts.
     */
    suspend fun resolveWebStreamToExo(channel: ChannelItem): ResolvedStream = withContext(Dispatchers.IO) {
        if (!channel.requiresWebResolve || isDirectPlayableUrl(channel.streamUrl)) {
            return@withContext ResolvedStream(
                playableUrl = channel.streamUrl,
                referer = channel.referer ?: LIVE_BROADCAST_SOURCE,
                userAgent = channel.userAgent ?: DEFAULT_USER_AGENT
            )
        }

        try {
            val visited = mutableSetOf<String>()
            var currentUrl = channel.streamUrl
            var currentReferer = channel.referer ?: LIVE_BROADCAST_SOURCE

            for (depth in 0..2) {
                if (!visited.add(currentUrl)) break
                val html = fetchUrlText(currentUrl, currentReferer)
                if (html.isBlank()) break

                val streamPatterns = listOf(
                    Regex("""["'](https?://[^"'\s<>]+\.m3u8(?:\?[^"'\s<>]*)?)["']""", RegexOption.IGNORE_CASE),
                    Regex("""["'](https?://[^"'\s<>]+\.m3u(?:\?[^"'\s<>]*)?)["']""", RegexOption.IGNORE_CASE),
                    Regex("""["'](https?://[^"'\s<>]+\.mpd(?:\?[^"'\s<>]*)?)["']""", RegexOption.IGNORE_CASE),
                    Regex("""["'](https?://[^"'\s<>]+\.(?:ts|mp4|mkv)(?:\?[^"'\s<>]*)?)["']""", RegexOption.IGNORE_CASE),
                    Regex("""(?:file|source|src|streamUrl|hlsUrl)\s*[:=]\s*["'](https?://[^"'\s<>]+)["']""", RegexOption.IGNORE_CASE)
                )

                for (pattern in streamPatterns) {
                    val match = pattern.find(html)
                    if (match != null) {
                        val extracted = match.groupValues[1].replace("\\/", "/")
                        return@withContext ResolvedStream(
                            playableUrl = extracted,
                            referer = currentUrl,
                            userAgent = DEFAULT_USER_AGENT
                        )
                    }
                }

                val doc = Jsoup.parse(html, currentUrl)
                val iframeSrc = doc.selectFirst("iframe[src]")?.absUrl("src")
                if (!iframeSrc.isNullOrBlank() && iframeSrc != currentUrl) {
                    currentReferer = currentUrl
                    currentUrl = iframeSrc
                } else {
                    break
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        ResolvedStream(
            playableUrl = channel.streamUrl,
            referer = channel.referer ?: LIVE_BROADCAST_SOURCE,
            userAgent = channel.userAgent ?: DEFAULT_USER_AGENT
        )
    }

    data class ResolvedStream(
        val playableUrl: String,
        val referer: String,
        val userAgent: String
    )

    fun isDirectPlayableUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains(".m3u8") ||
                lower.contains(".m3u") ||
                lower.contains(".mpd") ||
                lower.contains(".ts") ||
                lower.contains(".mp4") ||
                lower.contains(".mkv") ||
                lower.startsWith("rtmp://") ||
                lower.startsWith("rtsp://") ||
                lower.contains(":8080/") ||
                lower.contains(":8000/") ||
                lower.contains("/live/")
    }

    private fun parseM3uContent(
        content: String,
        section: SectionType,
        defaultCategory: String,
        defaultReferer: String?
    ): List<ChannelItem> {
        val channels = mutableListOf<ChannelItem>()
        val lines = content.lines()
        var currentTitle = ""
        var currentCategory = defaultCategory
        var currentLogo: String? = null
        var currentReferer: String? = defaultReferer
        var currentUserAgent: String? = DEFAULT_USER_AGENT

        val groupRegex = Regex("""group-title="([^"]*)"""", RegexOption.IGNORE_CASE)
        val logoRegex = Regex("""tvg-logo="([^"]*)"""", RegexOption.IGNORE_CASE)

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            if (line.startsWith("#EXTINF", ignoreCase = true)) {
                currentCategory = groupRegex.find(line)?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: defaultCategory
                currentLogo = logoRegex.find(line)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
                val commaIdx = line.lastIndexOf(',')
                currentTitle = if (commaIdx != -1 && commaIdx < line.length - 1) {
                    line.substring(commaIdx + 1).trim()
                } else {
                    "Kanal"
                }
            } else if (line.startsWith("#EXTVLCOPT:http-referrer=", ignoreCase = true)) {
                currentReferer = line.substringAfter("=").trim()
            } else if (line.startsWith("#EXTVLCOPT:http-user-agent=", ignoreCase = true)) {
                currentUserAgent = line.substringAfter("=").trim()
            } else if (!line.startsWith("#")) {
                val parts = line.split("|", limit = 2)
                val cleanUrl = parts[0].trim()
                if (parts.size > 1) {
                    val params = parts[1].split("&")
                    for (p in params) {
                        if (p.startsWith("Referer=", ignoreCase = true)) currentReferer = p.substringAfter("=")
                        if (p.startsWith("User-Agent=", ignoreCase = true)) currentUserAgent = p.substringAfter("=")
                    }
                }

                if (cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://") ||
                    cleanUrl.startsWith("rtmp://") || cleanUrl.startsWith("rtsp://")
                ) {
                    channels.add(
                        ChannelItem(
                            id = UUID.randomUUID().toString(),
                            title = currentTitle.ifBlank { extractNameFromUrl(cleanUrl) },
                            streamUrl = cleanUrl,
                            category = currentCategory,
                            logoUrl = currentLogo,
                            section = section,
                            referer = currentReferer,
                            userAgent = currentUserAgent,
                            requiresWebResolve = false
                        )
                    )
                }
                currentTitle = ""
                currentCategory = defaultCategory
                currentLogo = null
                currentReferer = defaultReferer
                currentUserAgent = DEFAULT_USER_AGENT
            }
        }
        return channels
    }

    private fun extractNameFromUrl(url: String): String {
        return try {
            val path = URI(url).path ?: return "Yayın"
            path.substringAfterLast('/').substringBeforeLast('.').ifBlank { "Yayın" }
        } catch (e: Exception) {
            "Yayın"
        }
    }

    private fun inferLiveCategory(title: String): String {
        val t = title.lowercase()
        return when {
            t.contains("spor") || t.contains("bein") || t.contains("s sport") || t.contains("tivibu") || t.contains("trt spor") || t.contains("a spor") -> "Spor"
            t.contains("haber") || t.contains("cnn") || t.contains("ntv") || t.contains("habertürk") || t.contains("trt haber") || t.contains("a haber") -> "Haber"
            t.contains("belgesel") || t.contains("nat geo") || t.contains("discovery") || t.contains("trt belgesel") -> "Belgesel"
            t.contains("çocuk") || t.contains("cartoon") || t.contains("disney") || t.contains("trt çocuk") || t.contains("minika") -> "Çocuk"
            t.contains("sinema") || t.contains("film") || t.contains("dizi") -> "Sinema & Dizi"
            t.contains("müzik") || t.contains("kral") || t.contains("powertürk") || t.contains("number1") -> "Müzik"
            else -> "Ulusal Kanallar"
        }
    }

    private fun fetchUrlText(url: String, referer: String?): String {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", DEFAULT_USER_AGENT)
            .header("Accept", "*/*")
        if (!referer.isNullOrBlank()) {
            builder.header("Referer", referer)
        }
        okHttpClient.newCall(builder.build()).execute().use { resp ->
            return resp.body?.string().orEmpty()
        }
    }
}
