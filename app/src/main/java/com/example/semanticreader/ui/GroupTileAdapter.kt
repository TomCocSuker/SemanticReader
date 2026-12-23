package com.example.semanticreader.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.semanticreader.R
import com.example.semanticreader.model.DocGroup

/**
 * Grid tile adapter for folder navigation.
 * Each tile shows folder emoji + name + document count.
 */
class GroupTileAdapter(
    private var groups: List<DocGroup>,
    private var docCounts: Map<Long, Int>,   // groupId -> count, mutable so updateData works
    private val onClick: (DocGroup) -> Unit,
    private val onLongClick: (DocGroup) -> Unit
) : RecyclerView.Adapter<GroupTileAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: TextView = view.findViewById(R.id.tile_icon)
        val name: TextView = view.findViewById(R.id.tile_name)
        val count: TextView = view.findViewById(R.id.tile_doc_count)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_group_tile, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val group = groups[position]
        holder.icon.text = group.icon.takeIf { it.isNotEmpty() } ?: "📁"
        holder.name.text = group.name
        val count = docCounts[group.id] ?: 0
        val context = holder.itemView.context
        holder.count.text = when (count) {
            0 -> context.getString(R.string.group_empty)
            1 -> context.getString(R.string.group_single_document)
            else -> context.getString(R.string.group_multiple_documents, count)
        }

        holder.itemView.setOnClickListener { onClick(group) }
        holder.itemView.setOnLongClickListener { onLongClick(group); true }
    }

    override fun getItemCount() = groups.size

    fun updateData(newGroups: List<DocGroup>, newCounts: Map<Long, Int>) {
        groups = newGroups
        docCounts = newCounts   // ← actually replace the map now
        notifyDataSetChanged()
    }
}
