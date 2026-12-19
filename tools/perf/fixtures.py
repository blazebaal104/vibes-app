"""Adapt only the temporary benchmark checkout. Fail if a source anchor changes."""
import os
from pathlib import Path

if os.environ.get("GITHUB_ACTIONS") != "true":
    raise SystemExit("Only run in a disposable Actions checkout")
root = Path("app/src/main/java/dev/brahmkshatriya/echo/vibes")
ui = root / "ui"


def patch(name, start, replacement, end=None, after=""):
    path = ui / (name + ".kt")
    source = path.read_text()
    i = source.index(start, source.index(after))
    j = source.index(end, i + len(start)) if end else i + len(start)
    path.write_text(source[:i] + replacement + source[j:])


patch("../VibesActivity", "class VibesActivity : ComponentActivity() {", """class VibesActivity : ComponentActivity() {
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode in 131..141) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN)
                dev.brahmkshatriya.echo.vibes.ui.Fixture.open(event.keyCode - 131, lifecycleScope)
            return true
        }
        return super.dispatchKeyEvent(event)
    }
""")
patch("AppRoot", "LocalAppHolder.app = state", "LocalAppHolder.app = state\n    Fixture.attach(nav)")
patch("AppRoot", "session == null -> AuthScreen()", "session == null -> MainScaffold(pendingLink)")
patch("HomeScreen", "recs = runCatching", "recs = emptyList()", "\n")
patch("HomeScreen", "runCatching { extId = app.engine.extensionId(); app.engine.home() }",
      "runCatching { Fixture.shelves }")
for line in ["if (prefs.homeCommunity)", "if (prefs.homePodcasts)"]:
    patch("HomeScreen", line, "", "\n")
patch("LibraryScreens", "val p = playlists.firstOrNull { it.id == id }",
      'val p = if (id == "perf") Fixture.playlist else playlists.firstOrNull { it.id == id }')
patch("SearchScreen", 'val localQuery = rememberSaveable { mutableStateOf("") }',
      'val localQuery = rememberSaveable { mutableStateOf("Brano") }')
patch("SearchScreen", "var filter by rememberSaveable { mutableStateOf(0) }",
      "var filter by rememberSaveable { mutableStateOf(1) }")
patch("SearchScreen", "LaunchedEffect(query) {", "LaunchedEffect(query) { result = Fixture.result }\n    ", "val r = result")
for file, screen, label, check in [
    ("HomeScreen", "HomeScreen", "home", "shelves != null"),
    ("LibraryScreens", "PlaylistScreen", "library", "true"),
    ("SearchScreen", "SearchScreen", "search", "r != null"),
]:
    patch(file, "LazyColumn(contentPadding = ScreenPadding)", f"""val perfList = androidx.compose.foundation.lazy.rememberLazyListState()
        if ({check}) Fixture.Ready("{label}", perfList)
        LazyColumn(state = perfList, contentPadding = ScreenPadding)""", after="fun " + screen + "(")
patch("ChatScreen", "runCatching { app.social.history(friendId)", """messages.addAll(Fixture.messages)
    }
    if (messages.isNotEmpty()) Fixture.Ready("chat", listState)
    """, "LaunchedEffect(friendId)")
patch("ArtistScreens", "LaunchedEffect(id) {", """LaunchedEffect(id) {
        info = DeezerPublic.ArtistInfo(id, "Artista", null, 999)
        top = Fixture.songs.take(50)
    }
    if (top != null) Fixture.Ready("artist")
    """, "val title = info")
patch("ArtistScreens", "LaunchedEffect(id) { album =", """LaunchedEffect(id) { album = Fixture.album }
    if (album != null) Fixture.Ready("album")""", "\n")
patch("PlayerScreens", "val (song, playing) = currentSong() ?: run { app.nav.playerOpen = false; return }",
      'val (song, playing) = Fixture.songs.first() to true\n    Fixture.Ready("player")')
