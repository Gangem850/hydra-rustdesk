package com.carriez.flutter_hbb

object HydraJs {
    const val BRIDGE_NAME = "HydraAndroidNative"

    fun bootstrap(): String = """
        (function() {
          if (window.HydraAndroid && window.HydraAndroid.isNativeApp && window.HydraAndroid.isNativeApp()) return;
          function nativeCall(method, payload) {
            var raw = window.HydraAndroidNative.invoke(method, JSON.stringify(payload || {}));
            try { return JSON.parse(raw); } catch (e) { return { ok: false, error: String(raw || e) }; }
          }
          function asyncNative(method, payload) {
            return Promise.resolve().then(function() { return nativeCall(method, payload); });
          }
          window.HydraAndroid = {
            isNativeApp: function() { return true; },
            vpnPrepare: function() { return asyncNative('vpnPrepare', {}); },
            vpnConnect: function(wgConfig, tunnelName) { return asyncNative('vpnConnect', { wgConfig: wgConfig, tunnelName: tunnelName || 'hydra' }); },
            vpnDisconnect: function() { return asyncNative('vpnDisconnect', {}); },
            vpnStatus: function() { return asyncNative('vpnStatus', {}); },
            launchRemoteDesktop: function(host, port, techName, avatarB64, password) {
              return asyncNative('launchRemoteDesktop', { host: host, port: port || 21128, techName: techName || '', avatarB64: avatarB64 || '', password: password || '' });
            },
            biometricStatus: function() { return asyncNative('biometricStatus', {}); },
            biometricEnroll: function(sessionToken) { return asyncNative('biometricEnroll', { sessionToken: sessionToken || '' }); },
            biometricUnlock: function() { return asyncNative('biometricUnlock', {}); }
          };
          function wgQuickFromHelper(body) {
            return '[Interface]\\nPrivateKey = ' + body.private_key + '\\nAddress = ' + body.address +
              '\\n\\n[Peer]\\nPublicKey = ' + body.peer_public + '\\nEndpoint = ' + body.endpoint +
              '\\nAllowedIPs = ' + body.allowed_ips + '\\n';
          }
          function jsonResponse(obj, status) {
            return new Response(JSON.stringify(obj), { status: status || 200, headers: { 'Content-Type': 'application/json' } });
          }
          var origFetch = window.fetch.bind(window);
          window.fetch = function(input, init) {
            var url = (typeof input === 'string') ? input : (input && input.url) || '';
            if (url.indexOf('http://127.0.0.1:17890') === 0 || url.indexOf('http://localhost:17890') === 0) {
              return handleHelper(url, init || {});
            }
            return origFetch(input, init);
          };
          function handleHelper(url, init) {
            var path = url.replace('http://127.0.0.1:17890', '').replace('http://localhost:17890', '');
            var method = ((init && init.method) || 'GET').toUpperCase();
            var body = {};
            try { if (init && init.body) body = JSON.parse(init.body); } catch (e) { body = {}; }
            if (path.indexOf('/v1/status') === 0 || path.indexOf('/v1/health') === 0) {
              return window.HydraAndroid.vpnStatus().then(function(st) {
                var connected = st && (st.state === 'connected' || st.status === 'connected');
                return jsonResponse({
                  ok: true,
                  service_type: 'tech',
                  version: 'android',
                  connected: connected,
                  tunnel_scope: connected ? 'site_vpn' : 'none',
                  mode: 'l3_tun'
                });
              });
            }
            if (path.indexOf('/v1/tunnel/connect') === 0 && method === 'POST') {
              return window.HydraAndroid.vpnPrepare().then(function(prep) {
                if (prep && prep.ok === false) throw new Error(prep.error || 'VPN permission denied');
                return window.HydraAndroid.vpnConnect(wgQuickFromHelper(body), body.site_name || 'hydra');
              }).then(function() { return jsonResponse({ ok: true }); });
            }
            if (path.indexOf('/v1/tunnel/disconnect') === 0 && method === 'POST') {
              return window.HydraAndroid.vpnDisconnect().then(function() { return jsonResponse({ ok: true }); });
            }
            if (path.indexOf('/v1/launch') === 0 && method === 'POST') {
              var target = String(body.target || '');
              var host = target;
              var port = 21128;
              var idx = target.lastIndexOf(':');
              if (idx > 0 && target.indexOf('.') !== -1) {
                host = target.substring(0, idx);
                port = parseInt(target.substring(idx + 1), 10) || 21128;
              }
              return window.HydraAndroid.launchRemoteDesktop(host, port, body.tech_friendly_name || '', body.tech_avatar_b64 || '', body.password || '')
                .then(function() { return jsonResponse({ ok: true }); });
            }
            if (path.indexOf('/v1/rd/stop') === 0) {
              return Promise.resolve(jsonResponse({ ok: true }));
            }
            return Promise.resolve(jsonResponse({ ok: true }));
          }
        })();
    """.trimIndent()

    fun restoreSession(token: String): String {
        val escaped = token.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "")
        return """
            (function() {
              try { localStorage.setItem('hydra_token', '$escaped'); } catch (e) {}
            })();
        """.trimIndent()
    }
}
