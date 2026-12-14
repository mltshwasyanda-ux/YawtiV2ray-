package com.siryawti.v2ray

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat

class SirYawtiVpnService : VpnService() {
    private var tunInterface: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            return START_NOT_STICKY
        }

        val bundle = VlessNodeBundle(
            name = AppConfig.NETWORK_COMBO,
            rawUri = intent?.getStringExtra(EXTRA_VLESS_URI).orEmpty(),
            payload = intent?.getStringExtra(EXTRA_PAYLOAD).orEmpty(),
            proxy = intent?.getStringExtra(EXTRA_PROXY).orEmpty(),
            proxyPort = intent?.getIntExtra(EXTRA_PROXY_PORT, 0)?.takeIf { it > 0 }
        )
        val dnsPrimary = intent?.getStringExtra(EXTRA_DNS_PRIMARY) ?: "1.1.1.1"
        val dnsSecondary = intent?.getStringExtra(EXTRA_DNS_SECONDARY) ?: "8.8.8.8"
        val mtu = intent?.getIntExtra(EXTRA_MTU, 1420) ?: 1420

        startForegroundNotification()
        val xrayConfigJson = VlessParser.toXrayJson(bundle, dnsPrimary, dnsSecondary)

        val builder = Builder()
            .setSession(AppConfig.APP_NAME)
            .addAddress("10.0.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(dnsPrimary)
            .addDnsServer(dnsSecondary)
            .setMtu(mtu)

        tunInterface = builder.establish()
        // Pass xrayConfigJson and tunInterface.fd to your bundled LibXray / tun2socks AAR core:
        // LibXray.runXray(xrayConfigJson, tunInterface?.fd ?: -1)
        return START_STICKY
    }

    private fun stopVpn() {
        tunInterface?.close()
        tunInterface = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }

    private fun startForegroundNotification() {
        val channelId = "sir_yawti_vpn_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr.createNotificationChannel(
                NotificationChannel(channelId, AppConfig.APP_NAME, NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle(AppConfig.APP_NAME)
            .setContentText("${AppConfig.NETWORK_COMBO} tunnel active")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .build()
        startForeground(101, notification)
    }

    companion object {
        const val ACTION_STOP = "STOP_VPN"
        const val EXTRA_VLESS_URI = "vless_uri"
        const val EXTRA_PAYLOAD = "payload"
        const val EXTRA_PROXY = "proxy"
        const val EXTRA_PROXY_PORT = "proxy_port"
        const val EXTRA_DNS_PRIMARY = "dns_primary"
        const val EXTRA_DNS_SECONDARY = "dns_secondary"
        const val EXTRA_MTU = "mtu"
    }
}
