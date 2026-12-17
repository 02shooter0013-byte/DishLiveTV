package com.dishlive.tv

import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.net.ServerSocket

class MainActivity : ComponentActivity() {
    private var keyHandler: ((Int) -> Boolean)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DishLiveApp(onRegisterKeyHandler = { keyHandler = it }) }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyHandler?.invoke(keyCode) == true) return true
        return super.onKeyDown(keyCode, event)
    }
}

@Composable
fun DishLiveApp(onRegisterKeyHandler: ((Int) -> Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("dishlive", 0) }
    val defaultPlaylist = "https://" + "iptv-org.github.io/iptv/countries/in.m3u"

    var m3uUrl by remember { mutableStateOf(prefs.getString("m3u_url", defaultPlaylist) ?: defaultPlaylist) }
    var channels by remember { mutableStateOf(emptyList<TvChannel>()) }
    var currentIndex by remember { mutableIntStateOf(prefs.getInt("last_idx", 0)) }
    var previousIndex by remember { mutableIntStateOf(0) }
    var playlistOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var showBanner by remember { mutableStateOf(true) }
    var highlightedIndex by remember { mutableIntStateOf(0) }
    var numberBuffer by remember { mutableStateOf("") }
    var isBuffering by remember { mutableStateOf(true) }
    val listState = rememberLazyListState()

    fun switchToIndex(newIdx: Int) {
        if (channels.isEmpty()) return
        val wrapped = ((newIdx % channels.size) + channels.size) % channels.size
        previousIndex = currentIndex
        currentIndex = wrapped
        highlightedIndex = wrapped
        prefs.edit().putInt("last_idx", wrapped).apply()
        showBanner = true
    }

    LaunchedEffect(m3uUrl) {
        if (m3uUrl.isNotBlank()) {
            val loaded = withContext(Dispatchers.IO) { fetchAndCategorizeM3u(m3uUrl) }
            if (loaded.isNotEmpty()) {
                channels = loaded
                if (currentIndex >= loaded.size) currentIndex = 0
                highlightedIndex = currentIndex
            }
        }
    }

    LaunchedEffect(currentIndex, showBanner) {
        if (showBanner) {
            delay(4000)
            showBanner = false
        }
    }

    LaunchedEffect(numberBuffer) {
        if (numberBuffer.isNotEmpty()) {
            delay(1400)
            val targetNum = numberBuffer.toIntOrNull()
            numberBuffer = ""
            if (targetNum != null) {
                val found = channels.indexOfFirst { it.dthNumber == targetNum }
                if (found != -1) switchToIndex(found)
            }
        }
    }
        LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            try {
                val server = ServerSocket(8080)
                while (isActive) {
                    val client = server.accept()
                    val req = client.getInputStream().bufferedReader().readLine() ?: ""
                    if (req.contains("GET /next")) withContext(Dispatchers.Main) { switchToIndex(currentIndex + 1) }
                    if (req.contains("GET /prev")) withContext(Dispatchers.Main) { switchToIndex(currentIndex - 1) }
                    if (req.contains("GET /num/")) {
                        val num = req.substringAfter("GET /num/").substringBefore(" ").toIntOrNull()
                        if (num != null) withContext(Dispatchers.Main) {
                            val idx = channels.indexOfFirst { it.dthNumber == num }
                            if (idx != -1) switchToIndex(idx)
                        }
                    }
                    val html = "<html><body style='background:#0b0f17;color:#fff;font-family:sans-serif;text-align:center;padding:24px'><h2>DishLive Remote</h2><button style='padding:18px 28px;font-size:20px' onclick=\"fetch('/prev')\">CH -</button> <button style='padding:18px 28px;font-size:20px' onclick=\"fetch('/next')\">CH +</button><br><br><input id='n' type='number' placeholder='CH #' style='padding:14px;font-size:20px;width:140px'><button style='padding:14px 24px;font-size:20px' onclick=\"fetch('/num/'+document.getElementById('n').value)\">GO</button></body></html>"
                    val out = client.getOutputStream()
                    val header = "HTTP/1.1 200 OK\r\nContent-Type: text/html\r\n\r\n"
                    out.write((header + html).toByteArray())
                    out.flush()
                    client.close()
                }
            } catch (_: Exception) {}
        }
    }

    SideEffect {
        onRegisterKeyHandler { keyCode ->
            when (keyCode) {
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BOOKMARK -> {
                    settingsOpen = false
                    playlistOpen = !playlistOpen
                    highlightedIndex = currentIndex
                    true
                }
                KeyEvent.KEYCODE_CHANNEL_UP -> {
                    playlistOpen = false
                    settingsOpen = !settingsOpen
                    true
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    switchToIndex(previousIndex)
                    true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (!playlistOpen && !settingsOpen) {
                    switchToIndex(currentIndex + 1)
                    true
                } else false
                KeyEvent.KEYCODE_DPAD_LEFT -> if (!playlistOpen && !settingsOpen) {
                    switchToIndex(currentIndex - 1)
                    true
                } else false
                KeyEvent.KEYCODE_DPAD_DOWN -> if (playlistOpen && channels.isNotEmpty()) {
                    highlightedIndex = (highlightedIndex + 1) % channels.size
                    scope.launch { listState.animateScrollToItem(highlightedIndex) }
                    true
                } else if (!settingsOpen) {
                    showBanner = true
                    true
                } else false
                KeyEvent.KEYCODE_DPAD_UP -> if (playlistOpen && channels.isNotEmpty()) {
                    highlightedIndex = (highlightedIndex - 1 + channels.size) % channels.size
                    scope.launch { listState.animateScrollToItem(highlightedIndex) }
                    true
                } else if (!settingsOpen) {
                    showBanner = true
                    true
                } else false
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (playlistOpen) {
                    switchToIndex(highlightedIndex)
                    playlistOpen = false
                    true
                } else if (!settingsOpen) {
                    showBanner = !showBanner
                    true
                } else false
                KeyEvent.KEYCODE_BACK -> if (playlistOpen) {
                    playlistOpen = false
                    true
                } else if (settingsOpen) {
                    settingsOpen = false
                    true
                } else false
                in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                    if (numberBuffer.length < 4) numberBuffer += (keyCode - KeyEvent.KEYCODE_0).toString()
                    true
                }
                else -> false
            }
        }
    }
        val currentChannel = channels.getOrNull(currentIndex)
    val nextChannel = if (channels.isNotEmpty()) channels[(currentIndex + 1) % channels.size] else null

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (currentChannel != null) {
            SeamlessVlcPlayer(
                activeUrl = currentChannel.url,
                preloadUrl = nextChannel?.url ?: "",
                onBuffering = { isBuffering = it }
            )
        }
        if (numberBuffer.isNotEmpty() || showBanner) {
            val badgeText = if (numberBuffer.isNotEmpty()) numberBuffer else (currentChannel?.dthNumber?.toString() ?: "---")
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(32.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xCC111827))
                    .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            ) {
                Text(text = badgeText, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            }
        }
        AnimatedVisibility(
            visible = showBanner && currentChannel != null && !playlistOpen,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            currentChannel?.let { ch ->
                val statusText = ch.category + "  •  " + (if (isBuffering) "Tuning..." else "LIVE HD")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 48.dp, vertical = 36.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xE60F172A), Color(0xCC1E293B))))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(24.dp))
                        .padding(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF2563EB))
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Text(text = ch.dthNumber.toString(), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(20.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = ch.name, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                        Text(text = statusText, color = Color(0xFF94A3B8), fontSize = 16.sp)
                    }
                    if (nextChannel != null) {
                        val upNextText = "Up Next: " + nextChannel.dthNumber + " " + nextChannel.name
                        Text(text = upNextText, color = Color(0xFFCBD5E1), fontSize = 15.sp)
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = playlistOpen,
            enter = slideInHorizontally { -it } + fadeIn(),
            exit = slideOutHorizontally { -it } + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(420.dp)
                    .background(Color(0xF00B0F19))
                    .border(1.dp, Color.White.copy(alpha = 0.12f))
                    .padding(24.dp)
            ) {
                Text(text = "DishLive Guide (" + channels.size + ")", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(channels) { idx: Int, ch: TvChannel ->
                        val focused = idx == highlightedIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (focused) Color(0xFF2563EB) else Color(0xFF161E2E))
                                .clickable { switchToIndex(idx); playlistOpen = false }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = ch.dthNumber.toString(),
                                color = if (focused) Color.White else Color(0xFF60A5FA),
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                modifier = Modifier.width(56.dp)
                            )
                            Column {
                                Text(text = ch.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                                Text(text = ch.category, color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
        if (settingsOpen) {
            val wifiMgr = context.applicationContext.getSystemService(WifiManager::class.java)
            val ip = wifiMgr?.connectionInfo?.ipAddress ?: 0
            val ipStr = String.format("%d.%d.%d.%d", ip and 0xff, ip shr 8 and 0xff, ip shr 16 and 0xff, ip shr 24 and 0xff)
            var inputUrl by remember { mutableStateOf(m3uUrl) }
            Box(modifier = Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier
                        .width(620.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xFF111827))
                        .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(24.dp))
                        .padding(32.dp)
                ) {
                    Text(text = "DishLive Settings", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    Text(text = "Mobile Remote (Phone Wi-Fi): http://" + ipStr + ":8080", color = Color(0xFF38BDF8), fontSize = 16.sp)
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(value = inputUrl, onValueChange = { inputUrl = it }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { m3uUrl = inputUrl.trim(); prefs.edit().putString("m3u_url", m3uUrl).apply(); settingsOpen = false }) {
                            Text("Save & Reload")
                        }
                        OutlinedButton(onClick = { settingsOpen = false }) { Text("Close") }
                    }
                }
            }
        }
    }
}

