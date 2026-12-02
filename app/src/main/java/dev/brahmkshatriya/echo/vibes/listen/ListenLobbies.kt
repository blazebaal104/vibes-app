package dev.brahmkshatriya.echo.vibes.listen

import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import dev.brahmkshatriya.echo.playback.MediaItemUtils.extensionId
import dev.brahmkshatriya.echo.playback.MediaItemUtils.track
import dev.brahmkshatriya.echo.utils.ContextUtils.getSettings
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import dev.brahmkshatriya.echo.vibes.backend.Supa
import dev.brahmkshatriya.echo.vibes.music.MusicEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

@Serializable
data class LobbyState(
    val queue: List<SongRef> = emptyList(),
    val index: Int = 0,
    /** Server time (ms) at which song [index] is at [anchorPos]. */
    @SerialName("anchor_server") val anchorServer: Long = 0,
    @SerialName("anchor_pos") val anchorPos: Long = 0,
    val playing: Boolean = false,
    val seq: Long = 0,
)

@Serializable
data class ListenLobby(
    val id: String = "",
    val host: String = "",
    val name: String = "Lobby",
    val state: LobbyState = LobbyState(),
    val active: Boolean = true,
)

@Serializable
data class LobbyMember(
    @SerialName("lobby_id") val lobbyId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("seen_at") val seenAt: String? = null,
)

@Serializable
data class ListenInvite(
    val id: Long = 0,
    @SerialName("lobby_id") val lobbyId: String,
    @SerialName("from_user") val fromUser: String,
    @SerialName("to_user") val toUser: String,
)

/**
 * The listening lobby ("ascolto in gruppo", same room): one host ("re") controls the music, every
 * member's phone plays the same song at the same instant.
 *
 * How the sync works (target: well under 0.1 s between phones):
 *  - the host never sends "play now": it writes an anchor in SERVER time ("song 3 at 0 ms at
 *    server instant T", with T ~1.5 s in the future so everyone can buffer);
 *  - each phone measures its offset to the server clock with several round trips and keeps the
 *    most precise one (error = half the best round trip, typically < 20 ms);
 *  - every 100 ms each phone compares its player position with where the anchor says it must be
 *    and corrects: speed +-1..4 % for small errors (inaudible), a seek for large ones;
 *  - the delay between "play" and sound coming out is learned per phone and compensated.
 * Each member plays from their own Deezer account; crossfade is paused while in a lobby.
 */
