package com.quicknote.app

/**
 * Connections between notes, like a web of ideas. Two sources, merged:
 *  - links the cleanup step picked for a note (stored on the note, read in both directions), and
 *  - on-phone matching: notes that share tags or several meaningful words link up instantly,
 *    with no AI and no network.
 */
class NoteLinks(notes: List<Note>) {
    private val all = notes.filter { !it.inTrash }
    private val byId = all.associateBy { it.id }
    private val words: Map<String, Set<String>> = all.associate { it.id to keywords(it) }
    private val tags: Map<String, Set<String>> = all.associate { n -> n.id to n.tags.map { it.lowercase() }.toSet() }

    /** How strongly two notes match on the phone: tags count most, then shared words, then folder. */
    fun score(a: Note, b: Note): Int {
        val sharedTags = tags[a.id].orEmpty().count { it in tags[b.id].orEmpty() }
        val sharedWords = words[a.id].orEmpty().count { it in words[b.id].orEmpty() }.coerceAtMost(4)
        if (sharedTags == 0 && sharedWords < 2) return 0
        val folder = if (a.folder != null && a.folder.equals(b.folder, ignoreCase = true)) 1 else 0
        return sharedTags * 3 + sharedWords + folder
    }

    private fun picked(a: Note, b: Note) = b.id in a.links || a.id in b.links

    /** Notes connected to [n]: the cleanup step's picks first, then the strongest on-phone matches. */
    fun related(n: Note, max: Int = 5): List<Note> {
        val others = all.filter { it.id != n.id }
        val explicit = others.filter { picked(n, it) }
        val matched = others.filter { !picked(n, it) }
            .map { it to score(n, it) }.filter { it.second >= MIN_SCORE }
            .sortedByDescending { it.second }.map { it.first }
        return (explicit + matched).take(max)
    }

    /** Loosely similar notes plus the most recent ones, offered to the cleanup step to link from. */
    fun candidates(n: Note, max: Int = 50): List<Note> {
        val others = all.filter { it.id != n.id && it.title.isNotBlank() }
        val similar = others.map { it to score(n, it) }.filter { it.second > 0 }
            .sortedByDescending { it.second }.map { it.first }.take(max / 2)
        val recent = others.sortedByDescending { it.createdAt }
        return (similar + recent).distinctBy { it.id }.take(max)
    }

    /** Every connection as a pair of note ids (each pair once). True means the cleanup step picked it. */
    fun edges(): List<Triple<String, String, Boolean>> {
        val out = LinkedHashMap<String, Triple<String, String, Boolean>>()
        fun add(a: String, b: String, picked: Boolean) {
            if (a == b || a !in byId || b !in byId) return
            val key = if (a < b) "$a|$b" else "$b|$a"
            if (picked || key !in out) out[key] = Triple(a, b, picked)
        }
        all.forEach { n -> n.links.forEach { add(n.id, it, true) } }
        for (i in all.indices) {
            // Keep each note to its strongest few matches so the web stays readable.
            val a = all[i]
            all.asSequence().filter { it.id != a.id }.map { it to score(a, it) }.filter { it.second >= MIN_SCORE }
                .sortedByDescending { it.second }.take(3).forEach { add(a.id, it.first.id, false) }
        }
        return out.values.toList()
    }

    companion object {
        const val MIN_SCORE = 3
        private val splitter = Regex("[^\\p{L}\\p{N}]+")
        private val stop = setOf(
            "about", "after", "again", "also", "back", "been", "before", "being", "call", "check", "could", "does", "done",
            "each", "from", "going", "have", "into", "just", "like", "look", "make", "more", "most", "need", "needs", "next",
            "note", "notes", "only", "over", "remember", "remind", "should", "some", "something", "than", "that", "them",
            "then", "there", "these", "they", "thing", "things", "this", "today", "tomorrow", "tonight", "want", "week",
            "were", "what", "when", "where", "which", "will", "with", "would", "your",
        )

        /** Meaningful words of a note: lowercase, no accents, 4+ letters, no filler words. */
        fun keywords(n: Note): Set<String> =
            Search.fold(n.displayTitle + " " + n.displayBody).split(splitter)
                .filter { it.length >= 4 && it !in stop && !it.all(Char::isDigit) }.toSet()
    }
}
