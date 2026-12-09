package com.quicknote.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import java.time.LocalDate

/**
 * Home-screen widget: one line with what's due today, a "Capture a thought…" pill that opens the
 * app with the keyboard up, and a mic button that starts a voice note straight away.
 */
class QuickWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        runCatching { render(context.applicationContext, manager, ids, NoteStore(context).load()) }
    }

    companion object {
        private fun launch(ctx: Context, voice: Boolean): PendingIntent {
            val i = Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (voice) i.setAction(MainActivity.ACTION_VOICE) else i.setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            return PendingIntent.getActivity(ctx, if (voice) 9102 else 9101, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        /** "Today: Call the dentist · Send recap", "2 carried over", or "Nothing due today". */
        fun summary(notes: List<Note>, today: LocalDate = LocalDate.now()): String {
            val open = notes.filter { !it.done && !it.inTrash }
            val dueToday = open.filter { it.dueLocalDate == today }
                .sortedWith(compareBy<Note>(nullsLast()) { it.dueLocalTime }.thenBy { it.priority.ordinal })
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
            val views = RemoteViews(ctx.packageName, R.layout.widget_capture)
            views.setTextViewText(R.id.widget_summary, summary(notes))
            views.setOnClickPendingIntent(R.id.widget_type, launch(ctx, voice = false))
            views.setOnClickPendingIntent(R.id.widget_summary, launch(ctx, voice = false))
            views.setOnClickPendingIntent(R.id.widget_mic, launch(ctx, voice = true))
            manager.updateAppWidget(ids, views)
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
