package com.quicknote.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate

/**
 * Home-screen widget: shows what's due today, optional checkable Now items when resized taller,
 * a "Capture a thought…" pill that opens the app with the keyboard up, and a mic button that
 * starts a voice note straight away.
 */
class QuickWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        runCatching { render(context.applicationContext, manager, ids, NoteStore(context).load()) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        runCatching { render(context.applicationContext, manager, intArrayOf(appWidgetId), NoteStore(context).load()) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE_DONE) {
            val id = intent.getStringExtra(EXTRA_NOTE_ID) ?: return
            val appCtx = context.applicationContext
            val store = NoteStore(appCtx)
            var updatedNote: Note? = null
            var rolledNote: Note? = null
            val next = store.update { list ->
                val target = list.firstOrNull { it.id == id && !it.done && !it.inTrash } ?: return@update list
                val rolled = Repeats.roll(target)
                if (rolled != null) {
                    val (moved, finished) = rolled
                    rolledNote = moved
                    listOf(finished) + list.map { if (it.id == id) moved else it }
                } else {
                    val done = target.copy(done = true, doneAt = System.currentTimeMillis(), pinned = false, inShade = false)
                    updatedNote = done
                    list.map { if (it.id == id) done else it }
                }
            }
            rolledNote?.let { moved: Note ->
                if (moved.hasUpcomingReminder) Reminders.schedule(appCtx, moved) else Reminders.cancel(appCtx, moved.id)
            }
            updatedNote?.let { done: Note ->
                Reminders.cancel(appCtx, done.id)
            }
            Reminders.syncPinned(appCtx, next)
            NotesBus.changed()
        }
    }

    companion object {
        const val ACTION_TOGGLE_DONE = "com.quicknote.app.WIDGET_TOGGLE_DONE"
        const val EXTRA_NOTE_ID = "note_id"

        private val ROW_IDS = intArrayOf(R.id.widget_row_1, R.id.widget_row_2, R.id.widget_row_3)
        private val CHECK_IDS = intArrayOf(R.id.widget_check_1, R.id.widget_check_2, R.id.widget_check_3)
        private val TEXT_IDS = intArrayOf(R.id.widget_text_1, R.id.widget_text_2, R.id.widget_text_3)

        private fun launch(ctx: Context, voice: Boolean): PendingIntent {
            val i = Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (voice) i.setAction(MainActivity.ACTION_VOICE) else i.setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            return PendingIntent.getActivity(ctx, if (voice) 9102 else 9101, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun openNoteIntent(ctx: Context, noteId: String, slot: Int): PendingIntent {
            val i = Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(Reminders.EXTRA_OPEN_NOTE, noteId)
            return PendingIntent.getActivity(ctx, 9200 + slot, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        private fun toggleDoneIntent(ctx: Context, noteId: String, slot: Int): PendingIntent {
            val i = Intent(ctx, QuickWidget::class.java)
                .setAction(ACTION_TOGGLE_DONE)
                .putExtra(EXTRA_NOTE_ID, noteId)
            return PendingIntent.getBroadcast(ctx, 9300 + slot, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        /** Top open actionable Now items shown when the widget has room for checkable rows. */
        fun widgetTasks(notes: List<Note>, today: LocalDate = LocalDate.now()): List<Note> =
            NotesViewModel.pickNow(notes, today = today).filter { it.isAction && !it.done && !it.inTrash }.take(3)

        /** "Today: Call the dentist · Send recap", "2 carried over", or "Nothing due today". */
        fun summary(notes: List<Note>, today: LocalDate = LocalDate.now()): String {
            val open = notes.filter { !it.done && !it.inTrash }
            val dueToday = open.filter { it.dueLocalDate == today }
                .sortedWith(byDueTime.thenBy { it.priority.ordinal })
            val late = open.count { it.dueLocalDate?.isBefore(today) == true }
            return when {
                dueToday.isNotEmpty() -> "Today: " + dueToday.take(3).joinToString(" · ") { it.displayTitle } +
                    (if (dueToday.size > 3) " +${dueToday.size - 3}" else "")
                late > 0 -> "$late carried over from before"
                else -> "Nothing due today"
            }
        }

        private fun render(ctx: Context, manager: AppWidgetManager, ids: IntArray, notes: List<Note>) {
            if (ids.isEmpty()) return
            val tasks = widgetTasks(notes)
            val summaryText = summary(notes)
            for (id in ids) {
                val opts = manager.getAppWidgetOptions(id)
                val minHeight = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
                val maxRows = when {
                    minHeight >= 180 -> 3
                    minHeight >= 140 -> 2
                    minHeight >= 110 -> 1
                    else -> 0
                }
                val shown = if (maxRows > 0) tasks.take(maxRows) else emptyList()
                val views = RemoteViews(ctx.packageName, R.layout.widget_capture)
                views.setTextViewText(R.id.widget_summary, if (shown.isNotEmpty()) "Now" else summaryText)
                views.setViewVisibility(R.id.widget_tasks, if (shown.isNotEmpty()) View.VISIBLE else View.GONE)
                for (i in ROW_IDS.indices) {
                    val note = shown.getOrNull(i)
                    if (note != null) {
                        views.setViewVisibility(ROW_IDS[i], View.VISIBLE)
                        views.setTextViewText(TEXT_IDS[i], note.displayTitle)
                        views.setOnClickPendingIntent(CHECK_IDS[i], toggleDoneIntent(ctx, note.id, i))
                        views.setOnClickPendingIntent(TEXT_IDS[i], openNoteIntent(ctx, note.id, i))
                    } else {
                        views.setViewVisibility(ROW_IDS[i], View.GONE)
                    }
                }
                views.setOnClickPendingIntent(R.id.widget_type, launch(ctx, voice = false))
                views.setOnClickPendingIntent(R.id.widget_summary, launch(ctx, voice = false))
                views.setOnClickPendingIntent(R.id.widget_mic, launch(ctx, voice = true))
                manager.updateAppWidget(id, views)
            }
        }

        /** Redraws every placed widget; called whenever notes are saved. */
        fun refresh(ctx: Context, notes: List<Note>) {
            runCatching {
                val manager = AppWidgetManager.getInstance(ctx) ?: return
                val ids = manager.getAppWidgetIds(ComponentName(ctx, QuickWidget::class.java)) ?: return
                render(ctx, manager, ids, notes)
            }
        }
    }
}

/** Quick Settings tile: one tap from anywhere (even over another app) starts a voice note. */
class VoiceTileService : TileService() {
    override fun onClick() {
        val i = Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_VOICE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 9103, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(i)
        }
    }
}
