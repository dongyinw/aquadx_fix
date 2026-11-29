package icu.samnyan.aqua.net.games

import ext.JSON
import ext.logger
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlin.concurrent.thread

object MusicMeta {
    /** Where the refreshed copy is kept. data/ is the directory that is mounted as a volume. */
    fun localFile(game: String) = File("data/meta/$game/music.json")

    fun parse(text: String): Map<Int, GenericMusicMeta> =
        JSON.decodeFromString<Map<String, GenericMusicMeta>>(text).mapKeys { it.key.toInt() }

    /**
     * A download is only taken when it is non-empty and not much smaller than what is loaded now, so an error page
     * or a truncated file cannot wipe the song list.
     */
    fun acceptable(current: Map<Int, GenericMusicMeta>, incoming: Map<Int, GenericMusicMeta>) =
        incoming.isNotEmpty() && incoming.size * 2 >= current.size
}

/**
 * Downloads the music metadata of every game once a day (04:00 Asia/Shanghai by default) and shortly after start,
 * so new songs show up without rebuilding the image. Without this the list is the one packed in at build time.
 * A failed download is only logged and the current list stays.
 *
 * The download host is game.music-meta.host, or VITE_DATA_HOST, which docker-compose.yml passes in from AquaNet/.env
 * so the data host only has to be written there.
 */
@Service
class MusicMetaUpdater(
    private val games: ObjectProvider<GameApiController<*>>,
    @Value("\${game.music-meta.enabled:true}") private val enabled: Boolean,
    @Value("\${game.music-meta.host:\${VITE_DATA_HOST:http://asset.maimaidx.top}}") host: String,
) {
    private val log = logger()
    /** game.music-meta.host, else VITE_DATA_HOST (the data host of AquaNet/.env), else the public asset host. */
    private val host = host.trimEnd('/')
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL).build()

    @Scheduled(cron = "\${game.music-meta.cron:0 0 4 * * *}", zone = "\${game.music-meta.zone:Asia/Shanghai}")
    fun scheduled() { if (enabled) updateAll() }

    @EventListener(ApplicationReadyEvent::class)
    fun onStart() { if (enabled) thread(name = "music-meta-update") { updateAll() } }

    @Synchronized
    fun updateAll() = games.orderedStream().forEach { game ->
        try { update(game) } catch (e: Exception) { log.warn("Music metadata update of ${game.name} failed: $e") }
    }

    private fun update(game: GameApiController<*>) {
        val req = HttpRequest.newBuilder(URI.create("$host/d/${game.name}/00/all-music.json"))
            .timeout(Duration.ofSeconds(60)).GET().build()
        val resp = client.send(req, HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() != 200) return log.info("Music metadata of ${game.name}: HTTP ${resp.statusCode()}, keeping the current one")

        val next = MusicMeta.parse(resp.body())
        if (!MusicMeta.acceptable(game.musicMapping, next)) return log.warn("Music metadata of ${game.name} looks wrong (${next.size} songs, have ${game.musicMapping.size}), ignored")
        if (next == game.musicMapping) return

        val file = MusicMeta.localFile(game.name)
        file.parentFile.mkdirs()
        val tmp = File(file.path + ".tmp").also { it.writeText(resp.body()) }
        tmp.renameTo(file)
        val added = next.keys.count { it !in game.musicMapping }
        game.replaceMusicMapping(next)
        log.info("Music metadata of ${game.name} updated: ${next.size} songs, $added new")
    }
}
