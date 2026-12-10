package com.quicknote.app

import java.text.Normalizer

/** "If a note mentions [keyword], file it in [folder]". A keyword starting with # matches a tag. */
data class FolderRule(val keyword: String, val folder: String) {
    fun matches(n: Note): Boolean {
        val k = keyword.trim()
        if (k.isEmpty()) return false
        if (k.startsWith("#")) {
            val tag = k.trimStart('#').lowercase()
            return tag.isNotEmpty() && n.tags.any { it.lowercase() == tag }
        }
        val hay = Search.fold(listOf(n.rawText, n.title, n.body, n.tags.joinToString(" ")).joinToString(" "))
        val needle = Search.fold(k)
        // Whole-word match so "car" doesn't file "card" notes.
        return Regex("(^|[^\\p{L}\\p{N}])" + Regex.escape(needle) + "($|[^\\p{L}\\p{N}])").containsMatchIn(hay)
    }
}

object FolderRules {
    /** First matching rule wins. Notes that already have a folder are left alone. */
    fun apply(n: Note, rules: List<FolderRule>): Note {
        if (n.folder != null) return n
        val r = rules.firstOrNull { it.matches(n) } ?: return n
        return n.copy(folder = r.folder)
    }
}

fun cleanFolderName(raw: String): String = raw.trim().replace(Regex("\\s+"), " ").take(40)

/** Which notes the folder row is showing. */
sealed interface FolderFilter {
    data object All : FolderFilter
    data object Unfiled : FolderFilter
    data class In(val name: String) : FolderFilter

    fun matches(n: Note) = when (this) {
        All -> true
        Unfiled -> n.folder == null
        is In -> n.folder.equals(name, ignoreCase = true)
    }
}

/** Extra search filters, all optional and combined with AND. */
data class SearchFilters(
    val tags: Set<String> = emptySet(),
    val categories: Set<String> = emptySet(),
    val priorities: Set<Priority> = emptySet(),
    val withReminder: Boolean = false,
    val withDate: Boolean = false,
    /** Only notes in this folder (picked from the search suggestions). */
    val folder: String? = null,
) {
    val count: Int get() = tags.size + categories.size + priorities.size + (if (withReminder) 1 else 0) + (if (withDate) 1 else 0) + (if (folder != null) 1 else 0)
    val isEmpty: Boolean get() = count == 0

    fun matches(n: Note): Boolean =
        (tags.isEmpty() || n.tags.any { it.lowercase() in tags }) &&
            (categories.isEmpty() || n.category.lowercase() in categories) &&
            (priorities.isEmpty() || n.priority in priorities) &&
            (!withReminder || n.reminderAt != null) &&
            (!withDate || n.dueDate != null) &&
            (folder == null || n.folder.equals(folder, ignoreCase = true))
}

/**
 * Plain, on-device search. Every word must appear somewhere in the note (title, text, tags,
 * folder, category). Accents and case are ignored, "#word" only matches tags, and
 * "folder:name" limits the search to one folder.
 */
object Search {
    private val marks = Regex("\\p{M}+")

    fun fold(s: String): String = marks.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase()

    /** Pre-built lowercase text per note, so each keystroke is just a few contains() calls. */
    fun index(notes: List<Note>): Map<String, String> = notes.associate { n ->
        n.id to fold(listOf(n.title, n.body, n.rawText, n.category, n.folder ?: "", n.tags.joinToString(" ") { "#$it" }).joinToString("\n"))
    }

    fun matches(n: Note, hay: String?, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        val text = hay ?: return false
        return q.split(Regex("\\s+")).all { raw ->
            val t = fold(raw)
            when {
                t.startsWith("folder:") -> n.folder?.let { fold(it).contains(t.removePrefix("folder:")) } ?: false
                t.startsWith("#") && t.length > 1 -> n.tags.any { fold(it).startsWith(t.drop(1)) }
                else -> text.contains(t)
            }
        }
    }
}
