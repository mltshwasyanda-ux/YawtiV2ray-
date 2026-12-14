package com.siryawti.v2ray

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class ParsedVless(
    val name: String,
    val uuid: String,
    val address: String,
    val port: Int,
    val security: String,
    val network: String,
    val sni: String,
    val flow: String,
    val fingerprint: String,
    val publicKey: String,
    val shortId: String,
    val path: String,
    val host: String
)

object VlessParser {
    fun parse(rawUri: String): ParsedVless {
        val uri = Uri.parse(rawUri.trim())
        require(uri.scheme == "vless") { "Expected vless:// URI" }
        return ParsedVless(
            name = uri.fragment ?: "MTN x Telkom Node",
            uuid = uri.userInfo ?: "",
            address = uri.host ?: "",
            port = if (uri.port > 0) uri.port else 443,
            security = uri.getQueryParameter("security") ?: "none",
            network = uri.getQueryParameter("type") ?: "tcp",
            sni = uri.getQueryParameter("sni") ?: "",
            flow = uri.getQueryParameter("flow") ?: "",
            fingerprint = uri.getQueryParameter("fp") ?: "chrome",
            publicKey = uri.getQueryParameter("pbk") ?: "",
            shortId = uri.getQueryParameter("sid") ?: "",
            path = uri.getQueryParameter("path") ?: "/",
            host = uri.getQueryParameter("host") ?: ""
        )
    }

    fun toXrayJson(
        bundle: VlessNodeBundle,
        dnsPrimary: String,
        dnsSecondary: String
    ): String {
        val node = parse(bundle.rawUri)
        val effectiveAddress = bundle.proxy.ifBlank { node.address }
        val effectivePort = if (bundle.proxy.isNotBlank() && bundle.proxyPort != null) bundle.proxyPort else node.port

        val stream = JSONObject()
            .put("network", node.network)
            .put("security", node.security)

        if (node.security == "reality") {
            stream.put(
                "realitySettings",
                JSONObject()
                    .put("serverName", node.sni.ifBlank { node.address })
                    .put("fingerprint", node.fingerprint)
                    .put("publicKey", node.publicKey)
                    .put("shortId", node.shortId)
            )
        } else if (node.security == "tls") {
            stream.put(
                "tlsSettings",
                JSONObject()
                    .put("serverName", node.sni.ifBlank { node.address })
                    .put("fingerprint", node.fingerprint)
            )
        }

        if (node.network == "ws") {
            val headers = JSONObject()
            if (node.host.isNotBlank()) headers.put("Host", node.host)
            if (bundle.payload.isNotBlank()) headers.put("X-SirYawti-Payload", bundle.payload)
            stream.put("wsSettings", JSONObject().put("path", node.path).put("headers", headers))
        }

        val user = JSONObject()
            .put("id", node.uuid)
            .put("encryption", "none")
        if (node.flow.isNotBlank()) user.put("flow", node.flow)

        val outbound = JSONObject()
            .put("tag", "proxy")
            .put("protocol", "vless")
            .put(
                "settings",
                JSONObject().put(
                    "vnext",
                    JSONArray().put(
                        JSONObject()
                            .put("address", effectiveAddress)
                            .put("port", effectivePort)
                            .put("users", JSONArray().put(user))
                    )
                )
            )
            .put("streamSettings", stream)

        return JSONObject()
            .put("dns", JSONObject().put("servers", JSONArray().put(dnsPrimary).put(dnsSecondary)))
            .put("inbounds", JSONArray().put(
                JSONObject()
                    .put("tag", "socks")
                    .put("port", 10808)
                    .put("listen", "127.0.0.1")
                    .put("protocol", "socks")
                    .put("settings", JSONObject().put("udp", true))
            ))
            .put("outbounds", JSONArray().put(outbound).put(JSONObject().put("tag", "direct").put("protocol", "freedom")))
            .toString(2)
    }
}
