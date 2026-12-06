package com.serkanhocam.tv.model

/**
 * Oynatıcıya açılan kanal listesini ve o an izlenen kanalın sırasını tutar.
 * Kumanda ile kanal geçişi (CH+/CH-, yukarı/aşağı, rakam tuşları) bu listeyi kullanır.
 */
object PlaybackQueue {

    var items: List<ChannelItem> = emptyList()
        private set

    var index: Int = -1
        private set

    fun set(list: List<ChannelItem>, currentIndex: Int) {
        items = list
        index = if (currentIndex in list.indices) currentIndex else -1
    }

    fun clear() {
        items = emptyList()
        index = -1
    }

    fun current(): ChannelItem? = items.getOrNull(index)

    fun hasMultiple(): Boolean = items.size > 1 && index in items.indices

    fun next(): ChannelItem? {
        if (!hasMultiple()) return null
        index = (index + 1) % items.size
        return items[index]
    }

    fun previous(): ChannelItem? {
        if (!hasMultiple()) return null
        index = (index - 1 + items.size) % items.size
        return items[index]
    }

    /** Sıra numarasına (0 tabanlı) git. Geçersizse null döner. */
    fun jumpTo(position: Int): ChannelItem? {
        if (position !in items.indices) return null
        index = position
        return items[index]
    }
}
