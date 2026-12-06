package com.serkanhocam.tv.model

/**
 * Yüklenen kanal listeleri bellekte tutulur. Ekran döndürüldüğünde (dikey/yatay)
 * Activity yeniden oluşturulsa bile liste tekrar internetten çekilmez.
 */
object ChannelCache {
    var live: List<ChannelItem>? = null
    var vod: List<ChannelItem>? = null
    var custom: List<ChannelItem>? = null

    fun clear() {
        live = null
        vod = null
        custom = null
    }

    fun isComplete(): Boolean = live != null && vod != null && custom != null
}
