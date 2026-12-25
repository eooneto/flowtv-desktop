package app.nite

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import coil3.imageDecoderEnabled
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.launch
import mockwebserver3.MockWebServer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Anda pelo app inteiro contra o servidor de mentira. Com NITE_FOTOS, salva uma foto de cada tela. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-420dpi")
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val nite get() = (rule.activity.application as NiteApp).state
    private val out: String? = System.getenv("NITE_FOTOS")

    private fun pass(ms: Long = 600) { repeat(4) { Thread.sleep(40); Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeBy(ms / 4) } }
    private fun until(what: String, ok: () -> Boolean) { repeat(120) { if (ok()) return; pass(200) }; photo("falha"); fail("não apareceu: $what") }
    private fun sees(text: String) = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun wait(text: String) = until(text) { sees(text) }
    private fun tap(text: String) { wait(text); rule.onAllNodes(hasClickAction() and (hasText(text) or hasContentDescription(text) or hasAnyDescendant(hasText(text)))).onLast().performClick(); pass() }
    private fun photo(name: String) { if (out != null) { pass(1200); Thread.sleep(500); pass(1200); rule.onRoot().captureRoboImage("$out/$name.png") } }
    private fun type(label: String, text: String) { rule.onNode(hasSetTextAction() and hasContentDescription(label)).performTextReplacement(text); pass(100) }

    private fun server(): String {
        // O simulador não decodifica JPEG pelo ImageDecoder; no celular isso não muda nada.
        coil3.SingletonImageLoader.setUnsafe(coil3.ImageLoader.Builder(rule.activity).components { add(coil3.network.okhttp.OkHttpNetworkFetcherFactory({ Net.http })); add(coil3.svg.SvgDecoder.Factory()) }.imageDecoderEnabled(false).build())
        val names = listOf("interestelar" to "interstellar1", "duna" to "dune1", "oppenheimer" to "oppen", "batman" to "batman", "gravidade" to "gravity", "coringa" to "joker", "matrix" to "bad", "blade runner 2049" to "blade", "o cavaleiro das trevas" to "batman", "a origem" to "interstellar2", "mad max" to "mando", "alien" to "gravity", "the last of us" to "last", "dark" to "dark", "ruptura" to "stranger", "the boys" to "bad2")
        val art = HashMap<String, String>(); val s = MockWebServer(); s.dispatcher = FakeServer(art); s.start(); val base = s.url("/").toString().trimEnd('/')
        if (System.getenv("NITE_ARTE") != null) art.also { it["logo"] = "$base/arte/logo.png" }.let { names }.forEach { (n, f) -> art[n] = "$base/arte/$f.jpg"; art["fundo $n"] = "$base/arte/$f.jpg" }
        nite.tmdb.base = "$base/tmdb"; nite.subs.base = "$base/subs"; return base
    }

    @Test fun primeiraVezAteOPlayer() {
        rule.mainClock.autoAdvance = false; val base = server()
        wait("com cara de cinema"); photo("1-guia"); tap("Começar")
        wait("Capas e sinopses"); tap("Próximo"); wait("Cole a chave ou toque em Pular"); type("Chave do TMDB", "curta"); tap("Próximo"); wait("parece incompleta"); photo("2-capas")
        type("Chave do TMDB", "0123456789abcdef0123456789abcdef"); tap("Próximo")
        wait("Para buscar legendas"); photo("3-legendas"); tap("Pular")
        wait("Use os dados"); tap("Entrar"); wait("Preencha servidor"); type("Servidor", base); type("Usuário", "u"); type("Senha", "x"); tap("Entrar"); wait("não conferem"); photo("4-lista")
        type("Senha", "p"); tap("Entrar")
        wait("Crie o seu perfil"); photo("5-perfil"); tap("Personagens de filmes e séries"); wait("Joel"); photo("5b-personagens"); rule.onAllNodes(hasClickAction() and hasContentDescription("Joel")).onFirst().performClick(); pass(); type("Nome", "Sofia"); tap("Salvar")
        wait("Filmes em alta"); photo("6-inicio")
        assertTrue("rosto guardado", nite.profiles.single().photo.startsWith("http"))
        assertEquals(12, nite.catalog.movies.size)
        tap("Filmes"); wait("Ficção científica"); photo("7-filmes"); tap("Ao vivo"); wait("Cine Mais"); until("programação") { sees("Gravidade") }; photo("8-aovivo")
        tap("Buscar"); type("Buscar", "gravi"); wait("Gravidade"); photo("9-busca")
        rule.runOnUiThread { open(nite, nite.catalog.series.first { it.name == "The Last of Us" }) }; wait("Quando estiver perdido"); photo("10-ficha")
        rule.runOnUiThread { nite.details.clear() }; pass()
        // Continuar assistindo, e o próximo episódio quando um acaba
        val s = nite.catalog.series[0]; val eps = kotlinx.coroutines.runBlocking { nite.episodes(s) }
        rule.runOnUiThread { nite.savePosition(Playing(nite.catalog.movies[1]), 3_600_000, 9_000_000); nite.savePosition(Playing(s, eps[0], eps), 3_290_000, 3_300_000); nite.toggle(nite.catalog.movies[3]) }
        assertEquals(eps[1].id, nite.progressOf(s)!!.episode!!.id); tap("Início"); wait("Continuar assistindo"); wait("T1 E2"); photo("11-continuar")
        assertFalse("senha no histórico", rule.activity.getSharedPreferences("nite", 0).all.toString().contains("/p/"))
        tap("Perfil e configurações"); wait("Legendas da internet"); photo("12-config"); tap("Fechar")
    }

    @Test @Config(qualifiers = "w852dp-h393dp-land-420dpi") fun player() {
        rule.mainClock.autoAdvance = false; val base = server(); nite.vault["subs"] = "boa"
        rule.runOnUiThread { nite.scope.launch { nite.enter(Account(base, "u", "p")) } }; until("perfis") { nite.outer == Outer.PROFILES }
        rule.runOnUiThread { nite.choose(Profile(1, "Sofia", 0, false)) }; until("início") { nite.outer == Outer.MAIN }
        rule.runOnUiThread { nite.play(nite.catalog.series[0]) }; wait("Temporada 1, episódio 1"); photo("p1-player")
        assertTrue(nite.address(nite.playing!!.item, nite.playing!!.episode).endsWith("/series/u/p/91.mp4"))
        tap("Legendas"); tap("Buscar na internet"); wait("Português (Brasil)"); photo("p2-legendas"); tap("Português (Brasil)"); wait("Sincronia"); tap("Fechar"); wait("Exemplo de legenda"); photo("p3-com-legenda")
        tap("Opções"); wait("Desligar sozinho"); photo("p4-opcoes"); tap("Velocidade"); tap("1,5x"); tap("Fechar")
        rule.runOnUiThread { nite.play(nite.catalog.channels[0], nite.catalog.channels) }; wait("Gravidade. A seguir"); photo("p5-canal"); tap("Canais"); wait("Cine Noite"); photo("p6-canais")
    }
}
