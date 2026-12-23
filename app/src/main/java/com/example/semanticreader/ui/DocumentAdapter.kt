package com.example.semanticreader.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.semanticreader.R
import com.example.semanticreader.model.Document
import com.example.semanticreader.service.STATUS_CANCELLED
import com.example.semanticreader.service.STATUS_ERROR
import com.example.semanticreader.service.STATUS_PARSING
import com.example.semanticreader.service.STATUS_QUEUED
import com.example.semanticreader.service.STATUS_READY
import com.example.semanticreader.service.STATUS_VECTORIZING

class DocumentAdapter(
    private var documents: List<Document>, 
    private val onClick: (Document) -> Unit,
    private val onLongClick: (Document) -> Unit
) : RecyclerView.Adapter<DocumentAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val fileName: TextView = view.findViewById(R.id.file_name)
        val status: TextView = view.findViewById(R.id.status)
        val progress: ProgressBar = view.findViewById(R.id.progress_bar)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_document, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val doc = documents[position]
        holder.fileName.text = doc.fileName
        val context = holder.itemView.context
        val statusText = when(doc.status) {
            STATUS_QUEUED -> context.getString(R.string.status_queued)
            STATUS_PARSING -> context.getString(R.string.status_parsing)
            STATUS_VECTORIZING -> context.getString(R.string.status_vectorizing, doc.progress)
            STATUS_READY -> context.getString(R.string.status_ready)
            STATUS_CANCELLED -> context.getString(R.string.status_cancelled)
            STATUS_ERROR -> context.getString(R.string.status_error)
            else -> doc.status
        }
        holder.status.text = statusText
        holder.progress.progress = doc.progress
        holder.progress.visibility = if (
            doc.status == STATUS_READY ||
            doc.status == STATUS_ERROR ||
            doc.status == STATUS_CANCELLED ||
            doc.status == STATUS_QUEUED
        ) View.GONE else View.VISIBLE
        
        holder.itemView.setOnClickListener { onClick(doc) }
        holder.itemView.setOnLongClickListener { 
            onLongClick(doc)
            true
        }
    }

    override fun getItemCount() = documents.size

    fun updateData(newDocs: List<Document>) {
        documents = newDocs
        notifyDataSetChanged()
    }
}
