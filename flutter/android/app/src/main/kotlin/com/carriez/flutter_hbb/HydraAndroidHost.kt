package com.carriez.flutter_hbb

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import org.json.JSONObject
import java.util.concurrent.Executors

class HydraAndroidHost(private val activity: MainActivity) {
    companion object {
        const val CHANNEL = "com.hydra.rustdesk/hydra"
        private const val TAG = "HydraAndroid"
        private const val PREFS = "hydra_android"
        private const val PREF_HUB = "hub_url"
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val wireGuard by lazy { HydraWireGuard(activity) }
    private val biometric by lazy { HydraBiometric(activity) }
    private var channel: MethodChannel? = null
    private var overlay: FrameLayout? = null
    private var webView: WebView? = null
    private var pendingDeepLink: HydraConnectLink? = null
    private var unlockedThisSession = false

    fun attach(engine: FlutterEngine) {
        channel = MethodChannel(engine.dartExecutor.binaryMessenger, CHANNEL)
        channel?.setMethodCallHandler { call, result ->
            when (call.method) {
                "getHubUrl" -> result.success(hubUrl())
                "setHubUrl" -> {
                    val url = (call.argument<String>("url") ?: "").trim()
                    saveHubUrl(url)
                    result.success(true)
                }
                "showHub" -> {
                    val url = call.argument<String>("url") ?: hubUrl()
                    activity.runOnUiThread { showHub(url) }
                    result.success(true)
                }
                "hideHub" -> {
                    activity.runOnUiThread { hideHub() }
                    result.success(true)
                }
                "prepareVpn" -> executor.execute {
                    try {
                        result.success(wireGuard.prepare(activity))
                    } catch (e: Exception) {
                        result.error("vpn_prepare", e.message, null)
                    }
                }
                "connectVpn" -> executor.execute {
                    try {
                        val config = call.argument<String>("wgConfig") ?: ""
                        val name = call.argument<String>("tunnelName") ?: "hydra"
                        if (!wireGuard.prepare(activity)) {
                            result.error("vpn_prepare", "VPN permission denied", null)
                            return@execute
                        }
                        result.success(wireGuard.connect(config, name))
                    } catch (e: Exception) {
                        result.error("vpn_connect", e.message, null)
                    }
                }
                "disconnectVpn" -> executor.execute {
                    result.success(wireGuard.disconnect())
                }
                "vpnStatus" -> executor.execute {
                    result.success(wireGuard.status())
                }
                "biometricStatus" -> result.success(biometric.status())
                "biometricEnroll" -> executor.execute {
                    try {
                        val token = call.argument<String>("sessionToken") ?: currentWebToken()
                        result.success(biometric.enroll(activity, token))
                    } catch (e: Exception) {
                        result.error("biometric_enroll", e.message, null)
                    }
                }
                "biometricUnlock" -> executor.execute {
                    result.success(unlockAndInject())
                }
                "consumeDeepLink" -> {
                    val link = pendingDeepLink
                    pendingDeepLink = null
                    result.success(link?.let { linkMap(it) })
                }
                else -> result.notImplemented()
            }
        }
        handleIntent(activity.intent)
    }

    fun onNewIntent(intent: Intent?) {
        handleIntent(intent)
    }

    fun onResume() {
        if (!unlockedThisSession && biometric.enrolled() && hubUrl().isNotBlank()) {
            executor.execute { unlockAndInject() }
        }
    }

    fun onPrepareResult(requestCode: Int, resultCode: Int): Boolean {
        if (requestCode != HydraWireGuard.REQ_PREPARE) return false
        wireGuard.onPrepareResult(resultCode)
        return true
    }

    fun onDestroy() {
        hideHub()
        executor.shutdownNow()
    }

    private fun handleIntent(intent: Intent?) {
        val uri = intent?.data ?: return
        if (!HydraDeepLink.isHydraUri(uri)) return
        val link = HydraDeepLink.parse(uri) ?: return
        if (link.hub.isNotBlank()) {
            saveHubUrl(link.hub)
        }
        pendingDeepLink = link
        activity.runOnUiThread {
            channel?.invokeMethod("hydra_deep_link", linkMap(link))
        }
    }

    private fun linkMap(link: HydraConnectLink): Map<String, Any?> = mapOf(
        "host" to link.host,
        "port" to link.port,
        "tech_name" to link.techName,
        "avatar_b64" to link.avatarB64,
        "hub" to link.hub,
        "wg_config_b64" to link.wgConfigB64,
        "password" to link.password,
    )

    private fun hubUrl(): String =
        activity.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .getString(PREF_HUB, "")
            .orEmpty()

    private fun saveHubUrl(url: String) {
        activity.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_HUB, url.trim().trimEnd('/'))
            .apply()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun showHub(url: String) {
        val hub = url.trim().trimEnd('/')
        if (hub.isEmpty()) return
        saveHubUrl(hub)
        hideHub()
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        val frame = FrameLayout(activity)
        frame.setBackgroundColor(Color.parseColor("#070B14"))
        val view = WebView(activity)
        val settings = view.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            settings.safeBrowsingEnabled = true
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        view.addJavascriptInterface(JsBridge(), HydraJs.BRIDGE_NAME)
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                return handleWebUri(request.url)
            }

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
                return handleWebUri(Uri.parse(url))
            }

