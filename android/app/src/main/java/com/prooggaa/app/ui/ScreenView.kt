package com.prooggaa.app.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.MediaController
import android.widget.VideoView as Player
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import com.prooggaa.app.Site
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    var needsProfile by remember(path) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val exits = LocalExits.current

    LaunchedEffect(path, version) {
        try {
            data = api.screen(path)
            error = null
        } catch (e: ApiException) {
            when {
                e.status == 401 -> onSignedOut()
                e.code == "staff_use_web" -> exits.staff()
                else -> {
                    error = e.message
                    needsProfile = e.code == "profile_required"
                }
            }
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
                val result = api.action(action, args).optJSONObject("result")
                done()
                version++
                val go = result?.optString("go").orEmpty()
                if (go.isNotEmpty()) onOpen(go)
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
                if (needsProfile) Button(onClick = { exits.site("/complete-profile") }) { Text("Finish my profile") }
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
                    val page = Site.siteTarget(url)
                    if (page != null) exits.site(page) else if (url.startsWith("https://")) exits.outside(url)
                },
                onMessage = { message = it },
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
    onMessage: (String) -> Unit,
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
        "image" -> RemoteImage(api, block.getString("url"))
        "clip" -> Clip(api, block.getString("url"))
        "search" -> SearchBox(block, onOpen)
        "upload" -> UploadView(api, block, busy, onAction, onMessage)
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
        fields.forEach { FieldView(it, values) }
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

@Composable
private fun FieldView(field: JSONObject, values: MutableMap<String, String>) {
    val name = field.getString("name")
    val type = field.optString("type")
    if (type == "choice") {
        ChoiceField(field.getString("label"), field.getJSONArray("options").objects(), values[name].orEmpty()) { values[name] = it }
        return
    }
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

@Composable
private fun ChoiceField(label: String, options: List<JSONObject>, value: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val chosen = options.firstOrNull { it.getString("value") == value }?.getString("label")
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(if (chosen == null) label else "$label: $chosen")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.getString("label")) },
                    onClick = { onPick(option.getString("value")); open = false },
                )
            }
        }
    }
}

@Composable
private fun SearchBox(block: JSONObject, onOpen: (String) -> Unit) {
    var words by remember { mutableStateOf(block.optString("value")) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = words,
            onValueChange = { words = it },
            label = { Text(block.getString("label")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(enabled = words.isNotBlank(), onClick = { onOpen("${block.getString("screen")}/${Uri.encode(words.trim())}") }) {
            Text("Search")
        }
    }
}

/** A picture, decoded no wider than a phone needs. */
@Composable
private fun RemoteImage(api: Api, url: String) {
    var bitmap by remember(url) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var failed by remember(url) { mutableStateOf(false) }
    LaunchedEffect(url) {
        val bytes = api.bytes(url)
        bitmap = bytes?.let {
            withContext(Dispatchers.Default) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(it, 0, it.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 3200) sample *= 2
                BitmapFactory.decodeByteArray(it, 0, it.size, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }
        failed = bitmap == null
    }
    val shown = bitmap
    when {
        shown != null -> Image(shown.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
        failed -> Text("The picture couldn't be loaded.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

/** A reel or posted video. Nothing is downloaded until it is played. */
@Composable
private fun Clip(api: Api, url: String) {
    var playing by remember(url) { mutableStateOf(false) }
    if (!playing) {
        OutlinedButton(onClick = { playing = true }, modifier = Modifier.fillMaxWidth().height(120.dp)) { Text("▶  Play video") }
        return
    }
    val (full, headers) = api.file(url)
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(420.dp),
        factory = { context ->
            Player(context).apply {
                setMediaController(MediaController(context).also { it.setAnchorView(this) })
                setVideoURI(Uri.parse(full), headers)
                setOnPreparedListener { start() }
            }
        },
        onRelease = { it.stopPlayback() },
    )
}

/** Picks files, uploads them, then runs the action with their addresses. */
@Composable
private fun UploadView(
    api: Api,
    block: JSONObject,
    busy: Boolean,
    onAction: (String, JSONArray, String, () -> Unit) -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var uploading by remember { mutableStateOf(false) }
    val fields = block.getJSONArray("fields").objects()
    val values = remember { mutableStateMapOf<String, String>().apply { fields.forEach { put(it.getString("name"), it.optString("value")) } } }
    val many = block.getBoolean("many")
    val images = block.getString("context") == "COMMUNITY_IMAGE"

    fun send(picked: List<Uri>) {
        if (picked.isEmpty()) return
        uploading = true
        scope.launch {
            try {
                val urls = picked.map { uri ->
                    val (name, bytes) = withContext(Dispatchers.IO) {
                        var name = "file"
                        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                            if (it.moveToFirst()) name = it.getString(0) ?: name
                        }
                        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                            val out = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = stream.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                if (out.size() > MAX_UPLOAD) throw ApiException(413, "too_large", "That file is too large.")
                            }
                            out.toByteArray()
                        } ?: throw ApiException(0, "unreadable", "That file couldn't be read.")
                        name to bytes
                    }
                    api.upload(block.getString("context"), name, context.contentResolver.getType(uri) ?: "application/octet-stream", bytes)
                }
                val input = JSONObject(block.getJSONObject("object").toString())
                fields.forEach { input.put(it.getString("name"), values[it.getString("name")].orEmpty()) }
                val into = block.getString("into")
                if (many) {
                    val all = input.optJSONArray(into) ?: JSONArray()
                    urls.forEach { all.put(it) }
                    input.put(into, all)
                } else {
                    input.put(into, urls.first())
                }
                onAction(block.getString("action"), JSONArray().put(input), "") {
                    fields.forEach { values[it.getString("name")] = it.optString("value") }
                }
            } catch (e: ApiException) {
                onMessage(e.message.orEmpty())
            } catch (e: Exception) {
                onMessage("That file couldn't be read.")
            } finally {
                uploading = false
            }
        }
    }

    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { send(listOfNotNull(it)) }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { send(it) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        fields.forEach { FieldView(it, values) }
        Button(
            enabled = !busy && !uploading,
            onClick = { if (many) pickMany.launch("*/*") else pickOne.launch(if (images) "image/*" else "*/*") },
        ) { Text(if (uploading) "Uploading..." else block.getString("submit")) }
    }
}

private const val MAX_UPLOAD = 30 * 1024 * 1024
