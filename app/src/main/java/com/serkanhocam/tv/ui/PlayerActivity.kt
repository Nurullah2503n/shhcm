private suspend fun resolveStreamUrl(rawUrl: String, referer: String?): Pair<String, String?> =
    withContext(Dispatchers.IO) {
        val ua = StreamRepository.DEFAULT_USER_AGENT
        val ref = referer ?: rawUrl

        fun requestPeek(targetUrl: String, currentRef: String): Pair<String, String>? {
            val req = Request.Builder()
                .url(targetUrl)
                .header("User-Agent", ua)
                .header("Referer", currentRef)
                .build()
            StreamRepository.okHttpClient.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val peek = resp.body?.source()?.let { src ->
                    src.request(65536)
                    src.buffer.clone().readUtf8()
                }.orEmpty()
                return finalUrl to peek
            }
        }

        val (finalUrl, body) = requestPeek(rawUrl, ref) ?: return@withContext rawUrl to null
        val trimmed = body.trimStart()

        return@withContext when {
            trimmed.startsWith("#EXTM3U") || finalUrl.contains(".m3u8", true) ->
                finalUrl to MimeTypes.APPLICATION_M3U8
            trimmed.contains("<MPD", true) || finalUrl.contains(".mpd", true) ->
                finalUrl to MimeTypes.APPLICATION_MPD
            trimmed.startsWith("<!DOCTYPE", true) || trimmed.startsWith("<html", true) -> {
                val foundStream = extractStreamFromHtml(body, finalUrl, ua)
                if (foundStream != null) {
                    val mime = when {
                        foundStream.contains(".m3u8", true) -> MimeTypes.APPLICATION_M3U8
                        foundStream.contains(".mpd", true) -> MimeTypes.APPLICATION_MPD
                        else -> null
                    }
                    foundStream to mime
                } else {
                    "WEB_PAGE_NO_STREAM:$finalUrl" to null
                }
            }
            else -> finalUrl to null
        }
    }

private fun extractStreamFromHtml(html: String, pageUrl: String, ua: String): String? {
    val patterns = listOf(
        Regex("""https?://[^\s"'<>\\]+\.m3u8(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE),
        Regex("""https?://[^\s"'<>\\]+\.mpd(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE),
        Regex("""https?://[^\s"'<>\\]+\.mp4(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
    )
    for (p in patterns) {
        p.find(html)?.value?.replace("\\/", "/")?.let { return it }
    }

    // Sayfa içinde iframe varsa bir kademe kontrol et
    val doc = Jsoup.parse(html, pageUrl)
    val iframeUrl = doc.selectFirst("iframe[src]")?.absUrl("src")
    if (!iframeUrl.isNullOrBlank() && iframeUrl != pageUrl) {
        val req = Request.Builder()
            .url(iframeUrl)
            .header("User-Agent", ua)
            .header("Referer", pageUrl)
            .build()
        StreamRepository.okHttpClient.newCall(req).execute().use { resp ->
            val iframeHtml = resp.body?.string().orEmpty()
            for (p in patterns) {
                p.find(iframeHtml)?.value?.replace("\\/", "/")?.let { return it }
            }
        }
    }
    return null
}
