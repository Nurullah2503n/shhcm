package com.serkanhocam.tv.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.serkanhocam.tv.databinding.ItemChannelBinding
import com.serkanhocam.tv.model.ChannelItem
import com.serkanhocam.tv.model.SectionType

class ChannelAdapter(
    private val onChannelClick: (ChannelItem) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.ChannelViewHolder>() {

    private var items: List<ChannelItem> = emptyList()

    fun submitList(newItems: List<ChannelItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    fun currentItems(): List<ChannelItem> = items

    fun indexOf(channel: ChannelItem): Int = items.indexOfFirst { it.id == channel.id }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChannelViewHolder {
        val binding = ItemChannelBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ChannelViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ChannelViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ChannelViewHolder(private val binding: ItemChannelBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ChannelItem) {
            binding.tvChannelTitle.text = item.title
            binding.tvChannelCategory.text = item.category
            binding.tvFormatBadge.text = when {
                item.requiresWebResolve -> "WEB → EXO"
                item.streamUrl.contains(".m3u8", ignoreCase = true) -> "M3U8 • EXO"
                item.streamUrl.contains(".m3u", ignoreCase = true) -> "M3U • EXO"
                item.section == SectionType.MOVIES_SERIES -> "VOD • EXO"
                else -> "STREAM • EXO"
            }

            binding.root.isFocusable = true
            binding.root.isFocusableInTouchMode = true
            binding.root.setOnClickListener {
                onChannelClick(item)
            }
            binding.root.setOnFocusChangeListener { view, hasFocus ->
                view.isSelected = hasFocus
            }
        }
    }
}
