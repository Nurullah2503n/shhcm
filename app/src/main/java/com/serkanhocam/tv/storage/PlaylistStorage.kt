package com.serkanhocam.tv.storage

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.serkanhocam.tv.model.CustomSource
import java.util.UUID

class PlaylistStorage(context: Context) {
    private val prefs = context.getSharedPreferences("serkan_hocam_tv_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun getCustomSources(): MutableList<CustomSource> {
        val json = prefs.getString("custom_sources", null) ?: return mutableListOf()
        val type = object : TypeToken<MutableList<CustomSource>>() {}.type
        return try {
            gson.fromJson(json, type) ?: mutableListOf()
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun addCustomSource(name: String, url: String, isSingleStream: Boolean, category: String): CustomSource {
        val list = getCustomSources()
        val item = CustomSource(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { if (isSingleStream) "Canlı Yayın Linki" else "Özel M3U Listesi" },
            url = url.trim(),
            isSingleStream = isSingleStream,
            category = category.ifBlank { "Özel Eklenenler" }
        )
        list.add(0, item)
        saveList(list)
        return item
    }

    /** Kullanıcının eklediği tüm liste ve yayın linklerini siler. */
    fun clearCustomSources() {
        prefs.edit().remove("custom_sources").apply()
    }

    /** Otomatik gelen yayınlar (canlı + film/dizi) açık mı? Varsayılan: açık. */
    fun isAutoSourcesEnabled(): Boolean = prefs.getBoolean("auto_sources_enabled", true)

    fun setAutoSourcesEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("auto_sources_enabled", enabled).apply()
    }

    private fun saveList(list: List<CustomSource>) {
        prefs.edit().putString("custom_sources", gson.toJson(list)).apply()
    }
}
