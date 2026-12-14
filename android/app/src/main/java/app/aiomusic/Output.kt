package app.aiomusic

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import androidx.media3.exoplayer.ExoPlayer
import com.google.android.gms.cast.framework.CastContext
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

object Cast {
    fun context(ctx: Context): CastContext? = try {
        CastContext.getSharedInstance(ctx.applicationContext)
    } catch (e: Exception) {
        Logs.w("cast", "Cast is not available: ${e.message}")
        null
    }

    fun selector(ctx: Context): MediaRouteSelector? = context(ctx)?.mergedSelector
}

object Output {
    private var exo: ExoPlayer? = null
    var chosenId by mutableStateOf<Int?>(null)

    private val supported = setOf(
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_HDMI,
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_DOCK,
        AudioDeviceInfo.TYPE_AUX_LINE,
        23, 26, 27, 30,
    )

    fun attach(p: ExoPlayer) {
        exo = p
    }

    fun detach() {
        exo = null
    }

    private fun am(ctx: Context) = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun rank(type: Int): Int = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 23, 26, 27, 30 -> 0
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> 1
        AudioDeviceInfo.TYPE_HDMI -> 2
        else -> 3
    }

    fun devices(ctx: Context): List<AudioDeviceInfo> =
        am(ctx).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type in supported }
            .distinctBy { it.id }
            .sortedBy { rank(it.type) }

    fun selected(ctx: Context, list: List<AudioDeviceInfo>): Int? {
        val c = chosenId
        if (c != null && list.any { it.id == c }) return c
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val active = am(ctx).getAudioDevicesForAttributes(attrs)
                val hit = active.firstOrNull { a -> list.any { it.id == a.id } }
                if (hit != null) return hit.id
            } catch (e: Exception) {
                Logs.w("output", "Could not read the active output: ${e.message}")
            }
        }
        return list.minByOrNull { rank(it.type) }?.id
    }

    fun select(d: AudioDeviceInfo) {
        chosenId = d.id
        if (Build.VERSION.SDK_INT >= 23) exo?.setPreferredAudioDevice(d)
        Logs.i("output", "Output set to ${label(d)}")
    }

    fun dropIfGone(list: List<AudioDeviceInfo>) {
        val c = chosenId ?: return
        if (list.none { it.id == c }) {
            chosenId = null
            if (Build.VERSION.SDK_INT >= 23) exo?.setPreferredAudioDevice(null)
        }
    }

    fun label(d: AudioDeviceInfo): String {
        val p = d.productName?.toString().orEmpty()
        return when (d.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Phone speaker"
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headphones"
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> p.ifBlank { "USB audio" }
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 23, 26, 27, 30 -> p.ifBlank { "Bluetooth" }
            AudioDeviceInfo.TYPE_HDMI -> "HDMI"
            else -> p.ifBlank { "Audio output" }
        }
    }

    fun icon(d: AudioDeviceInfo): ImageVector = when (d.type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> Icons.Filled.PhoneAndroid
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> Icons.Filled.Headphones
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> Icons.Filled.Usb
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 23, 26, 27, 30 -> Icons.Filled.Bluetooth
        AudioDeviceInfo.TYPE_HDMI -> Icons.Filled.Tv
        else -> Icons.Filled.Speaker
    }
}

