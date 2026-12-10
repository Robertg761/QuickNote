package com.quicknote.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilingTest {
    private fun note(title: String, folder: String?, at: Long, tags: List<String> = emptyList()) =
        Note(createdAt = at, rawText = title, title = title, folder = folder, tags = tags, state = ProcessState.PROCESSED)

    @Test fun folder_info_counts_notes_and_shows_the_newest_titles() {
        val notes = listOf(
            note("Email Sam", "Work", 1), note("Q3 report", "work", 2), note("Standup notes", "Work", 3),
            note("Old plan", "Work", 0), note("Milk", "Shopping", 5),
        )
        val info = Filing.folderInfo(listOf("Work", "Shopping", "Empty"), notes, perFolder = 3)
        assertEquals(FolderInfo("Work", 4, listOf("Standup notes", "Q3 report", "Email Sam")), info[0])
        assertEquals(FolderInfo("Shopping", 1, listOf("Milk")), info[1])
        assertEquals(FolderInfo("Empty", 0, emptyList()), info[2])
    }

    @Test fun top_tags_are_lowercase_and_most_used_first() {
        val notes = listOf(
            note("a", null, 1, listOf("Garden", "home")), note("b", null, 2, listOf("garden")),
            note("c", null, 3, listOf("work", "garden")), note("d", null, 4, listOf("home")),
        )
        assertEquals(listOf("garden", "home", "work"), Filing.topTags(notes))
    }

    @Test fun lessons_are_newest_first_without_repeating_a_note() {
        val one = Filing.lesson("Buy drill bits", "Shopping", "Home Projects")
        assertEquals("\"Buy drill bits\" belongs in Home Projects (not Shopping)", one)
        assertEquals("\"Plan trip\" belongs in Travel", Filing.lesson("Plan trip", null, "Travel"))
        val again = Filing.lesson("Buy drill bits", "Home Projects", "DIY")
        val list = Filing.remember(Filing.remember(emptyList(), one), again)
        assertEquals(listOf(again), list)
        val many = (1..20).fold(emptyList<String>()) { l, i -> Filing.remember(l, Filing.lesson("n$i", null, "F"), max = 15) }
        assertEquals(15, many.size)
        assertTrue(many.first().contains("n20"))
    }

    @Test fun only_longer_notes_are_offered_for_splitting() {
        assertFalse(Filing.mightHoldSeveral("buy milk tomorrow"))
        assertTrue(Filing.mightHoldSeveral("call mum about sunday and also I had an idea for the app where notes split and we need milk"))
    }

    @Test fun merges_snap_to_real_folders_and_never_overlap() {
        val existing = listOf("Work", "Job Stuff", "Recipes", "Cooking", "Garden")
        val raw = listOf(
            FolderMerge("work", listOf("job stuff", "Work", "Nope"), " Same thing "),
            FolderMerge("Recipes", listOf("Cooking"), "Food"),
            FolderMerge("Cooking", listOf("Garden"), "Already used"),
            FolderMerge("Ghost", listOf("Garden"), "Unknown target"),
            FolderMerge("Garden", emptyList(), "Nothing to merge"),
        )
        assertEquals(
            listOf(FolderMerge("Work", listOf("Job Stuff"), "Same thing"), FolderMerge("Recipes", listOf("Cooking"), "Food")),
            Filing.validMerges(raw, existing),
        )
    }
}
