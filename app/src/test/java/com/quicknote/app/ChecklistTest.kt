package com.quicknote.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecklistTest {
    private val body = "Shopping for the week\n- milk\n- [x] eggs\n* bread\nnot an item - really"

    @Test fun listLinesBecomeItems() {
        val items = Checklist.items(body)
        assertEquals(listOf("milk", "eggs", "bread"), items.map { it.text })
        assertEquals(listOf(false, true, false), items.map { it.checked })
        assertEquals("Shopping for the week\nnot an item - really", Checklist.prose(body))
        assertEquals("1 of 3", Checklist.progress(body))
    }

    @Test fun tickingRewritesOnlyThatLine() {
        val ticked = Checklist.toggle(body, 1)
        assertEquals("- [x] milk", ticked.lines()[1])
        assertEquals(body.lines()[2], ticked.lines()[2])
        assertEquals("- [ ] eggs", Checklist.toggle(body, 2).lines()[2])
        assertEquals(body, Checklist.toggle(body, 0)) // not a list line: nothing changes
    }

    @Test fun addingPutsTheItemAfterTheList() {
        assertEquals("- jam", Checklist.add(body, " jam ").lines()[4])
        assertEquals("- jam", Checklist.add("", "jam"))
    }

    @Test fun ideasKeepPlainBulletsUnlessABoxIsThere() {
        val idea = Note(rawText = "x", title = "App idea", body = "- widgets\n- share sheet", category = "idea", state = ProcessState.PROCESSED)
        assertFalse(Checklist.tickable(idea))
        assertTrue(Checklist.tickable(idea.copy(category = "shopping")))
        assertTrue(Checklist.tickable(idea.copy(body = Checklist.makeTickable(idea.body))))
        assertEquals("- [ ] widgets\n- [ ] share sheet", Checklist.makeTickable(idea.body))
        assertTrue(Checklist.items("- [x]").isEmpty())
    }

    @Test fun oneBulletIsNotAList() {
        assertFalse(Checklist.isList("call the plumber\n- before noon"))
        assertTrue(Checklist.isList("- a\n- b"))
        assertNull(Checklist.progress("just words"))
    }
}
