package app.nite

import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.util.Rational
import android.view.SurfaceView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import android.view.KeyEvent
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.SubtitleView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

private enum class Panel { NONE, OPTIONS, SUBS, SPEED, AUDIO, SLEEP, QUALITY, LIST }
private enum class Fit(val label: String, val mode: Int) { WHOLE("Vídeo inteiro", 0), FILL("Preencher, cortando as bordas", 4), STRETCH("Esticar", 3) }
private data class Hint(val icon: String, val text: String, val level: Float = -1f, val side: Int = 0)

/** Endereços a tentar, em ordem: painéis entregam o canal em HLS, em TS, ou sem dizer qual. */
fun attempts(url: String, live: Boolean): List<Pair<String, String?>> = when {
    !live -> listOf(url to null)
    url.endsWith(".m3u8") -> listOf(url to MimeTypes.APPLICATION_M3U8, url.dropLast(5) + ".ts" to null)
    else -> listOf(url to null, url to MimeTypes.APPLICATION_M3U8)
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(p: Playing) {
    val nite = LocalNite.current; val context = LocalContext.current; val activity = LocalActivity.current; val scope = rememberCoroutineScope(); val live = p.channel != null
    val player = remember {
        val http = DefaultHttpDataSource.Factory().setUserAgent(Net.AGENT).setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(15000).setReadTimeoutMs(20000)
        // O decodificador próprio só entra quando o celular não sabe tocar o som (AC3, DTS).
        ExoPlayer.Builder(context, DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true).setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).setWakeMode(C.WAKE_MODE_NETWORK).build()
            .apply { trackSelectionParameters = trackSelectionParameters.buildUpon().setPreferredAudioLanguage("pt").setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build() }
    }
    val now by rememberUpdatedState(p)
    var pos by remember { mutableLongStateOf(0L) }; var dur by remember { mutableLongStateOf(0L) }; var ahead by remember { mutableLongStateOf(0L) }; var playing by remember { mutableStateOf(true) }; var waiting by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }; var tracks by remember { mutableStateOf(Tracks.EMPTY) }; var video by remember { mutableStateOf(VideoSize.UNKNOWN) }; var version by remember(p.channel?.key) { mutableIntStateOf(0) }
    var tryAt by remember { mutableIntStateOf(0) }; var reload by remember { mutableIntStateOf(0) }
    var controls by remember { mutableStateOf(true) }; var panel by remember { mutableStateOf(Panel.NONE) }; var locked by remember { mutableStateOf(false) }; var touch by remember { mutableIntStateOf(0) }
    var speed by remember { mutableFloatStateOf(1f) }; var fit by remember { mutableStateOf(Fit.entries[nite.store.prefs.getInt("ajuste", 0).coerceIn(0, 2)]) }; var hint by remember { mutableStateOf<Hint?>(null) }
    var embedded by remember { mutableStateOf<List<androidx.media3.common.text.Cue>>(emptyList()) }; var cues by remember { mutableStateOf<List<Cue>>(emptyList()) }; var subId by remember { mutableLongStateOf(0L) }; var subDelay by remember { mutableLongStateOf(0L) }; var subSize by remember { mutableFloatStateOf(nite.store.prefs.getFloat("tamanho", 1f)) }
    var sleepAt by remember { mutableLongStateOf(0L) }; var sleepEnd by remember { mutableStateOf(false) }
    val inPip = (activity as? MainActivity)?.inPip == true; val subKey = "legenda:${p.episode?.let { "ep:${it.id}" } ?: p.item.key}"
    val next = p.episode?.let { e -> p.episodes.getOrNull(p.episodes.indexOfFirst { it.id == e.id } + 1) }

    // Abrir um arquivo de legenda do celular: o vídeo espera e volta sozinho, sem virar janela flutuante.
    var picking by remember { mutableStateOf(false) }; var fileSaid by remember(p.episode?.id) { mutableStateOf("") }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        picking = false; player.play()
        if (uri != null) scope.launch(kotlinx.coroutines.Dispatchers.Main) {
            fileSaid = try {
                val (id, c) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { nite.subs.import(context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }) }
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                subId = id; cues = c; subDelay = 0; nite.store.prefs.edit().putLong(subKey, id).apply(); ""
            } catch (e: SubsError) { e.message!! } catch (e: java.io.IOException) { "Não consegui ler este arquivo." }
        }
    }

    fun save() { if (dur > 0) nite.savePosition(now, player.currentPosition, dur) }
    fun close() { save(); nite.sound.play("voltar"); nite.playing = null }
    fun step(by: Int) {
        save(); touch++
        if (live) { val i = p.channels.indexOfFirst { it.key == p.channel!!.key }; if (p.channels.isNotEmpty()) nite.play(p.channels[Math.floorMod(i + by, p.channels.size)], p.channels) }
        else p.episodes.getOrNull(p.episodes.indexOfFirst { it.id == p.episode?.id } + by)?.let { nite.playing = p.copy(episode = it) }
    }
    fun seek(to: Long) { player.seekTo(to.coerceIn(0, maxOf(0, dur - 1000))); pos = player.currentPosition; touch++ }

    // ---------- Vídeo ----------
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = player.playWhenReady }
            override fun onPlayWhenReadyChanged(ready: Boolean, reason: Int) { playing = ready }
            override fun onPlaybackStateChanged(s: Int) {
                waiting = s == Player.STATE_BUFFERING
                if (s == Player.STATE_READY) error = ""
                if (s == Player.STATE_ENDED && !live) {
                    save(); val q = now; val after = q.episode?.let { e -> q.episodes.getOrNull(q.episodes.indexOfFirst { it.id == e.id } + 1) }
                    if (sleepEnd) { sleepEnd = false; controls = true } else if (after != null && nite.store.flag("proximo", true)) nite.playing = q.copy(episode = after) else nite.playing = null
                }
            }
            override fun onTracksChanged(t: Tracks) { tracks = t; if (t.containsType(C.TRACK_TYPE_AUDIO) && !t.isTypeSupported(C.TRACK_TYPE_AUDIO)) nite.toast = "Este aparelho não toca o formato de som deste vídeo." }
            override fun onVideoSizeChanged(v: VideoSize) { video = v }
            override fun onCues(g: CueGroup) { embedded = g.cues }
            override fun onPlayerError(e: PlaybackException) {
                waiting = false
                if (tryAt < attempts(nite.address(now.channel?.versions?.getOrNull(version) ?: now.item, now.episode), now.channel != null).lastIndex) { tryAt++; return }
                error = when (e.errorCode) {
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "O servidor recusou este vídeo. Pode ser limite de telas da sua conta."
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "A conexão com o vídeo caiu."
                    in 3000..4999 -> "Este aparelho não conseguiu reproduzir este formato."; else -> "Não consegui abrir este vídeo."
                }
            }
        }
        player.addListener(l); val session = runCatching { MediaSession.Builder(context, player).setId("nite${System.nanoTime()}").build() }.getOrNull()
        onDispose { session?.release(); player.removeListener(l); player.release() }
    }
    LaunchedEffect(p.item.key, p.episode?.id, p.channel?.key, version) { tryAt = 0; error = "" }
    LaunchedEffect(p.item.key, p.episode?.id, p.channel?.key, version, tryAt, reload) {
        val list = attempts(nite.address(p.channel?.versions?.getOrNull(version) ?: p.item, p.episode), live); val (url, mime) = list[tryAt.coerceAtMost(list.lastIndex)]
        if (url.isEmpty()) { error = "Este título não está mais na sua lista."; waiting = false; return@LaunchedEffect }
        val title = p.channel?.name ?: p.item.title
        val start = if (live) C.TIME_UNSET else if (reload > 0 && pos > 0) pos else nite.progressOf(p.item)?.takeIf { it.episode?.id == p.episode?.id }?.position ?: 0L
        pos = if (live) 0 else start; dur = 0; waiting = true; embedded = emptyList()
        player.setMediaItem(MediaItem.Builder().setUri(url).setMimeType(mime).setMediaMetadata(MediaMetadata.Builder().setTitle(title).setSubtitle(p.episode?.title).build()).build(), start)
        player.prepare(); player.play()
    }
    LaunchedEffect(player) { while (true) { delay(250); if (player.duration != C.TIME_UNSET) dur = player.duration; pos = player.currentPosition; ahead = player.bufferedPosition } }
    LaunchedEffect(p.item.key, p.episode?.id) { while (true) { delay(5000); if (player.isPlaying) save() } }
    LaunchedEffect(speed) { player.setPlaybackSpeed(speed) }
    LaunchedEffect(sleepAt) { if (sleepAt > 0) { delay(maxOf(0, sleepAt - System.currentTimeMillis())); player.pause(); sleepAt = 0; controls = true } }
    LaunchedEffect(controls, touch, playing, panel) { if (controls && playing && panel == Panel.NONE) { delay(4200); controls = false } }
    LaunchedEffect(hint) { if (hint != null) { delay(750); hint = null } }
    LaunchedEffect(subKey) { subDelay = 0; cues = emptyList(); subId = nite.store.prefs.getLong(subKey, 0); if (subId != 0L) cues = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { nite.subs.saved(subId) }.orEmpty().also { if (it.isEmpty()) subId = 0 } }

    // ---------- Tela do celular ----------
    val owner = LocalLifecycleOwner.current
    DisposableEffect(Unit) {
        val window = activity?.window; val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }; val main = activity as? MainActivity
        if (!TV) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; bars?.hide(WindowInsetsCompat.Type.systemBars())
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        main?.onLeave = { if (player.isPlaying && !picking && !TV) pip(main, video) }
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) { save(); player.pause() } else if (e == Lifecycle.Event.ON_START && now.channel != null && player.playbackState != Player.STATE_IDLE) { player.seekToDefaultPosition(); player.play() } }
        owner.lifecycle.addObserver(watch)
        onDispose {
            owner.lifecycle.removeObserver(watch); main?.onLeave = null; if (!TV) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT; bars?.show(WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); window?.attributes = window?.attributes?.apply { screenBrightness = -1f }
        }
    }
    BackHandler { when { panel != Panel.NONE -> panel = Panel.NONE; locked -> controls = true; TV && controls && playing && error.isEmpty() -> controls = false; else -> close() } }

    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    // ---------- Controle remoto ----------
    val center = remember { FocusRequester() }; var asked by remember { mutableStateOf(false) }
    fun toggle() { if (player.playWhenReady) player.pause() else player.play(); touch++ }
    /** Segurar a seta acelera: 10 s, depois 30 s, depois 1 min por passo. */
    fun jump(way: Int, held: Int) { val by = if (held > 24) 60_000L else if (held > 8) 30_000L else 10_000L; seek((if (held > 0) pos else player.currentPosition) + way * by); hint = Hint(if (way < 0) "rew" else "fwd", clock(pos), side = 0) }
    fun remote(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
        val n = e.nativeKeyEvent; val code = n.keyCode; val down = n.action == KeyEvent.ACTION_DOWN; val first = down && n.repeatCount == 0
        val media = when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { if (first) toggle(); true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (first) player.play(); true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (first) player.pause(); true }
            KeyEvent.KEYCODE_MEDIA_STOP -> { if (first) close(); true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { if (down && !live) jump(-1, n.repeatCount); true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (down && !live) jump(1, n.repeatCount); true }
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_CHANNEL_UP -> { if (first) step(1); true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_CHANNEL_DOWN -> { if (first) step(-1); true }
            else -> false
        }
        if (media || panel != Panel.NONE) return media
        if (down) touch++
        if (controls || error.isNotEmpty()) return false
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        when {
            next != null && dur > 60_000 && dur - pos in 1000..30_000 && ok -> if (first) { nite.savePosition(p, dur, dur); nite.playing = p.copy(episode = next) }
            code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT -> { val way = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1; if (!live) { if (down) jump(way, n.repeatCount) } else if (first) { if (way < 0) panel = Panel.LIST else controls = true } }
            live && code == KeyEvent.KEYCODE_DPAD_UP -> if (first) step(1)
            live && code == KeyEvent.KEYCODE_DPAD_DOWN -> if (first) step(-1)
            ok || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_INFO -> { if (first) asked = true; if (n.action == KeyEvent.ACTION_UP && asked) { asked = false; controls = true } }
            else -> return false
        }
        return true
    }
    if (TV) LaunchedEffect(controls, panel, error.isEmpty()) { if ((controls || error.isNotEmpty()) && panel == Panel.NONE) while (true) { if (center.take()) return@LaunchedEffect; delay(50) } }
    FocusLayer(Modifier.fillMaxSize().background(Color.Black)) { Box(if (TV) Modifier.fillMaxSize().onPreviewKeyEvent(::remote).focusable() else Modifier.fillMaxSize()) {
        AndroidView({ c ->
            AspectRatioFrameLayout(c).apply { val s = SurfaceView(c); addView(s, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)); player.setVideoSurfaceView(s) }
        }, Modifier.align(Alignment.Center).then(if (fit == Fit.WHOLE) Modifier.wrapContentSize() else Modifier.fillMaxSize())) { v -> v.resizeMode = fit.mode; if (video.width > 0 && video.height > 0) v.setAspectRatio(video.width * video.pixelWidthHeightRatio / video.height) }

        AndroidView({ SubtitleView(it).apply { setApplyEmbeddedStyles(false); setStyle(androidx.media3.ui.CaptionStyleCompat(android.graphics.Color.WHITE, 0, 0, androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null)) } }, Modifier.fillMaxSize()) { it.setCues(embedded); it.setFractionalTextSize(.058f * subSize) }

        // Fica por cima da área de gestos, para quem usa leitor de tela também achar a legenda.
        val subtitle: @Composable () -> Unit = {
            val line = remember(cues, pos / 100, subDelay) { val t = pos - subDelay; cues.filter { t in it.from..it.to }.joinToString("\n") { it.text } }
            if (line.isNotEmpty()) T(line, ((if (inPip) 9 else 21) * subSize).sp, Modifier.align(Alignment.BottomCenter).padding(horizontal = 60.dp).padding(bottom = if (controls && !locked) 122.dp else 26.dp), weight = 650, align = TextAlign.Center, height = 1.25f, shadow = true)
        }
        if (inPip) subtitle() else {
            // ---------- Gestos ----------
            Box(Modifier.fillMaxSize().semantics { contentDescription = "Vídeo" }.pointerInput(locked) {
                if (locked) return@pointerInput
                awaitEachGesture { // pinça: preencher ou mostrar inteiro
                    var zoom = 1f; awaitFirstDown(false, PointerEventPass.Initial)
                    do { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.changes.count { it.pressed } > 1) { zoom *= e.calculateZoom(); e.changes.forEach { it.consume() } } } while (e.changes.any { it.pressed })
                    val f = if (zoom > 1.15f) Fit.FILL else if (zoom < .87f) Fit.WHOLE else null
                    if (f != null && f != fit) { fit = f; nite.store.prefs.edit().putInt("ajuste", f.ordinal).apply(); hint = Hint("full", f.label) }
                }
            }.pointerInput(locked, live) {
                if (locked) return@pointerInput
                var sideways = false; var decided = false; var startX = 0f; var target = 0L; var level = 0f; var moved = Offset.Zero
                detectDragGestures({ o -> decided = false; startX = o.x; moved = Offset.Zero }, onDragEnd = { if (decided && sideways) seek(target) }) { change, by ->
                    change.consume(); moved += by
                    if (!decided) {
                        decided = true; sideways = !live && abs(moved.x) > abs(moved.y); target = player.currentPosition
                        level = if (startX < size.width / 2) (activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: runCatching { android.provider.Settings.System.getInt(context.contentResolver, "screen_brightness") / 255f }.getOrDefault(.5f)) else audio.getStreamVolume(AudioManager.STREAM_MUSIC) / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
                    }
                    if (sideways) { target = (target + (by.x / size.width * 180_000).toLong()).coerceIn(0, maxOf(0, dur)); val d = target - player.currentPosition; hint = Hint(if (d < 0) "rew" else "fwd", "${clock(target)}  (${if (d < 0) "−" else "+"}${clock(abs(d))})") }
                    else {
                        level = (level - by.y / size.height * 1.3f).coerceIn(0f, 1f)
                        if (startX < size.width / 2) { activity?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = maxOf(.01f, level) } }; hint = Hint("sun", "${(level * 100).toInt()}%", level, -1) }
                        else { audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(level * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0); hint = Hint(if (level == 0f) "mute" else "vol", "${(level * 100).toInt()}%", level, 1) }
                    }
                }
            }.pointerInput(locked, live) {
                detectTapGestures(
                    onPress = { val before = speed; tryAwaitRelease(); if (player.playbackParameters.speed != before) player.setPlaybackSpeed(before) },
                    onLongPress = { if (!locked && !live && player.isPlaying) { player.setPlaybackSpeed(2f); hint = Hint("fwd", "2x enquanto segura") } },
                    onDoubleTap = { o -> if (!locked) { if (live || o.x in size.width * .36f..size.width * .64f) { if (player.playWhenReady) player.pause() else player.play() } else { val b = if (o.x < size.width / 2) -1 else 1; seek(player.currentPosition + b * 10_000L); hint = Hint(if (b < 0) "rew" else "fwd", "10 segundos", side = b) } } },
                    onTap = { if (panel != Panel.NONE) panel = Panel.NONE else controls = !controls },
                )
            })
            subtitle()
            if (waiting && error.isEmpty()) Loader(Modifier.align(Alignment.Center))
            hint?.let { h -> Row(Modifier.align(if (h.side == 0) Alignment.TopCenter else if (h.side < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 60.dp, vertical = 28.dp).clip(CircleShape).background(Color(0xB3101014)).border(1.dp, GlassEdge, CircleShape).padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Icon(h.icon, 20.dp); if (h.level >= 0) Bar(h.level, Modifier.width(90.dp)); T(h.text, 15.sp, weight = 650) } }

            AnimatedVisibility(controls && locked, enter = fadeIn(), exit = fadeOut()) { Box(Modifier.fillMaxSize().padding(24.dp), Alignment.BottomCenter) { Pill("Destravar a tela", icon = "lock") { locked = false; touch++ } } }
            AnimatedVisibility((controls || error.isNotEmpty()) && !locked && panel == Panel.NONE, enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xB3000000), .3f to Color(0x26000000), .6f to Color(0x26000000), 1f to Color(0xCC000000))).windowInsetsPadding(WindowInsets.displayCutout).padding(horizontal = if (TV) 48.dp else 24.dp, vertical = if (TV) 28.dp else 16.dp)) {
                    Row(Modifier.align(Alignment.TopStart).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (!TV) Round("back", "Voltar", sound = null) { close() }
                        Column(Modifier.weight(1f).padding(horizontal = if (TV) 0.dp else 16.dp)) { T(p.channel?.name ?: p.item.title, 19.sp, weight = 750, lines = 1); Sub(p) }
                        if (!live && !TV) Round("lock", "Travar a tela", Modifier.padding(end = 10.dp)) { locked = true; controls = false }
                        if (activity is MainActivity && !TV) Round("pip", "Janela flutuante") { pip(activity, video) }
                    }
                    if (error.isNotEmpty()) Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) { T(error, 16.5.sp, weight = 600, align = TextAlign.Center); Pill("Tentar de novo", Modifier.focusRequester(center), primary = true) { error = ""; if (tryAt > 0) tryAt = 0; reload++ } }
                    else Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(30.dp), Alignment.CenterVertically) {
                        if (p.episodes.size > 1 || p.channels.size > 1) Round("prev", if (live) "Canal anterior" else "Episódio anterior", size = 48.dp) { step(-1) }
                        if (!live) Round("rew", "Voltar 10 segundos", size = 54.dp) { seek(player.currentPosition - 10_000) }
                        Box(Modifier.size(74.dp).focusRequester(center).tap(if (playing) "Pausar" else "Tocar", sound = null, onTap = ::toggle)) { if (!waiting) Box(Modifier.fillMaxSize().clip(CircleShape).background(Color.White), Alignment.Center) { Icon(if (playing) "pause" else "play", 28.dp, Night) } }
                        if (!live) Round("fwd", "Avançar 10 segundos", size = 54.dp) { seek(player.currentPosition + 10_000) }
                        if (p.episodes.size > 1 || p.channels.size > 1) Round("next", if (live) "Próximo canal" else "Próximo episódio", size = 48.dp) { step(1) }
                    }
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
                        if (!live) Row(verticalAlignment = Alignment.CenterVertically) { var drag by remember { mutableFloatStateOf(-1f) }
                            T(clock(if (drag >= 0) (drag * dur).toLong() else pos), 13.5.sp, Modifier.width(60.dp), weight = 650)
                            Seek(if (drag >= 0) drag else if (dur > 0) pos / dur.toFloat() else 0f, if (dur > 0) ahead / dur.toFloat() else 0f, Modifier.weight(1f), ::jump, { drag = it; touch++ }) { seek((it * dur).toLong()); drag = -1f }
                            T(if (dur > 0) clock(dur) else "", 13.5.sp, Modifier.width(66.dp), weight = 650, align = TextAlign.End) }
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) {
                            if (live) { Row(Modifier.weight(1f).align(Alignment.CenterVertically), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFE5484D))); T("Ao vivo", 14.sp, weight = 700) }
                                if (p.channel!!.versions.size > 1) Tool("tune", quality(p.channel.versions[version.coerceAtMost(p.channel.versions.lastIndex)], version)) { panel = Panel.QUALITY } }
                            if (p.episodes.size > 1) Tool("list", "Episódios") { panel = Panel.LIST }; if (live && p.channels.size > 1) Tool("list", "Canais") { panel = Panel.LIST }
                            if (!live) Tool("cc", "Legendas") { panel = Panel.SUBS }; Tool("tune", "Opções") { panel = Panel.OPTIONS }
                        }
                    }
                }
            }
            if (next != null && dur > 60_000 && dur - pos in 1000..30_000 && !locked && panel == Panel.NONE) Pill(if (TV && !controls) "OK: próximo episódio" else "Próximo episódio", Modifier.align(Alignment.BottomEnd).padding(end = 30.dp, bottom = if (controls) 122.dp else 30.dp), "next", true) { nite.savePosition(p, dur, dur); nite.playing = p.copy(episode = next) }

            // ---------- Painel lateral ----------
            AnimatedVisibility(panel != Panel.NONE, Modifier.align(Alignment.CenterEnd), slideInHorizontally { it } + fadeIn(), slideOutHorizontally { it } + fadeOut()) {
                var shown by remember { mutableStateOf(panel) }; if (panel != Panel.NONE) shown = panel; val shape = RoundedCornerShape(26.dp)
                FocusLayer { Column(Modifier.windowInsetsPadding(WindowInsets.displayCutout).padding(12.dp).width(370.dp).fillMaxHeight().clip(shape).background(Color(0xEB131317)).border(1.dp, GlassEdge, shape).block().padding(18.dp)) {
                    fun choose(type: Int, g: Tracks.Group?, i: Int) { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(type).setTrackTypeDisabled(type, g == null).apply { if (g != null) addOverride(TrackSelectionOverride(g.mediaTrackGroup, i)) }.build() }
                    Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (shown in listOf(Panel.SPEED, Panel.AUDIO, Panel.SLEEP)) Box(Modifier.size(40.dp).tap("Voltar às opções", "voltar") { panel = Panel.OPTIONS }) { Icon("back", 21.dp, modifier = Modifier.align(Alignment.CenterStart)) }
                        T(when (shown) { Panel.SUBS -> "Legendas"; Panel.SPEED -> "Velocidade"; Panel.AUDIO -> "Áudio"; Panel.SLEEP -> "Desligar sozinho"; Panel.QUALITY -> "Qualidade"; Panel.LIST -> if (live) "Canais" else "Episódios"; else -> "Opções" }, 20.sp, Modifier.weight(1f), weight = 750)
                        Box(Modifier.size(40.dp).tap("Fechar", "voltar") { panel = Panel.NONE }, Alignment.Center) { Icon("close", 20.dp) }
                    }
                    if (shown == Panel.LIST) {
                        val at = if (live) p.channels.indexOfFirst { it.key == p.channel!!.key } else p.episodes.indexOfFirst { it.id == p.episode?.id }; val list = rememberLazyListState(maxOf(0, at - 1))
                        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (live) items(p.channels, { it.key }) { c -> Box(if (c.key == p.channel!!.key) Modifier.firstFocus() else Modifier) { ChannelRow(c, c.key == p.channel!!.key) { nite.play(c, p.channels) } } }
                            else items(p.episodes, { it.id }) { e -> Choice("${e.num}. ${e.title}", e.id == p.episode?.id, "Temporada ${e.season}") { save(); nite.playing = p.copy(episode = e); panel = Panel.NONE } }
                        }
                    } else Column(Modifier.verticalScroll(rememberScrollState())) {
                        when (shown) {
                            Panel.QUALITY -> p.channel?.versions?.forEachIndexed { i, v -> Choice(quality(v, i), i == version, v.name) { version = i; panel = Panel.NONE } }
                            Panel.SPEED -> listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s -> Choice(speedName(s), s == speed) { speed = s } }
                            Panel.SLEEP -> { Choice("Desligado", sleepAt == 0L && !sleepEnd) { sleepAt = 0; sleepEnd = false }; if (!live) Choice(if (p.episode != null) "No fim do episódio" else "No fim do filme", sleepEnd) { sleepEnd = true; sleepAt = 0 }
                                listOf(15, 30, 45, 60, 90).forEach { m -> Choice("Em $m minutos") { sleepAt = System.currentTimeMillis() + m * 60_000L; sleepEnd = false; hint = Hint("check", "Vai pausar em $m minutos"); panel = Panel.NONE } } }
                            Panel.AUDIO -> trackList(tracks, C.TRACK_TYPE_AUDIO).let { l -> if (l.isEmpty()) T("Este vídeo não informa faixas de áudio.", 14.5.sp, color = Soft); l.forEach { (g, i, n) -> Choice(n, g.isTrackSelected(i), if (g.isTrackSupported(i)) "" else "Este aparelho não toca este formato") { choose(C.TRACK_TYPE_AUDIO, g, i) } } }
                            Panel.SUBS -> {
                                val inside = trackList(tracks, C.TRACK_TYPE_TEXT); val any = inside.any { it.first.isTrackSelected(it.second) }
                                fun drop() { subId = 0; cues = emptyList(); nite.store.prefs.edit().remove(subKey).apply() }
                                Choice("Sem legenda", !any && subId == 0L) { choose(C.TRACK_TYPE_TEXT, null, 0); drop() }
                                inside.forEach { (g, i, n) -> Choice(n, g.isTrackSelected(i), "Do próprio vídeo") { drop(); choose(C.TRACK_TYPE_TEXT, g, i) } }
                                OnlineSubs(p, subId) { id, c -> choose(C.TRACK_TYPE_TEXT, null, 0); subId = id; cues = c; nite.store.prefs.edit().putLong(subKey, id).apply() }
                                if (!live) Choice(if (subId < 0) "Trocar o arquivo de legenda" else "Abrir arquivo de legenda", subId < 0, fileSaid.ifEmpty { ".srt, .vtt ou .zip deste aparelho" }) { picking = true; runCatching { picker.launch(arrayOf("*/*")) }.onFailure { picking = false; fileSaid = "Este aparelho não tem um app de arquivos." } }
                                Adjust("Tamanho", "${(subSize * 100).toInt()}%") { subSize = (subSize + it * .1f).coerceIn(.6f, 2f); nite.store.prefs.edit().putFloat("tamanho", subSize).apply() }
                                if (subId != 0L) Adjust("Sincronia", if (subDelay == 0L) "no tempo" else String.format(Locale("pt", "BR"), "%+.1f s", subDelay / 1000f)) { subDelay += it * 500 }
                            }
                            else -> {
                                Choice("Áudio", sub = trackList(tracks, C.TRACK_TYPE_AUDIO).firstOrNull { it.first.isTrackSelected(it.second) }?.third.orEmpty(), icon = "vol") { panel = Panel.AUDIO }
                                if (live) Choice("Legendas do canal", icon = "cc") { panel = Panel.SUBS } else Choice("Velocidade", sub = speedName(speed), icon = "speed") { panel = Panel.SPEED }
                                Choice("Tela", sub = fit.label, icon = "full") { fit = Fit.entries[(fit.ordinal + 1) % 3]; nite.store.prefs.edit().putInt("ajuste", fit.ordinal).apply() }
                                Choice("Desligar sozinho", sub = if (sleepEnd) "No fim" else if (sleepAt > 0) "Faltam ${(sleepAt - System.currentTimeMillis()) / 60000 + 1} minutos" else "Desligado", icon = "live") { panel = Panel.SLEEP }
                                if (live && !TV) Choice("Travar a tela", icon = "lock") { panel = Panel.NONE; locked = true; controls = false }
                                T("Deslize para os lados para avançar, à esquerda para o brilho e à direita para o volume. Dois toques pulam 10 segundos. Segurar toca em 2x.".let { if (TV) (if (live) "Com os botões escondidos: cima e baixo trocam de canal, esquerda abre a lista e OK mostra os botões." else "Com os botões escondidos: esquerda e direita pulam 10 segundos, e segurar acelera. OK mostra os botões.") else if (live) "Deslize à esquerda para o brilho e à direita para o volume." else it }, 13.sp, Modifier.padding(top = 12.dp), color = Soft)
                            }
                        }
                    }
                } }
            }
        }
    } }
}