@Composable
private fun OutRow(icon: ImageVector, label: String, on: Boolean, glow: Color, onClick: () -> Unit) {
    val rowShape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .clip(rowShape)
            .background(if (on) glow.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.07f))
            .then(if (on) Modifier.border(1.5.dp, glow, rowShape) else Modifier)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (on) glow else Color.White, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            label, color = Color.White, fontSize = 16.sp,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (on) Icon(Icons.Filled.Check, "Selected", tint = glow, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun OutputCard(base: Color, glow: Color, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val am = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var devices by remember { mutableStateOf(Output.devices(ctx)) }
    DisposableEffect(Unit) {
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                devices = Output.devices(ctx)
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                devices = Output.devices(ctx)
                Output.dropIfGone(devices)
            }
        }
        am.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper()))
        onDispose { am.unregisterAudioDeviceCallback(cb) }
    }
    LaunchedEffect(Output.chosenId) {
        delay(400)
        devices = Output.devices(ctx)
    }

    val router = remember { MediaRouter.getInstance(ctx) }
    val selector = remember { Cast.selector(ctx) }
    var routes by remember { mutableStateOf<List<MediaRouter.RouteInfo>>(emptyList()) }
    var routeSel by remember { mutableStateOf<String?>(null) }
    DisposableEffect(selector) {
        val sel = selector
        if (sel == null) {
            onDispose { }
        } else {
            fun refresh() {
                routes = router.routes.filter { !it.isDefaultOrBluetooth && it.isEnabled && it.matchesSelector(sel) }
                routeSel = router.selectedRoute.id
            }
            val cb = object : MediaRouter.Callback() {
                override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
                override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
                override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
                override fun onRouteSelected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = refresh()
                override fun onRouteUnselected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = refresh()
            }
            router.addCallback(sel, cb, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
            refresh()
            onDispose { router.removeCallback(cb) }
        }
    }
    val castRoute = routes.firstOrNull { it.id == routeSel }

    val phoneMax = remember { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    val max = castRoute?.volumeMax?.coerceAtLeast(1) ?: phoneMax
    var vol by remember { mutableFloatStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(dragging, castRoute?.id) {
        while (!dragging) {
            vol = castRoute?.volume?.toFloat() ?: am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
            delay(300)
        }
    }
    val sel = Output.selected(ctx, devices)
    val selName = castRoute?.name ?: devices.firstOrNull { it.id == sel }?.let { Output.label(it) }
    val shape = RoundedCornerShape(28.dp)
    val none = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = none, indication = null) { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(24.dp).fillMaxWidth()
                .heightIn(max = 620.dp)
                .clip(shape)
                .background(base.copy(alpha = 0.86f))
                .glass(shape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .padding(20.dp),
        ) {
            Text("Output", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(10.dp))
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (devices.isEmpty()) {
                    Text("No outputs found", color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(vertical = 12.dp))
                }
                devices.forEach { d ->
                    OutRow(Output.icon(d), Output.label(d), d.id == sel && castRoute == null, glow) {
                        if (castRoute != null) router.selectRoute(router.defaultRoute)
                        Output.select(d)
                    }
                }
                if (selector != null) {
                    Spacer(Modifier.height(10.dp))
                    Text("Cast devices", color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
                    if (routes.isEmpty()) {
                        Text(
                            "Looking for Cast devices on this network...",
                            color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                    }
                    routes.forEach { r ->
                        val on = r.id == routeSel
                        OutRow(if (on) Icons.Filled.CastConnected else Icons.Filled.Cast, r.name, on, glow) {
                            Logs.i("cast", "Selecting ${r.name}")
                            router.selectRoute(r)
                        }
                    }
                } else {
                    Spacer(Modifier.height(10.dp))
                    Text("Cast is not available on this device", color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            CarvedLine()
            Spacer(Modifier.height(10.dp))
            Text(
                if (selName != null) "Volume - $selName" else "Volume",
                color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.VolumeDown, null, tint = Color.White, modifier = Modifier.size(22.dp))
                Slider(
                    value = vol.coerceIn(0f, max.toFloat()),
                    onValueChange = {
                        dragging = true
                        vol = it
                        if (castRoute != null) {
                            castRoute.requestSetVolume(it.roundToInt())
                        } else {
                            try {
                                am.setStreamVolume(AudioManager.STREAM_MUSIC, it.roundToInt(), 0)
                            } catch (e: SecurityException) {
                                Logs.w("output", "Could not change the volume: ${e.message}")
                            }
                        }
                    },
                    onValueChangeFinished = { dragging = false },
                    valueRange = 0f..max.toFloat(),
                    steps = if (max in 2..60) max - 1 else 0,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White, activeTrackColor = glow,
                        inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                        activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
                    ),
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                )
                Icon(Icons.Filled.VolumeUp, null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }
    }
}
