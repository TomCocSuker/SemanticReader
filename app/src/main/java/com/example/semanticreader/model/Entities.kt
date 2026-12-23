package com.example.semanticreader.model

import io.objectbox.annotation.Entity
import io.objectbox.annotation.HnswIndex
import io.objectbox.annotation.Id

@Entity
class DocGroup {
    @Id var id: Long = 0
    var name: String = ""
    var sortOrder: Int = 0
    var icon: String = "📁"   // emoji icon, user-customisable
}

@Entity
class Document {
    @Id var id: Long = 0
    var fileName: String = ""
    var filePath: String = ""
    var type: String = "" // "pdf" or "txt"
    var status: String = "queued" // "queued", "parsing", "vectorizing", "ready", "error", "cancelled"
    var progress: Int = 0
    
    // Relation to group
    var groupId: Long = 0 // Using Long for simplicity in filtering for now, but in ObjectBox ToOne is also good.
    // Let's use ToOne for proper relationships.
    lateinit var toGroup: io.objectbox.relation.ToOne<DocGroup>
}

@Entity
class Chunk {
    @Id var id: Long = 0
    var text: String = ""
    @HnswIndex(dimensions = 384)
    var embedding: FloatArray? = null
    var pageNumber: Int = 0
    var filePath: String = ""
    
    // Relation to Document
    lateinit var document: io.objectbox.relation.ToOne<Document>
}