            override fun onPageFinished(view: WebView, url: String) {
                view.evaluateJavascript(HydraJs.bootstrap(), null)
            }
        }
        val settingsBtn = Button(activity).apply {
            text = "Hub"
            setTextColor(Color.parseColor("#03141C"))
            setBackgroundColor(Color.parseColor("#00E5FF"))
            setOnClickListener {
                hideHub()
                channel?.invokeMethod("hydra_open_settings", null)
            }
        }
        val btnParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        btnParams.gravity = Gravity.TOP or Gravity.END
        btnParams.topMargin = 24
        btnParams.marginEnd = 24
        frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(settingsBtn, btnParams)
        root.addView(frame, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        overlay = frame
        webView = view
        view.loadUrl(hub)
        if (!unlockedThisSession && biometric.enrolled()) {
            executor.execute { unlockAndInject() }
        }
    }

    private fun hideHub() {
        overlay?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
        }
        webView?.apply {
            stopLoading()
            destroy()
        }
        overlay = null
        webView = null
    }

    private fun handleWebUri(uri: Uri): Boolean {
        if (!HydraDeepLink.isHydraUri(uri)) return false
        val link = HydraDeepLink.parse(uri) ?: return true
        activity.runOnUiThread {
            channel?.invokeMethod("hydra_deep_link", linkMap(link))
        }
        return true
    }

    private fun currentWebToken(): String {
        val latch = java.util.concurrent.CountDownLatch(1)
        var token = ""
        activity.runOnUiThread {
            val view = webView
            if (view == null) {
                latch.countDown()
                return@runOnUiThread
            }
            view.evaluateJavascript("(function(){try{return localStorage.getItem('hydra_token')||'';}catch(e){return '';}})();") { value ->
                token = value?.trim('"')?.replace("\\\"", "\"").orEmpty()
                if (token == "null") token = ""
                latch.countDown()
            }
        }
        latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
        return token
    }

    private fun unlockAndInject(): Map<String, Any?> {
        val unlocked = biometric.unlock(activity as FragmentActivity)
        if (unlocked["ok"] != true) return unlocked
        val token = unlocked["token"] as? String ?: return unlocked
        unlockedThisSession = true
        activity.runOnUiThread {
            val hub = hubUrl()
            if (hub.isNotBlank()) {
                CookieManager.getInstance().setCookie(hub, "hydra_session=$token; Path=/")
                CookieManager.getInstance().flush()
            }
            webView?.evaluateJavascript(HydraJs.restoreSession(token), null)
            webView?.reload()
        }
        return unlocked
    }

    inner class JsBridge {
        @JavascriptInterface
        fun invoke(method: String, payloadJson: String): String {
            return try {
                val payload = JSONObject(payloadJson.ifBlank { "{}" })
                val result = when (method) {
                    "vpnPrepare" -> mapOf("ok" to wireGuard.prepare(activity))
                    "vpnConnect" -> {
                        if (!wireGuard.prepare(activity)) {
                            mapOf("ok" to false, "error" to "VPN permission denied")
                        } else {
                            wireGuard.connect(
                                payload.optString("wgConfig"),
                                payload.optString("tunnelName", "hydra")
                            ) + mapOf("ok" to true)
                        }
                    }
                    "vpnDisconnect" -> wireGuard.disconnect() + mapOf("ok" to true)
                    "vpnStatus" -> wireGuard.status() + mapOf("ok" to true)
                    "launchRemoteDesktop" -> {
                        val host = payload.optString("host")
                        val port = payload.optInt("port", 21128)
                        val latch = java.util.concurrent.CountDownLatch(1)
                        activity.runOnUiThread {
                            hideHub()
                            channel?.invokeMethod(
                                "launch_remote_desktop",
                                mapOf(
                                    "host" to host,
                                    "port" to port,
                                    "tech_name" to payload.optString("techName"),
                                    "avatar_b64" to payload.optString("avatarB64"),
                                    "password" to payload.optString("password"),
                                )
                            )
                            latch.countDown()
                        }
                        latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
                        mapOf("ok" to true)
                    }
                    "biometricStatus" -> biometric.status() + mapOf("ok" to true)
                    "biometricEnroll" -> {
                        var token = payload.optString("sessionToken")
                        if (token.isBlank()) token = currentWebToken()
                        biometric.enroll(activity, token)
                    }
                    "biometricUnlock" -> unlockAndInject()
                    else -> mapOf("ok" to false, "error" to "unknown method")
                }
                JSONObject(result).toString()
            } catch (e: Exception) {
                Log.e(TAG, "JS bridge $method failed", e)
                JSONObject(mapOf("ok" to false, "error" to (e.message ?: "error"))).toString()
            }
        }
    }
}
