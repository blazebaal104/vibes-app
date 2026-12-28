package dev.brahmkshatriya.echo.vibes.backend

import dev.brahmkshatriya.echo.common.models.Album
import dev.brahmkshatriya.echo.common.models.Artist
import dev.brahmkshatriya.echo.common.models.ImageHolder
import dev.brahmkshatriya.echo.common.models.ImageHolder.Companion.toImageHolder
import dev.brahmkshatriya.echo.common.models.Track
import dev.brahmkshatriya.echo.history.db.toSlimKeepingRoutingKeys
import dev.brahmkshatriya.echo.utils.Serializer.toData
import dev.brahmkshatriya.echo.utils.Serializer.toJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * A song as Vibes stores and sends it: display fields for any device, plus the slim engine Track
 * (as JSON) so a tap on another phone can play it through the same extension.
 */
@Serializable
data class SongRef(
    val ext: String,
    val id: String,
    val title: String,
    val artist: String,
    val cover: String? = null,
    val album: String? = null,
    val duration: Long? = null,
    val data: String? = null,
) {
    fun toTrack(): Track = data?.toData<Track>()?.getOrNull() ?: Track(
        id = id,
        title = title,
        cover = cover?.toImageHolder(),
        artists = artist.split(", ").filter { it.isNotBlank() }.map { Artist(it, it) },
        album = album?.let { Album(it, it) },
        duration = duration,
    )

    val key get() = "$ext:$id"

    companion object {
        fun ImageHolder?.url(): String? = (this as? ImageHolder.NetworkRequestImageHolder)?.request?.url

        fun from(ext: String, t: Track) = SongRef(
            ext = ext,
            id = t.id,
            title = t.title,
            artist = t.artists.joinToString(", ") { it.name },
            cover = (t.cover ?: t.album?.cover).url(),
            album = t.album?.title,
            duration = t.duration,
            data = runCatching { t.toSlimKeepingRoutingKeys().toJson() }.getOrNull(),
        )
    }
}

@Serializable
data class Profile(
    val id: String,
    val username: String,
    @SerialName("display_name") val displayName: String = "",
    val bio: String = "",
    @SerialName("avatar_color") val avatarColor: String = "#B84DFF",
    @SerialName("avatar_emoji") val avatarEmoji: String = "🎧",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    /** Profile background photo (shown blurred behind the profile, to everyone). */
    @SerialName("banner_url") val bannerUrl: String? = null,
    @SerialName("invite_code") val inviteCode: String = "",
    val top4: List<SongRef> = emptyList(),
    @SerialName("now_playing") val nowPlaying: SongRef? = null,
    @SerialName("last_seen") val lastSeen: String? = null,
    @SerialName("fav_artist") val favArtist: FavArtist? = null,
    @SerialName("fav_song") val favSong: SongRef? = null,
    @SerialName("fav_playlist") val favPlaylist: FavPlaylist? = null,
    @SerialName("stats_week") val statsWeek: WeekSummary? = null,
    val records: Records? = null,
    val privacy: Privacy = Privacy(),
    val live: LiveListen? = null,
    /** Set by an admin: the account can't post and can't log in. */
    val banned: Boolean = false,
    @SerialName("ban_reason") val banReason: String? = null,
) {
    val name get() = displayName.ifBlank { username }

    /** What they're listening to right now, if it's fresh (paused for over 2 minutes = gone). */
    val liveNow: LiveListen? get() = live?.takeIf { it.isFresh }
}

/** Real-time playback state published by the player service. */
@Serializable
data class LiveListen(
    val song: SongRef,
    val playing: Boolean,
    val position: Long,
    val duration: Long = 0,
    /** Epoch ms when [position] was measured. */
    val at: Long,
    val ctx: String? = null,
    val ctxId: String? = null,
    val queue: List<SongRef> = emptyList(),
) {
    val isFresh: Boolean get() {
        val age = System.currentTimeMillis() - at
        return if (playing) age < 75_000 else age < 120_000
    }
    /** Where the song is NOW (extrapolated while playing). */
    fun positionNow(): Long = if (playing) (position + (System.currentTimeMillis() - at)).coerceAtMost(duration.takeIf { it > 0 } ?: Long.MAX_VALUE) else position
}

@Serializable
data class FavArtist(val id: Long = 0, val name: String, val image: String? = null)

/** A playlist pinned on the profile; [sharedId] points at vibes_shared_playlists so anyone can save it. */
@Serializable
data class FavPlaylist(val sharedId: String, val name: String, val cover: String? = null, val count: Int = 0, val emoji: String = "🎵", val color: String = "#B84DFF")

