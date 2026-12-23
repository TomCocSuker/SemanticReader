package com.example.semanticreader.ui

import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.example.semanticreader.R
import com.example.semanticreader.model.DocGroup

/**
 * Adapter for GroupManagerActivity.
 * Supports drag-to-reorder, rename, delete, and emoji icon change.
 */
class GroupManageAdapter(
    private val groups: MutableList<DocGroup>,
    private val onRename: (DocGroup) -> Unit,
    private val onDelete: (DocGroup) -> Unit,
    private val onIconClick: (DocGroup, TextView) -> Unit,   // opens emoji picker
    private val onOrderChanged: (List<DocGroup>) -> Unit
) : RecyclerView.Adapter<GroupManageAdapter.ViewHolder>(), ItemTouchHelperAdapter {

    var itemTouchHelper: ItemTouchHelper? = null

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val groupName: TextView = view.findViewById(R.id.group_name)
        val docCount: TextView = view.findViewById(R.id.doc_count)
        val dragHandle: View = view.findViewById(R.id.drag_handle)
        val folderIcon: TextView = view.findViewById(R.id.folder_icon)
        val btnRename: ImageButton = view.findViewById(R.id.btn_rename)
        val btnDelete: ImageButton = view.findViewById(R.id.btn_delete)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_group_manage, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val group = groups[position]
        holder.groupName.text = group.name
        holder.docCount.text = holder.itemView.context.getString(R.string.change_group_icon_hint)
        holder.folderIcon.text = group.icon.takeIf { it.isNotEmpty() } ?: "📁"

        holder.folderIcon.setOnClickListener {
            onIconClick(group, holder.folderIcon)
        }
        holder.btnRename.setOnClickListener { onRename(group) }
        holder.btnDelete.setOnClickListener { onDelete(group) }

        holder.dragHandle.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                itemTouchHelper?.startDrag(holder)
            }
            false
        }
    }

    override fun getItemCount() = groups.size

    override fun onItemMove(fromPosition: Int, toPosition: Int) {
        val item = groups.removeAt(fromPosition)
        groups.add(toPosition, item)
        notifyItemMoved(fromPosition, toPosition)
    }

    override fun onDragFinished() {
        groups.forEachIndexed { index, group -> group.sortOrder = index }
        onOrderChanged(groups.toList())
    }

    /** Called after icon is saved to DB — updates just this item's icon view. */
    fun notifyIconChanged(groupId: Long) {
        val pos = groups.indexOfFirst { it.id == groupId }
        if (pos >= 0) notifyItemChanged(pos)
    }
}

interface ItemTouchHelperAdapter {
    fun onItemMove(fromPosition: Int, toPosition: Int)
    fun onDragFinished()
}