private fun pip(a: MainActivity, v: VideoSize) {
    val r = if (v.width > 0 && v.height > 0) (v.width.toFloat() / v.height).coerceIn(.45f, 2.35f) else 16 / 9f
    runCatching { a.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational((r * 1000).toInt(), 1000)).build()) }
}
private fun speedName(s: Float) = if (s == 1f) "Normal" else "${s.toString().trimEnd('0').trimEnd('.').replace('.', ',')}x"

@OptIn(UnstableApi::class)
private fun trackList(t: Tracks, type: Int): List<Triple<Tracks.Group, Int, String>> {
    var n = 0; val pt = Locale("pt", "BR")
    return t.groups.filter { it.type == type }.flatMap { g -> (0 until g.length).map { i ->
        val f = g.getTrackFormat(i); n++; val lang = f.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).getDisplayLanguage(pt).replaceFirstChar(Char::uppercase) }
        val extra = if (type == C.TRACK_TYPE_AUDIO) when { f.channelCount >= 8 -> "7.1"; f.channelCount >= 6 -> "5.1"; else -> null } else null
        Triple(g, i, listOfNotNull(lang ?: f.label ?: "Faixa $n", f.label?.takeIf { lang != null && !it.equals(lang, true) }, extra).joinToString(", "))
    } }
}