@Serializable
data class RankedArtist(
    val name: String, val image: String? = null, val minutes: Int = 0,
    /** Deezer artist id (or the Vibes user for songs published on Vibes): opens the right page. */
    val id: Long? = null,
    @SerialName("user_id") val userId: String? = null,
)

@Serializable
data class RankedSong(val song: SongRef, val plays: Int = 0, val minutes: Int = 0)

@Serializable
data class RankedName(val name: String, val minutes: Int = 0, val cover: String? = null, val id: String? = null)

/** One week of listening, Monday to Sunday (also what friends see for the current week). */
@Serializable
data class WeekSummary(
    val weekStart: String,               // ISO date of the Monday
    val minutes: Int = 0,
    val plays: Int = 0,
    val artists: List<RankedArtist> = emptyList(),
    val songs: List<RankedSong> = emptyList(),
    val playlists: List<RankedName> = emptyList(),
    val genres: List<RankedName> = emptyList(),
    /** Minutes of the period with a known genre: the genre percentages are shares of this. */
    val genreMinutes: Int = 0,
    val newArtists: Int = 0,
    val activeDays: Int = 0,
    /** Artists heard again (10+ minutes) after more than 45 days without them. */
    val rediscovered: List<RediscoveredArtist> = emptyList(),
)

/** An artist you came back to: [lastHeard] is the ISO date of the last listen before the comeback. */
@Serializable
data class RediscoveredArtist(val artist: RankedArtist, val lastHeard: String, val daysAway: Int = 0)

@Serializable
data class Records(
    val mostPlaysSong: SongRef? = null,
    val mostPlays: Int = 0,
    val mostPlaysWeek: String? = null,
    val mostMinutes: Int = 0,
    val mostMinutesWeek: String? = null,
    val longestStreakDays: Int = 0,
)

@Serializable
data class Privacy(
    val nowPlaying: Boolean = true,
    val weekStats: Boolean = true,
    val records: Boolean = true,
    val favorites: Boolean = true,
    /** Like a private Instagram profile: people send a request, you accept or ignore it. */
    val approveFollowers: Boolean = false,
)

@Serializable
data class Message(
    val id: Long = 0,
    @SerialName("sender_id") val senderId: String,
    @SerialName("receiver_id") val receiverId: String,
    val kind: String = "text",
    val body: String = "",
    val payload: JsonObject? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("delivered_at") val deliveredAt: String? = null,
    @SerialName("read_at") val readAt: String? = null,
) {
    /** Local-only: still being sent (single grey tick). */
    @kotlinx.serialization.Transient
    var pending: Boolean = false
}

@Serializable
data class FriendRequest(
    val id: String,
    @SerialName("from_id") val fromId: String,
    @SerialName("to_id") val toId: String,
    val status: String = "pending",
)

@Serializable
data class SharedPlaylist(
    val id: String = "",
    @SerialName("owner_id") val ownerId: String = "",
    val name: String,
    val tracks: List<SongRef> = emptyList(),
)

