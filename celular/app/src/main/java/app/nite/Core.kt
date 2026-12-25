package app.nite

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class Kind { MOVIE, SERIES, LIVE }

data class Item(
    val kind: Kind, val id: String, val name: String, val cover: String = "", val cat: String = "", val ext: String = "",
    val url: String = "", val added: Long = 0, val art: String = "", val plot: String = "", val genre: String = "", val tmdb: Int = 0,
) {
    val key get() = "$kind:$id"
    /** Nome sem o ano entre parênteses, que aparece à parte. */
    val title get() = name.replace(YEAR_TAIL, "").trim().ifEmpty { name }
    val year get() = YEAR_TAIL.find(name)?.groupValues?.get(1).orEmpty()
}
private val YEAR_TAIL = Regex("""\s*[(\[-]\s*((?:19|20)\d\d)\s*[)\]]?\s*$""")

data class Category(val id: String, val name: String)
data class Episode(val id: String, val season: Int, val num: Int, val title: String, val url: String, val image: String = "", val plot: String = "", val seconds: Int = 0, val ext: String = "")
data class Channel(val name: String, val logo: String, val cat: String, val versions: List<Item>) { val key get() = "canal:$name" }
data class Progress(val item: Item, val episode: Episode?, val position: Long, val duration: Long)
data class Account(val server: String = "", val user: String = "", val pass: String = "", val m3u: String = "") {
    val id get() = if (m3u.isNotEmpty()) "m3u:$m3u" else "$server|$user"
}
data class Profile(val id: Long, val name: String, val avatar: Int, val kids: Boolean, val photo: String = "")

class Catalog(
    val movies: List<Item> = emptyList(), val series: List<Item> = emptyList(), val channels: List<Channel> = emptyList(),
    val movieCats: List<Category> = emptyList(), val seriesCats: List<Category> = emptyList(), val liveCats: List<Category> = emptyList(),
    val episodes: Map<String, List<Episode>> = emptyMap(),
) {
    private val movieIndex by lazy { index(movies) }
    private val seriesIndex by lazy { index(series) }
    private fun index(l: List<Item>) = HashMap<String, Item>(l.size * 2).apply { l.forEach { putIfAbsent(clean(it.name), it) } }
    fun find(kind: Kind, vararg titles: String?): Item? {
        val m = if (kind == Kind.SERIES) seriesIndex else movieIndex
        return titles.firstNotNullOfOrNull { t -> t?.let(::clean)?.takeIf { it.isNotEmpty() }?.let(m::get) }
    }
    val empty get() = movies.isEmpty() && series.isEmpty() && channels.isEmpty()
}

private val BRACKETS = Regex("""\[.*?]|\(.*?\)""")
private val TAGS = Regex("""\b(4k|uhd|fhd|hd|sd|dublado|legendado|dub|leg)\b""")
private val SYMBOLS = Regex("""[^\p{L}\p{N}]+""")
fun clean(s: String) = plain(s).replace(BRACKETS, " ").replace(TAGS, " ").replace(SYMBOLS, " ").trim()
private val MARKS = Regex("""\p{Mn}+""")
/** Minúsculas e sem acento, para "acao" achar "Ação". */
fun plain(s: String): String {
    val low = s.lowercase()
    return if (low.all { it.code < 128 }) low else java.text.Normalizer.normalize(low, java.text.Normalizer.Form.NFD).replace(MARKS, "")
}

private val ADULT = Regex("""adult|xxx|\+\s*18|18\s*\+""")
private val KIDS = listOf("infantil", "kids", "crianca", "desenho", "animacao", "animation", "cartoon")
fun adultCategory(c: Category) = ADULT.containsMatchIn(plain(c.name))
fun kidsCategory(c: Category) = plain(c.name).let { n -> KIDS.any(n::contains) && !ADULT.containsMatchIn(n) }

// ---------- Rede ----------
class ListError(message: String) : Exception(message)

object Net {
    const val AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/108.0.0.0 Safari/537.36"
    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    suspend fun <T> open(url: String, read: (java.io.InputStream) -> T): T = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).header("User-Agent", AGENT).build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpError(r.code)
            read(r.body.byteStream())
        }
    }
    suspend fun text(url: String) = open(url) { it.reader().readText() }
}
class HttpError(val code: Int) : IOException("HTTP $code")

fun JSONObject.str(name: String): String = if (isNull(name)) "" else optString(name, "").trim()
fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

// ---------- Cofre ----------
/** Senhas e chaves ficam criptografadas com uma chave que não sai do aparelho. */
class Vault(context: Context) {
    private val prefs = context.getSharedPreferences("cofre", Context.MODE_PRIVATE)
    private val memory = HashMap<String, String>()
    private val key: SecretKey? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("nite", null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("nite", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }.getOrNull()

    @Synchronized operator fun get(name: String): String = memory.getOrPut(name) {
        val saved = prefs.getString(name, null) ?: return@getOrPut ""
        runCatching {
            val raw = Base64.decode(saved, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, raw, 0, 12)) }
            String(c.doFinal(raw, 12, raw.size - 12))
        }.getOrDefault("")
    }
    @Synchronized operator fun set(name: String, value: String) {
        memory[name] = value
        if (value.isEmpty()) { prefs.edit().remove(name).apply(); return }
        // Sem o cofre do sistema, o valor vale só até fechar o app.
        runCatching {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key!!) }
            prefs.edit().putString(name, Base64.encodeToString(c.iv + c.doFinal(value.toByteArray()), Base64.NO_WRAP)).apply()
        }
    }
}

