package com.example.semanticreader.ui

import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView

/**
 * ItemTouchHelper.Callback that enables drag-to-reorder for GroupManageAdapter.
 * Only UP/DOWN dragging is supported; swipe is disabled.
 */
class GroupDragCallback(private val adapter: ItemTouchHelperAdapter) :
    ItemTouchHelper.Callback() {

    private var dragging = false

    override fun getMovementFlags(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder
    ) = makeMovementFlags(
        ItemTouchHelper.UP or ItemTouchHelper.DOWN,
        0  // no swipe
    )

    override fun onMove(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder
    ): Boolean {
        dragging = true
        adapter.onItemMove(viewHolder.adapterPosition, target.adapterPosition)
        return true
    }

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}

    override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
        super.clearView(recyclerView, viewHolder)
        if (dragging) {
            dragging = false
            adapter.onDragFinished()
        }
    }

    override fun isLongPressDragEnabled() = false  // we use manual drag handle
}
