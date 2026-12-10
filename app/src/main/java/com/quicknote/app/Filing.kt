package com.quicknote.app

/** One folder as the filing step sees it: its name, how many notes it holds and a few of their titles. */
data class FolderInfo(val name: String, val count: Int, val examples: List<String>)

/** "Fold these folders into that one", as suggested by the weekly tidy. */
data class FolderMerge(val into: String, val from: List<String>, val why: String)

/**
 * Pure helpers that give automatic filing more to go on than folder names alone: what each folder
 * holds, which tags are already in use, and where the user moved notes by hand.
 */
object Filing {
    /** Folders with a count and the titles of their newest few notes. */
    fun folderInfo(folders: List<String>, notes: List<Note>, perFolder: Int = 3): List<FolderInfo> {
        val open = notes.filter { !it.inTrash }
        return folders.map { f ->
            val inside = open.filter { it.folder.equals(f, ignoreCase = true) }.sortedByDescending { it.createdAt }
            FolderInfo(f, inside.size, inside.take(perFolder).map { it.displayTitle.take(60) })
        }
    }

    /** Tags already in use, most used first, so new notes reuse them instead of inventing near-copies. */
    fun topTags(notes: List<Note>, max: Int = 40): List<String> =
        notes.filter { !it.inTrash }.flatMap { n -> n.tags.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct() }
            .groupingBy { it }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(max).map { it.key }

    /** One remembered correction, in words the filing step can learn from. */
    fun lesson(title: String, from: String?, to: String): String =
        "\"${title.take(60)}\" belongs in $to" + (if (from != null && !from.equals(to, ignoreCase = true)) " (not $from)" else "")

    /** Adds [lesson] to the front of [lessons], without repeats, keeping the newest [max]. */
    fun remember(lessons: List<String>, lesson: String, max: Int = 15): List<String> =
        (listOf(lesson) + lessons.filterNot { it.substringBefore(" belongs in ") == lesson.substringBefore(" belongs in ") }).take(max)

    /** Long enough to possibly hold more than one thought. Short notes are never split. */
    fun mightHoldSeveral(text: String): Boolean = text.trim().split(Regex("\\s+")).size >= 12

    /**
     * Cleans up the tidy step's answer: names snap to the user's own spelling, unknown folders and
     * self-merges are dropped, and each folder appears in at most one merge.
     */
    fun validMerges(raw: List<FolderMerge>, existing: List<String>): List<FolderMerge> {
        fun snap(n: String) = existing.firstOrNull { it.equals(n.trim(), ignoreCase = true) }
        val used = mutableSetOf<String>()
        val out = ArrayList<FolderMerge>()
        for (m in raw) {
            val into = snap(m.into) ?: continue
            if (into.lowercase() in used) continue
            val from = m.from.mapNotNull { snap(it) }.distinctBy { it.lowercase() }
                .filter { !it.equals(into, ignoreCase = true) && it.lowercase() !in used }
            if (from.isEmpty()) continue
            used += into.lowercase()
            used += from.map { it.lowercase() }
            out += FolderMerge(into, from, m.why.trim())
        }
        return out
    }
}
