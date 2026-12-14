package com.siryawti.v2ray

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.TrafficStats
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var deviceManager: DeviceManager
    private var pendingVpnStart: (() -> Unit)? = null

    private val vpnPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                pendingVpnStart?.invoke()
            }
            pendingVpnStart = null
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        deviceManager = DeviceManager(this)

        setContent {
            var isDark by remember { mutableStateOf(deviceManager.isDarkMode()) }
            MaterialTheme(colorScheme = if (isDark) darkColorScheme() else lightColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SirYawtiTwoPageApp(
                        isDark = isDark,
                        onToggleDark = { next ->
                            isDark = next
                            deviceManager.setDarkMode(next)
                        }
                    )
                }
            }
        }
    }

    @Composable
    private fun SirYawtiTwoPageApp(isDark: Boolean, onToggleDark: (Boolean) -> Unit) {
        val scope = rememberCoroutineScope()
        var currentPage by remember { mutableIntStateOf(0) } // 0 = Connection, 1 = Settings
        var info by remember { mutableStateOf<DeviceStatusInfo?>(null) }
        var connected by remember { mutableStateOf(false) }
        var notice by remember { mutableStateOf<String?>(null) }
        var downKbps by remember { mutableDoubleStateOf(0.0) }
        var upKbps by remember { mutableDoubleStateOf(0.0) }

        LaunchedEffect(Unit) {
            deviceManager.syncWithPanel()
                .onSuccess { info = it }
                .onFailure { notice = it.message }
        }

        LaunchedEffect(connected) {
            var prevRx = TrafficStats.getTotalRxBytes()
            var prevTx = TrafficStats.getTotalTxBytes()
            while (connected) {
                delay(1000)
                val rx = TrafficStats.getTotalRxBytes()
                val tx = TrafficStats.getTotalTxBytes()
                downKbps = ((rx - prevRx).coerceAtLeast(0L)) / 1024.0
                upKbps = ((tx - prevTx).coerceAtLeast(0L)) / 1024.0
                prevRx = rx
                prevTx = tx
            }
            downKbps = 0.0
            upKbps = 0.0
        }

        Scaffold(
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = currentPage == 0,
                        onClick = { currentPage = 0 },
                        icon = { Text("VPN") },
                        label = { Text("Connection") }
                    )
                    NavigationBarItem(
                        selected = currentPage == 1,
                        onClick = { currentPage = 1 },
                        icon = { Text("CFG") },
                        label = { Text("Settings") }
                    )
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(AppConfig.APP_NAME, style = MaterialTheme.typography.headlineSmall)

                if (currentPage == 0) {
                    // PAGE 1: Connection, Live Speeds, Remaining Days, Used/Total GB, Network MTN x Telkom
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Network")
                            Text(info?.networkProfile ?: AppConfig.NETWORK_COMBO)
                        }
                    }

                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Button(
                            onClick = {
                                if (connected) {
                                    startService(Intent(this@MainActivity, SirYawtiVpnService::class.java).apply {
                                        action = SirYawtiVpnService.ACTION_STOP
                                    })
                                    connected = false
                                } else {
                                    scope.launch {
                                        val synced = deviceManager.syncWithPanel().getOrNull()
                                        if (synced != null) info = synced
                                        if (synced != null && synced.tunnelReady) {
                                            val node = synced.nodes.first()
                                            val startFn = {
                                                startForegroundService(Intent(this@MainActivity, SirYawtiVpnService::class.java).apply {
                                                    putExtra(SirYawtiVpnService.EXTRA_VLESS_URI, node.rawUri)
                                                    putExtra(SirYawtiVpnService.EXTRA_PAYLOAD, node.payload)
                                                    putExtra(SirYawtiVpnService.EXTRA_PROXY, node.proxy)
                                                    putExtra(SirYawtiVpnService.EXTRA_PROXY_PORT, node.proxyPort ?: 0)
                                                    putExtra(SirYawtiVpnService.EXTRA_DNS_PRIMARY, synced.dnsPrimary)
                                                    putExtra(SirYawtiVpnService.EXTRA_DNS_SECONDARY, synced.dnsSecondary)
                                                    putExtra(SirYawtiVpnService.EXTRA_MTU, synced.mtu)
                                                })
                                                connected = true
                                                notice = null
                                            }
                                            val prep = VpnService.prepare(this@MainActivity)
                                            if (prep != null) {
                                                pendingVpnStart = startFn
                                                vpnPermissionLauncher.launch(prep)
                                            } else {
                                                startFn()
                                            }
                                        } else {
                                            notice = "Device pending admin approval. Check Device ID in Settings."
                                        }
                                    }
                                }
                            },
                            shape = CircleShape,
                            modifier = Modifier.size(150.dp)
                        ) {
                            Text(if (connected) "Disconnect" else "Connect")
                        }
                    }

                    notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Card(modifier = Modifier.weight(1f)) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text("Download", style = MaterialTheme.typography.labelSmall)
                                Text(String.format("%.1f KB/s", downKbps), style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        Card(modifier = Modifier.weight(1f)) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text("Upload", style = MaterialTheme.typography.labelSmall)
                                Text(String.format("%.1f KB/s", upKbps), style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }

                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val days = if (info?.status == "approved") info?.remainingDays ?: 0 else 0
                            val used = info?.usedGb ?: 0.0
                            val limit = info?.limitGb ?: 0.0
                            Text("Remaining Days: $days Days")
                            Text(String.format("Used Data: %.2f / %.2f GB", used, limit))
                        }
                    }
                } else {
                    // PAGE 2: Settings (Device ID + Dark/Light Mode + Message Box)
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(info?.messageTitle ?: "Message Box", style = MaterialTheme.typography.titleMedium)
                            Text(info?.messageBody ?: "Check back for updates from Sir Yawti.")
                        }
                    }

                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Dark Mode")
                            Switch(checked = isDark, onCheckedChange = onToggleDark)
                        }
                    }

                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Device ID", style = MaterialTheme.typography.labelMedium)
                            val id = info?.deviceId ?: deviceManager.getOrCreateDeviceId()
                            Text(id, style = MaterialTheme.typography.titleMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText("Device ID", id))
                                }) { Text("Copy Device ID") }
                                Button(onClick = {
                                    scope.launch {
                                        deviceManager.syncWithPanel().onSuccess { info = it }
                                    }
                                }) { Text("Sync") }
                            }
                        }
                    }
                }
            }
        }
    }
}