/** Cópia local da lista, para abrir na hora da próxima vez. Também fica criptografada. */
class Cache(private val folder: java.io.File, private val vault: Vault) {
    /** As partes da lista baixam ao mesmo tempo: sem a trava, cada uma criaria a sua chave e só a última cópia seria legível. */
    private fun secret(): String = synchronized(LOCK) {
        vault["copia"].ifEmpty { ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }.also { vault["copia"] = it } }
    }
    private companion object { val LOCK = Any(); val MARK = "NITE-LISTA-1\n".toByteArray() }
    /** A cópia começa com uma marca: se ela não sai igual, o arquivo está estragado ou é de outra chave. */
    private fun open(f: java.io.File, name: String): java.io.InputStream? {
        val s = javax.crypto.CipherInputStream(f.inputStream().buffered(65536), cipher(Cipher.DECRYPT_MODE, name))
        for (b in MARK) if (s.read() != b.toInt()) { s.close(); return null }
        return s
    }
    private suspend fun healthy(f: java.io.File, name: String) = withContext(Dispatchers.IO) { f.exists() && open(f, name)?.close() != null }
    fun drop(name: String) { java.io.File(folder, name).delete() }
    private fun cipher(mode: Int, name: String): Cipher {
        val k = secret().chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val iv = java.security.MessageDigest.getInstance("SHA-256").digest(name.toByteArray()).copyOf(16)
        return Cipher.getInstance("AES/CTR/NoPadding").apply { init(mode, javax.crypto.spec.SecretKeySpec(k, "AES"), javax.crypto.spec.IvParameterSpec(iv)) }
    }
    val age get() = System.currentTimeMillis() - (folder.listFiles()?.minOfOrNull { it.lastModified() } ?: 0)
    fun clear() { folder.deleteRecursively() }
    suspend fun <T> read(name: String, url: String, fresh: Boolean, use: (java.io.InputStream) -> T): T {
        val f = java.io.File(folder, name)
        val good = healthy(f, name)
        if (fresh || !good) try {
            Net.open(url) { input ->
                folder.mkdirs(); val part = java.io.File(folder, "$name.parte")
                javax.crypto.CipherOutputStream(part.outputStream().buffered(), cipher(Cipher.ENCRYPT_MODE, name)).use { it.write(MARK); input.copyTo(it, 65536) }
                part.renameTo(f)
            }
        } catch (e: IOException) { if (!good) throw e } // sem internet, vale a cópia de antes
        return withContext(Dispatchers.IO) { (open(f, name) ?: throw IOException("cópia estragada")).use(use) }
    }
}

// ---------- O que cada perfil guarda ----------
/** O endereço do vídeo leva usuário e senha dentro, por isso não é guardado: é remontado na hora de tocar. */
fun Item.json(): JSONObject = JSONObject().put("k", kind.name).put("i", id).put("n", name).put("c", cover).put("g", cat).put("e", ext).put("a", art).put("p", plot).put("r", genre).put("t", tmdb)
fun itemOf(o: JSONObject) = Item(Kind.valueOf(o.getString("k")), o.str("i"), o.str("n"), o.str("c"), o.str("g"), o.str("e"), "", 0, o.str("a"), o.str("p"), o.str("r"), o.optInt("t"))
fun Episode.json(): JSONObject = JSONObject().put("i", id).put("s", season).put("n", num).put("t", title).put("e", ext).put("m", image).put("d", seconds)
fun episodeOf(o: JSONObject) = Episode(o.str("i"), o.optInt("s"), o.optInt("n"), o.str("t"), "", o.str("m"), "", o.optInt("d"), o.str("e"))

class Store(context: Context) {
    val prefs = context.getSharedPreferences("nite", Context.MODE_PRIVATE)
    fun flag(name: String, default: Boolean) = prefs.getBoolean(name, default)
    fun flag(name: String, default: Boolean, value: Boolean) = prefs.edit().putBoolean(name, value).apply()
    fun list(name: String): List<JSONObject> = runCatching { JSONArray(prefs.getString(name, "[]")).objects() }.getOrDefault(emptyList())
    fun list(name: String, values: List<JSONObject>) = prefs.edit().putString(name, JSONArray(values).toString()).apply()
    fun profiles(account: String) = list("perfis:$account").map { Profile(it.getLong("id"), it.str("nome"), it.optInt("avatar"), it.optBoolean("infantil"), it.str("foto")) }
    fun profiles(account: String, l: List<Profile>) = list("perfis:$account", l.map { JSONObject().put("id", it.id).put("nome", it.name).put("avatar", it.avatar).put("infantil", it.kids).put("foto", it.photo) })
}
