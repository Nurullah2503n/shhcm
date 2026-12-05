package com.serkanhocam.tv.ui

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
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
import com.serkanhocam.tv.model.ChannelItem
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

    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var channelAdapter: ChannelAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        storage = PlaylistStorage(this)

        setupRecyclerViews()
        setupTopNavigation()
        loadAllSourcesAutomatically()
    }

    private fun setupRecyclerViews() {
        categoryAdapter = CategoryAdapter { category ->
            selectedCategory = category
            filterAndDisplayChannels()
        }
        binding.rvCategories.layoutManager = LinearLayoutManager(this)
        binding.rvCategories.adapter = categoryAdapter

        channelAdapter = ChannelAdapter { channel ->
            openPlayer(channel)
        }
        binding.rvChannels.layoutManager = GridLayoutManager(this, 3)
        binding.rvChannels.adapter = channelAdapter
    }

    private fun setupTopNavigation() {
        binding.btnTabLive.setOnClickListener {
            switchSection(SectionType.LIVE_TV)
        }
        binding.btnTabMovies.setOnClickListener {
            switchSection(SectionType.MOVIES_SERIES)
        }
        binding.btnTabCustom.setOnClickListener {
            switchSection(SectionType.CUSTOM_PLAYLIST)
        }
        binding.btnAddLink.setOnClickListener {
            showAddUrlDialog()
        }
        binding.btnRefresh.setOnClickListener {
            loadAllSourcesAutomatically()
        }

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString().orEmpty().trim()
                filterAndDisplayChannels()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        updateTabHighlight()
    }

    private fun loadAllSourcesAutomatically() {
        binding.progressBar.visibility = View.VISIBLE
        binding.tvStatus.text = "Yayınlar ve listeler otomatik yükleniyor..."

        lifecycleScope.launch {
            val liveDeferred = async { StreamRepository.fetchLiveBroadcasts() }
            val vodDeferred = async { StreamRepository.fetchMoviesAndSeries() }
            val customDeferred = async { StreamRepository.fetchCustomSources(storage.getCustomSources()) }

            liveChannels = liveDeferred.await()
            vodChannels = vodDeferred.await()
            customChannels = customDeferred.await()

            binding.progressBar.visibility = View.GONE
            refreshCategoriesAndGrid()

            if (activeSection == SectionType.LIVE_TV && liveChannels.isEmpty() && vodChannels.isNotEmpty()) {
                Toast.makeText(
                    this@MainActivity,
                    "Canlı TV kaynağı güncelleniyor, Film & Dizi listesi hazır (${vodChannels.size} içerik).",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun switchSection(section: SectionType) {
        if (activeSection == section) return
        activeSection = section
        selectedCategory = "Tümü"
        updateTabHighlight()
        refreshCategoriesAndGrid()
    }

    private fun updateTabHighlight() {
        binding.btnTabLive.isSelected = activeSection == SectionType.LIVE_TV
        binding.btnTabMovies.isSelected = activeSection == SectionType.MOVIES_SERIES
        binding.btnTabCustom.isSelected = activeSection == SectionType.CUSTOM_PLAYLIST

        binding.btnTabLive.setBackgroundResource(
            if (activeSection == SectionType.LIVE_TV) R.drawable.bg_tab_active else R.drawable.bg_focusable_item
        )
        binding.btnTabMovies.setBackgroundResource(
            if (activeSection == SectionType.MOVIES_SERIES) R.drawable.bg_tab_active else R.drawable.bg_focusable_item
        )
        binding.btnTabCustom.setBackgroundResource(
            if (activeSection == SectionType.CUSTOM_PLAYLIST) R.drawable.bg_tab_active else R.drawable.bg_focusable_item
        )
    }

    private fun getActiveSectionList(): List<ChannelItem> {
        return when (activeSection) {
            SectionType.LIVE_TV -> liveChannels
            SectionType.MOVIES_SERIES -> vodChannels
            SectionType.CUSTOM_PLAYLIST -> customChannels
        }
    }

    private fun refreshCategoriesAndGrid() {
        val currentList = getActiveSectionList()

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
        val currentList = getActiveSectionList()
        val filtered = currentList.filter { item ->
            val matchesCat = selectedCategory == "Tümü" || item.category.equals(selectedCategory, ignoreCase = true)
            val matchesSearch = searchQuery.isBlank() ||
                    item.title.contains(searchQuery, ignoreCase = true) ||
                    item.category.contains(searchQuery, ignoreCase = true)
            matchesCat && matchesSearch
        }

        channelAdapter.submitList(filtered)
        binding.tvStatus.text = when (activeSection) {
            SectionType.LIVE_TV -> "Canlı Yayınlar (${filtered.size} kanal)"
            SectionType.MOVIES_SERIES -> "Film & Dizi Arşivi (${filtered.size} içerik)"
            SectionType.CUSTOM_PLAYLIST -> "Özel M3U8 & Yayın Linkleri (${filtered.size} yayın)"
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
            .setTitle("M3U8 veya Yayın Linki Ekle")
            .setView(dialogView)
            .setPositiveButton("Ekle ve Yükle") { _, _ ->
                val url = etUrl.text.toString().trim()
                val name = etName.text.toString().trim()
                val cat = etCategory.text.toString().trim()
                val isSingle = rbStream.isChecked && !rbM3u8.isChecked

                if (url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://") && !url.startsWith("rtmp://") && !url.startsWith("rtsp://"))) {
                    Toast.makeText(this, "Lütfen geçerli bir http/https M3U8 veya Stream URL girin.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                storage.addCustomSource(name, url, isSingle, cat)
                Toast.makeText(this, "Bağlantı eklendi, yükleniyor...", Toast.LENGTH_SHORT).show()

                lifecycleScope.launch {
                    binding.progressBar.visibility = View.VISIBLE
                    customChannels = StreamRepository.fetchCustomSources(storage.getCustomSources())
                    binding.progressBar.visibility = View.GONE
                    activeSection = SectionType.CUSTOM_PLAYLIST
                    selectedCategory = "Tümü"
                    updateTabHighlight()
                    refreshCategoriesAndGrid()
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun openPlayer(channel: ChannelItem) {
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
}
