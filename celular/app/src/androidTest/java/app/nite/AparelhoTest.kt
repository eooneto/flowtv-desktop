package app.nite

import android.content.Intent
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import mockwebserver3.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Num Android de verdade: do guia até o vídeo tocando, com som AC3, legenda, canal e janela flutuante. */
@RunWith(AndroidJUnit4::class)
class AparelhoTest {
    private val ins = InstrumentationRegistry.getInstrumentation(); private val d = UiDevice.getInstance(ins); private val app = ins.targetContext.applicationContext as NiteApp; private val nite get() = app.state
    private fun photo(n: String) { Thread.sleep(700); if (n == "falha") android.util.Log.i("NITE", "NA TELA (${d.currentPackageName}): " + d.findObjects(By.pkg(java.util.regex.Pattern.compile(".*"))).mapNotNull { runCatching { it.text ?: it.contentDescription }.getOrNull() }.filter { it.isNotBlank() }.joinToString(" | ").take(900)); val f = File(app.getExternalFilesDir(null), "$n.png"); ins.uiAutomation.takeScreenshot()?.let { b -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } } }
    private fun find(t: String) = (1..10).firstNotNullOfOrNull { d.wait(Until.findObject(By.text(t)), 3000) ?: d.wait(Until.findObject(By.desc(t)), 1000) } ?: run { photo("falha"); throw AssertionError("não apareceu: $t") }
    private fun tap(t: String) { repeat(3) { if (runCatching { find(t).click() }.onFailure { if (it is AssertionError) throw it }.isSuccess) { Thread.sleep(350); return } }; fail("não consegui tocar em $t") }
    /** Os controles do player somem sozinhos: chama de volta e tenta outra vez. */
    private fun press(t: String) { repeat(5) { controls(t); if (runCatching { d.findObject(By.desc(t)).click() }.isSuccess) { Thread.sleep(500); return } }; photo("falha"); fail("não consegui tocar em $t") }
    /** Digita aos poucos, como uma pessoa, conferindo o que entrou no campo. */
    private fun type(l: String, t: String) {
        (d.wait(Until.findObject(By.desc(l)), 8000) ?: run { photo("falha"); throw AssertionError("campo $l") }).click(); Thread.sleep(1500)
        fun size() = d.findObjects(By.clazz("android.widget.EditText")).mapNotNull { runCatching { if (it.isFocused) it.text?.length ?: 0 else null }.getOrNull() }.firstOrNull() ?: -1
        val log = StringBuilder(); val at = System.currentTimeMillis()
        t.chunked(4).forEachIndexed { i, part ->
            d.executeShellCommand("input text $part"); val want = minOf(t.length, (i + 1) * 4); val from = System.currentTimeMillis(); while (size() < want && System.currentTimeMillis() - from < 3000) Thread.sleep(50)
            log.append(" ${System.currentTimeMillis() - at}ms=${size()}")
        }
        android.util.Log.i("NITE", "digitou $l (${t.length}):$log")
        if ("mInputShown=true" in d.executeShellCommand("dumpsys input_method")) { d.pressBack(); Thread.sleep(700) }
    }
    /** A tela inicial do emulador às vezes trava e cobre o app com um aviso. */
    private fun clearDialogs() { listOf("Close app", "Wait", "OK", "Got it", "GOT IT").forEach { runCatching { d.findObject(By.pkg("android").text(it))?.click() } }; Thread.sleep(500) }
    /** Compara dois instantes da faixa central: o vídeo aparece (tem cores) e anda (muda). */
    private fun moving(what: String) {
        fun grab() = ins.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false).let { b -> IntArray(40 * 12) { i -> b.getPixel(b.width * (30 + i % 40) / 100, b.height * (22 + i / 40) / 100) } }
        var colors = 0; var changed = 0
        repeat(8) { val a = grab(); Thread.sleep(1100); val b = grab(); colors = a.toSet().size; changed = a.indices.count { a[it] != b[it] }; println("NITE $what cores=$colors mudou=$changed"); android.util.Log.i("NITE", "$what cores=$colors mudou=$changed"); if (colors > 5 && changed > 15) return }
        photo("falha"); fail("vídeo parado ou preto em $what: cores=$colors mudou=$changed")
    }
    private fun <T> ui(b: () -> T): T { var r: Result<T>? = null; ins.runOnMainSync { r = runCatching(b) }; return r!!.getOrThrow() }
    private fun until(what: String, s: Int = 25, ok: () -> Boolean) { repeat(s * 5) { if (ui(ok)) return; Thread.sleep(200) }; photo("falha"); fail("não aconteceu: $what") }
    private fun controls(label: String) { repeat(4) { if (d.hasObject(By.desc(label))) return; d.click(d.displayWidth / 2, d.displayHeight / 5); if (d.wait(Until.hasObject(By.desc(label)), 3000) == true) return }; photo("falha"); fail("controles: $label") }

    /** Os controles somem sozinhos; num emulador lento o toque pode cair depois disso. Insiste até o painel abrir. */
    private fun panel(button: String, inside: String) { repeat(5) { press(button); if (d.wait(Until.hasObject(By.text(inside)), 5000) == true) return }; photo("falha"); fail("painel: $button") }

    @Test fun doGuiaAoVideo() {
        Configurator.getInstance().waitForIdleTimeout = 0
        val s = MockWebServer().apply { dispatcher = FakeServer { n -> runCatching { ins.context.assets.open(n).use { it.readBytes() } }.getOrNull() }; start() }; val base = s.url("/").toString().trimEnd('/')
        ui { nite.tmdb.base = "$base/tmdb"; nite.subs.base = "$base/subs"; nite.vault["subs"] = "boa" }
        assertEquals("o cofre guarda de verdade", "boa", Vault(app)["subs"])
        app.startActivity(app.packageManager.getLaunchIntentForPackage(app.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        repeat(8) { if (d.wait(Until.findObject(By.text("Começar")), 5000) == null) clearDialogs() }; find("Começar"); photo("1-guia"); tap("Começar"); type("Chave do TMDB", "0123456789abcdef0123456789abcdef"); photo("2-capas"); tap("Próximo"); find("Legendas"); Thread.sleep(600); tap("Pular")
        type("Servidor", base); type("Usuário", "u"); type("Senha", "p"); photo("3-lista"); tap("Entrar")
        type("Nome", "Sofia"); photo("4-perfil"); tap("Salvar"); find("Filmes em alta"); photo("5-inicio")
        tap("Filmes"); find("Ficção científica"); photo("6-filmes"); tap("Interestelar"); find("Ver trailer"); photo("7-ficha"); tap("Assistir")

        // Filme: anda, tem som AC3 e aceita legenda da internet
        until("tela deitada") { nite.playing != null }; moving("filme"); clearDialogs(); controls("Legendas"); photo("8-player"); assertTrue("deitado", d.displayWidth > d.displayHeight)
        panel("Legendas", "Buscar na internet"); tap("Buscar na internet"); tap("Português (Brasil)"); find("Exemplo de legenda na tela"); tap("Fechar"); photo("9-legenda")
        // Abrir o seletor de arquivos e desistir: volta ao vídeo, sem virar janela flutuante
        panel("Legendas", "Abrir arquivo de legenda"); tap("Abrir arquivo de legenda"); Thread.sleep(4000); assertNotEquals("seletor aberto", app.packageName, d.currentPackageName); d.pressBack(); assertTrue("voltou ao vídeo", d.wait(Until.hasObject(By.pkg(app.packageName).desc("Fechar")), 10_000) == true); tap("Fechar"); moving("filme depois do seletor")
        until("guardar o ponto do filme", 40) { nite.progress.firstOrNull()?.let { it.position > 15_000 && it.duration > 60_000 } == true }
        assertEquals("sem aviso de som incompatível", "", nite.toast)
        press("Avançar 10 segundos"); panel("Opções", "Áudio"); tap("Áudio"); assertFalse("AC3 tocável", d.hasObject(By.text("Este aparelho não toca este formato"))); photo("10-audio"); tap("Fechar")
        press("Janela flutuante"); Thread.sleep(2500); photo("11-flutuante")
        app.startActivity(app.packageManager.getLaunchIntentForPackage(app.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(2500)
        ui { nite.playing = null }; Thread.sleep(2000); assertTrue("volta em pé", d.displayHeight > d.displayWidth)

        // Canal em HLS, e outro que só existe em TS
        ui { nite.details.clear() }; tap("Ao vivo"); find("Cine Mais"); photo("12-aovivo"); tap("Cine Mais"); moving("canal HLS"); controls("Canais"); photo("13-canal"); assertFalse(d.hasObject(By.text("Tentar de novo")))
        press("FHD"); tap("HD"); Thread.sleep(3000); moving("canal TS"); controls("Canais"); photo("14-canal-ts"); assertFalse("cai para TS", d.hasObject(By.text("Tentar de novo")))
        d.pressBack(); until("fechar o player") { nite.playing == null }; s.close()
    }
}
