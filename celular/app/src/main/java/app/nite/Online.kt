package app.nite

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.Locale

// ---------- TMDB ----------
data class Person(val name: String, val role: String, val photo: String)
data class Details(
    val tmdb: Int = 0, val backdrop: String = "", val poster: String = "", val logo: String = "", val plot: String = "", val meta: List<String> = emptyList(),
    val cast: List<Person> = emptyList(), val similar: List<Item> = emptyList(), val trailer: String = "",
)

class Tmdb(private val vault: Vault, var base: String = "https://api.themoviedb.org/3") {
    var images = "https://image.tmdb.org/t/p"
    val key get() = vault["tmdb"]
    private val stills = HashMap<Int, Map<Int, Triple<String, String, String>>>()

    /** Aceita a chave de 32 letras ou o token longo, que traz a chave dentro. */
    fun read(text: String): String {
        val t = text.trim()
        if (Regex("(?i)[0-9a-f]{32}").matches(t)) return t.lowercase()
        return runCatching { JSONObject(String(android.util.Base64.decode(t.split('.')[1], android.util.Base64.URL_SAFE))).str("aud") }.getOrDefault("").takeIf { Regex("(?i)[0-9a-f]{32}").matches(it) }.orEmpty()
    }
    /** Devolve a mensagem de erro, ou vazio quando deu certo. */
    suspend fun save(text: String): String {
        val k = read(text).ifEmpty { return "Esta chave parece incompleta. Ela tem 32 letras e números." }
        try { Net.text("$base/authentication?api_key=$k") } catch (e: CancellationException) { throw e } catch (e: HttpError) {
            return if (e.code == 401) "O TMDB não aceitou esta chave." else "O TMDB não respondeu direito. Tente de novo."
        } catch (e: Exception) { return "Não consegui falar com o TMDB. Confira a internet." }
        vault["tmdb"] = k; return ""
    }
    suspend fun get(path: String, vararg params: Pair<String, String>): JSONObject? {
        if (key.isEmpty()) return null
        return try { JSONObject(Net.text("$base/$path?api_key=$key&language=pt-BR" + params.joinToString("") { "&${it.first}=${enc(it.second)}" })) }
        catch (e: CancellationException) { throw e } catch (e: Exception) { null }
    }
    fun image(path: String, size: String) = if (path.isEmpty() || path.startsWith("http")) path else "$images/$size$path"

    suspend fun popular(path: String, kind: Kind, c: Catalog): List<Item> = get(path, "region" to "BR")?.optJSONArray("results").objects().mapNotNull { r -> match(r, kind, c) }.distinctBy { it.key }
    private fun match(r: JSONObject, kind: Kind, c: Catalog) = c.find(kind, r.str("title").ifEmpty { r.str("name") }, r.str("original_title").ifEmpty { r.str("original_name") })
        ?.let { it.copy(tmdb = r.optInt("id"), art = image(r.str("backdrop_path"), "w1280").ifEmpty { it.art }, plot = r.str("overview").ifEmpty { it.plot }) }

