package com.mini.gallerycleaner

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class PhotoAdapter(
    private val scope: CoroutineScope,
    private val onSelectionChanged: () -> Unit,
    private val onPreview: (Flagged) -> Unit
) : RecyclerView.Adapter<PhotoAdapter.VH>() {

    private var items: List<Flagged> = emptyList()
    val selected = LinkedHashSet<Long>()

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val img: ImageView = view.findViewById(R.id.img)
        val overlay: View = view.findViewById(R.id.overlay)
        val check: TextView = view.findViewById(R.id.check)
        val size: TextView = view.findViewById(R.id.tvSize)
        var job: Job? = null
    }

    fun submit(list: List<Flagged>) {
        items = list
        selected.retainAll(list.map { it.id }.toSet())
        notifyDataSetChanged()
    }

    fun toggleSelectAll() {
        if (selected.size == items.size) selected.clear() else items.forEach { selected.add(it.id) }
        notifyDataSetChanged()
        onSelectionChanged()
    }

    fun allSelected(): Boolean = items.isNotEmpty() && selected.size == items.size

    fun selectedItems(): List<Flagged> = items.filter { it.id in selected }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_photo, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.size.text = Format.bytes(item.size)
        applySelection(holder, item.id in selected)

        holder.job?.cancel()
        holder.img.setImageDrawable(null)
        holder.job = scope.launch {
            val bmp = ThumbLoader.load(holder.itemView.context, item.id)
            if (bmp != null) holder.img.setImageBitmap(bmp)
        }

        holder.itemView.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
            val id = items[pos].id
            if (selected.contains(id)) selected.remove(id) else selected.add(id)
            applySelection(holder, selected.contains(id))
            onSelectionChanged()
        }
        holder.itemView.setOnLongClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onPreview(items[pos])
            true
        }
    }

    override fun onViewRecycled(holder: VH) {
        holder.job?.cancel()
        super.onViewRecycled(holder)
    }

    private fun applySelection(holder: VH, isSelected: Boolean) {
        val v = if (isSelected) View.VISIBLE else View.GONE
        holder.overlay.visibility = v
        holder.check.visibility = v
    }
}
