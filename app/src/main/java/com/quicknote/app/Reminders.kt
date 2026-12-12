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

/**
 * Schedules note reminders with AlarmManager and shows them as notifications. No AI, no network.
 *
 * A reminder that is swiped away without an answer comes back a few times, so one careless swipe
 * can't make it disappear. Done and the snooze buttons are the only ways to settle it. There is
 * also an optional morning notification listing what's due today.
 */
object Reminders {
    const val CHANNEL = "reminders"
    const val CHANNEL_MORNING = "morning"
    const val CHANNEL_PINNED = "pinned"
    private const val ACTION_FIRE = "com.quicknote.app.REMINDER_FIRE"
    const val ACTION_DONE = "com.quicknote.app.REMINDER_DONE"
    const val ACTION_SNOOZE = "com.quicknote.app.REMINDER_SNOOZE"
    const val ACTION_SNOOZE_LATER = "com.quicknote.app.REMINDER_SNOOZE_LATER"
    private const val ACTION_SWIPED = "com.quicknote.app.REMINDER_SWIPED"
    const val ACTION_MORNING = "com.quicknote.app.MORNING_NUDGE"
    const val ACTION_EVENING = "com.quicknote.app.EVENING_WRAP"
    const val ACTION_FOCUS_END = "com.quicknote.app.FOCUS_END"
    /** On the intent that opens the app from the evening notification: show the wrap-up. */
    const val EXTRA_WRAP_UP = "wrap_up"
    private const val EXTRA_TITLE = "title"
    private const val EVENING_NOTIFICATION = 7003
    private const val EVENING_REQUEST = 7004
    private const val FOCUS_NOTIFICATION = 7005
    private const val FOCUS_REQUEST = 7006
    /** A pinned note's lasting notification was swiped away: stop showing it. */
    private const val ACTION_UNSHADE = "com.quicknote.app.PIN_DISMISSED"
    const val EXTRA_ID = "note_id"
    /** On the intent that opens the app from a reminder: the note to show. */
    const val EXTRA_OPEN_NOTE = "open_note_id"
    private const val EXTRA_NAG = "nag"
    private const val EXTRA_LATER_AT = "later_at"
    const val SNOOZE_MS = 60 * 60 * 1000L
    private const val NAG_MS = 15 * 60 * 1000L
    private const val MAX_NAGS = 3
    private const val MORNING_NOTIFICATION = 7001
    private const val MORNING_REQUEST = 7002