    suspend fun details(item: Item, c: Catalog): Details? {
        val type = if (item.kind == Kind.SERIES) "tv" else "movie"
        val id = item.tmdb.takeIf { it > 0 } ?: run {
            val q = clean(item.title).ifEmpty { return null }
            val found = get("search/$type", *listOfNotNull("query" to q, item.year.takeIf { it.isNotEmpty() }?.let { (if (type == "tv") "first_air_date_year" else "year") to it }).toTypedArray())?.optJSONArray("results").objects()
            val best = found.map { r -> listOf("title", "name", "original_title", "original_name").maxOf { similarity(q, clean(r.str(it))) } to r.optInt("id") }.maxByOrNull { it.first }
            // Melhor ficar sem ficha do que mostrar a de outro título.
            if (best == null || best.first < .5) return null
            best.second
        }
        val d = get("$type/$id", "append_to_response" to "credits,recommendations,images,videos", "include_image_language" to "pt,en,null", "include_video_language" to "pt,en") ?: return null
        val minutes = d.optInt("runtime"); val seasons = d.optInt("number_of_seasons"); val vote = d.optDouble("vote_average", 0.0)
        val pics = d.optJSONObject("images")
        fun pick(list: String, vararg langs: String?) = pics?.optJSONArray(list).objects().let { l -> langs.firstNotNullOfOrNull { g -> l.firstOrNull { (if (it.isNull("iso_639_1")) null else it.str("iso_639_1")) == g } } }?.str("file_path").orEmpty()
        return Details(
            id, image(d.str("backdrop_path"), "w1280"), image(pick("posters", null).ifEmpty { d.str("poster_path") }, "w780"),
            pick("logos", "pt", "en").takeUnless { it.endsWith(".svg") }?.let { image(it, "w500") }.orEmpty(), d.str("overview"),
            listOfNotNull(
                (d.str("release_date").ifEmpty { d.str("first_air_date") }).take(4).ifEmpty { null },
                when { seasons == 1 -> "1 temporada"; seasons > 1 -> "$seasons temporadas"; minutes >= 60 -> "${minutes / 60}h${(minutes % 60).toString().padStart(2, '0')}"; minutes > 0 -> "$minutes min"; else -> null },
                d.optJSONArray("genres").objects().firstOrNull()?.str("name")?.lowercase(), if (vote > 0) "${(vote * 10).toInt()}% gostaram" else null),
            d.optJSONObject("credits")?.optJSONArray("cast").objects().take(14).map { Person(it.str("name"), it.str("character"), image(it.str("profile_path"), "w185")) },
            d.optJSONObject("recommendations")?.optJSONArray("results").objects().mapNotNull { match(it, item.kind, c) }.distinctBy { it.key }.take(12),
            d.optJSONObject("videos")?.optJSONArray("results").objects().firstOrNull { it.str("site") == "YouTube" && it.str("type") == "Trailer" }?.str("key").orEmpty())
    }
    /** Nome, sinopse e imagem de cada episódio da temporada. */
    /** Rostos do elenco, com o nome do personagem. Animação fica de fora: lá a foto é de quem dubla. */
    private val faceCache = java.util.concurrent.ConcurrentHashMap<String, Faces>()
    suspend fun faces(ref: String): Faces? = faceCache[ref] ?: run {
        val credits = if (ref.startsWith("tv")) "aggregate_credits" else "credits"; val d = get(ref, "append_to_response" to credits) ?: return null
        if (d.optJSONArray("genres").objects().any { it.optInt("id") == 16 }) return null
        val people = d.optJSONObject(credits)?.optJSONArray("cast").objects().filter { it.str("profile_path").isNotEmpty() }.take(8).map { c ->
            (c.optJSONArray("roles").objects().firstOrNull()?.str("character").orEmpty().ifEmpty { c.str("character") }.ifEmpty { c.str("name") }).split(" / ", " (")[0] to image(c.str("profile_path"), "h632") }
        if (people.isEmpty()) null else Faces(d.str("title").ifEmpty { d.str("name") }, people).also { faceCache[ref] = it }
    }
    suspend fun faceTitles(query: String): List<String> = if (query.isBlank()) FACE_TITLES else get("search/multi", "query" to query)?.optJSONArray("results").objects().filter { it.str("media_type") in setOf("movie", "tv") }.take(5).map { "${it.str("media_type")}/${it.optInt("id")}" }
    suspend fun season(id: Int, season: Int): Map<Int, Triple<String, String, String>> = stills.getOrPut(id * 1000 + season) {
        get("tv/$id/season/$season")?.optJSONArray("episodes").objects().associate { it.optInt("episode_number") to Triple(it.str("name"), it.str("overview"), image(it.str("still_path"), "w300")) }
    }
}
fun similarity(a: String, b: String): Double {
    if (a.isEmpty() || b.isEmpty()) return 0.0
    var row = IntArray(a.length + 1) { it }
    for (j in 1..b.length) { val n = IntArray(a.length + 1); n[0] = j; for (i in 1..a.length) n[i] = minOf(n[i - 1] + 1, row[i] + 1, row[i - 1] + if (a[i - 1] == b[j - 1]) 0 else 1); row = n }
    return 1 - row[a.length].toDouble() / maxOf(a.length, b.length)
}

// ---------- OpenSubtitles ----------
class SubsError(message: String) : Exception(message)
data class SubFile(val id: Long, val lang: String, val release: String, val auto: Boolean)
data class Cue(val from: Long, val to: Long, val text: String)

