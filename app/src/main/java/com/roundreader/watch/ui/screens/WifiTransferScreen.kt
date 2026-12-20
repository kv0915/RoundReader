package com.roundreader.watch.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roundreader.watch.R
import com.roundreader.watch.data.BookDao
import com.roundreader.watch.data.BookRepository
import com.roundreader.watch.ui.components.RoundScreenGeometry
import com.roundreader.watch.ui.theme.RoundColors
import com.roundreader.watch.wifi.WifiTransferServer

@Composable
fun WifiTransferScreen(
    repository: BookRepository,
    bookDao: BookDao,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var serverAddress by remember { mutableStateOf<String?>(null) }
    var serverError by remember { mutableStateOf<String?>(null) }
    var receivedCount by remember { mutableIntStateOf(0) }
    var lastBookTitle by remember { mutableStateOf<String?>(null) }

    // Keep screen on while Wi-Fi transfer is active
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Start NanoHTTPD server on available port
    DisposableEffect(Unit) {
        var server: WifiTransferServer? = null
        var startedPort = 8080
        var started = false

        for (port in 8080..8090) {
            try {
                val candidate = WifiTransferServer(
                    port = port,
                    repository = repository,
                    bookDao = bookDao,
                    onBookImported = { book ->
                        receivedCount += 1
                        lastBookTitle = book.title
                    }
                )
                candidate.start(5000, false)
                server = candidate
                startedPort = port
                started = true
                break
            } catch (_: Exception) {
                // Try next port
            }
        }

        if (started) {
            val ip = WifiTransferServer.getLocalIpv4Address()
            serverAddress = if (ip != null) "http://$ip:$startedPort" else null
            if (ip == null) {
                serverError = "未检测到局域网 Wi-Fi IP，请确认手表已连接 Wi-Fi"
            }
        } else {
            serverError = "无法启动本地传输服务"
        }

        onDispose {
            runCatching { server?.stop() }
        }
    }

    LaunchedEffect(Unit) {
        // Refresh IP if needed
        if (serverAddress == null && serverError == null) {
            val ip = WifiTransferServer.getLocalIpv4Address()
            if (ip != null) serverAddress = "http://$ip:8080"
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(RoundColors.PureBlack),
        contentAlignment = Alignment.Center
    ) {
        val horizPad = RoundScreenGeometry.safeHorizontalPadding(maxWidth)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizPad, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Wifi,
                contentDescription = null,
                tint = RoundColors.AccentCyan,
                modifier = Modifier.size(26.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.wifi_transfer),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = RoundColors.TextPrimary
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (serverAddress != null) {
                Text(
                    text = stringResource(R.string.wifi_hint),
                    fontSize = 11.sp,
                    color = RoundColors.TextSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = RoundColors.SurfaceElevated,
                    border = BorderStroke(1.dp, RoundColors.AccentCyan.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = serverAddress!!,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = RoundColors.AccentAmber,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            } else {
                Text(
                    text = serverError ?: "正在初始化...",
                    fontSize = 12.sp,
                    color = RoundColors.DangerMuted,
                    textAlign = TextAlign.Center
                )
            }

            if (receivedCount > 0) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "已接收 $receivedCount 本：${lastBookTitle.orEmpty()}",
                    fontSize = 11.sp,
                    color = RoundColors.AccentCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            Surface(
                shape = CircleShape,
                color = RoundColors.SurfaceDark,
                border = BorderStroke(1.dp, RoundColors.BorderSubtle),
                modifier = Modifier.clickable(onClick = onBack)
            ) {
                Text(
                    text = stringResource(R.string.back_to_bookshelf),
                    fontSize = 12.sp,
                    color = RoundColors.TextPrimary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    }
}
