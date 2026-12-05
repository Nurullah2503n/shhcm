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
        setupControls()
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
        binding.progressBar.visibility = View.VISIBLE
        binding.tvStatus.text = "Yayınlar yükleniyor..."

        lifecycleScope.launch {
            val liveDeferred = async { StreamRepository.fetchLiveBroadcasts() }
            val vodDeferred = async { StreamRepository.fetchMoviesAndSeries() }
            val customDeferred = async { StreamRepository.fetchCustomSources(storage.getCustomSources()) }

            liveChannels = liveDeferred.await()
            vodChannels = vodDeferred.await()
            customChannels = customDeferred.await()

            binding.progressBar.visibility = View.GONE
            activeSection = if (liveChannels.isNotEmpty()) SectionType.LIVE_TV else SectionType.MOVIES_SERIES
            selectedCategory = "Tümü"
            refreshCategoriesAndGrid()
        }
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

        channelAdapter.submitList(filtered)
        binding.tvStatus.text = "Yayınlar (${filtered.size})"
        if (filtered.isNotEmpty()) {
            binding.rvChannels.post {
                if (!binding.rvChannels.hasFocus()) {
                    binding.rvChannels.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                }
            }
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
                    binding.progressBar.visibility = View.GONE
                    selectedCategory = "Tümü"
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
            val visibleChannels = channelAdapter.currentItems()
            putStringArrayListExtra(PlayerActivity.EXTRA_CHANNEL_TITLES,
                ArrayList(visibleChannels.map { it.title }))
            putStringArrayListExtra(PlayerActivity.EXTRA_CHANNEL_URLS,
                ArrayList(visibleChannels.map { it.streamUrl }))
            putStringArrayListExtra(PlayerActivity.EXTRA_CHANNEL_CATEGORIES,
                ArrayList(visibleChannels.map { it.category }))
            putStringArrayListExtra(PlayerActivity.EXTRA_CHANNEL_REFERERS,
                ArrayList(visibleChannels.map { it.referer.orEmpty() }))
            putStringArrayListExtra(PlayerActivity.EXTRA_CHANNEL_USER_AGENTS,
                ArrayList(visibleChannels.map { it.userAgent.orEmpty() }))
            putExtra(PlayerActivity.EXTRA_CHANNEL_WEB_RESOLVE,
                visibleChannels.map { it.requiresWebResolve }.toBooleanArray())
            putExtra(PlayerActivity.EXTRA_CHANNEL_INDEX, channelAdapter.indexOf(channel).coerceAtLeast(0))
            putExtra(PlayerActivity.EXTRA_IS_VOD, activeSection == SectionType.MOVIES_SERIES)
        }
        startActivity(intent)
    }
}
