package com.quicknote.app

/**
 * Lists inside a note. Any line written as "- milk" (or "* milk", "• milk") is an item that can be
 * ticked; a ticked item is stored as "- [x] milk", so the note stays plain, readable text.
 */
object Checklist {
    data class Item(val line: Int, val text: String, val checked: Boolean)

    private val item = Regex("""^(\s*)[-*•]\s+(?:\[([ xX]?)\]\s+)?(?!\[[ xX]?\]\s*$)(.*\S.*)$""")

    fun items(body: String): List<Item> = body.lines().mapIndexedNotNull { i, l ->
        item.find(l)?.let { m -> Item(i, m.groupValues[3].trim(), m.groupValues[2].equals("x", ignoreCase = true)) }
    }

    /** A note is shown as a checklist once it has at least two list lines. */
    fun isList(body: String): Boolean = items(body).size >= 2

    private val mark = Regex("""^\s*[-*•]\s+\[[ xX]?\]""", RegexOption.MULTILINE)

    /**
     * Whether a note's list lines get tick boxes. Things to do (and shopping) always do; an idea
     * or a journal entry keeps plain bullets unless a box was put there on purpose.
     */
    fun tickable(n: Note): Boolean = isList(n.displayBody) && (n.isAction || mark.containsMatchIn(n.displayBody))

    /** Turns every plain list line into an unticked box, so the note becomes a checklist on purpose. */
    fun makeTickable(body: String): String = body.lines().joinToString("\n") { l ->
        val m = item.find(l)
        if (m != null && m.groupValues[2].isEmpty() && !l.contains("[")) m.groupValues[1] + "- [ ] " + m.groupValues[3].trim() else l
    }

    /** The lines that are not list items, for showing above the list. */
    fun prose(body: String): String = body.lines().filter { !item.matches(it) }.joinToString("\n").trim()

    /** Ticks or unticks the item on [line] and returns the new text. */
    fun toggle(body: String, line: Int): String {
        val lines = body.lines().toMutableList()
        val m = lines.getOrNull(line)?.let { item.find(it) } ?: return body
        val checked = m.groupValues[2].equals("x", ignoreCase = true)
        lines[line] = m.groupValues[1] + (if (checked) "- [ ] " else "- [x] ") + m.groupValues[3].trim()
        return lines.joinToString("\n")
    }

    /** Adds a new unticked item after the last list line (or at the end). */
    fun add(body: String, text: String): String {
        val t = text.trim()
        if (t.isEmpty()) return body
        val lines = body.lines().toMutableList()
        val last = lines.indexOfLast { item.matches(it) }
        if (last >= 0) lines.add(last + 1, "- $t") else { if (body.isNotBlank()) lines.add("- $t") else return "- $t" }
        return lines.joinToString("\n")
    }

    /** Clears every tick, for a list that starts over (a repeating note's next round). */
    fun untickAll(body: String): String = body.lines().joinToString("\n") { l ->
        val m = item.find(l)
        if (m != null && m.groupValues[2].equals("x", ignoreCase = true)) m.groupValues[1] + "- [ ] " + m.groupValues[3].trim() else l
    }

    /** "2 of 5", or null when the text has no list. */
    fun progress(body: String): String? {
        val all = items(body)
        return if (all.size >= 2) "${all.count { it.checked }} of ${all.size}" else null
    }
}
