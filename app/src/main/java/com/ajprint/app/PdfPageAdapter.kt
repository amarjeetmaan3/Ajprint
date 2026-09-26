package com.ajprint.app

import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class PdfPageAdapter(
    private val pages: List<Bitmap>,
    private val itemWidthPx: Int,
    private val selectedPages: MutableSet<Int>,
    private val isSelectionMode: () -> Boolean,
    private val onSelectionChanged: () -> Unit
) : RecyclerView.Adapter<PdfPageAdapter.PageViewHolder>() {

    class PageViewHolder(val root: FrameLayout) : RecyclerView.ViewHolder(root) {
        val imageView: ImageView = root.findViewById(R.id.imgPage)
        val overlay: View = root.findViewById(R.id.selectionOverlay)
        val pageNumber: TextView = root.findViewById(R.id.tvPageNumber)
        val checkmark: TextView = root.findViewById(R.id.tvCheckmark)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_pdf_page, parent, false) as FrameLayout
        view.layoutParams = RecyclerView.LayoutParams(itemWidthPx, RecyclerView.LayoutParams.MATCH_PARENT)
        return PageViewHolder(view)
    }

    override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
        val pageNum = position + 1
        holder.imageView.setImageBitmap(pages[position])
        holder.pageNumber.text = "$pageNum/${pages.size}"

        val selected = selectedPages.contains(pageNum)
        holder.overlay.visibility = if (selected) View.VISIBLE else View.GONE
        holder.checkmark.visibility = if (selected) View.VISIBLE else View.GONE

        holder.root.setOnClickListener {
            if (isSelectionMode()) {
                if (!selectedPages.remove(pageNum)) selectedPages.add(pageNum)
                notifyItemChanged(position)
                onSelectionChanged()
            }
        }
    }

    override fun getItemCount() = pages.size
}