class Subs(private val vault: Vault, private val folder: File, var base: String = "https://api.opensubtitles.com/api/v1") {
    val ready get() = vault["subs"].isNotEmpty()
    private var token = ""

    private suspend fun call(path: String, body: JSONObject? = null, key: String = vault["subs"], auth: String = ""): JSONObject = withContext(Dispatchers.IO) {
        if (key.isEmpty()) throw SubsError("Falta a chave do OpenSubtitles. Coloque em Configurações.")
        val r = Request.Builder().url(base + path).header("Api-Key", key).header("User-Agent", "Nite v${BuildConfig.VERSION_NAME}").header("Accept", "application/json")
        if (auth.isNotEmpty()) r.header("Authorization", "Bearer $auth")
        if (body != null) r.post(body.toString().toRequestBody("application/json".toMediaType()))
        val res = try { Net.http.newCall(r.build()).execute() } catch (e: java.io.IOException) { throw SubsError("Não consegui falar com o OpenSubtitles. Confira a internet.") }
        res.use {
            val o = runCatching { JSONObject(it.body.string()) }.getOrDefault(JSONObject())
            if (it.isSuccessful) return@use o
            throw SubsError(when (it.code) {
                401, 403 -> if (auth.isNotEmpty() || path == "/login") "Usuário ou senha do OpenSubtitles não conferem." else "O OpenSubtitles não aceitou a chave."
                406 -> "Você já usou os downloads de hoje. Tente de novo amanhã."; 429 -> "Muitos pedidos seguidos. Espere alguns segundos."; else -> "O OpenSubtitles não respondeu direito. Tente de novo."
            })
        }
    }
    private suspend fun login(user: String, pass: String, key: String) = call("/login", JSONObject().put("username", user).put("password", pass), key).str("token").ifEmpty { throw SubsError("Usuário ou senha do OpenSubtitles não conferem.") }

    suspend fun save(keyText: String, user: String = "", pass: String = ""): String = try {
        val key = keyText.trim().ifEmpty { vault["subs"] }
        if (user.isNotBlank()) token = login(user.trim(), pass, key) else call("/subtitles?languages=pt-br&tmdb_id=603", key = key)
        vault["subs"] = key; if (user.isNotBlank()) { vault["subsUser"] = user.trim(); vault["subsPass"] = pass }; ""
    } catch (e: SubsError) { e.message!! }

    suspend fun search(tmdb: Int, title: String, episode: Episode?): List<SubFile> {
        suspend fun run(extra: Map<String, String>): List<SubFile> {
            val p = java.util.TreeMap(extra); p["languages"] = "en,pt-br,pt-pt"
            if (episode != null) { p["episode_number"] = "${episode.num}"; p["season_number"] = "${episode.season}" }
            val all = call("/subtitles?" + p.entries.joinToString("&") { "${it.key}=${enc(it.value).replace("%2C", ",")}" }).optJSONArray("data").objects().mapNotNull { it.optJSONObject("attributes") }
                .filter { it.optJSONArray("files")?.length() == 1 && it.str("language").lowercase() in ORDER }
            val forced = Regex("(?i)for[cç]ad|forced"); val full = all.filterNot { it.optBoolean("foreign_parts_only") || forced.containsMatchIn(it.str("release")) }.ifEmpty { all }
            return full.sortedWith(compareBy<JSONObject> { ORDER.indexOf(it.str("language").lowercase()) }.thenBy { auto(it) }.thenByDescending { it.optBoolean("from_trusted") }.thenByDescending { it.optInt("download_count") })
                .groupBy { it.str("language").lowercase() }.flatMap { (l, v) -> v.take(if (l == "pt-br") 15 else 6) }
                .map { val f = it.getJSONArray("files").getJSONObject(0); SubFile(f.getLong("file_id"), it.str("language").lowercase(), it.str("release").ifEmpty { f.str("file_name") }, auto(it)) }
        }
        val byId = if (tmdb > 0) run(mapOf((if (episode != null) "parent_tmdb_id" else "tmdb_id") to "$tmdb")) else emptyList()
        return byId.ifEmpty { if (title.isBlank()) byId else run(mapOf("query" to title.lowercase(), "type" to if (episode != null) "episode" else "movie")) }
    }
    private fun auto(o: JSONObject) = o.optBoolean("ai_translated") || o.optBoolean("machine_translated")

