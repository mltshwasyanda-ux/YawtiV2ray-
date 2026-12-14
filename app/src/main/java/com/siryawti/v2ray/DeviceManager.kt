package com.siryawti.v2ray

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.SecureRandom

data class VlessNodeBundle(
    val name: String,
    val rawUri: String,
    val payload: String,
    val proxy: String,
    val proxyPort: Int?
)

data class DeviceStatusInfo(
    val deviceId: String,
    val status: String,
    val networkProfile: String,
    val limitDays: Int,
    val remainingDays: Int,
    val limitGb: Double,
    val usedGb: Double,
    val messageTitle: String,
    val messageBody: String,
    val messageUpdatedAt: String,
    val tunnelReady: Boolean,
    val dnsPrimary: String,
    val dnsSecondary: String,
    val mtu: Int,
    val nodes: List<VlessNodeBundle>
)

class DeviceManager(context: Context) {
    private val prefs = context.getSharedPreferences("sir_yawti_prefs", Context.MODE_PRIVATE)
    private val client = OkHttpClient()
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString("device_id", null)
        if (!existing.isNullOrBlank()) return existing
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val rng = SecureRandom()
        fun seg(): String = (1..4).map { alphabet[rng.nextInt(alphabet.length)] }.joinToString("")
        val generated = "SY-${seg()}-${seg()}-${seg()}"
        prefs.edit().putString("device_id", generated).apply()
        return generated
    }

    fun isDarkMode(): Boolean = prefs.getBoolean("dark_mode", true)

    fun setDarkMode(enabled: Boolean) {
        prefs.edit().putBoolean("dark_mode", enabled).apply()
    }

    suspend fun syncWithPanel(): Result<DeviceStatusInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val deviceId = getOrCreateDeviceId()
            val bodyJson = JSONObject()
                .put("deviceId", deviceId)
                .put("deviceName", "${Build.MANUFACTURER} ${Build.MODEL}".take(64))
                .put("platform", "android")
                .put("appVersion", "1.0.0")
                .put("includeBundle", true)

            val req = Request.Builder()
                .url("${AppConfig.SERVER_BASE_URL}/api/client/sync")
                .post(bodyJson.toString().toRequestBody(jsonMedia))
                .build()

            val resp = client.newCall(req).execute()
            val text = resp.body?.string().orEmpty()
            require(resp.isSuccessful) { "Sync failed (${resp.code})" }

            val root = JSONObject(text)
            val dev = root.getJSONObject("device")
            val msg = root.getJSONObject("messageBox")
            val tunnel = root.optJSONObject("tunnel")

            val nodesList = mutableListOf<VlessNodeBundle>()
            val nodesArr = tunnel?.optJSONArray("nodes")
            if (nodesArr != null) {
                for (i in 0 until nodesArr.length()) {
                    val n = nodesArr.getJSONObject(i)
                    val pPort = if (n.isNull("proxyPort")) null else n.optInt("proxyPort")
                    nodesList.add(
                        VlessNodeBundle(
                            name = n.optString("name", "MTN x Telkom"),
                            rawUri = n.optString("rawUri", ""),
                            payload = n.optString("payload", ""),
                            proxy = n.optString("proxy", ""),
                            proxyPort = pPort
                        )
                    )
                }
            }

            DeviceStatusInfo(
                deviceId = dev.getString("deviceId"),
                status = dev.getString("status"),
                networkProfile = dev.optString("networkProfile", AppConfig.NETWORK_COMBO),
                limitDays = dev.optInt("limitDays", 0),
                remainingDays = dev.optInt("remainingDays", 0),
                limitGb = dev.optDouble("limitGb", 0.0),
                usedGb = dev.optDouble("usedGb", 0.0),
                messageTitle = msg.optString("title", "Sir Yawti Notice"),
                messageBody = msg.optString("body", ""),
                messageUpdatedAt = msg.optString("updatedAt", ""),
                tunnelReady = tunnel?.optBoolean("ready", false) == true && nodesList.isNotEmpty(),
                dnsPrimary = tunnel?.optString("dnsPrimary", "1.1.1.1") ?: "1.1.1.1",
                dnsSecondary = tunnel?.optString("dnsSecondary", "8.8.8.8") ?: "8.8.8.8",
                mtu = tunnel?.optInt("mtu", 1420) ?: 1420,
                nodes = nodesList
            )
        }
    }

    suspend fun reportUsageDelta(deltaGb: Double): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject()
                .put("deviceId", getOrCreateDeviceId())
                .put("deltaGb", deltaGb)
            val req = Request.Builder()
                .url("${AppConfig.SERVER_BASE_URL}/api/client/usage")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().close()
        }
    }
}
