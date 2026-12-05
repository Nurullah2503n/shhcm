package com.serkanhocam.tv.model

enum class SectionType {
    LIVE_TV,        // https://tiviyo.lxi.be (Isolated Live Broadcasts)
    MOVIES_SERIES,  // https://raw.githubusercontent.com/GitLatte/patr0n/refs/heads/site/lists/power-sinema.m3u
    CUSTOM_PLAYLIST // User-added M3U / M3U8 / Single Stream URLs
}

data class ChannelItem(
    val id: String,
    val title: String,
    val streamUrl: String,
    val category: String,
    val logoUrl: String? = null,
    val section: SectionType,
    val referer: String? = null,
    val userAgent: String? = null,
    val requiresWebResolve: Boolean = false
)

data class CustomSource(
    val id: String,
    val name: String,
    val url: String,
    val isSingleStream: Boolean,
    val category: String = "Özel Eklenenler"
)
