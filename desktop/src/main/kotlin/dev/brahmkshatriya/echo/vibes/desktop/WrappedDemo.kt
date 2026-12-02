package dev.brahmkshatriya.echo.vibes.desktop

import dev.brahmkshatriya.echo.vibes.VibesGraph
import dev.brahmkshatriya.echo.vibes.backend.SongRef
import dev.brahmkshatriya.echo.vibes.music.ArtistStat
import dev.brahmkshatriya.echo.vibes.music.GenreStat
import dev.brahmkshatriya.echo.vibes.music.MonthStat
import dev.brahmkshatriya.echo.vibes.music.PlaylistStat
import dev.brahmkshatriya.echo.vibes.music.SongStat
import dev.brahmkshatriya.echo.vibes.music.WrappedData
import dev.brahmkshatriya.echo.vibes.music.WrappedGlobal
import dev.brahmkshatriya.echo.vibes.music.WrappedSchedule
import java.time.DayOfWeek
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/**
 * UI tests only (env VIBES_WRAPPED_DEMO, commit message with [wrapped]): the CI test account has no
 * listening history, so the screenshots of Vibes Wrapped use a believable demo year made of real
 * Deezer songs. Nothing is written anywhere: it lives only in that test window.
 */
object WrappedDemo {
    suspend fun data(): WrappedData {
        val dz = VibesGraph.deezer
        val names = listOf("Sfera Ebbasta", "Shiva", "Geolier", "Lazza", "Anna Pepe", "Tedua", "Daft Punk", "Eminem", "Kid Yugi", "Rondo")
        val tracks = names.flatMap { n -> runCatching { dz.search(n, 3) }.getOrDefault(emptyList()) }.distinctBy { it.id }
        val songs: List<SongRef> = tracks.map { it.toSongRef() }
        val start = WrappedSchedule.startOf(1)
        val day = 86_400_000L
        val top = songs.mapIndexed { i, s ->
            val plays = (64 - i * 3).coerceAtLeast(2)
            SongStat(s, plays, plays * 170_000L, start + (i + 2) * day, Instant.ofEpochMilli(start + (i * 9 + 20) * day).atZone(ZoneId.systemDefault()).toLocalDate(), (9 - i).coerceAtLeast(1))
        }
        val artists = names.take(8).mapIndexed { i, n ->
            ArtistStat(n, (3200L - i * 330) * 60_000, 900 - i * 90, songs.firstOrNull { it.artist.contains(n) },
                runCatching { dz.searchArtists(n, 1).firstOrNull()?.picture }.getOrNull())
        }
        val hours = List(24) { h -> ((if (h in 17..23) 900 else if (h in 8..12) 400 else 60) + h * 13).toLong() * 60_000 }
        val m0 = YearMonth.from(Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()))
        val months = (0 until 12).map { i -> MonthStat(m0.plusMonths(i.toLong()), ((1100 + 700 * kotlin.math.sin(i / 1.7)).toLong()) * 60_000, songs.getOrNull(i % songs.size.coerceAtLeast(1))) }
        val genres = listOf("Rap/Hip Hop" to 9200L, "Pop" to 4100L, "Dance" to 2600L, "Elettronica" to 1500L, "R&B" to 800L)
            .mapIndexed { i, (g, m) -> GenreStat(g, m * 60_000, songs.getOrNull(i * 3)) }
        val friend = VibesGraph.social.friends.value.firstOrNull()
        return WrappedData(
            edition = 1, year = WrappedSchedule.yearOf(1), preview = true, from = start, to = System.currentTimeMillis(),
            me = VibesGraph.social.me.value,
            minutes = 18_240, plays = 5_412, distinctSongs = 1_204, distinctArtists = 386, activeDays = 241, longestStreak = 37,
            first = top.getOrNull(5), firstAt = start + 3 * 3_600_000L,
            topSongs = top, topArtists = artists, hours = hours, hourSongs = List(24) { songs.getOrNull(it % songs.size.coerceAtLeast(1)) },
            busiestWeekday = DayOfWeek.SATURDAY, months = months, genres = genres,
            topPlaylist = PlaylistStat("trap/drill", songs.firstOrNull()?.cover, 1_700 * 60_000L, 410),
            global = WrappedGlobal(
                listeners = 10, totalMinutes = 48_936, myMinutesRank = 2, firstListenerRank = 4, users = 10,
                artistRanks = mapOf(names[0] to (1 to 6)), friend = friend,
                friendShared = listOf("Sfera Ebbasta", "Shiva", "Geolier"), friendSharedArtists = 14, friendSharedSongs = 37,
            ),
        )
    }
}
