package com.example.semanticreader.service

const val INDEXING_QUEUE_WORK_NAME = "document_indexing_queue"

const val KEY_FILE_URI = "file_uri"
const val KEY_FILE_NAME = "file_name"
const val KEY_GROUP_ID = "group_id"
const val KEY_DOCUMENT_ID = "document_id"

const val STATUS_QUEUED = "queued"
const val STATUS_PARSING = "parsing"
const val STATUS_VECTORIZING = "vectorizing"
const val STATUS_READY = "ready"
const val STATUS_ERROR = "error"
const val STATUS_CANCELLED = "cancelled"

fun isIndexingActiveStatus(status: String): Boolean {
    return status == STATUS_QUEUED || status == STATUS_PARSING || status == STATUS_VECTORIZING
}
