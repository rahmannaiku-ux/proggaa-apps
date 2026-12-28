package com.prooggaa.app.ui

import android.app.Activity
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale

private class Answer(selected: List<String>, text: String) {
    var selected by mutableStateOf(selected)
    var text by mutableStateOf(text)
    /** Changed here and not yet accepted by the server. */
    var unsaved by mutableStateOf(false)
    var locked by mutableStateOf(false)
}

/** A running exam. The server owns the deadline and the marking; this only asks and saves. */
@Composable
fun ExamRunner(api: Api, exam: JSONObject, title: String, onFinished: () -> Unit) {
    val attemptId = exam.getString("attemptId")
    val questions = remember(attemptId) { exam.getJSONArray("questions").objects() }
    val lockAnswers = exam.optBoolean("lockAnswers")
    val answers = remember(attemptId) {
        questions.associate { q ->
            val selected = q.getJSONArray("selected").let { list -> List(list.length()) { list.getString(it) } }
            val answer = Answer(selected, q.getString("text"))
            answer.locked = lockAnswers && (selected.isNotEmpty() || answer.text.isNotEmpty())
            q.getString("id") to answer
        }
    }
    var message by remember { mutableStateOf<String?>(null) }
    var confirming by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var seconds by remember { mutableStateOf<Long?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current

    suspend fun save(id: String): Boolean {
        val answer = answers.getValue(id)
        if (!answer.unsaved) return true
        val selected = answer.selected
        val text = answer.text
        val input = JSONObject()
            .put("attemptId", attemptId)
            .put("questionId", id)
            .put("selectedOptionIds", JSONArray(selected))
            .put("textAnswer", text)
        return try {
            api.action("saveAnswer", JSONArray().put(input))
            if (answer.selected == selected && answer.text == text) answer.unsaved = false
            true
        } catch (e: ApiException) {
            message = e.message
            false
        }
    }

    suspend fun submit() {
        if (submitting) return
        submitting = true
        for (id in answers.keys) save(id)
        try {
            api.action("submitAttempt", JSONArray().put(attemptId))
            onFinished()
        } catch (e: ApiException) {
            // Already closed by the server (time up): show the result.
            if (e.status == 409) onFinished() else message = e.message
        } finally {
            submitting = false
        }
    }

    // Count down on the phone's monotonic clock from the server's own "now".
    LaunchedEffect(attemptId) {
        if (exam.isNull("deadlineAt")) return@LaunchedEffect
        val total = millis(exam.getString("deadlineAt")) - millis(exam.getString("serverNow"))
        val end = SystemClock.elapsedRealtime() + total
        while (true) {
            val left = ((end - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)
            seconds = left
            if (left == 0L) break
            delay(500)
        }
        if (exam.optBoolean("autoSubmit")) submit()
    }
    // Retry whatever didn't reach the server.
    LaunchedEffect(attemptId) {
        while (true) {
            delay(4000)
            for (id in answers.keys) save(id)
        }
    }

    // No screenshots or recording while the exam is open; leaving the app is reported.
    DisposableEffect(owner) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        var leftAt = 0L
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) leftAt = SystemClock.elapsedRealtime()
            if (event == Lifecycle.Event.ON_START && leftAt > 0 && exam.optBoolean("watchLeaving")) {
                val away = (SystemClock.elapsedRealtime() - leftAt) / 1000.0
                leftAt = 0
                scope.launch {
                    runCatching { api.action("recordTabSwitch", JSONArray().put(attemptId).put(away)) }
                        .onSuccess {
                            if (it.optJSONObject("result")?.optBoolean("disqualified") == true) onFinished()
                            else message = "Leaving the exam is recorded for your mentor."
                        }
                }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    BackHandler { confirming = true }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            seconds?.let { Text("%d:%02d".format(it / 60, it % 60), style = MaterialTheme.typography.titleLarge) }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(questions, key = { it.getString("id") }) { q ->
                val id = q.getString("id")
                val answer = answers.getValue(id)
                val type = q.getString("type")
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${questions.indexOf(q) + 1}. ${q.getString("prompt")}", style = MaterialTheme.typography.titleMedium)
                        Text("${q.getInt("points")} marks", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val options = q.getJSONArray("options").objects()
                        if (type == "MCQ" || type == "TRUE_FALSE" || type == "MULTIPLE_SELECT") {
                            val many = type == "MULTIPLE_SELECT"
                            options.forEach { option ->
                                val optionId = option.getString("id")
                                val on = optionId in answer.selected
                                Row(
                                    Modifier.fillMaxWidth().selectable(selected = on, enabled = !answer.locked) {
                                        answer.selected = when {
                                            !many -> listOf(optionId)
                                            on -> answer.selected - optionId
                                            else -> answer.selected + optionId
                                        }
                                        answer.unsaved = true
                                        if (lockAnswers && !many) answer.locked = true
                                        scope.launch { save(id) }
                                    }.padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (many) Checkbox(checked = on, onCheckedChange = null) else RadioButton(selected = on, onClick = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(option.getString("label"))
                                }
                            }
                        } else {
                            val unit = if (q.isNull("unit")) "" else q.optString("unit")
                            OutlinedTextField(
                                value = answer.text,
                                onValueChange = { answer.text = it; answer.unsaved = true },
                                enabled = !answer.locked,
                                label = { Text(if (unit.isEmpty()) "Your answer" else "Your answer ($unit)") },
                                minLines = if (type == "ESSAY") 6 else 1,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
        Button(onClick = { confirming = true }, enabled = !submitting, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(if (submitting) "Submitting..." else "Submit exam")
        }
    }

    if (confirming) {
        val empty = answers.values.count { it.selected.isEmpty() && it.text.isBlank() }
        AlertDialog(
            onDismissRequest = { confirming = false },
            text = { Text(if (empty > 0) "$empty questions have no answer. Submit anyway?" else "Submit your answers?") },
            confirmButton = { TextButton(onClick = { confirming = false; scope.launch { submit() } }) { Text("Submit") } },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Keep working") } },
        )
    }
    message?.let {
        AlertDialog(
            onDismissRequest = { message = null },
            text = { Text(it) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } },
        )
    }
}

/** The website's times, "2026-01-31T10:20:30.000Z". (java.time needs Android 8; the app runs on 7.) */
private fun millis(iso: String): Long = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSX", Locale.US).parse(iso)!!.time
