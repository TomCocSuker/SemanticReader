package com.example.semanticreader.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.semanticreader.R
import com.example.semanticreader.service.SearchResult

class SearchAdapter(
    private var results: List<SearchResult>,
    private val onClick: (SearchResult) -> Unit
) : RecyclerView.Adapter<SearchAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val snippet: TextView = view.findViewById(R.id.snippet)
        val meta: TextView = view.findViewById(R.id.meta)
        val scoreBadge: TextView = view.findViewById(R.id.score_badge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_search_result, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val res = results[position]
        holder.snippet.text = res.chunk.text
        val fileName = res.chunk.document.target?.fileName
            ?: res.chunk.filePath.substringAfterLast("/")
        holder.meta.text = holder.itemView.context.getString(
            R.string.search_result_meta,
            fileName,
            res.chunk.pageNumber
        )

        // Show score with 4 decimal places so the user can see reranker effect
        holder.scoreBadge.text = "%.4f".format(res.score)

        holder.itemView.setOnClickListener { onClick(res) }
    }

    override fun getItemCount() = results.size

    fun updateData(newResults: List<SearchResult>) {
        results = newResults
        notifyDataSetChanged()
    }
}