@Composable
private fun Sub(p: Playing) {
    val nite = LocalNite.current; var text by remember { mutableStateOf("") }
    LaunchedEffect(p.channel?.key, p.episode?.id) {
        text = p.episode?.let { "Temporada ${it.season}, episódio ${it.num}" + if (it.title.startsWith("Episódio ")) "" else ": ${it.title}" }.orEmpty()
        p.channel?.let { c -> delay(400); val now = System.currentTimeMillis() / 1000; val l = nite.guide(c); val i = l.indexOfFirst { now in it.start until it.end }; if (i >= 0) text = l[i].title + (l.getOrNull(i + 1)?.let { ". A seguir: ${it.title}" } ?: "") }
    }
    if (text.isNotEmpty()) T(text, 14.sp, color = Color(0xFFD0D0D8), lines = 1)
}
@Composable private fun Tool(icon: String, text: String, onTap: () -> Unit) = Row(Modifier.height(46.dp).tap(text, onTap = onTap).glass(CircleShape).padding(horizontal = 16.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Icon(icon, 19.dp); T(text, 14.sp, weight = 650, lines = 1) }

@Composable
private fun Seek(at: Float, ahead: Float, modifier: Modifier, jump: (Int, Int) -> Unit, onDrag: (Float) -> Unit, onSet: (Float) -> Unit) { val src = remember { MutableInteractionSource() }; val lit by src.collectIsFocusedAsState()
BoxWithConstraints(modifier.height(44.dp).then(if (!TV) Modifier else Modifier.onKeyEvent { val n = it.nativeKeyEvent; val way = when (n.keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> -1; KeyEvent.KEYCODE_DPAD_RIGHT -> 1; else -> 0 }; if (way != 0 && n.action == KeyEvent.ACTION_DOWN) jump(way, n.repeatCount); way != 0 }.focusable(true, src)).semantics { contentDescription = "Posição do vídeo" }.pointerInput(Unit) {
    awaitEachGesture {
        val d = awaitFirstDown(); d.consume(); var f = (d.position.x / size.width).coerceIn(0f, 1f); onDrag(f)
        while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; if (!c.pressed) { c.consume(); break }; f = (c.position.x / size.width).coerceIn(0f, 1f); c.consume(); onDrag(f) }
        onSet(f)
    }
}, Alignment.CenterStart) {
    Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(0x40FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(ahead.coerceIn(0f, 1f)).background(Color(0x40FFFFFF))); Box(Modifier.fillMaxHeight().fillMaxWidth(at.coerceIn(0f, 1f)).background(Color.White)) }
    Box(Modifier.offset(x = (maxWidth - 16.dp) * at.coerceIn(0f, 1f)).size(16.dp).scale(if (lit) 1.5f else 1f).border(if (lit) 3.dp else 0.dp, if (lit) Color(0x66FFFFFF) else Color.Transparent, CircleShape).clip(CircleShape).background(Color.White)) }
}
@Composable private fun Adjust(title: String, value: String, change: (Int) -> Unit) = Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    T(title, 15.sp, Modifier.weight(1f), weight = 600)
    Box(Modifier.size(44.dp).tap("Diminuir $title") { change(-1) }.glass(CircleShape), Alignment.Center) { T("−", 20.sp) }; T(value, 14.sp, Modifier.width(76.dp), align = TextAlign.Center); Box(Modifier.size(44.dp).tap("Aumentar $title") { change(1) }.glass(CircleShape), Alignment.Center) { T("+", 20.sp) }
}

