package com.prooggaa.nativeapp

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** One screen described by the website (src/lib/app-api/blocks.ts there), drawn with native controls. */
@Composable
fun ScreenView(api: Api, path: String, onOpen: (String) -> Unit, onSignedOut: () -> Unit) {
    var version by remember(path) { mutableIntStateOf(0) }
    var data by remember(path) { mutableStateOf<JSONObject?>(null) }
    var error by remember(path) { mutableStateOf<String?>(null) }
    var message by remember(path) { mutableStateOf<String?>(null) }
    var busy by remember(path) { mutableStateOf(false) }
    var asking by remember(path) { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(path, version) {
        try {
            data = api.screen(path)
            error = null
        } catch (e: ApiException) {
            if (e.status == 401) onSignedOut() else error = e.message
        }
    }
    // Chats ask to be refreshed while they are open.
    val every = data?.optInt("refreshSeconds") ?: 0
    LaunchedEffect(path, every) {
        while (every > 0) {
            delay(every * 1000L)
            version++
        }
    }

    fun run(action: String, args: JSONArray, done: () -> Unit = {}) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                api.action(action, args)
                done()
                version++
            } catch (e: ApiException) {
                if (e.status == 401) onSignedOut() else message = e.message
            } finally {
                busy = false
            }
        }
    }

    val screen = data
    if (screen == null) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val failed = error
            if (failed == null) {
                CircularProgressIndicator()
            } else {
                Text(failed)
                TextButton(onClick = { error = null; version++ }) { Text("Try again") }
                TextButton(onClick = onSignedOut) { Text("Sign out") }
            }
        }
        return
    }

    val blocks = screen.getJSONArray("blocks").objects()
    val exam = blocks.firstOrNull { it.getString("t") == "exam" }
    if (exam != null) {
        ExamRunner(api, exam.getJSONObject("exam"), screen.getString("title"), onFinished = { data = null; version++ })
        return
    }

    val list = rememberLazyListState()
    val isChat = every > 0
    LaunchedEffect(isChat, blocks.size) { if (isChat && blocks.isNotEmpty()) list.scrollToItem(blocks.lastIndex) }

    LazyColumn(
        Modifier.fillMaxSize().imePadding(),
        state = list,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Text(screen.getString("title"), style = MaterialTheme.typography.headlineSmall) }
        itemsIndexed(blocks, key = { index, block -> "$index-${block.getString("t")}" }) { _, block ->
            BlockView(
                api = api,
                block = block,
                busy = busy,
                onOpen = onOpen,
                onBrowser = { url ->
                    if (url.startsWith("https://")) {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            .onFailure { message = "No app can open this." }
                    }
                },
                onAction = { action, args, confirm, done ->
                    if (confirm.isEmpty()) run(action, args, done) else asking = confirm to { run(action, args, done) }
                },
            )
        }
    }

    asking?.let { (question, yes) ->
        AlertDialog(
            onDismissRequest = { asking = null },
            text = { Text(question) },
            confirmButton = { TextButton(onClick = { asking = null; yes() }) { Text("Yes") } },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } },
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

@Composable
private fun BlockView(
    api: Api,
    block: JSONObject,
    busy: Boolean,
    onOpen: (String) -> Unit,
    onBrowser: (String) -> Unit,
    onAction: (String, JSONArray, String, () -> Unit) -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (block.getString("t")) {
        "heading" -> Text(block.getString("text"), style = MaterialTheme.typography.titleLarge)
        "text" -> Text(block.getString("text"), color = if (block.optBoolean("muted")) muted else MaterialTheme.colorScheme.onBackground)
        "card" -> {
            val go = block.optString("go")
            Card(
                Modifier.fillMaxWidth().clickable(enabled = go.isNotEmpty()) { onOpen(go) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(block.getString("title"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        val badge = block.optString("badge")
                        if (badge.isNotEmpty()) Text(badge, color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Bold)
                    }
                    val subtitle = block.optString("subtitle")
                    if (subtitle.isNotEmpty()) Text(subtitle, color = muted, style = MaterialTheme.typography.bodySmall)
                    val body = block.optString("body")
                    if (body.isNotEmpty()) Text(body)
                    if (block.has("progress")) {
                        LinearProgressIndicator(progress = { block.optInt("progress") / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        "stats" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            block.getJSONArray("items").objects().forEach {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(it.getString("value"), style = MaterialTheme.typography.headlineSmall)
                    Text(it.getString("label"), color = muted)
                }
            }
        }
        "button" -> {
            val click = {
                val go = block.optString("go")
                val open = block.optString("open")
                val action = block.optString("action")
                when {
                    go.isNotEmpty() -> onOpen(go)
                    open.isNotEmpty() -> onBrowser(open)
                    action.isNotEmpty() -> onAction(action, block.optJSONArray("args") ?: JSONArray(), block.optString("confirm")) {}
                }
            }
            if (block.optBoolean("primary")) {
                Button(onClick = click, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(block.getString("label")) }
            } else {
                OutlinedButton(onClick = click, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(block.getString("label")) }
            }
        }
        "form" -> FormView(block, busy, onAction)
        "video" -> VideoView(api, block.getString("youtubeId"), block.optString("lessonId"), block.optInt("resume"))
        "message" -> {
            val mine = block.optBoolean("mine")
            Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                val who = block.optString("who")
                if (!mine && who.isNotEmpty()) Text(who, color = muted, style = MaterialTheme.typography.labelSmall)
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.widthIn(max = 300.dp),
                ) {
                    Text(block.getString("text"), Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
                Text(block.getString("time"), color = muted, style = MaterialTheme.typography.labelSmall)
            }
        }
        // A newer website may send a block this version doesn't know.
        else -> Text("Update the app to see everything on this screen.", color = muted)
    }
}

@Composable
private fun FormView(block: JSONObject, busy: Boolean, onAction: (String, JSONArray, String, () -> Unit) -> Unit) {
    val fields = block.getJSONArray("fields").objects()
    val key = fields.joinToString { it.getString("name") + it.optString("value") }
    val values = remember(key) { mutableStateMapOf<String, String>().apply { fields.forEach { put(it.getString("name"), it.optString("value")) } } }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        fields.forEach { field ->
            val name = field.getString("name")
            val type = field.optString("type")
            OutlinedTextField(
                value = values[name].orEmpty(),
                onValueChange = { values[name] = it },
                label = { Text(field.getString("label")) },
                singleLine = !field.optBoolean("multiline"),
                minLines = if (field.optBoolean("multiline")) 3 else 1,
                visualTransformation = if (type == "password") PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    keyboardType = when (type) {
                        "password" -> KeyboardType.Password
                        "phone" -> KeyboardType.Phone
                        "number" -> KeyboardType.Decimal
                        else -> KeyboardType.Text
                    },
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Button(
            enabled = !busy && values.values.any { it.isNotBlank() },
            onClick = {
                val args = JSONArray(block.optJSONArray("args")?.toString() ?: "[]")
                val base = block.optJSONObject("object")
                if (base != null) {
                    val merged = JSONObject(base.toString())
                    fields.forEach { merged.put(it.getString("name"), values[it.getString("name")].orEmpty()) }
                    args.put(merged)
                } else {
                    fields.forEach { args.put(values[it.getString("name")].orEmpty()) }
                }
                // Cleared only once the server has accepted it.
                onAction(block.getString("action"), args, "") {
                    fields.forEach { values[it.getString("name")] = it.optString("value") }
                }
            },
        ) { Text(block.getString("submit")) }
    }
}