@Composable
fun SeamlessVlcPlayer(activeUrl: String, preloadUrl: String, onBuffering: (Boolean) -> Unit) {
    val context = LocalContext.current
    val libVLC = remember { LibVLC(context, arrayListOf("--network-caching=550", "--live-caching=550", "--clock-jitter=0", "--drop-late-frames")) }
    val mainPlayer = remember { MediaPlayer(libVLC) }
    val prewarmPlayer = remember { MediaPlayer(libVLC).apply { volume = 0 } }

    LaunchedEffect(activeUrl) {
        if (activeUrl.isNotBlank()) {
            onBuffering(true)
            prewarmPlayer.stop()
            val media = Media(libVLC, Uri.parse(activeUrl)).apply { setHWDecoderEnabled(true, false); addOption(":network-caching=550") }
            mainPlayer.media = media
            media.release()
            mainPlayer.play()
            if (preloadUrl.isNotBlank() && preloadUrl != activeUrl) {
                delay(1200)
                val nextMedia = Media(libVLC, Uri.parse(preloadUrl)).apply { addOption(":network-caching=550") }
                prewarmPlayer.media = nextMedia
                nextMedia.release()
                prewarmPlayer.play()
            }
        }
    }
    DisposableEffect(mainPlayer) {
        mainPlayer.setEventListener { if (it.type == MediaPlayer.Event.Playing) onBuffering(false) }
        onDispose { mainPlayer.stop(); mainPlayer.detachViews(); mainPlayer.release(); prewarmPlayer.stop(); prewarmPlayer.release(); libVLC.release() }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            VLCVideoLayout(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                mainPlayer.attachViews(this, null, false, false)
            }
        }
    )
}
