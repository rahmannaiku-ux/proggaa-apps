package com.prooggaa.app.ui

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
fun MainScreen(api: Api, wanted: String?, onWantedOpened: () -> Unit, onSignedOut: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf("home") }
    // Screens opened on top of the tab, oldest first, separated by spaces.
    var trail by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val stack = trail.split(' ').filter { it.isNotEmpty() }
    val open: (String) -> Unit = { trail = (stack + it).joinToString(" ") }
    LaunchedEffect(wanted) {
        val to = wanted ?: return@LaunchedEffect
        if (to in listOf("home", "courses", "community", "chats")) {
            tab = to
            trail = ""
        } else {
            open(to)
        }
        onWantedOpened()
    }
    BackHandler(enabled = stack.isNotEmpty() || tab != "home") {
        if (stack.isNotEmpty()) trail = stack.dropLast(1).joinToString(" ") else tab = "home"
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                listOf(
                    Triple("home", "Home", "⌂"),
                    Triple("courses", "Learn", "▤"),
                    Triple("community", "Community", "◎"),
                    Triple("chats", "Chats", "✉"),
                    Triple("menu", "More", "☰"),
                ).forEach { (route, label, icon) ->
                    NavigationBarItem(
                        selected = tab == route,
                        onClick = { tab = route; trail = "" },
                        icon = { Text(icon) },
                        label = { Text(label, maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            val path = stack.lastOrNull() ?: tab
            key(path) {
                when {
                    path == "home" -> Loaded("home", { api.home() }, onSignedOut) { home ->
                        Home(home, onOpen = { open("course/$it") }, onSignOut = { scope.launch { api.logout(); onSignedOut() } })
                    }
                    path == "courses" -> Loaded("courses", { api.courses() }, onSignedOut) { Courses(it, onOpen = { id -> open("course/$id") }) }
                    path.startsWith("course/") -> path.removePrefix("course/").let { id ->
                        Loaded(id, { api.course(id) }, onSignedOut) { Outline(it, onLesson = { lesson -> open("lesson/$lesson") }) }
                    }
                    else -> ScreenView(api, path, onOpen = open, onSignedOut = onSignedOut)
                }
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
    var needsProfile by remember(key) { mutableStateOf(false) }
    val exits = LocalExits.current

    LaunchedEffect(key, attempt) {
        error = null
        try {
            data = load()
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
                if (needsProfile) Button(onClick = { exits.site("/complete-profile") }) { Text("Finish my profile") }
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
private fun Outline(course: JSONObject, onLesson: (String) -> Unit) {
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
                                Text(
                                    (if (lesson.getBoolean("done")) "✓  " else "○  ") + lesson.getString("title"),
                                    Modifier.fillMaxWidth().clickable { onLesson(lesson.getString("id")) }.padding(vertical = 8.dp),
                                )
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
