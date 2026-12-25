package app.nite

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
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

/** O app na TV, só com as teclas do controle remoto: nenhum toque na tela. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class TvTest {
    @get:Rule(order = 0) val keys = object : org.junit.rules.ExternalResource() { override fun before() { InstrumentationRegistry.getInstrumentation().setInTouchMode(false) } }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val nite get() = (rule.activity.application as NiteApp).state
    private val out: String? = System.getenv("NITE_FOTOS")
    private val up = KeyEvent.KEYCODE_DPAD_UP; private val down = KeyEvent.KEYCODE_DPAD_DOWN; private val left = KeyEvent.KEYCODE_DPAD_LEFT; private val right = KeyEvent.KEYCODE_DPAD_RIGHT; private val ok = KeyEvent.KEYCODE_DPAD_CENTER; private val back = KeyEvent.KEYCODE_BACK

    private fun pass(ms: Long = 600) { repeat(4) { Thread.sleep(25); Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeBy(ms / 4) } }
    private fun until(what: String, test: () -> Boolean) { repeat(100) { if (test()) return; pass(200) }; photo("tv-falha"); fail("não aconteceu: $what. Em foco: ${focus()}. Lista: ${nite.catalog.movies.size} ${nite.catalog.series.size} ${nite.catalog.channels.size}") }
    private fun sees(text: String) = rule.onAllNodes(hasText(text, substring = true) or hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun wait(text: String) = until(text) { sees(text) }
    private fun photo(name: String) { if (out != null) { pass(1000); Thread.sleep(400); pass(1000); rule.onRoot().captureRoboImage("$out/$name.png") } }
    private fun press(vararg keys: Int) = keys.forEach { k -> rule.runOnUiThread { rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k)) }; pass(400) }
    /** Segurar OK: o sistema repete a tecla enquanto o dedo não sai. */
    private fun hold(k: Int) { val at = android.os.SystemClock.uptimeMillis(); rule.runOnUiThread { rule.activity.dispatchKeyEvent(KeyEvent(at, at, KeyEvent.ACTION_DOWN, k, 0)) }; pass(700); rule.runOnUiThread { rule.activity.dispatchKeyEvent(KeyEvent(at, at + 700, KeyEvent.ACTION_DOWN, k, 1)); rule.activity.dispatchKeyEvent(KeyEvent(at, at + 750, KeyEvent.ACTION_UP, k, 0)) }; pass(500) }
    private fun words(n: SemanticsNode): String = (n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.children.map(::words)).filter { it.isNotEmpty() }.joinToString(" ")
    private fun focus() = rule.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().filter { it.config.contains(SemanticsActions.OnClick) || it.config.contains(SemanticsProperties.ContentDescription) }.map(::words).filter { it.isNotEmpty() }.joinToString("|")
    private fun lands(text: String) = until("foco em $text") { text in focus() }
    /** Aperta a seta até chegar no item, como uma pessoa faria. */
    private fun go(text: String, vararg keys: Int) { val trail = ArrayList<String>(); for (k in keys) repeat(14) { if (text in focus()) return; trail += focus().take(30); press(k) }; if (text !in focus()) { photo("tv-falha"); fail("a seta não chega em $text. Caminho: ${trail.distinct()}, ${focus()}") } }
    private fun type(label: String, text: String) { until("campo $label aberto") { rule.onAllNodes(hasSetTextAction() and hasContentDescription("Escrever: $label")).fetchSemanticsNodes().isNotEmpty() }; rule.onNode(hasSetTextAction() and hasContentDescription("Escrever: $label")).run { performTextReplacement(text); performImeAction() }; pass() }

    private fun server(): String {
        rule.mainClock.autoAdvance = false; assertTrue("reconhece a TV", TV)
        coil3.SingletonImageLoader.setUnsafe(coil3.ImageLoader.Builder(rule.activity).components { add(coil3.network.okhttp.OkHttpNetworkFetcherFactory({ Net.http })); add(coil3.svg.SvgDecoder.Factory()) }.imageDecoderEnabled(false).build())
        val art = HashMap<String, String>(); val s = MockWebServer(); s.dispatcher = FakeServer(art) { Thread.sleep(90_000); null } /* o vídeo fica carregando, sem dar erro */; s.start(); val base = s.url("/").toString().trimEnd('/')
        if (System.getenv("NITE_ARTE") != null) mapOf("interestelar" to "interstellar2", "duna" to "dune1", "oppenheimer" to "oppen", "batman" to "batman", "gravidade" to "gravity", "coringa" to "joker", "matrix" to "stranger", "blade runner 2049" to "blade", "o cavaleiro das trevas" to "dark", "a origem" to "dune2", "mad max" to "mando", "alien" to "got", "the last of us" to "last", "dark" to "stranger", "ruptura" to "got", "the boys" to "mando").forEach { (n, f) -> art[n] = "$base/arte/$f.jpg"; art["fundo $n"] = "$base/arte/$f.jpg" }
        nite.tmdb.base = "$base/tmdb"; nite.subs.base = "$base/subs"; return base
    }

    @Test fun guiaAteAFicha() {
        val base = server()
        lands("Começar"); photo("tv1-guia"); press(ok); wait("Capas e sinopses"); photo("tv2-chave")
        go("Chave do TMDB", up); press(ok); type("Chave do TMDB", "0123456789abcdef0123456789abcdef"); wait("Para buscar legendas"); go("Pular", down, left); press(ok)
        wait("Use os dados"); go("Servidor", up); press(ok); type("Servidor", base); lands("Servidor"); press(down); lands("Usuário"); press(ok); type("Usuário", "u"); press(down); press(ok); type("Senha", "p")
        wait("Crie o seu perfil"); go("Personagens de filmes", down); photo("tv3-perfil"); press(ok); wait("Joel"); go("Joel", down); photo("tv4-rostos"); press(ok); lands("Personagens de filmes")
        press(down); press(ok); type("Nome", "Sofia"); go("Salvar", down); press(ok)
        wait("Filmes em alta"); lands("Assistir"); photo("tv5-inicio")
        press(right); lands("Detalhes"); press(down); photo("tv6-fileira"); val inRow = focus(); assertTrue("foi para as capas: $inRow", "Assistir" !in inRow && inRow.isNotEmpty())
        press(ok); wait("Ver trailer"); lands("Assistir"); photo("tv7-filme"); press(back); lands(inRow)
        go("Início", up); go("Séries", right); press(ok); wait("The Last of Us"); go("The Last of Us", down); photo("tv8-series"); press(ok); wait("Episódios"); lands("Assistir"); go("Temporada 1", down); go("Episódio 1", down); photo("tv9-episodios")
        press(back); lands("The Last of Us"); hold(ok); wait("Minha lista"); photo("tv9b-menu"); assertTrue("menu do título, e não a ficha", nite.details.isEmpty() && nite.menu != null); press(back); lands("The Last of Us"); go("Ao vivo", up, right); press(ok); go("Cine Mais", down); photo("tv10-canais"); val c = nite.catalog.channels.first { it.name == "Cine Mais" }; hold(ok); assertTrue("segurar OK favorita", c.key in nite.favChannels); assertNull("e não abre o canal", nite.playing)
        go("Buscar", up, right); press(ok); go("Filme, série", down); press(ok); type("Buscar", "gravi"); go("Gravidade", down); photo("tv11-busca")
        go("Perfil e configurações", up, right); press(ok); wait("Legendas da internet"); photo("tv12-config"); press(back); lands("Perfil e configurações")
        press(back); assertEquals("Voltar leva ao Início", Tab.HOME, nite.tab)
    }

    @Test fun player() {
        val base = server(); nite.vault["subs"] = "boa"
        rule.runOnUiThread { nite.scope.launch { nite.enter(Account(base, "u", "p")) } }; until("perfis") { nite.outer == Outer.PROFILES }
        rule.runOnUiThread { nite.choose(Profile(1, "Sofia", 0, false)) }; until("início") { nite.outer == Outer.MAIN && nite.catalog.series.isNotEmpty() && nite.catalog.channels.isNotEmpty() }
        rule.runOnUiThread { nite.play(nite.catalog.series[0]) }; wait("Temporada 1, episódio 1"); until("foco no centro") { "Pausar" in focus() || "Tocar" in focus() }; photo("tvp1-player")
        assertFalse("sem botões de celular", sees("Travar a tela") || sees("Janela flutuante"))
        go("Legendas", down, right); press(ok); go("Buscar na internet", down); press(ok); wait("Português (Brasil)"); go("Português (Brasil)", down); press(ok); wait("Sincronia"); photo("tvp2-legendas")
        press(back); wait("Exemplo de legenda"); until("volta ao centro") { "Pausar" in focus() || "Tocar" in focus() }
        press(back); until("botões escondidos") { !sees("Opções") }; assertNotNull(nite.playing); press(ok); wait("Episódios"); until("centro de novo") { "Pausar" in focus() || "Tocar" in focus() }
        press(KeyEvent.KEYCODE_MEDIA_NEXT); wait("episódio 2"); assertEquals(2, nite.playing!!.episode!!.num)
        rule.runOnUiThread { nite.play(nite.catalog.channels[0], nite.catalog.channels) }; wait("Cine Mais"); val a = nite.playing!!.channel!!.key
        press(KeyEvent.KEYCODE_CHANNEL_UP); assertNotEquals("troca de canal", a, nite.playing!!.channel!!.key); photo("tvp3-canal")
        go("Canais", down, right); press(ok); wait("Cine Noite"); photo("tvp4-lista"); press(back); pass(); assertNotNull("Voltar fecha só a lista", nite.playing)
        repeat(3) { if (nite.playing != null) press(back) }; assertNull("Voltar sai do vídeo", nite.playing); until("foco de volta ao início") { focus().isNotEmpty() }
    }
}
