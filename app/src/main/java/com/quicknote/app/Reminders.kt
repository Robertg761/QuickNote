package com.quicknote.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** Schedules note reminders with AlarmManager and shows them as notifications. No AI, no network. */
object Reminders {
    const val CHANNEL = "reminders"
    private const val ACTION_FIRE = "com.quicknote.app.REMINDER_FIRE"
    const val ACTION_DONE = "com.quicknote.app.REMINDER_DONE"
    const val ACTION_SNOOZE = "com.quicknote.app.REMINDER_SNOOZE"
    const val EXTRA_ID = "note_id"
    const val SNOOZE_MS = 60 * 60 * 1000L

    fun canNotify(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun notificationId(noteId: String) = noteId.hashCode()

    private fun intent(ctx: Context, action: String, noteId: String) =
        Intent(ctx, ReminderReceiver::class.java).setAction(action)
            .setData(Uri.parse("quicknote://reminder/$noteId"))
            .putExtra(EXTRA_ID, noteId)

    private fun pending(ctx: Context, action: String, noteId: String, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT) =
        PendingIntent.getBroadcast(ctx, notificationId(noteId), intent(ctx, action, noteId), flags or PendingIntent.FLAG_IMMUTABLE)

    fun schedule(ctx: Context, n: Note) {
        val at = n.reminderAt
        if (at == null || n.done || at <= System.currentTimeMillis()) { cancel(ctx, n.id); return }
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = pending(ctx, ACTION_FIRE, n.id)
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        runCatching {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }.onFailure { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
    }

    fun cancel(ctx: Context, noteId: String) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        pending(ctx, ACTION_FIRE, noteId, PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() }
        NotificationManagerCompat.from(ctx).cancel(notificationId(noteId))
    }

    fun rescheduleAll(ctx: Context, notes: List<Note>) = notes.forEach { if (it.hasUpcomingReminder && !it.done) schedule(ctx, it) }

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Reminders you set on notes"
                }
            )
        }
    }

    fun show(ctx: Context, n: Note) {
        if (!canNotify(ctx)) return
        ensureChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx, notificationId(n.id),
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = n.displayBody.trim().takeIf { it.isNotEmpty() && it != n.displayTitle.trim() }
        val notif = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(n.displayTitle)
            .setContentText(body ?: "Reminder")
            .setStyle(NotificationCompat.BigTextStyle().bigText(body ?: "Reminder"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, "Done", pending(ctx, ACTION_DONE, n.id))
            .addAction(0, "Snooze 1 hour", pending(ctx, ACTION_SNOOZE, n.id))
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(notificationId(n.id), notif) }
    }

    fun handle(ctx: Context, action: String?, noteId: String) {
        val store = NoteStore(ctx)
        when (action) {
            ACTION_FIRE -> store.load().firstOrNull { it.id == noteId }?.let { if (!it.done) show(ctx, it) }
            ACTION_DONE -> {
                store.update { list -> list.map { if (it.id == noteId) it.copy(done = true) else it } }
                NotificationManagerCompat.from(ctx).cancel(notificationId(noteId))
            }
            ACTION_SNOOZE -> {
                val at = System.currentTimeMillis() + SNOOZE_MS
                val updated = store.update { list -> list.map { if (it.id == noteId) it.copy(reminderAt = at) else it } }
                NotificationManagerCompat.from(ctx).cancel(notificationId(noteId))
                updated.firstOrNull { it.id == noteId }?.let { schedule(ctx, it) }
            }
        }
        NotesBus.changed()
    }
}

/** Lets an open app know the reminder receiver changed notes on disk. */
object NotesBus {
    @Volatile var listener: (() -> Unit)? = null
    fun changed() { listener?.invoke() }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(Reminders.EXTRA_ID) ?: return
        val pending = goAsync()
        Thread {
            try { Reminders.handle(context.applicationContext, intent.action, id) } finally { pending.finish() }
        }.start()
    }
}

/** Alarms are cleared on reboot and app updates, so put them back. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                val ctx = context.applicationContext
                Reminders.rescheduleAll(ctx, NoteStore(ctx).load())
            } finally { pending.finish() }
        }.start()
    }
}

/** "Today 6:00 PM", "Tomorrow 9:00 AM", "Fri 9:00 AM", "Mar 3, 9:00 AM". */
fun reminderLabel(at: Long): String {
    val dt = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault())
    val today = java.time.LocalDate.now()
    val days = java.time.temporal.ChronoUnit.DAYS.between(today, dt.toLocalDate())
    val time = dt.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))
    val day = when (days) {
        0L -> "today"
        1L -> "tomorrow"
        -1L -> "yesterday"
        in 2..6 -> dt.format(java.time.format.DateTimeFormatter.ofPattern("EEE"))
        else -> dt.format(java.time.format.DateTimeFormatter.ofPattern("MMM d"))
    }
    return "$day $time"
}
