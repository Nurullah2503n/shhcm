package com.serkanhocam.tv.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.serkanhocam.tv.R
import com.serkanhocam.tv.databinding.ItemCategoryBinding

class CategoryAdapter(
    private val onCategorySelected: (String) -> Unit
) : RecyclerView.Adapter<CategoryAdapter.CategoryViewHolder>() {

    data class CategoryEntry(val name: String, val count: Int)

    private var items: List<CategoryEntry> = emptyList()
    private var selectedName: String = "Tümü"

    fun submitList(newItems: List<CategoryEntry>, currentSelected: String) {
        items = newItems
        selectedName = currentSelected
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CategoryViewHolder {
        val binding = ItemCategoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)

        // Dikey (telefon) ekranda kategoriler yatay şerit olarak listelenir
        val lm = (parent as? RecyclerView)?.layoutManager as? LinearLayoutManager
        if (lm?.orientation == LinearLayoutManager.HORIZONTAL) {
            val density = parent.resources.displayMetrics.density
            binding.root.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                (42 * density).toInt()
            ).apply {
                marginEnd = (8 * density).toInt()
                bottomMargin = 0
            }
            (binding.tvCategoryName.layoutParams as LinearLayout.LayoutParams).apply {
                width = ViewGroup.LayoutParams.WRAP_CONTENT
                weight = 0f
            }
            binding.tvCategoryName.maxWidth = (170 * density).toInt()
        }
        return CategoryViewHolder(binding)
    }

    override fun onBindViewHolder(holder: CategoryViewHolder, position: Int) {
        val entry = items[position]
        holder.bind(entry, entry.name == selectedName)
    }

    override fun getItemCount(): Int = items.size

    inner class CategoryViewHolder(private val binding: ItemCategoryBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(entry: CategoryEntry, isSelected: Boolean) {
            binding.tvCategoryName.text = entry.name
            binding.tvCategoryCount.text = entry.count.toString()

            binding.root.setBackgroundResource(
                if (isSelected) R.drawable.bg_tab_active else R.drawable.bg_focusable_item
            )

            binding.root.setOnClickListener {
                selectedName = entry.name
                notifyDataSetChanged()
                onCategorySelected(entry.name)
            }
        }
    }
}
