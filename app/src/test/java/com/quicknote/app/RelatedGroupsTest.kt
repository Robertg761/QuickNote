package com.quicknote.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RelatedGroupsTest {
    private fun note(id: String, title: String, at: Long, tags: List<String> = emptyList(), links: List<String> = emptyList(), done: Boolean = false) =
        Note(id = id, createdAt = at, rawText = title, title = title, tags = tags, links = links, done = done, folder = "Home", state = ProcessState.PROCESSED)

    @Test fun related_notes_sit_together_named_by_their_shared_tag() {
        val notes = listOf(
            note("a", "Renew passport", 1, tags = listOf("paperwork")),
            note("b", "Tax return", 2, tags = listOf("paperwork")),
            note("c", "Water the plants", 3),
            note("d", "Buy lemons", 4, done = true),
        )
        val groups = RelatedGroups.of(notes)!!
        assertEquals(listOf("Paperwork", RelatedGroups.OTHER, RelatedGroups.DONE), groups.map { it.first })
        assertEquals(listOf("b", "a"), groups[0].second.map { it.id }) // newest first inside a group
        assertEquals(listOf("c"), groups[1].second.map { it.id })
        assertEquals(listOf("d"), groups[2].second.map { it.id })
    }

    @Test fun a_picked_link_groups_notes_without_a_shared_tag() {
        val notes = listOf(
            note("a", "Call the dentist", 1),
            note("b", "Groceries", 2, links = listOf("a")),
            note("c", "Fix the bike", 3),
        )
        val groups = RelatedGroups.of(notes)!!
        assertEquals(listOf(RelatedGroups.RELATED, RelatedGroups.OTHER), groups.map { it.first })
        assertEquals(setOf("a", "b"), groups[0].second.map { it.id }.toSet())
    }

    @Test fun nothing_to_group_means_a_plain_list() {
        assertNull(RelatedGroups.of(listOf(note("a", "Alpha one", 1), note("b", "Bravo two", 2), note("c", "Charlie three", 3))))
        // Everything connected to everything is not a grouping either.
        assertNull(RelatedGroups.of(listOf(
            note("a", "Alpha one", 1, tags = listOf("x")), note("b", "Bravo two", 2, tags = listOf("x")), note("c", "Charlie three", 3, tags = listOf("x")),
        )))
        assertNull(RelatedGroups.of(listOf(note("a", "Alpha one", 1), note("b", "Bravo two", 2, links = listOf("a")))))
    }

    @Test fun inside_a_folder_the_newest_note_comes_first_and_done_ones_last() {
        val list = listOf(note("old", "Old", 1), note("done", "Done", 9, done = true), note("new", "New", 5))
        assertEquals(listOf("new", "old", "done"), NotesViewModel.newestFirst(list).map { it.id })
    }

    @Test fun a_folder_counts_as_emptied_only_when_its_last_note_leaves() {
        val a = note("a", "Alpha", 1)
        val b = note("b", "Bravo", 2).copy(folder = "Work")
        assertEquals(setOf("work"), NotesViewModel.emptiedFolders(listOf(a, b), listOf(a, b.copy(folder = null))))
        assertEquals(setOf("work"), NotesViewModel.emptiedFolders(listOf(a, b), listOf(a, b.copy(deletedAt = 5L)))) // Trash doesn't count
        assertEquals(emptySet<String>(), NotesViewModel.emptiedFolders(listOf(a, b), listOf(a, b, note("c", "Charlie", 3))))
        assertEquals(emptySet<String>(), NotesViewModel.emptiedFolders(listOf(a), listOf(a))) // a folder never used is left alone
    }
}
