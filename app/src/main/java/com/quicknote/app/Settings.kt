package com.quicknote.app

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: NotesViewModel, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val p = vm.prefs
    var key by remember { mutableStateOf(p.apiKey) }
    var model by remember { mutableStateOf(p.model) }
    var autoCal by remember { mutableStateOf(p.autoCalendar) }
    var calCtx by remember { mutableStateOf(p.calendarContext) }
    var autoVoice by remember { mutableStateOf(p.autoStartVoice) }
    var autoSave by remember { mutableStateOf(p.autoSaveVoice) }
    var calId by remember { mutableStateOf(p.calendarId) }
    var calendars by remember { mutableStateOf(CalendarHelper.listWritableCalendars(ctx)) }
    var calMenu by remember { mutableStateOf(false) }

    val calPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        calendars = CalendarHelper.listWritableCalendars(ctx)
    }

    fun save() {
        p.apiKey = key; p.model = model; p.autoCalendar = autoCal; p.calendarContext = calCtx
        p.autoStartVoice = autoVoice; p.autoSaveVoice = autoSave; p.calendarId = calId
        onDone()
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Settings") }, actions = { TextButton(onClick = { save() }) { Text("Done") } })
    }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Claude", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                key, { key = it }, label = { Text("Anthropic API key") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Create one at console.anthropic.com → API Keys. Stored only on this phone.") },
            )
            OutlinedTextField(
                model, { model = it }, label = { Text("Model") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Default claude-haiku-5-5 (fast and cheap — fractions of a cent per note).") },
            )

            HorizontalDivider()
            Text("Calendar", style = MaterialTheme.typography.titleMedium)
            if (!CalendarHelper.hasPermission(ctx)) {
                OutlinedButton(onClick = { calPerm.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) }) {
                    Text("Grant calendar access")
                }
            } else {
                Box {
                    OutlinedButton(onClick = { calMenu = true }) {
                        val c = calendars.firstOrNull { it.id == calId } ?: calendars.firstOrNull()
                        Text(c?.let { "Calendar: ${it.name} (${it.account})" } ?: "No writable calendar found")
                    }
                    DropdownMenu(calMenu, { calMenu = false }) {
                        calendars.forEach { c -> DropdownMenuItem(text = { Text("${c.name} — ${c.account}") }, onClick = { calId = c.id; calMenu = false }) }
                    }
                }
            }
            SwitchRow("Add dated events & deadlines to calendar automatically", autoCal) { autoCal = it }
            SwitchRow("Let Claude see the next 7 days of my calendar (helps with \"after my meeting\")", calCtx) { calCtx = it }

            HorizontalDivider()
            Text("Capture", style = MaterialTheme.typography.titleMedium)
            SwitchRow("Start listening as soon as the app opens", autoVoice) { autoVoice = it }
            SwitchRow("Save automatically when I stop talking", autoSave) { autoSave = it }
            Text(
                "Tip: long-press the app icon for a \"Voice note\" shortcut, or share text from any app to QuickNote.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onChange)
    }
}