class ListenLobbies(private val supa: Supa, private val context: Context) {
    private val json = Supa.json
    // commands from headphones / notification / mini player (gate, player listener) launch host
    // actions here: a network error in them crashed the app, now it is only logged
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        android.util.Log.w("VibesLobby", "lobby action failed", e)
    })
    private val prefs = context.getSharedPreferences("vibes_lobby", Context.MODE_PRIVATE)

    private val _lobby = MutableStateFlow<ListenLobby?>(null)
    val lobby: StateFlow<ListenLobby?> = _lobby
    private val _members = MutableStateFlow<List<LobbyMember>>(emptyList())
    val members: StateFlow<List<LobbyMember>> = _members
    /** Current measured error vs the group (ms, positive = ahead), null when not playing. */
    private val _syncError = MutableStateFlow<Long?>(null)
    val syncError: StateFlow<Long?> = _syncError
    private val _invites = MutableStateFlow<List<ListenInvite>>(emptyList())
    val invites: StateFlow<List<ListenInvite>> = _invites

    /** Manual extra delay for Bluetooth speakers/headphones (ms), per phone. */
    var calibrationMs: Long
        get() = prefs.getLong("calibration", 0)
        set(v) = prefs.edit { putLong("calibration", v) }
    private var startLatency: Long
        get() = prefs.getLong("start_latency", 120)
        set(v) = prefs.edit { putLong("start_latency", v.coerceIn(0, 600)) }
    private var seekLatency: Long
        get() = prefs.getLong("seek_latency", 150)
        set(v) = prefs.edit { putLong("seek_latency", v.coerceIn(0, 800)) }

    private var engine: MusicEngine? = null
    private var loop: Job? = null
    private var poll: Job? = null
    private var offset: Long? = null
    private var lastClockSync = 0L
    private var savedFade: Int? = null

    val uid get() = supa.userId
    val isHost get() = _lobby.value?.host == uid && uid != null

    // ------------------------------------------------------------------ server clock

    private fun localNow() = System.currentTimeMillis()

    private suspend fun syncClock() = withContext(Dispatchers.IO) {
        val samples = (1..8).mapNotNull {
            val t0 = localNow()
            val s = runCatching { supa.rpc("vibes_now")?.jsonPrimitive?.long }.getOrNull()
            val t1 = localNow()
            s?.let { LobbySync.Sample(t0, it, t1) }
        }
        LobbySync.offset(samples)?.let { offset = it; lastClockSync = SystemClock.elapsedRealtime() }
    }

    fun serverNow(): Long? = offset?.let { localNow() + it }

    // ------------------------------------------------------------------ lobby API

    suspend fun create(name: String): ListenLobby {
        val me = uid ?: error("Non sei connesso")
        val row = supa.insert("vibes_listen_lobbies", buildJsonObject { put("host", me); put("name", name) }).first()
        val l = json.decodeFromJsonElement<ListenLobby>(row)
        supa.insert("vibes_listen_members", buildJsonObject { put("lobby_id", l.id); put("user_id", me) }, returning = false)
        return l
    }

    suspend fun join(lobbyId: String, engine: MusicEngine) {
        val me = uid ?: error("Non sei connesso")
        supa.upsert("vibes_listen_members", buildJsonObject { put("lobby_id", lobbyId); put("user_id", me) })
        runCatching { supa.delete("vibes_listen_invites", "lobby_id=eq.$lobbyId&to_user=eq.$me") }
        refreshInvites()
        enter(lobbyId, engine)
    }

    suspend fun invite(friendIds: List<String>) {
        val l = _lobby.value ?: return
        val me = uid ?: return
        friendIds.forEach { f ->
            runCatching {
                supa.insertIgnore("vibes_listen_invites", buildJsonObject { put("lobby_id", l.id); put("from_user", me); put("to_user", f) })
            }
        }
    }

    suspend fun refreshInvites() {
        val me = uid ?: return
        _invites.value = runCatching {
            supa.select("vibes_listen_invites", "to_user=eq.$me&select=*&order=created_at.desc&limit=10")
                .map { json.decodeFromJsonElement<ListenInvite>(it) }
        }.getOrDefault(emptyList())
    }

    suspend fun lobbyName(id: String): String? = runCatching {
        supa.select("vibes_listen_lobbies", "id=eq.$id&select=name").firstOrNull()?.let { (it as JsonObject)["name"]?.jsonPrimitive?.content }
    }.getOrNull()

    suspend fun transfer(to: String) {
        val l = _lobby.value ?: return
        supa.rpc("vibes_lobby_transfer", buildJsonObject { put("l", l.id); put("to_user", to) })
        refresh()
    }

    suspend fun kick(userId: String) {
        val l = _lobby.value ?: return
        supa.delete("vibes_listen_members", "lobby_id=eq.${l.id}&user_id=eq.$userId")
        refresh()
    }

    /** Shown when the app takes you out of the lobby by itself (kicked, closed, other music chosen). */
    @Volatile var onAutoLeave: ((String) -> Unit)? = null

    fun leave(reason: String? = null) {
        val l = _lobby.value ?: return
        val me = uid
        reason?.let { r -> runCatching { onAutoLeave?.invoke(r) } }
        val others = _members.value.filter { it.userId != me }
        stopLoops()
        _lobby.value = null; _members.value = emptyList(); _syncError.value = null
        restorePlayer()
        loadedKey = null
        if (me != null) scope.launch(Dispatchers.IO) {
            runCatching {
                // the last host leaving hands the crown to someone else (or closes the lobby)
                if (l.host == me && others.isNotEmpty() || l.host == me) {
                    val heir = supa.select("vibes_listen_members", "lobby_id=eq.${l.id}&user_id=neq.$me&select=user_id&limit=1").firstOrNull()
                        ?.let { (it as JsonObject)["user_id"]?.jsonPrimitive?.content }
                    if (heir != null) supa.rpc("vibes_lobby_transfer", buildJsonObject { put("l", l.id); put("to_user", heir) })
                    else supa.update("vibes_listen_lobbies", "id=eq.${l.id}", buildJsonObject { put("active", false) })
                }
                supa.delete("vibes_listen_members", "lobby_id=eq.${l.id}&user_id=eq.$me")
            }
        }
    }

    // ------------------------------------------------------------------ host controls

    private val writeLock = kotlinx.coroutines.sync.Mutex()

    /**
     * One write at a time, each with a NEW, ever-growing number: two actions at the same moment (the
     * end of a song + a skip) used to get the same number, and phones that had seen the first ignored
     * the second one ("strange skips", phones on different songs).
     */
    private suspend fun writeState(s: LobbyState) = writeLock.withLock {
        val l = _lobby.value ?: return@withLock
        val next = s.copy(seq = maxOf(l.state.seq + 1, System.currentTimeMillis()))
        _lobby.value = l.copy(state = next) // apply locally right away
        supa.update("vibes_listen_lobbies", "id=eq.${l.id}", buildJsonObject {
            put("state", json.encodeToJsonElement(next)); put("updated_at", java.time.Instant.now().toString())
        })
    }

    /** Host: start [songs] from [index] for everyone, 1.5 s from now (time to load the song). */
    suspend fun play(songs: List<SongRef>, index: Int = 0) {
        if (!isHost) return
        if (offset == null) syncClock()
        val now = serverNow() ?: return
        writeState(LobbyState(songs, index.coerceIn(0, songs.size - 1), now + 1500, 0, true))
    }

    /** Where the group is now (song index + position), from the last anchor. */
    private fun current(now: Long): LobbySync.Position? {
        val s = _lobby.value?.state ?: return null
        if (s.queue.isEmpty()) return null
        return LobbySync.follow(s.index, s.anchorPos, s.anchorServer, s.playing, maxOf(now, s.anchorServer), s.queue.map { it.duration })
    }

    /** The host's REAL player position (the host is the master clock, never the anchor maths). */
    private fun hostPosition(): Long? = engine?.position()

    /**
     * Host play/pause. Pause: everyone stops on the exact position the host's player is at.
     * Play: everyone (host included) starts from that position at the same server instant,
     * 0.6 s from now (enough for the others to get it and be ready, paused on that spot).
     */
    suspend fun togglePlay() {
        if (!isHost) return
        val s = _lobby.value?.state ?: return
        val now = serverNow() ?: return
        val p = current(now) ?: return
        if (s.playing) {
            own(); engine?.player?.setPlaying(false) // the host stops at once
            val at = hostPosition() ?: p.posMs
            writeState(s.copy(index = p.index, anchorPos = at.coerceAtLeast(0), anchorServer = now, playing = false))
        } else {
            writeState(s.copy(index = p.index, anchorPos = s.anchorPos.coerceAtLeast(0), anchorServer = now + 600, playing = true))
        }
    }

    suspend fun skip(delta: Int) {
        if (!isHost) return
        val s = _lobby.value?.state ?: return
        val now = serverNow() ?: return
        val p = current(now) ?: return
        val i = if (delta < 0 && p.posMs > 3000) p.index else (p.index + delta).coerceIn(0, s.queue.size - 1)
        writeState(s.copy(index = i, anchorPos = 0, anchorServer = now + 1500, playing = true))
    }

    suspend fun seek(ms: Long) {
        if (!isHost) return
        val s = _lobby.value?.state ?: return
        val now = serverNow() ?: return
        val p = current(now) ?: return
        writeState(s.copy(index = p.index, anchorPos = ms.coerceAtLeast(0), anchorServer = now + 600))
    }

    /** Host: its player stalled (buffering): re-anchor the group on where the host really is. */
    private suspend fun reanchor(pos: Long) {
        val s = _lobby.value?.state ?: return
        val now = serverNow() ?: return
        writeState(s.copy(anchorPos = pos, anchorServer = now))
    }

    // ------------------------------------------------------------------ follow the group

    private var refreshes = 0L

    /** Lobby state every call (250 ms); the member list only every ~2 s (it rarely changes: less data). */
    private suspend fun refresh(members: Boolean = true) {
        val id = _lobby.value?.id ?: return
        runCatching {
            supa.select("vibes_listen_lobbies", "id=eq.$id&select=*").firstOrNull()?.let {
                val l = json.decodeFromJsonElement<ListenLobby>(it)
                // keep my own newer local write until the server has it
                val cur = _lobby.value
                _lobby.value = if (cur != null && cur.state.seq > l.state.seq) l.copy(state = cur.state) else l
            }
            if (members || refreshes++ % 8 == 0L) {
                val list = supa.select("vibes_listen_members", "lobby_id=eq.$id&select=lobby_id,user_id,seen_at&order=joined_at.asc")
                    .map { json.decodeFromJsonElement<LobbyMember>(it) }
                _members.value = list
                // kicked out (or the row vanished): stop following the group
                val me = uid
                if (me != null && list.isNotEmpty() && list.none { it.userId == me } && _lobby.value?.id == id) {
                    leave("Non sei più nella lobby"); return
                }
            }
            // the lobby was closed: back to your own music
            if (_lobby.value?.id == id && _lobby.value?.active == false) leave("La lobby è stata chiusa")
        }
    }

    suspend fun enter(lobbyId: String, engine: MusicEngine) {
        this.engine = engine
        // never two follow loops at once: re-opening the lobby screen used to start a second pair of
        // loops (the old ones were never cancelled) and they fought each other at every skip
        stopLoops()
        if (_lobby.value?.id != lobbyId) _lobby.value = ListenLobby(id = lobbyId)
        // crossfade swaps players at song changes: off while in the lobby, restored on leave
        val sp = context.getSettings()
        if (savedFade == null) {
            savedFade = sp.getInt("true_crossfade_seconds", dev.brahmkshatriya.echo.playback.PlayerService.VIBES_DEFAULT_FADE)
            sp.edit { putInt("true_crossfade_seconds", 0) }
        }
        refresh()
        syncClock()
        poll = scope.launch {
            var tick = 0
            while (isActive) {
                refresh(members = false)
                if (tick++ % 15 == 0) uid?.let { me ->
                    runCatching { supa.update("vibes_listen_members", "lobby_id=eq.$lobbyId&user_id=eq.$me", buildJsonObject { put("seen_at", java.time.Instant.now().toString()) }) }
                }
                if (SystemClock.elapsedRealtime() - lastClockSync > 30_000) syncClock()
                delay(250) // host actions reach everyone within ~0.3 s
            }
        }
        loop = scope.launch { followLoop() }
    }

    private fun stopLoops() { detach(); loop?.cancel(); poll?.cancel(); loop = null; poll = null }

    private fun restorePlayer() {
        val e = engine ?: return
        runCatching { e.player.browser.value?.setPlaybackSpeed(1f) }
        savedFade?.let { f -> context.getSettings().edit { putInt("true_crossfade_seconds", f) } }
        savedFade = null
    }

    // ------------------------------------------------------------------ controls from outside the lobby screen
    // Play/pause/skip from the mini player, the notification, the lock screen or headphones.
    // The king (host): they drive the group exactly like the buttons in the lobby.
    // A member: pausing (or skipping) means "I want to stop listening": they leave the lobby.
    // Commands the lobby itself sends to the player are marked with [own] so they are not mistaken
    // for the user's.
    /** Song the lobby itself last loaded in the player (so its own load is not taken for the user's). */
    @Volatile private var loadedKey: String? = null
    private var ownUntil = 0L
    private fun own() { ownUntil = SystemClock.elapsedRealtime() + 1200 }
    private fun isOwn() = SystemClock.elapsedRealtime() < ownUntil
    private var listening: Player? = null
    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            val l = _lobby.value ?: return
            if (isOwn()) return
            if (reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST &&
                reason != Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) return
            // UNDISPATCHED: the new state is applied locally right now, before the follow loop's next
            // tick could "correct" the player back
            if (isHost) scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                if (playWhenReady != l.state.playing) togglePlay()
            } else if (!playWhenReady) leave()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val l = _lobby.value ?: return
            if (isOwn()) return
            val key = mediaItem?.let { runCatching { "${it.extensionId}:${it.track.id}" }.getOrNull() } ?: return
            when (reason) {
                // the song ended and the KING's player went on to the next one: that is now the song
                // of the group, written to the server at once (every phone follows the king's real
                // player, not a guess based on the catalogue length of the song)
                Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ->
                    if (isHost) scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { hostAdvanced(key) }
                // next/previous/tap on a song of the queue
                Player.MEDIA_ITEM_TRANSITION_REASON_SEEK ->
                    if (isHost) scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { jumpTo(key) }
                    else leave("Sei uscito dalla lobby: hai cambiato brano")
                // a new playlist/album/song started from the app (not by the lobby)
                Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED -> {
                    if (key == loadedKey) return
                    if (isHost) scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { hostPlaysFromPlayer() }
                    // a member choosing other music: they leave, instead of being dragged back to the
                    // group's song a few seconds later (and never being able to play anything else)
                    else if (l.state.queue.none { it.key == key }) leave("Sei uscito dalla lobby: hai scelto altra musica")
                }
            }
        }
    }

    /** Outside controls (see [LobbyGate]): the king drives the group; members can only stop listening. */
    private fun gate(cmd: Int): Boolean {
        val l = _lobby.value ?: return false
        return when (cmd) {
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_STOP ->
                if (isHost) go { if (cmd == Player.COMMAND_PLAY_PAUSE || l.state.playing) togglePlay() }
                else if (l.state.playing) { leave(); false } // a member pausing leaves, then the music stops
                else true
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM ->
                if (isHost) go { skip(1) } else true
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM ->
                if (isHost) go { skip(-1) } else true
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_MEDIA_ITEM -> !isHost
            else -> false
        }
    }

    private fun go(f: suspend () -> Unit): Boolean {
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { f() }
        return true
    }

    private fun attach() {
        LobbyGate.handler = ::gate
        val b = engine?.player?.browser?.value ?: return
        if (listening === b) return
        listening?.removeListener(listener)
        b.addListener(listener); listening = b
    }

    private fun detach() { LobbyGate.handler = null; listening?.removeListener(listener); listening = null }

    /** The king started other music from the app (a playlist, an album...): the whole group follows. */
    private suspend fun hostPlaysFromPlayer() {
        if (!isHost) return
        val b = engine?.player?.browser?.value ?: return
        val songs = (0 until b.mediaItemCount).mapNotNull { i ->
            runCatching { val m = b.getMediaItemAt(i); SongRef.from(m.extensionId, m.track) }.getOrNull()
        }
        if (songs.isEmpty()) return
        val idx = b.currentMediaItemIndex.coerceIn(0, songs.size - 1)
        loadedKey = songs[idx].key
        play(songs.take(200), idx)
    }

    /** The king's song ended and its player moved on to [key]: the group's song becomes that one. */
    private suspend fun hostAdvanced(key: String) {
        if (!isHost) return
        val s = _lobby.value?.state ?: return
        val now = serverNow() ?: return
        // the next one in the queue (the same song may appear more than once)
        val i = (s.index + 1 until s.queue.size).firstOrNull { s.queue[it].key == key }
            ?: s.queue.indexOfFirst { it.key == key }.takeIf { it >= 0 } ?: return
        if (i == s.index) return
        loadedKey = key
        val pos = (engine?.position() ?: 0L).coerceIn(0, 5000)
        writeState(s.copy(index = i, anchorPos = pos, anchorServer = now, playing = true))
    }

    /** Host skipped (next/previous) from outside the lobby: the whole group goes to that song. */
    private suspend fun jumpTo(key: String) {
        if (!isHost) return
        val s = _lobby.value?.state ?: return
        val now = serverNow() ?: return
        val i = s.queue.indexOfFirst { it.key == key }.takeIf { it >= 0 } ?: return
        writeState(s.copy(index = i, anchorPos = 0, anchorServer = now + 1500, playing = true))
    }

    private fun currentKey(e: MusicEngine): String? =
        e.player.playerState.current.value?.let { "${it.mediaItem.extensionId}:${it.track.id}" }

    /** The player is on [want]: same id, or (once loaded by us) the same title, if the source renamed the id. */
    private fun isOn(e: MusicEngine, want: SongRef): Boolean {
        if (currentKey(e) == want.key) return true
        val cur = e.player.playerState.current.value ?: return false
        return loadedKey == want.key && cur.track.title.equals(want.title, true)
    }

    /**
     * Same loop for everyone, two roles:
     *  - before a scheduled start: sit PAUSED exactly on the start position (seeking while paused is
     *    silent), then press play at the start instant minus this phone's learned start delay;
     *  - after the start: the HOST never corrects itself (it is the clock). A MEMBER measures for
     *    2 s and, only if it is off by more than 40 ms, does ONE gentle catch-up (2.5 % faster or
     *    slower for the needed seconds, then back to normal) or ONE seek if off by more than
     *    0.5 s. Then it leaves the audio alone: no constant tiny changes, no clicks.
     */
    private suspend fun followLoop() {
        var lastLoadAt = 0L
        var startedAt = 0L          // elapsedRealtime of our last start (or seek)
        var startedSeq = -1L        // anchor we started for
        var corrected = false       // already did the one correction for this anchor
        var speedUntil = 0L         // a catch-up at modified speed ends here
        var learned = false
        val errs = ArrayDeque<Long>()
        while (true) {
            delay(50)
            // one bad tick (player not ready, a network hiccup) must never kill the loop: it used to,
            // and the phone silently stopped following the group ("not aligned", "crashed")
            try {
            val e = engine ?: continue
            val l = _lobby.value ?: continue
            val s = l.state
            val now = serverNow() ?: continue
            if (s.queue.isEmpty()) continue
            val browser = e.player.browser.value ?: continue
            attach()
            val host = l.host == uid
            val nowCal = now + if (host) 0 else calibrationMs
            val p = LobbySync.follow(s.index, s.anchorPos, s.anchorServer, s.playing, maxOf(nowCal, s.anchorServer), s.queue.map { it.duration })
            if (p.ended) { if (browser.playWhenReady) { own(); e.player.setPlaying(false) }; _syncError.value = null; continue }
            val want = s.queue[p.index]
            val next = s.queue.getOrNull(p.index + 1)
            val curKey = currentKey(e)
            // the end of a song: hold on (no reload, no correction) until the king's player moves on.
            // If this phone already went to the next song by itself (its audio a bit shorter), that is
            // fine too: it must NOT be dragged back to the song that just ended.
            val dur = want.duration ?: 0L
            val nearEnd = dur > 0 && p.posMs > dur - 15_000
            if (p.holding || (nearEnd && next != null && curKey == next.key)) {
                _syncError.value = null
                if (s.playing && !browser.playWhenReady && curKey == next?.key) { own(); e.player.setPlaying(true) }
                continue
            }

            // the right song loaded (with the rest of the queue, so the next one preloads).
            // ONE load per song: a slow Deezer answer used to make this reload the queue every 2.5 s,
            // piling loads on the player until it jammed (skip = "the lobby explodes", and nothing
            // played any more even after leaving). Now it waits for that load; it retries only if the
            // player gave up (idle) or after 15 s.
            if (!isOn(e, want)) {
                // the song wanted is simply the next one already queued in the player (a skip, or the
                // king moved on): go there instantly instead of reloading everything
                val ni = browser.currentMediaItemIndex + 1
                val nextKey = if (ni < browser.mediaItemCount) runCatching {
                    browser.getMediaItemAt(ni).let { "${it.extensionId}:${it.track.id}" }
                }.getOrNull() else null
                if (nextKey == want.key) {
                    own(); browser.seekToNextMediaItem()
                    loadedKey = want.key; lastLoadAt = SystemClock.elapsedRealtime(); startedSeq = -1
                    continue
                }
                val since = SystemClock.elapsedRealtime() - lastLoadAt
                val stuck = browser.playbackState == Player.STATE_IDLE && since > 4000
                if (loadedKey != want.key || since > 15_000 || stuck) {
                    loadedKey = want.key
                    own(); e.player.setQueue(want.ext, s.queue.drop(p.index).take(50).map { it.toTrack() }, 0, null)
                    own(); e.player.setPlaying(false)
                    lastLoadAt = SystemClock.elapsedRealtime()
                    startedSeq = -1
                }
                continue
            }
            if (s.seq != startedSeq) {
                // a new host action: forget previous measurements and corrections
                errs.clear(); corrected = false; learned = false
                if (speedUntil > 0) { browser.setPlaybackSpeed(1f); speedUntil = 0 }
            }

            // paused group: everyone stopped on the host's exact position
            if (!s.playing) {
                if (browser.playWhenReady) { own(); e.player.setPlaying(false) }
                if (kotlin.math.abs(e.position() - s.anchorPos) > 30) { own(); e.seekTo(s.anchorPos) }
                startedSeq = s.seq
                _syncError.value = null
                continue
            }

            val wait = s.anchorServer - nowCal
            // scheduled start: wait paused on the start position, press play right on time
            if (wait > 0 && s.seq != startedSeq) {
                if (browser.playWhenReady) { own(); e.player.setPlaying(false) }
                if (kotlin.math.abs(e.position() - p.posMs) > 30) { own(); e.seekTo(p.posMs) }
                if (wait <= startLatency + 60 && browser.playbackState == Player.STATE_READY) {
                    delay((wait - startLatency).coerceAtLeast(0))
                    own(); e.player.setPlaying(true)
                    startedAt = SystemClock.elapsedRealtime(); startedSeq = s.seq
                }
                continue
            }
            // started late (joined, slow load or missed the instant): jump in once, then play
            if (s.seq != startedSeq || !browser.isPlaying) {
                if (browser.playbackState == Player.STATE_READY || browser.playbackState == Player.STATE_IDLE) {
                    if (!browser.isPlaying) {
                        own(); e.seekTo(p.posMs + startLatency + seekLatency)
                        own(); e.player.setPlaying(true)
                    }
                    startedAt = SystemClock.elapsedRealtime(); startedSeq = s.seq
                }
                continue
            }

            // end of a catch-up at modified speed
            if (speedUntil > 0 && SystemClock.elapsedRealtime() >= speedUntil) { browser.setPlaybackSpeed(1f); speedUntil = 0; errs.clear() }
            // measure only once things settled (1.5 s after a start) and not during a catch-up
            if (SystemClock.elapsedRealtime() - startedAt < 1500 || speedUntil > 0) continue
            errs.addLast(e.position() - p.posMs); if (errs.size > 12) errs.removeFirst()
            if (errs.size < 12) continue
            val med = LobbySync.median(errs.toList())
            _syncError.value = if (host) 0 else med

            // learn how long "play" takes to become sound on this phone (first measurement only)
            if (!learned) {
                learned = true
                if (kotlin.math.abs(med) < 400) startLatency = startLatency - med / 2
            }
            if (host) {
                // the host is the clock: if its player stalled (buffering), move the anchor, never the audio
                if (kotlin.math.abs(med) > 150) { reanchor(e.position()); errs.clear() }
                continue
            }
            if (corrected) continue
            when {
                kotlin.math.abs(med) <= 40 -> {}
                kotlin.math.abs(med) <= 500 -> {
                    // one smooth catch-up: 2.5 % faster/slower for exactly the time needed
                    val speed = if (med > 0) 0.975f else 1.025f
                    browser.setPlaybackSpeed(speed)
                    speedUntil = SystemClock.elapsedRealtime() + (kotlin.math.abs(med) / 0.025).toLong()
                    corrected = true
                }
                else -> {
                    own(); e.seekTo(p.posMs + seekLatency)
                    startedAt = SystemClock.elapsedRealtime()
                    corrected = true
                    scope.launch {
                        delay(2000)
                        val pos2 = current(serverNow() ?: return@launch)?.posMs ?: return@launch
                        val after = e.position() - pos2
                        if (kotlin.math.abs(after) < 400) seekLatency = seekLatency - after / 2
                    }
                }
            }
            errs.clear()
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                android.util.Log.w("VibesLobby", "follow tick failed", t)
                delay(250)
            }
        }
    }
}