    fun canNotify(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun notificationId(noteId: String) = noteId.hashCode()

    private fun intent(ctx: Context, action: String, noteId: String) =
        Intent(ctx, ReminderReceiver::class.java).setAction(action)
            .setData(Uri.parse("quicknote://reminder/$noteId"))
            .putExtra(EXTRA_ID, noteId)

    private fun pending(ctx: Context, action: String, noteId: String, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT, extras: (Intent) -> Unit = {}) =
        PendingIntent.getBroadcast(ctx, notificationId(noteId), intent(ctx, action, noteId).also(extras), flags or PendingIntent.FLAG_IMMUTABLE)

    private fun setAlarm(ctx: Context, at: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        runCatching {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }.onFailure { runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) } }
    }

    fun schedule(ctx: Context, n: Note) {
        val at = n.reminderAt
        if (at == null || n.done || n.inTrash || at <= System.currentTimeMillis()) { cancel(ctx, n.id); return }
        setAlarm(ctx, at, pending(ctx, ACTION_FIRE, n.id) { it.putExtra(EXTRA_NAG, 0) })
    }

    fun cancel(ctx: Context, noteId: String) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        pending(ctx, ACTION_FIRE, noteId, PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() }
        NotificationManagerCompat.from(ctx).cancel(notificationId(noteId))
    }

    fun rescheduleAll(ctx: Context, notes: List<Note>) = notes.forEach { if (it.hasUpcomingReminder && !it.done && !it.inTrash) schedule(ctx, it) }

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Reminders you set on notes"
                }
            )
        }
        if (nm.getNotificationChannel(CHANNEL_PINNED) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_PINNED, "Pinned notes", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Notes you chose to keep in your notifications until they are done"
                }
            )
        }
        run { // always, so the name follows what the channel is used for now
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_MORNING, "Morning and evening", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "A morning list of what's due today and an evening wrap-up"
                }
            )
        }
    }

    /** "This evening" (6 PM) while it's still daytime, otherwise tomorrow morning (9 AM). */
    private fun laterTarget(now: java.time.LocalDateTime = java.time.LocalDateTime.now()): Pair<String, Long> {
        val evening = now.toLocalDate().atTime(18, 0)
        val (label, at) = if (now.isBefore(evening.minusHours(1))) "This evening" to evening
        else "Tomorrow 9 AM" to now.toLocalDate().plusDays(1).atTime(9, 0)
        return label to at.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    // ---- Pinned notes kept in the notification shade -------------------------------------------

    private const val PIN_TAG = "pin"

    /**
     * Shows one quiet, lasting notification for each open note that is pinned "in notifications",
     * and removes the ones that no longer apply. Safe to call as often as notes change.
     */
    fun syncPinned(ctx: Context, notes: List<Note>) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val wanted = notes.filter { it.inShade && it.pinned && !it.done && !it.inTrash }
        val wantedIds = wanted.map { notificationId(it.id) }.toSet()
        runCatching {
            nm.activeNotifications.filter { it.tag == PIN_TAG && it.id !in wantedIds }.forEach { nm.cancel(PIN_TAG, it.id) }
        }
        if (wanted.isEmpty() || !canNotify(ctx)) return
        ensureChannel(ctx)
        wanted.forEach { n ->
            val body = n.displayBody.trim().takeIf { it.isNotEmpty() && it != n.displayTitle.trim() }
            val notif = NotificationCompat.Builder(ctx, CHANNEL_PINNED)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(n.displayTitle)
                .setContentText(body ?: "Pinned note")
                .setStyle(NotificationCompat.BigTextStyle().bigText(body ?: "Pinned note"))
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setContentIntent(openApp(ctx, notificationId(n.id), n.id))
                // Newer Android lets these be swiped away; take that as "not here, thanks".
                .setDeleteIntent(pending(ctx, ACTION_UNSHADE, n.id))
                .addAction(0, "Done", pending(ctx, ACTION_DONE, n.id))
                .build()
            runCatching { nm.notify(PIN_TAG, notificationId(n.id), notif) }
        }
    }

    private fun openApp(ctx: Context, requestCode: Int, noteId: String?): PendingIntent =
        PendingIntent.getActivity(
            ctx, requestCode,
            Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .apply { if (noteId != null) { setData(Uri.parse("quicknote://open/$noteId")); putExtra(EXTRA_OPEN_NOTE, noteId) } },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    fun show(ctx: Context, n: Note, nag: Int = 0) {
        if (!canNotify(ctx)) return
        ensureChannel(ctx)
        val body = n.displayBody.trim().takeIf { it.isNotEmpty() && it != n.displayTitle.trim() }
        val (laterLabel, laterAt) = laterTarget()
        val notif = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(n.displayTitle)
            .setContentText(body ?: "Reminder")
            .setStyle(NotificationCompat.BigTextStyle().bigText(body ?: "Reminder"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(openApp(ctx, notificationId(n.id), n.id))
            // Swiping it away isn't an answer: it comes back in a little while.
            .setDeleteIntent(pending(ctx, ACTION_SWIPED, n.id) { it.putExtra(EXTRA_NAG, nag) })
            .setAutoCancel(true)
            .addAction(0, "Done", pending(ctx, ACTION_DONE, n.id))
            .addAction(0, "In 1 hour", pending(ctx, ACTION_SNOOZE, n.id))
            .addAction(0, laterLabel, pending(ctx, ACTION_SNOOZE_LATER, n.id) { it.putExtra(EXTRA_LATER_AT, laterAt) })
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(notificationId(n.id), notif) }
    }

    private fun snooze(ctx: Context, store: NoteStore, noteId: String, at: Long) {
        val updated = store.update { list -> list.map { if (it.id == noteId) it.copy(reminderAt = at) else it } }
        NotificationManagerCompat.from(ctx).cancel(notificationId(noteId))
        updated.firstOrNull { it.id == noteId }?.let { schedule(ctx, it) }
    }

    fun handle(ctx: Context, intent: Intent) {
        val action = intent.action
        if (action == ACTION_MORNING) { morning(ctx); return }
        if (action == ACTION_EVENING) { evening(ctx); return }
        if (action == ACTION_FOCUS_END) { focusEnded(ctx, intent.getStringExtra(EXTRA_TITLE).orEmpty()); return }
        val noteId = intent.getStringExtra(EXTRA_ID) ?: return
        val store = NoteStore(ctx)
        val now = System.currentTimeMillis()
        when (action) {
            ACTION_FIRE -> store.load().firstOrNull { it.id == noteId }?.let {
                if (!it.done && !it.inTrash) show(ctx, it, intent.getIntExtra(EXTRA_NAG, 0))
            }
            ACTION_SWIPED -> {
                val nag = intent.getIntExtra(EXTRA_NAG, 0)
                val n = store.load().firstOrNull { it.id == noteId }
                // Only nag while the reminder is still unanswered (not snoozed, done or deleted).
                if (n != null && !n.done && !n.inTrash && nag < MAX_NAGS && (n.reminderAt ?: Long.MAX_VALUE) <= now) {
                    setAlarm(ctx, now + NAG_MS, pending(ctx, ACTION_FIRE, noteId) { it.putExtra(EXTRA_NAG, nag + 1) })
                }
                return // nothing changed on disk
            }
            ACTION_DONE -> {
                val updated = store.update { list ->
                    list.flatMap {
                        if (it.id != noteId) listOf(it)
                        // A repeating note moves on to its next day; this round is kept as a finished copy.
                        // (Unless it was already ticked in the app and has moved on: then there is nothing left to do.)
                        else if (it.repeat != null && it.dueLocalDate?.isAfter(java.time.LocalDate.now()) == true) listOf(it)
                        else Repeats.roll(it, now)?.let { (moved, finished) -> listOf(moved, finished) }
                            ?: listOf(it.copy(done = true, doneAt = now, pinned = false, inShade = false))
                    }
                }
                cancel(ctx, noteId)
                updated.firstOrNull { it.id == noteId }?.let { schedule(ctx, it) }
                syncPinned(ctx, updated)
            }
            ACTION_UNSHADE -> store.update { list -> list.map { if (it.id == noteId) it.copy(inShade = false) else it } }
            ACTION_SNOOZE -> snooze(ctx, store, noteId, now + SNOOZE_MS)
            ACTION_SNOOZE_LATER -> {
                val asked = intent.getLongExtra(EXTRA_LATER_AT, 0L)
                snooze(ctx, store, noteId, if (asked > now + 5 * 60 * 1000L) asked else laterTarget().second)
            }
        }
        NotesBus.changed()
    }

    // ---- Morning nudge ------------------------------------------------------------------------

    private fun morningPending(ctx: Context, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT) =
        PendingIntent.getBroadcast(
            ctx, MORNING_REQUEST,
            Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_MORNING).setData(Uri.parse("quicknote://morning")),
            flags or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Arms (or, when switched off, clears) the alarm for the next morning nudge. */
    fun scheduleMorning(ctx: Context, prefs: Prefs = Prefs(ctx)) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        if (!prefs.morningNudge) {
            morningPending(ctx, PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() }
            return
        }
        val now = java.time.LocalDateTime.now()
        val mins = prefs.morningMinutes
        var next = now.toLocalDate().atTime(mins / 60, mins % 60)
        if (!next.isAfter(now)) next = next.plusDays(1)
        setAlarm(ctx, next.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), morningPending(ctx))
    }

    // ---- Evening wrap-up ----------------------------------------------------------------------

    private fun eveningPending(ctx: Context, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT) =
        PendingIntent.getBroadcast(
            ctx, EVENING_REQUEST,
            Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_EVENING).setData(Uri.parse("quicknote://evening")),
            flags or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Arms (or, when switched off, clears) the alarm for the next evening wrap-up. */
    fun scheduleEvening(ctx: Context, prefs: Prefs = Prefs(ctx)) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        if (!prefs.eveningWrap) {
            eveningPending(ctx, PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() }
            return
        }
        val now = java.time.LocalDateTime.now()
        val mins = prefs.eveningMinutes
        var next = now.toLocalDate().atTime(mins / 60, mins % 60)
        if (!next.isAfter(now)) next = next.plusDays(1)
        setAlarm(ctx, next.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), eveningPending(ctx))
    }

    /** Open things to do that belonged to today or earlier: what the wrap-up asks about. */
    fun leftOver(notes: List<Note>, today: java.time.LocalDate = java.time.LocalDate.now(), now: java.time.LocalTime = java.time.LocalTime.now()): List<Note> =
        notes.filter { n -> !n.done && !n.inTrash && n.dueLocalDate?.let { !it.isAfter(today) } == true }
            // Something set for later tonight isn't left over yet.
            .filterNot { n -> n.dueLocalDate == today && n.dueLocalTime?.isAfter(now) == true }
            .sortedWith(compareBy<Note> { it.dueLocalDate }.then(byDueTime))

    /** What the evening notification says, or null on a day with nothing done and nothing left. */
    fun eveningSummary(notes: List<Note>, today: java.time.LocalDate = java.time.LocalDate.now()): Pair<String, String>? {
        val done = NotesViewModel.doneToday(notes, today)
        val left = leftOver(notes, today).size
        if (done == 0 && left == 0) return null
        val title = when {
            done > 0 && left == 0 -> "$done done today. Nothing left over."
            done > 0 -> "$done done today"
            else -> "Wrap up the day"
        }
        val text = when {
            left == 0 -> "Nice work. Rest well."
            left == 1 -> "1 thing is still open. Tap to move it to tomorrow or let it go."
            else -> "$left things are still open. Tap to move them to tomorrow or let them go."
        }
        return title to text
    }

    private fun evening(ctx: Context) {
        val prefs = Prefs(ctx)
        scheduleEvening(ctx, prefs) // arm tomorrow's first
        if (!prefs.eveningWrap || !canNotify(ctx)) return
        val (title, text) = eveningSummary(NoteStore(ctx).load()) ?: return
        ensureChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx, EVENING_REQUEST,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .setData(Uri.parse("quicknote://wrapup")).putExtra(EXTRA_WRAP_UP, true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(ctx, CHANNEL_MORNING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(EVENING_NOTIFICATION, notif) }
    }

    // ---- Focus timer ---------------------------------------------------------------------------

    private fun focusPending(ctx: Context, title: String, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT) =
        PendingIntent.getBroadcast(
            ctx, FOCUS_REQUEST,
            Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_FOCUS_END).setData(Uri.parse("quicknote://focus")).putExtra(EXTRA_TITLE, title),
            flags or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Tells you when a focus timer is up, even if the phone was put down. */
    fun scheduleFocusEnd(ctx: Context, at: Long, title: String) = setAlarm(ctx, at, focusPending(ctx, title))

    fun cancelFocusEnd(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        focusPending(ctx, "", PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() }
        runCatching { NotificationManagerCompat.from(ctx).cancel(FOCUS_NOTIFICATION) }
    }

    private fun focusEnded(ctx: Context, title: String) {
        if (!canNotify(ctx)) return
        ensureChannel(ctx)
        val notif = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Time's up")
            .setContentText(if (title.isBlank()) "Your focus time is over. Take a breath." else "Focus time for “$title” is over. Take a breath.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp(ctx, FOCUS_REQUEST, null))
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(FOCUS_NOTIFICATION, notif) }
    }

    /** What the morning nudge says for these notes, or null when there's nothing worth a ping. */
    fun morningSummary(notes: List<Note>, today: java.time.LocalDate = java.time.LocalDate.now()): Pair<String, List<String>>? {
        val open = notes.filter { !it.done && !it.inTrash }
        val dueToday = open.filter { it.dueLocalDate == today }
            .sortedWith(byDueTime.thenBy { it.priority.ordinal })
        val late = open.filter { it.dueLocalDate?.isBefore(today) == true }
        if (dueToday.isEmpty() && late.isEmpty()) return null
        val title = when {
            dueToday.isEmpty() -> "${late.size} thing${if (late.size == 1) "" else "s"} waiting from before"
            else -> "Today: ${dueToday.size} thing${if (dueToday.size == 1) "" else "s"}"
        }
        val lines = dueToday.take(5).map { n -> (n.dueLocalTime?.let { reminderTime(it) + "  " } ?: "") + n.displayTitle } +
            (if (dueToday.size > 5) listOf("and ${dueToday.size - 5} more") else emptyList()) +
            (if (dueToday.isNotEmpty() && late.isNotEmpty()) listOf("${late.size} waiting from before") else emptyList()) +
            (if (dueToday.isEmpty()) late.take(5).map { it.displayTitle } else emptyList())
        return title to lines
    }

    private fun reminderTime(t: java.time.LocalTime) = t.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))

    private fun morning(ctx: Context) {
        val prefs = Prefs(ctx)
        scheduleMorning(ctx, prefs) // arm tomorrow's first, whatever happens below
        if (!prefs.morningNudge || !canNotify(ctx)) return
        val (title, lines) = morningSummary(NoteStore(ctx).load()) ?: return
        ensureChannel(ctx)
        val style = NotificationCompat.InboxStyle()
        lines.forEach { style.addLine(it) }
        val notif = NotificationCompat.Builder(ctx, CHANNEL_MORNING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(lines.firstOrNull().orEmpty())
            .setStyle(style)
            .setContentIntent(openApp(ctx, MORNING_REQUEST, null))
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(MORNING_NOTIFICATION, notif) }
    }
}

/** Lets an open app know the reminder receiver changed notes on disk. */
object NotesBus {
    @Volatile var listener: (() -> Unit)? = null
    fun changed() { listener?.invoke() }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try { Reminders.handle(context.applicationContext, intent) } finally { pending.finish() }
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
                val notes = NoteStore(ctx).load()
                Reminders.rescheduleAll(ctx, notes)
                Reminders.scheduleMorning(ctx)
                Reminders.scheduleEvening(ctx)
                Reminders.syncPinned(ctx, notes)
                if (notes.any { !it.inTrash && it.state != ProcessState.PROCESSED && it.error != NotesViewModel.NO_KEY }) {
                    PendingSyncWorker.enqueue(ctx)
                }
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
