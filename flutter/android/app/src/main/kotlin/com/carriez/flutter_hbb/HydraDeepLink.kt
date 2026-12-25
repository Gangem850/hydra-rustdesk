package com.carriez.flutter_hbb

import android.net.Uri

data class HydraConnectLink(
    val host: String,
    val port: Int,
    val techName: String,
    val avatarB64: String,
    val hub: String,
    val wgConfigB64: String,
    val password: String,
)

object HydraDeepLink {
    fun parse(uri: Uri?): HydraConnectLink? {
        if (uri == null) return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "hydra" && scheme != "hydra-rustdesk") return null
        val action = (uri.host ?: uri.path?.trim('/') ?: "").lowercase()
        if (action != "connect" && !action.startsWith("connect")) return null
        var host = uri.getQueryParameter("host").orEmpty()
        if (host.isBlank()) {
            val path = uri.path?.trim('/').orEmpty()
            if (path.startsWith("connect/")) {
                host = path.removePrefix("connect/")
            } else if (action.startsWith("connect/")) {
                host = action.removePrefix("connect/")
            }
        }
        if (host.isBlank()) return null
        val port = uri.getQueryParameter("port")?.toIntOrNull()?.takeIf { it > 0 } ?: 21128
        return HydraConnectLink(
            host = host.trim(),
            port = port,
            techName = uri.getQueryParameter("tech_name").orEmpty(),
            avatarB64 = uri.getQueryParameter("avatar_b64").orEmpty(),
            hub = uri.getQueryParameter("hub").orEmpty(),
            wgConfigB64 = uri.getQueryParameter("wg_config_b64").orEmpty(),
            password = uri.getQueryParameter("password").orEmpty(),
        )
    }

    fun isHydraUri(uri: Uri?): Boolean {
        val scheme = uri?.scheme?.lowercase() ?: return false
        return scheme == "hydra" || scheme == "hydra-rustdesk"
    }
}