@Composable
private fun OnlineSubs(p: Playing, chosen: Long, onPick: (Long, List<Cue>) -> Unit) {
    val nite = LocalNite.current; val scope = rememberCoroutineScope(); var found by remember(p.episode?.id) { mutableStateOf<List<SubFile>?>(null) }; var said by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    if (p.channel != null) return
    if (!nite.subs.ready) { T("Para buscar legendas na internet, coloque a sua chave do OpenSubtitles em Configurações.", 13.5.sp, Modifier.padding(vertical = 10.dp), color = Soft); return }
    if (found == null) Pill(if (busy) "Buscando…" else "Buscar na internet", Modifier.fillMaxWidth().padding(vertical = 8.dp), "search", height = 46.dp) {
        if (!busy) scope.launch(kotlinx.coroutines.Dispatchers.Main) { busy = true; said = ""; try { val d = nite.detailsOf(p.item); found = nite.subs.search(d.tmdb.takeIf { it > 0 } ?: p.item.tmdb, clean(p.item.title), p.episode).also { if (it.isEmpty()) said = "Não achei legenda para este título." } } catch (e: SubsError) { said = e.message!! } finally { busy = false } }
    }
    found?.forEach { s -> Choice(when (s.lang) { "pt-br" -> "Português (Brasil)"; "pt-pt" -> "Português (Portugal)"; else -> "Inglês" } + if (s.auto) ", automática" else "", s.id == chosen, s.release) {
        if (!busy) scope.launch(kotlinx.coroutines.Dispatchers.Main) { busy = true; said = "Baixando a legenda…"; said = try { val c = nite.subs.download(s.id); if (c.isEmpty()) "Esta legenda veio vazia. Tente outra." else { onPick(s.id, c); "" } } catch (e: SubsError) { e.message!! } finally { busy = false } }
    } }
    if (said.isNotEmpty()) T(said, 13.5.sp, Modifier.padding(vertical = 8.dp), color = Soft)
}
