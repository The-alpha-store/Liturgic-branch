package com.willykez.liturgx.ui.study

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private data class Passage(val label: String, val book: Int, val chapter: Int, val from: Int, val to: Int)
private data class Entry(val title: String, val body: String, val links: List<Passage> = emptyList())

/** "Book C", "Book C:V" or "Book C:V-W"; null when the book isn't in this text. */
private fun parseRef(o: JSONObject, ref: String): Passage? {
    val m = Regex("""^(.+?) (\d+)(?::(\d+)(?:-(\d+))?)?""").find(ref) ?: return null
    val (name, chapter, from, to) = m.destructured
    val books = o.getJSONArray("books")
    val b = (0 until books.length()).firstOrNull { books.getJSONObject(it).getString("n") == name } ?: return null
    val c = chapter.toInt() - 1
    if (c !in 0 until books.getJSONObject(b).getJSONArray("c").length()) return null
    return Passage(ref, b, c, from.toIntOrNull() ?: 0, to.toIntOrNull() ?: 0)
}

private fun <T> JSONArray.list(f: (Int) -> T) = (0 until length()).map(f)

private fun sections(o: JSONObject): List<List<Entry>> {
    val words = o.getJSONArray("glossary").let { a ->
        a.list { a.getJSONArray(it).let { g -> Entry(g.getString(0), g.getString(1)) } }
    }
    val prayers = o.getJSONArray("prayers").let { a ->
        a.list {
            val p = a.getJSONArray(it)
            Entry(p.getString(0), p.getString(1), listOf(
                Passage(p.getString(2), p.getInt(3), p.getInt(4), p.getInt(5), p.getInt(6))))
        }
    }
    val turn = o.getJSONArray("turn").let { a ->
        a.list {
            val t = a.getJSONObject(it)
            val refs = t.getJSONArray("refs")
            Entry(t.getString("title"), "", refs.list { i ->
                val r = refs.getJSONArray(i)
                Passage(r.getString(0), r.getInt(1), r.getInt(2), r.getInt(3), 0)
            })
        }
    }
    val ex = o.getJSONObject("explore")
    fun chips(a: JSONArray) = a.list { i ->
        val c = a.getJSONArray(i)
        Passage(c.getString(2), c.getInt(0), c.getInt(1), 0, 0)
    }
    val people = ex.getJSONArray("people").let { a ->
        a.list { val p = a.getJSONArray(it); Entry(p.getString(0), p.getString(1), chips(p.getJSONArray(2))) }
    }
    fun cards(key: String, title: String, body: String) = ex.getJSONArray(key).let { a ->
        a.list { val m = a.getJSONObject(it)
            Entry(m.getString(title), m.optString(body), m.optJSONArray("chips")?.let(::chips).orEmpty()) }
    }
    val eras = cards("eras", "name", "text")
    val places = cards("maps", "title", "ctx") + cards("plates", "title", "ctx")
    val plans = o.getJSONArray("plans").let { a ->
        a.list { n ->
            val plan = a.getJSONObject(n)
            val days = plan.getJSONArray("days")
            days.list { d ->
                val day = days.getJSONArray(d)
                Entry("${plan.getString("title")} • Siku ${d + 1}", plan.optString("desc"), day.list { i ->
                    val r = day.getJSONObject(i)
                    val b = r.getInt("b"); val c = r.getInt("c")
                    val name = o.getJSONArray("books").getJSONObject(b).getString("n")
                    Passage("$name ${c + 1}", b, c, r.optInt("v0"), r.optInt("v1"))
                })
            }
        }.flatten()
    }
    val books = o.getJSONArray("books").let { a ->
        a.list { b ->
            val book = a.getJSONObject(b)
            val name = book.getString("n")
            Entry(name, "", (0 until book.getJSONArray("c").length()).map { c ->
                Passage("$name ${c + 1}", b, c, 0, 0) })
        }
    }
    return listOf(books, plans, turn, prayers, words, people, eras, places)
}

