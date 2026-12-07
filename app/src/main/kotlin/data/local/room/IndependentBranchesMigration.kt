package data.local.room

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID

/** Preserve each v2 alternative as its own conversation; the first-created path keeps the original ID. */
val INDEPENDENT_BRANCHES_MIGRATION = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE conversations ADD COLUMN branchTitle TEXT")
        db.execSQL("ALTER TABLE conversations ADD COLUMN isDeleted INTEGER NOT NULL DEFAULT 0")
        val originals = mutableListOf<LegacyConversation>()
        db.query("SELECT id, createdAtMillis, updatedAtMillis, isActive, activeHeadId FROM conversations").use { c ->
            while (c.moveToNext()) originals.add(LegacyConversation(c.getString(0), c.getLong(1),
                c.getLong(2), c.getInt(3) != 0, if (c.isNull(4)) null else c.getString(4)))
        }
        for (original in originals) {
            val nodes = mutableListOf<LegacyNode>()
            db.query("SELECT id, parentId, content FROM messages WHERE conversationId = ? ORDER BY sequence ASC", arrayOf(original.id)).use { c ->
                while (c.moveToNext()) nodes.add(LegacyNode(c.getString(0), if (c.isNull(1)) null else c.getString(1), c.getString(2)))
            }
            if (nodes.isEmpty()) { require(original.head == null); continue }
            val ordered = mutableSetOf<String>()
            for (node in nodes) {
                check(node.parent == null || node.parent in ordered) { "Invalid legacy parent order" }
                check(ordered.add(node.id))
            }
            val byId = nodes.associateBy { it.id }
            val children = nodes.groupBy { it.parent }
            val seen = mutableSetOf<String>()
            // Iterative depth-first traversal, in creation order, including alternative roots.
            val pending = ArrayDeque(children[null].orEmpty().asReversed())
            val leaves = mutableListOf<LegacyNode>()
            while (pending.isNotEmpty()) {
                val node = pending.removeLast()
                check(seen.add(node.id))
                val successors = children[node.id].orEmpty()
                if (successors.isEmpty()) leaves.add(node) else successors.asReversed().forEach { pending.add(it) }
            }
            check(seen.size == nodes.size && leaves.any { it.id == original.head })
            val assigned = mutableSetOf<String>()
            val title = "Branch ${nodes.first().content.take(40)}"
            for ((index, leaf) in leaves.withIndex()) {
                val id = if (index == 0) original.id else UUID.randomUUID().toString()
                val active = if (original.active && leaf.id == original.head) 1 else 0
                if (index == 0) db.execSQL("UPDATE conversations SET activeHeadId = ?, isActive = ? WHERE id = ?", arrayOf<Any?>(leaf.id, active, id))
                else db.execSQL("INSERT INTO conversations (id, createdAtMillis, updatedAtMillis, isActive, activeHeadId, branchTitle, isDeleted) VALUES (?, ?, ?, ?, ?, ?, 0)",
                    arrayOf<Any?>(id, original.created, original.updated, active, leaf.id, if (index == 1) title else "$title ($index)"))
                var current: LegacyNode? = leaf
                while (current != null && assigned.add(current.id)) {
                    if (index != 0) db.execSQL("UPDATE messages SET conversationId = ? WHERE id = ?", arrayOf(id, current.id))
                    current = current.parent?.let(byId::getValue)
                }
            }
        }
    }
}

private data class LegacyConversation(val id: String, val created: Long, val updated: Long, val active: Boolean, val head: String?)
private data class LegacyNode(val id: String, val parent: String?, val content: String)