@Serializable
data class Lobby(
    val id: String,
    val game: String,
    @SerialName("host_id") val hostId: String,
    @SerialName("guest_id") val guestId: String,
    val status: String,
    val state: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class StoryStyle(
    val top: String = "#B84DFF",
    val bottom: String = "#120A1F",
    val preview: String? = null,
    /** Deezer track id: previews expire, so viewers fetch a fresh one from this. */
    val dz: Long? = null,
    /** Which part of the 30 s preview plays (ms) and how loud. */
    val songStartMs: Long = 0,
    val songVolume: Float = 1f,
    val bpm: Float = 0f,
    /**
     * Where the story starts in the FULL song (ms), chosen anywhere in the track. Null = older story
     * (only [songStartMs] in the preview). Kept apart from [songStartMs] so older app versions still
     * play the preview from its start instead of seeking past its end.
     */
    val fullStartMs: Long? = null,
    /** How long the chosen part lasts before it loops (ms). */
    val songLengthMs: Long = 15_000,
    /** Synced lyric lines of the chosen part (song time, ms); empty = lyrics off. */
    val lyrics: List<StoryLyric> = emptyList(),
    /** karaoke | pop | typewriter | fade | bounce | glow */
    val lyricsAnim: String = "karaoke",
    val lyricsColor: String = "#FFFFFF",
    /** Vertical position of the lyrics, 0..1 of the screen. */
    val lyricsY: Float = 0.32f,
)

/** One line of the lyrics shown on a story. */
@Serializable
data class StoryLyric(val text: String, val start: Long, val end: Long)

/** Text placed on a story slide. x/y are 0..1 of the screen; size in sp. */
@Serializable
data class StoryText(
    val text: String,
    val x: Float = 0.5f,
    val y: Float = 0.4f,
    val size: Float = 30f,
    val color: String = "#FFFFFF",
    val bg: Boolean = false,
    /** none | pop | typewriter | fade | bounce | wave | glow */
    val anim: String = "pop",
)

/** One photo or video of a story, with the editor settings. */
@Serializable
data class StoryMedia(
    val type: String,                 // image | video
    val url: String,
    /** How long the slide stays (photos) / trimmed length (videos), ms. */
    val durationMs: Long = 5000,
    val trimStartMs: Long = 0,
    val volume: Float = 1f,          // video's own sound
    val zoom: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val texts: List<StoryText> = emptyList(),
)

@Serializable
data class Story(
    val id: String = "",
    @SerialName("user_id") val userId: String = "",
    val song: SongRef,
    val caption: String = "",
    val style: StoryStyle = StoryStyle(),
    val media: List<StoryMedia> = emptyList(),
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
)

/** All active stories of one person, in order, plus whether I've seen them all. */
data class StoryGroup(val user: Profile, val stories: List<Story>, val seen: Set<String>) {
    val allSeen get() = stories.all { it.id in seen }
}

/** A song published by a Vibes user (their own music). */
@Serializable
data class Upload(
    val id: String = "",
    @SerialName("user_id") val userId: String = "",
    val title: String,
    val artist: String = "",
    val album: String? = null,
    @SerialName("album_id") val albumId: String? = null,
    @SerialName("track_no") val trackNo: Int = 1,
    val cover: String? = null,
    val url: String,
    @SerialName("duration_ms") val durationMs: Long = 0,
    val genre: String = "",
    val plays: Int = 0,
    val description: String = "",
    val tags: List<String> = emptyList(),
    val visibility: String = "public",
    val explicit: Boolean = false,
    val likes: Int = 0,
    val saves: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
)

/** An album/EP published on Vibes: an ordered list of published songs (new files and/or singles). */
@Serializable
data class VibesAlbum(
    val id: String = "",
    @SerialName("user_id") val userId: String = "",
    val title: String,
    val artist: String = "",
    val cover: String? = null,
    val genre: String = "",
    val description: String = "",
    val tracks: List<String> = emptyList(),
    val visibility: String = "public",
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class StudioDay(val day: String, val plays: Int = 0)

@Serializable
data class StudioTrackStats(val period: Int = 0, val listeners: Int = 0)

/** What the creator sees in Studio > Statistiche (computed on the server from real plays). */
@Serializable
data class StudioStats(
    val daily: List<StudioDay> = emptyList(),
    val listeners: Int = 0,
    @SerialName("listeners_period") val listenersPeriod: Int = 0,
    @SerialName("plays_period") val playsPeriod: Int = 0,
    val minutes: Long = 0,
    @SerialName("per_track") val perTrack: Map<String, StudioTrackStats> = emptyMap(),
)

/** A loop / one-shot shared in the sample library. */
@Serializable
data class Sample(
    val id: String = "",
    @SerialName("user_id") val userId: String = "",
    val name: String,
    val kind: String = "loop",
    val genre: String = "",
    val bpm: Int? = null,
    @SerialName("musical_key") val key: String? = null,
    val tags: List<String> = emptyList(),
    val url: String,
    @SerialName("duration_ms") val durationMs: Long = 0,
    val downloads: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
)


/** One profile that listened to a song YOU published, and how many times (vibes_track_listeners). */
@Serializable
data class TrackListener(
    @SerialName("user_id") val userId: String,
    val username: String = "",
    @SerialName("display_name") val displayName: String = "",
    @SerialName("avatar_color") val avatarColor: String = "#B84DFF",
    @SerialName("avatar_emoji") val avatarEmoji: String = "🎧",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    val plays: Long = 0,
    val minutes: Long = 0,
    /** Epoch millis of their most recent listen. */
    @SerialName("last_at") val lastAt: Long = 0,
) {
    val name get() = displayName.ifBlank { username }
    fun profile() = Profile(userId, username, displayName, avatarColor = avatarColor,
        avatarEmoji = avatarEmoji, avatarUrl = avatarUrl)
}

/** Someone liked or saved one of your published songs. */
@Serializable
data class UploadActivity(
    val kind: String, // "like" | "save"
    @SerialName("user_id") val userId: String,
    @SerialName("upload_id") val uploadId: String,
    val title: String = "",
    val cover: String? = null,
    @SerialName("created_at") val createdAt: String = "",
)