@Composable
fun GuideWithStudy(guide: @Composable () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            listOf("Mwongozo", "Jifunze").forEachIndexed { i, name ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(name) })
            }
        }
        Box(Modifier.weight(1f)) { if (tab == 0) guide() else StudyScreen() }
    }
}

@Composable
private fun StudyScreen() {
    val context = LocalContext.current
    val data by produceState<Pair<JSONObject, List<List<Entry>>>?>(null) {
        value = withContext(Dispatchers.IO) {
            val o = JSONObject(context.assets.open("study.json").bufferedReader().use { it.readText() })
            o to sections(o)
        }
    }
    var section by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var open by remember { mutableStateOf<Passage?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    val prefs = remember { context.getSharedPreferences("study", 0) }
    var read by remember { mutableStateOf(prefs.getStringSet("read", emptySet()).orEmpty().toSet()) }
    var verseRef by remember { mutableStateOf<String?>(null) }
    val xrefs by produceState<JSONObject?>(null) {
        value = withContext(Dispatchers.IO) {
            JSONObject(context.assets.open("xrefs.json").bufferedReader().use { it.readText() })
        }
    }
    val loaded = data ?: return LinearProgressIndicator(Modifier.fillMaxWidth())

    open?.let { p ->
        BackHandler { open = null }
        val verses = loaded.first.getJSONArray("books").getJSONObject(p.book)
            .getJSONArray("c").getString(p.chapter).split('\n')
        val start = (p.from - 1).coerceAtLeast(0)
        val bookName = loaded.first.getJSONArray("books").getJSONObject(p.book).getString("n")
        verseRef?.let { key ->
            val refs = xrefs?.optJSONArray(key)
            AlertDialog(
                onDismissRequest = { verseRef = null },
                confirmButton = { TextButton({ verseRef = null }) { Text("Funga") } },
                title = { Text(key) },
                text = {
                    LazyColumn {
                        val found = refs?.list { refs.getString(it) }.orEmpty()
                        if (found.isEmpty()) item { Text("Hakuna marejeo") }
                        items(found) { ref ->
                            TextButton({
                                parseRef(loaded.first, ref)?.let { open = it; verseRef = null }
                            }) { Text(ref) }
                        }
                    }
                },
            )
        }
        key(p) {
        LazyColumn(state = androidx.compose.foundation.lazy.rememberLazyListState(start), contentPadding = PaddingValues(16.dp)) {
            item { TextButton({ open = null }) { Text("‹ Rudi  •  ${p.label}") } }
            itemsIndexed(verses) { i, text ->
                val n = i + 1
                val marked = p.from > 0 && n >= p.from && n <= maxOf(p.to, p.from)
                Text("$n  $text", Modifier.clickable { verseRef = "$bookName ${p.chapter + 1}:$n" }
                    .padding(vertical = 4.dp),
                    color = if (marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground)
            }
        }
        }
        return
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("✝ Biblia", "🗓 Mipango", "🕊 Faraja", "🙏 Sala", "📖 Kamusi", "👤 Watu", "⏳ Historia", "🗺 Ramani")
                .forEachIndexed { i, name ->
                    FilterChip(section == i, { section = i; expanded = null; query = "" }, { Text(name) })
                }
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
            placeholder = { Text("Tafuta (Kiingereza)") }, singleLine = true)
        LazyColumn {
            items(loaded.second[section].filter { it.title.contains(query, ignoreCase = true) }) { e ->
                ElevatedCard(
                    onClick = { expanded = if (expanded == e.title) null else e.title },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        val done = section == 1 && e.title in read
                        Text(if (done) "✓ ${e.title}" else e.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary)
                        if (expanded == e.title) {
                            if (e.body.isNotEmpty()) Text(e.body, Modifier.padding(top = 8.dp))
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                e.links.forEach { link ->
                                    AssistChip({ open = link }, { Text(link.label) })
                                }
                            }
                            if (section == 1) TextButton({
                                read = if (done) read - e.title else read + e.title
                                prefs.edit().putStringSet("read", read).apply()
                            }) { Text(if (done) "Ondoa alama" else "Nimesoma") }
                        }
                    }
                }
            }
        }
    }
}