    /** Guarda um arquivo da própria pessoa (.srt, .vtt ou .zip). O número negativo separa dos baixados. */
    fun import(raw: ByteArray): Pair<Long, List<Cue>> {
        val bytes = if (raw.size > 2 && raw[0] == 'P'.code.toByte() && raw[1] == 'K'.code.toByte()) java.util.zip.ZipInputStream(raw.inputStream()).use { z -> generateSequence { z.nextEntry }.firstOrNull { it.name.matches(Regex("(?i)(?!__MACOSX).*\\.(srt|vtt)")) }?.let { z.readBytes() } } ?: ByteArray(0) else raw
        val text = decode(bytes); val cues = parseSrt(text)
        if (cues.isEmpty()) throw SubsError("Este arquivo não parece uma legenda. Use .srt, .vtt ou .zip.")
        val id = -1 - (java.nio.ByteBuffer.wrap(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)).long and Long.MAX_VALUE).coerceAtMost(Long.MAX_VALUE - 1)
        folder.mkdirs(); File(folder, "$id.srt").writeText(text); return id to cues
    }
    fun saved(id: Long): List<Cue>? = File(folder, "$id.srt").takeIf { it.exists() }?.let { parseSrt(it.readText()) }
    suspend fun download(id: Long): List<Cue> = withContext(Dispatchers.IO) {
        saved(id)?.let { return@withContext it }
        val body = JSONObject().put("file_id", id).put("sub_format", "srt"); val user = vault["subsUser"]
        if (user.isNotEmpty() && token.isEmpty()) token = login(user, vault["subsPass"], vault["subs"])
        val d = try { call("/download", body, auth = token) } catch (e: SubsError) {
            if (user.isEmpty() || !e.message!!.startsWith("Usuário")) throw e
            token = login(user, vault["subsPass"], vault["subs"]); call("/download", body, auth = token)
        }
        val text = try { Net.text(d.str("link")) } catch (e: java.io.IOException) { throw SubsError("A legenda não baixou. Tente de novo.") }
        folder.mkdirs(); File(folder, "$id.srt").writeText(text); parseSrt(text)
    }
    companion object { private val ORDER = listOf("pt-br", "pt-pt", "en") }
}
/** Muita legenda brasileira antiga não é UTF-8; sem isto os acentos viram símbolos. */
fun decode(b: ByteArray): String = when {
    b.size > 1 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(b, Charsets.UTF_16LE); b.size > 1 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, Charsets.UTF_16BE)
    else -> runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(b)).toString() }.getOrElse { String(b, charset("windows-1252")) }
}
private val SRT_TIME = Regex("""(?:(\d+):)?(\d+):(\d\d)[,.](\d{1,3})\s*-->\s*(?:(\d+):)?(\d+):(\d\d)[,.](\d{1,3})""")
fun parseSrt(text: String): List<Cue> = text.replace("\uFEFF", "").replace("\r", "").split(Regex("\n\\s*\n")).mapNotNull { block ->
    val lines = block.trim().lines(); val at = lines.indexOfFirst { SRT_TIME.containsMatchIn(it) }; if (at < 0) return@mapNotNull null
    val g = SRT_TIME.find(lines[at])!!.groupValues; fun ms(i: Int) = (g[i].toLongOrNull() ?: 0L) * 3600000 + g[i + 1].toLong() * 60000 + g[i + 2].toLong() * 1000 + g[i + 3].padEnd(3, '0').toLong()
    val body = lines.drop(at + 1).joinToString("\n").replace(Regex("<[^>]*>|\\{\\\\[^}]*\\}"), "").trim()
    if (body.isEmpty()) null else Cue(ms(1), ms(5), body)
}.sortedBy { it.from }

fun clock(ms: Long): String { val s = maxOf(0, ms) / 1000; return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60) }

data class Faces(val title: String, val people: List<Pair<String, String>>)
val FACE_TITLES = listOf("tv/100088", "tv/66732", "tv/1396", "tv/1399", "tv/76479", "tv/119051", "tv/82856", "tv/71446", "tv/60574", "tv/1402", "movie/414906", "movie/475557", "movie/157336", "movie/438631", "movie/293660", "movie/299534", "movie/634649", "movie/603", "movie/245891", "movie/671", "movie/11")
