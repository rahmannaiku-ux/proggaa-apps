package com.prooggaa.nativeapp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun MainScreen(api: Api, onSignedOut: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var courseId by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    BackHandler(enabled = courseId != null || tab != 0) {
        if (courseId != null) courseId = null else tab = 0
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                listOf("Home" to "⌂", "Missions" to "▤").forEachIndexed { index, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index; courseId = null },
                        icon = { Text(icon) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val open = courseId
            when {
                open != null -> Loaded(open, { api.course(open) }, onSignedOut) { Outline(it) }
                tab == 0 -> Loaded("home", { api.home() }, onSignedOut) { home ->
                    Home(home, onOpen = { courseId = it }, onSignOut = { scope.launch { api.logout(); onSignedOut() } })
                }
                else -> Loaded("courses", { api.courses() }, onSignedOut) { Courses(it, onOpen = { id -> courseId = id }) }
            }
        }
    }
}

/** Loads one screen's data, with a spinner, the error and a retry. */
@Composable
private fun Loaded(
    key: String,
    load: suspend () -> JSONObject,
    onSignedOut: () -> Unit,
    content: @Composable (JSONObject) -> Unit,
) {
    var attempt by remember(key) { mutableIntStateOf(0) }
    var data by remember(key) { mutableStateOf<JSONObject?>(null) }
    var error by remember(key) { mutableStateOf<String?>(null) }

    LaunchedEffect(key, attempt) {
        error = null
        try {
            data = load()
        } catch (e: ApiException) {
            if (e.status == 401) onSignedOut() else error = e.message
        }
    }

    val shown = data
    if (shown != null) {
        content(shown)
    } else {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val message = error
            if (message == null) {
                CircularProgressIndicator()
            } else {
                Text(message)
                TextButton(onClick = { attempt++ }) { Text("Try again") }
                TextButton(onClick = onSignedOut) { Text("Sign out") }
            }
        }
    }
}

@Composable
private fun Screen(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun Home(home: JSONObject, onOpen: (String) -> Unit, onSignOut: () -> Unit) {
    val xp = home.getJSONObject("xp")
    val totals = home.getJSONObject("totals")
    val today = home.getJSONObject("today")
    val current = home.optJSONObject("current")
    Screen {
        item {
            Text("${home.getString("greeting")}, ${home.getString("name")}.", style = MaterialTheme.typography.headlineSmall)
        }
        if (current != null) {
            item {
                CourseCard("Pick up where you stopped", current.getString("title"), current.getInt("progress")) {
                    onOpen(current.getString("courseId"))
                }
            }
        }
        item {
            InfoCard("Level ${xp.getInt("level")}") {
                Text("${xp.getInt("xpIntoLevel")} / ${xp.getInt("xpForNextLevel")} XP")
                LinearProgressIndicator(progress = { xp.getInt("percent") / 100f }, modifier = Modifier.fillMaxWidth())
                Text("${home.getInt("streak")} day streak · ${home.getInt("coins")} coins")
            }
        }
        item {
            InfoCard("Today") {
                Text("${today.getInt("lessons")} lessons done · ${today.getInt("minutes")} minutes studied")
            }
        }
        item {
            InfoCard("All time") {
                Text("${totals.getInt("lessons")} lessons · ${totals.getInt("missions")} missions · ${totals.getInt("medals")} medals")
            }
        }
        item { TextButton(onClick = onSignOut) { Text("Sign out") } }
    }
}

@Composable
private fun Courses(data: JSONObject, onOpen: (String) -> Unit) {
    val courses = data.getJSONArray("courses").objects()
    Screen {
        item { Text("My missions", style = MaterialTheme.typography.headlineSmall) }
        if (courses.isEmpty()) item { Text("No missions yet.") }
        items(courses, key = { it.getString("id") }) { course ->
            CourseCard(course.getString("mentor"), course.getString("title"), course.getInt("progress")) {
                onOpen(course.getString("id"))
            }
        }
    }
}

@Composable
private fun Outline(course: JSONObject) {
    Screen {
        item { Text(course.getString("title"), style = MaterialTheme.typography.headlineSmall) }
        course.getJSONArray("subjects").objects().forEach { subject ->
            item { Text(subject.getString("title"), style = MaterialTheme.typography.titleLarge) }
            subject.getJSONArray("chapters").objects().forEach { chapter ->
                item {
                    InfoCard(chapter.getString("title")) {
                        chapter.getJSONArray("groups").objects().forEach { group ->
                            Text(group.getString("title"), fontWeight = FontWeight.Bold)
                            group.getJSONArray("lessons").objects().forEach { lesson ->
                                Text((if (lesson.getBoolean("done")) "✓  " else "○  ") + lesson.getString("title"))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun CourseCard(label: String, title: String, progress: Int, onClick: () -> Unit) {
    Box(Modifier.clickable(onClick = onClick)) {
        InfoCard(title) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            Text("$progress% done")
        }
    }
}
