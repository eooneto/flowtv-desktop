package app.nite

import android.app.Application
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.svg.SvgDecoder

class NiteApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() { super.onCreate(); TV = isTv(this) }
    val state by lazy { AppState(this).also { it.start() } }
    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context).crossfade(220)
        .components { add(OkHttpNetworkFetcherFactory({ Net.http })); add(SvgDecoder.Factory()) }.build()
}

class MainActivity : ComponentActivity() {
    var inPip by mutableStateOf(false)
    var onLeave: (() -> Unit)? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        // Na TV a tela já é deitada; no celular o app fica em pé, e só o vídeo deita.
        if (!TV) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val state = (application as NiteApp).state
        setContent { NiteUi(state) }
    }
    override fun onUserLeaveHint() { super.onUserLeaveHint(); onLeave?.invoke() }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) { super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig); inPip = isInPictureInPictureMode }
}
