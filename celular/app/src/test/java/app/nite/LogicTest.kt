package app.nite

import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class LogicTest {
    private val m3u = """
#EXTM3U
#EXTINF:-1 tvg-logo="http://x/l.png" group-title="Canais | Filmes, Séries",Cine Mais FHD
http://s.com:80/u/p/11.ts
#EXTINF:-1 group-title="Canais",Cine Mais HD
http://s.com:80/u/p/12
#EXTINF:-1 group-title="Filmes",Duna: Parte Dois (2024)
http://s.com/movie/u/p/2.mp4
#EXTINF:-1 group-title="Séries",A Casa S01E02 A volta
http://s.com/series/u/p/4.mkv
#EXTINF:-1 group-title="Séries",A Casa S01 E01
http://s.com/series/u/p/3.mkv
""".trim()

    @Test fun listaM3u() {
        val c = parseM3u(m3u.reader().buffered())
        assertEquals(1, c.channels.size); assertEquals("Cine Mais", c.channels[0].name); assertEquals(listOf("FHD", "HD"), c.channels[0].versions.mapIndexed { i, v -> quality(v, i) })
        assertEquals("http://s.com:80/live/u/p/11.m3u8", c.channels[0].versions[0].url)
        assertEquals("Duna: Parte Dois", c.movies.single().title); assertEquals("2024", c.movies.single().year)
        val eps = c.episodes.getValue(c.series.single().id); assertEquals(listOf(1, 2), eps.map { it.num }); assertEquals("A volta", eps[1].title); assertEquals("Episódio 1", eps[0].title)
        assertEquals("Canais | Filmes, Séries", c.liveCats[0].name)
        assertNotNull(c.find(Kind.MOVIE, "Duna - Parte dois"))
    }
    @Test fun naoEhLista() { assertThrows(ListError::class.java) { parseM3u("<html>".reader().buffered()) } }
    @Test fun titulosQueSaoAno() {
        assertEquals("1917", Item(Kind.MOVIE, "1", "1917").title); assertEquals("Blade Runner 2049", Item(Kind.MOVIE, "1", "Blade Runner 2049").title); assertEquals("1917", Item(Kind.MOVIE, "1", "1917 (2019)").title)
    }
    @Test fun linkDaLista() {
        assertEquals(Account("http://s.com:8080", "ana", "1 2"), accountFromLink(" http://s.com:8080/get.php?username=ana&password=1%202&type=m3u_plus "))
        assertNull(accountFromLink("http://site.com/lista.m3u")); assertEquals("http://s.com:80", serverOf("s.com:80/")); assertEquals("https://s.com", serverOf("https://s.com/player_api.php?x=1"))
    }
    @Test fun legenda() {
        val c = parseSrt("\uFEFF1\r\n00:00:01,500 --> 00:00:03,000\r\n<i>Oi</i>\r\ntudo bem?\r\n\r\n2\r\n01:00:00.5 --> 01:00:02,000\r\nFim\r\n")
        assertEquals(listOf(Cue(1500, 3000, "Oi\ntudo bem?"), Cue(3600500, 3602000, "Fim")), c)
    }
    @Test fun arquivoDeLegenda() {
        val ctx = RuntimeEnvironment.getApplication(); val s = Subs(Vault(ctx), File(ctx.cacheDir, "arq")); val srt = "1\n00:00:01,000 --> 00:00:02,000\nCoração, não!\n"; val want = listOf(Cue(1000, 2000, "Coração, não!"))
        listOf(srt.toByteArray(), srt.toByteArray(charset("windows-1252")), "\uFEFF$srt".toByteArray(Charsets.UTF_16LE), "WEBVTT\n\n00:01.000 --> 00:02.000\nCoração, não!\n".toByteArray(),
            java.io.ByteArrayOutputStream().also { o -> java.util.zip.ZipOutputStream(o).use { z -> z.putNextEntry(java.util.zip.ZipEntry("leia.txt")); z.write(1); z.putNextEntry(java.util.zip.ZipEntry("Filme.SRT")); z.write(srt.toByteArray()) } }.toByteArray()
        ).forEach { val (id, c) = s.import(it); assertTrue(id < 0); assertEquals(want, c); assertEquals(want, s.saved(id)) }
        assertThrows(SubsError::class.java) { s.import(byteArrayOf(1, 2, 3)) }
    }
    @Test fun categorias() { assertTrue(kidsCategory(Category("", "Animação"))); assertFalse(kidsCategory(Category("", "Desenho +18"))); assertTrue(adultCategory(Category("", "ADULTOS"))) }
    @Test fun canalAoVivoTentaTs() { assertEquals("http://a/live/u/p/1.ts", attempts("http://a/live/u/p/1.m3u8", true)[1].first); assertEquals(1, attempts("http://a/1.mp4", false).size) }

    @Test fun contaXtream() = runBlocking {
        val server = MockWebServer().apply { dispatcher = FakeServer(); start() }; val base = server.url("/").toString().trimEnd('/')
        val x = Xtream(Account(base, "u", "p")); x.check(); val c = x.load()
        assertEquals(12, c.movies.size); assertTrue(c.channels.size in 4..6)
        val eps = x.episodes(c.series[0]); assertEquals(listOf(1, 2, 3), eps.filter { it.season == 1 }.map { it.num })
        assertTrue(runCatching { Xtream(Account(base, "u", "errada")).check() }.exceptionOrNull()!!.message!!.contains("não conferem"))
        assertTrue(runCatching { Xtream(Account("http://127.0.0.1:1", "u", "p")).check() }.exceptionOrNull()!!.message!!.contains("endereço"))
        server.close()
    }
    @Test fun copiaLocalNaoMostraSenha() = runBlocking {
        val server = MockWebServer().apply { dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = MockResponse(body = m3u) }; start() }
        val ctx = RuntimeEnvironment.getApplication(); val dir = File(ctx.cacheDir, "t"); val cache = Cache(dir, Vault(ctx)); val url = server.url("/lista.m3u").toString()
        assertEquals(1, loadM3u(url, cache).movies.size); assertFalse(String(File(dir, "lista").readBytes(), Charsets.ISO_8859_1).contains("s.com"))
        server.close(); assertEquals(1, loadM3u(url, cache, false).movies.size); assertEquals("sem internet, vale a cópia", 1, loadM3u(url, cache, true).movies.size)
        val saved = Item(Kind.MOVIE, "1", "a", url = "http://s.com/movie/u/senha/1.mp4").json().toString(); assertFalse(saved.contains("senha"))
    }
    @Test fun listaGiganteERepetida() {
        val text = buildString { append("#EXTM3U\n"); repeat(80_000) { i -> val n = i % 60_000; append("#EXTINF:-1 tvg-logo=\"http://x/$n.png\" group-title=\"Cat ${n % 90}\",Título Número $n (20${10 + n % 15})\nhttp://s.com/movie/u/p/$n.mp4\n") } }
        val t = System.nanoTime(); val c = parseM3u(text.reader().buffered()); val read = (System.nanoTime() - t) / 1_000_000
        assertEquals(60_000, c.movies.size); val t2 = System.nanoTime(); assertNotNull(c.find(Kind.MOVIE, "titulo numero 59999")); println("GIGANTE leitura $read ms, indice ${(System.nanoTime() - t2) / 1_000_000} ms"); assertTrue(read < 15_000)
    }
    @Test fun openSubtitles() = runBlocking {
        val fake = FakeServer(); val server = MockWebServer().apply { dispatcher = fake; start() }; val ctx = RuntimeEnvironment.getApplication()
        val s = Subs(Vault(ctx), File(ctx.cacheDir, "l"), server.url("/subs").toString())
        assertTrue(s.save("errada").isNotEmpty()); assertEquals("", s.save("boa"))
        val f = s.search(603, "matrix", null); assertEquals("pt-br", f[0].lang); assertEquals(1, s.download(f[0].id).size); assertNotNull(s.saved(f[0].id))
        assertTrue(fake.agents.all { it.startsWith("Nite v") }); server.close()
    }

    /** As seis partes da lista baixam juntas: nenhuma pode sumir, nem na primeira vez, nem com a cópia estragada. */
    @Test fun aListaNuncaAbrePelaMetade() = runBlocking {
        val server = MockWebServer(); server.dispatcher = FakeServer(); server.start(); val base = server.url("/").toString().trimEnd('/')
        fun whole(c: Catalog, at: String) = assertEquals(at, listOf(12, 4, 5, 3, 1, 2), listOf(c.movies.size, c.series.size, c.channels.size, c.movieCats.size, c.seriesCats.size, c.liveCats.size))
        val ctx = RuntimeEnvironment.getApplication()
        repeat(25) { n ->
            ctx.getSharedPreferences("cofre", 0).edit().clear().commit(); val dir = File(ctx.cacheDir, "lista$n"); val x = Xtream(Account(base, "u", "p"), Cache(dir, Vault(ctx)))
            whole(x.load(), "primeira vez $n"); whole(x.load(false), "da cópia $n")
            File(dir, "get_series").writeBytes(ByteArray(500) { (it * 7).toByte() }); whole(x.load(false), "cópia estragada $n")
        }
        server.close()
    }
}
