package com.serkanhocam.tv.ui

import android.app.AlertDialog
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.RadioButton
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.serkanhocam.tv.R
import com.serkanhocam.tv.databinding.ActivityMainBinding
import com.serkanhocam.tv.model.ChannelCache
import com.serkanhocam.tv.model.ChannelItem
import com.serkanhocam.tv.model.PlaybackQueue
import com.serkanhocam.tv.model.SectionType
import com.serkanhocam.tv.network.StreamRepository
import com.serkanhocam.tv.storage.PlaylistStorage
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var storage: PlaylistStorage

    private var liveChannels: List<ChannelItem> = emptyList()
    private var vodChannels: List<ChannelItem> = emptyList()
    private var customChannels: List<ChannelItem> = emptyList()

    private var activeSection: SectionType = SectionType.LIVE_TV
    private var selectedCategory: String = "Tümü"
    private var searchQuery: String = ""
    private var displayedChannels: List<ChannelItem> = emptyList()
    private var initialFocusDone = false

    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var channelAdapter: ChannelAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        storage = PlaylistStorage(this)
        savedInstanceState?.getString(STATE_CATEGORY)?.let { selectedCategory = it }

        setupRecyclerViews()
        setupControls()
        loadAllSourcesAutomatically()
    }

    companion object {
        private const val STATE_CATEGORY = "state_category"
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_CATEGORY, selectedCategory)
    }

    private fun isPortrait(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    /** Ekran genişliğine göre sütun sayısı: telefon dikey 2, yatay 2-3, TV 3-4, tablet daha fazla. */
    private fun computeSpanCount(): Int {
        val dm = resources.displayMetrics
        val widthDp = dm.widthPixels / dm.density
        val portrait = isPortrait()
        val available = if (portrait) widthDp - 24f else widthDp - 245f - 24f
        val minColumnDp = if (portrait) 160f else 230f
        return (available / minColumnDp).toInt().coerceIn(1, 6)
    }

    private fun isTelevisionDevice(): Boolean {
        val uiMode = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val isTvMode = uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val hasTouch = packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        return isTvMode || !hasTouch
    }

    private fun setupRecyclerViews() {
        categoryAdapter = CategoryAdapter { category ->
            selectedCategory = category
            filterAndDisplayChannels()
        }
        binding.rvCategories.layoutManager = LinearLayoutManager(
            this,
            if (isPortrait()) LinearLayoutManager.HORIZONTAL else LinearLayoutManager.VERTICAL,
            false
        )
        binding.rvCategories.adapter = categoryAdapter

        channelAdapter = ChannelAdapter { channel ->
            openPlayer(channel)
        }
        binding.rvChannels.layoutManager = GridLayoutManager(this, computeSpanCount())
        binding.rvChannels.adapter = channelAdapter
    }

    private fun setupControls() {
        binding.btnAddLink.setOnClickListener {
            showAddUrlDialog()
        }

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString().orEmpty().trim()
                filterAndDisplayChannels()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun loadAllSourcesAutomatically() {
        // Ekran döndürüldüyse listeyi yeniden indirmeden bellekten göster
        if (ChannelCache.isComplete()) {
            liveChannels = ChannelCache.live.orEmpty()
            vodChannels = ChannelCache.vod.orEmpty()
            customChannels = ChannelCache.custom.orEmpty()
            activeSection = pickDefaultSection()
            refreshCategoriesAndGrid()
            focusFirstChannelOnce()
            return
        }

        binding.progressBar.visibility = View.VISIBLE
        binding.tvStatus.text = "Yayınlar yükleniyor..."

        lifecycleScope.launch {
            // Sıfırlamada otomatik yayınlar kapatıldıysa sadece eklenen listeler yüklenir
            val autoEnabled = storage.isAutoSourcesEnabled()
            val liveDeferred = async { if (autoEnabled) StreamRepository.fetchLiveBroadcasts() else emptyList() }
            val vodDeferred = async { if (autoEnabled) StreamRepository.fetchMoviesAndSeries() else emptyList() }
            val customDeferred = async { StreamRepository.fetchCustomSources(storage.getCustomSources()) }

            liveChannels = liveDeferred.await()
            vodChannels = vodDeferred.await()
            customChannels = customDeferred.await()

            ChannelCache.live = liveChannels
            ChannelCache.vod = vodChannels
            ChannelCache.custom = customChannels

            binding.progressBar.visibility = View.GONE
            activeSection = pickDefaultSection()
            refreshCategoriesAndGrid()
            focusFirstChannelOnce()
        }
    }

    private fun pickDefaultSection(): SectionType = when {
        liveChannels.isNotEmpty() -> SectionType.LIVE_TV
        vodChannels.isNotEmpty() -> SectionType.MOVIES_SERIES
        else -> SectionType.CUSTOM_PLAYLIST
    }

    /** Kumanda ile açılışta imleç doğrudan ilk kanalda başlasın. */
    private fun focusFirstChannelOnce() {
        if (initialFocusDone) return
        initialFocusDone = true
        // Dokunmatik telefonda ilk kanalı seçili göstermeye gerek yok
        if (!isTelevisionDevice()) return
        binding.rvChannels.postDelayed({
            binding.rvChannels.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }, 250L)
    }

    private fun getCombinedList(): List<ChannelItem> {
        return when (activeSection) {
            SectionType.LIVE_TV -> liveChannels + customChannels
            SectionType.MOVIES_SERIES -> vodChannels + customChannels
            SectionType.CUSTOM_PLAYLIST -> customChannels
        }
    }

    private fun refreshCategoriesAndGrid() {
        val currentList = getCombinedList()

        val categoryCounts = linkedMapOf<String, Int>()
        categoryCounts["Tümü"] = currentList.size
        for (item in currentList) {
            categoryCounts[item.category] = (categoryCounts[item.category] ?: 0) + 1
        }

        val categoryItems = categoryCounts.map { CategoryAdapter.CategoryEntry(it.key, it.value) }
        categoryAdapter.submitList(categoryItems, selectedCategory)

        filterAndDisplayChannels()
    }

    private fun filterAndDisplayChannels() {
        val currentList = getCombinedList()
        val filtered = currentList.filter { item ->
            val matchesCat = selectedCategory == "Tümü" || item.category.equals(selectedCategory, ignoreCase = true)
            val matchesSearch = searchQuery.isBlank() ||
                item.title.contains(searchQuery, ignoreCase = true) ||
                item.category.contains(searchQuery, ignoreCase = true)
            matchesCat && matchesSearch
        }

        displayedChannels = filtered
        channelAdapter.submitList(filtered)
        binding.tvStatus.text = if (currentList.isEmpty()) {
            "Liste boş — + M3U8 EKLE ile liste ekleyin"
        } else {
            "Yayınlar (${filtered.size})"
        }
    }

    private fun showAddUrlDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_add_link, null)
        val etName = dialogView.findViewById<EditText>(R.id.etSourceName)
        val etUrl = dialogView.findViewById<EditText>(R.id.etSourceUrl)
        val etCategory = dialogView.findViewById<EditText>(R.id.etSourceCategory)
        val rbM3u8 = dialogView.findViewById<RadioButton>(R.id.rbM3u8Playlist)
        val rbStream = dialogView.findViewById<RadioButton>(R.id.rbSingleStream)

        AlertDialog.Builder(this, R.style.Theme_SerkanHocamTV_Dialog)
            .setTitle("M3U8 Ekle")
            .setView(dialogView)
            .setPositiveButton("Ekle") { _, _ ->
                val url = etUrl.text.toString().trim()
                val name = etName.text.toString().trim()
                val cat = etCategory.text.toString().trim()
                val isSingle = rbStream.isChecked && !rbM3u8.isChecked

                if (url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://") && !url.startsWith("rtmp://") && !url.startsWith("rtsp://"))) {
                    Toast.makeText(this, "Geçerli bir M3U8 veya Stream URL girin.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                storage.addCustomSource(name, url, isSingle, cat)
                lifecycleScope.launch {
                    binding.progressBar.visibility = View.VISIBLE
                    customChannels = StreamRepository.fetchCustomSources(storage.getCustomSources())
                    ChannelCache.custom = customChannels
                    binding.progressBar.visibility = View.GONE
                    selectedCategory = "Tümü"
                    refreshCategoriesAndGrid()
                }
            }
            .setNegativeButton("İptal", null)
            .setNeutralButton("Sıfırla") { _, _ -> showResetDialog() }
            .show()
    }

    /** Yığılmayı önlemek için otomatik gelen ve eklenen listeleri sıfırlama seçenekleri. */
    private fun showResetDialog() {
        val options = arrayOf(
            "Sadece eklediğim listeleri sil",
            "Hepsini sil (otomatik gelenler + eklediklerim)",
            "Varsayılana dön (otomatik yayınlar geri gelsin, eklediklerim silinir)"
        )
        AlertDialog.Builder(this, R.style.Theme_SerkanHocamTV_Dialog)
            .setTitle("Listeyi Sıfırla")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> resetSources(autoEnabled = storage.isAutoSourcesEnabled())
                    1 -> resetSources(autoEnabled = false)
                    else -> resetSources(autoEnabled = true)
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun resetSources(autoEnabled: Boolean) {
        storage.clearCustomSources()
        storage.setAutoSourcesEnabled(autoEnabled)
        ChannelCache.clear()
        liveChannels = emptyList()
        vodChannels = emptyList()
        customChannels = emptyList()
        selectedCategory = "Tümü"
        refreshCategoriesAndGrid()
        loadAllSourcesAutomatically()
        Toast.makeText(this, "Liste sıfırlandı.", Toast.LENGTH_SHORT).show()
    }

    private fun openPlayer(channel: ChannelItem) {
        // Kumanda ile kanal geçişi için o an listelenen kanalları oynatıcıya ver
        val position = displayedChannels.indexOfFirst {
            it.id == channel.id && it.streamUrl == channel.streamUrl
        }
        if (position >= 0) {
            PlaybackQueue.set(displayedChannels, position)
        } else {
            PlaybackQueue.set(listOf(channel), 0)
        }

        val intent = Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_TITLE, channel.title)
            putExtra(PlayerActivity.EXTRA_URL, channel.streamUrl)
            putExtra(PlayerActivity.EXTRA_CATEGORY, channel.category)
            putExtra(PlayerActivity.EXTRA_REFERER, channel.referer)
            putExtra(PlayerActivity.EXTRA_USER_AGENT, channel.userAgent)
            putExtra(PlayerActivity.EXTRA_WEB_RESOLVE, channel.requiresWebResolve)
        }
        startActivity(intent)
    }

    // Kumanda: MENU tuşu = M3U8 ekle penceresi
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            showAddUrlDialog()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
