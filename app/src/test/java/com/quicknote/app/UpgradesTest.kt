package com.quicknote.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpgradesTest {

    @Test fun apiKeyMigratesToSecretsPrefsAndExcludesLegacyPref() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val legacy = ctx.getSharedPreferences("quicknote", Context.MODE_PRIVATE)
        val secrets = ctx.getSharedPreferences("quicknote_secrets", Context.MODE_PRIVATE)
        legacy.edit().clear().putString("api_key", "sk-ant-legacy-123").commit()
        secrets.edit().clear().commit()

        val prefs = Prefs(ctx)
        assertEquals("sk-ant-legacy-123", prefs.apiKey)
        assertEquals("sk-ant-legacy-123", secrets.getString("api_key", null))
        assertFalse(legacy.contains("api_key"))

        prefs.apiKey = "sk-ant-new-456"
        assertEquals("sk-ant-new-456", prefs.apiKey)
        assertFalse(legacy.contains("api_key"))
    }

    @Test fun monthlyUsageAccumulatesAndResetsOnNewMonth() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = Prefs(ctx)
        prefs.model = "claude-haiku-5-5"
        prefs.recordUsage(input = 10_000, output = 2_000, cacheRead = 50_000, cacheWrite = 4_000, month = "2026-12")
        prefs.recordUsage(input = 5_000, output = 1_000, cacheRead = 10_000, cacheWrite = 0, month = "2026-12")

        val (calls, usd) = prefs.monthUsage("2026-12")
        assertEquals(2, calls)
        assertTrue("Expected positive cost, got $usd", usd > 0.01)

        val (nextCalls, nextUsd) = prefs.monthUsage("2027-01")
        assertEquals(0, nextCalls)
        assertEquals(0.0, nextUsd, 0.0001)
    }

    @Test fun backupZipRoundTripsNotesPhotosAndPrefsWithoutApiKey() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = Prefs(ctx)
        prefs.apiKey = "sk-ant-secret"
        prefs.folders = listOf("Work", "Home")
        prefs.folderRules = listOf(FolderRule("milk", "Groceries"))
        prefs.folderStyles = mapOf("work" to FolderStyle(color = 2, emoji = "💼"))
        prefs.filingLessons = listOf("\"tax receipt\" -> Finance")

        val photoName = "test-photo.jpg"
        Photos.file(ctx, photoName).writeBytes(byteArrayOf(1, 2, 3, 4))
        val originalNotes = listOf(
            Note(id = "n1", rawText = "buy milk", title = "Groceries", body = "- milk", category = "shopping", folder = "Home", photos = listOf(photoName), repeat = "WEEKLY"),
            Note(id = "n2", rawText = "ship release", title = "Ship release", category = "task", folder = "Work"),
        )

        val out = ByteArrayOutputStream()
        val exported = Backup.exportToStream(ctx, out, originalNotes, prefs)
        assertEquals(2, exported.notes)
        assertEquals(1, exported.photos)

        // Wipe local state to verify restore brings everything back.
        Photos.delete(ctx, listOf(photoName))
        assertFalse(Photos.file(ctx, photoName).exists())
        prefs.folders = emptyList()
        prefs.folderRules = emptyList()
        prefs.folderStyles = emptyMap()
        prefs.filingLessons = emptyList()

        val store = NoteStore(ctx)
        store.save(emptyList())

        val restored = Backup.importFromStream(ctx, ByteArrayInputStream(out.toByteArray()), store, prefs)
        assertEquals(2, restored.notes)
        assertEquals(1, restored.photos)
        assertTrue(Photos.file(ctx, photoName).exists())
        assertEquals(listOf("n1", "n2"), store.load().map { it.id })
        assertEquals("WEEKLY", store.load().first { it.id == "n1" }.repeat)
        assertEquals(listOf("Work", "Home"), prefs.folders)
        assertEquals(listOf(FolderRule("milk", "Groceries")), prefs.folderRules)
        assertEquals("💼", prefs.folderStyles["work"]?.emoji)
        assertEquals(listOf("\"tax receipt\" -> Finance"), prefs.filingLessons)
        assertEquals("sk-ant-secret", prefs.apiKey)
    }

    @Test fun widgetTasksPicksAtMostThreeActionableNowItems() {
        val today = LocalDate.of(2026, 12, 11)
        val notes = listOf(
            Note(id = "p1", rawText = "pinned task", category = "task", pinned = true),
            Note(id = "t1", rawText = "due today 1", category = "task", dueDate = today.toString()),
            Note(id = "t2", rawText = "due today 2", category = "task", dueDate = today.toString()),
            Note(id = "t3", rawText = "due today 3", category = "task", dueDate = today.toString()),
            Note(id = "idea", rawText = "just an idea", category = "idea", pinned = true),
            Note(id = "done", rawText = "already done", category = "task", dueDate = today.toString(), done = true),
        )
        val tasks = QuickWidget.widgetTasks(notes, today)
        assertEquals(3, tasks.size)
        assertEquals("p1", tasks.first().id)
        assertTrue(tasks.none { it.id == "idea" || it.id == "done" })
    }
}
