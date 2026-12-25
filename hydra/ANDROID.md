# Hydra Android

The combined Hydra Android APK (`com.hydra.rustdesk`) bundles the Hydra Hub Web UI, an L3 WireGuard `VpnService`, biometric Hub unlock, and the Hydra RustDesk remote desktop session. It installs beside stock RustDesk (`com.carriez.flutter_hbb`).

License: AGPLv3. Upstream RustDesk copyright and `LICENCE` are preserved.

## App identity

| Item | Value |
| --- | --- |
| Application ID | `com.hydra.rustdesk` |
| Label | Hydra |
| ABI | `arm64-v8a` |
| Direct-IP port | `21128` |
| Deep links | `hydra://connect?...` and `hydra-rustdesk://connect?...` |

The launcher opens a Hub URL setup screen on first run, then a full-screen WebView of that Hub. The Hub Web UI receives `window.HydraAndroid` and existing Tech Background Service calls to `127.0.0.1:17890` are translated to the in-app VPN and remote desktop session.

## Signing secrets

GitHub Actions signs `hydra-rustdesk-android-arm64.apk` with these repository secrets when all four are present:

- `HYDRA_ANDROID_KEYSTORE_B64`
- `HYDRA_ANDROID_KEYSTORE_PASS`
- `HYDRA_ANDROID_KEY_ALIAS`
- `HYDRA_ANDROID_KEY_PASS`

If any secret is missing, CI generates an ephemeral release keystore so the APK is still installable. Reinstalling an APK signed with a different ephemeral key requires uninstalling the previous build first. Set the four secrets before distributing a stable sideload key.

Encode a keystore with:

```bash
base64 -w0 hydra-android.jks > hydra-android.jks.b64
```

## Release artifacts

- `hydra-rustdesk-android-arm64.apk`
- `hydra-rustdesk-android-arm64.apk.sha256`
- `hydra-rustdesk-manifest.json` keeps the Windows keys (`upstream_version`, `version`, `sha256`, `download_url`) and adds:

```json
"android_arm64": {
  "download_url": "https://github.com/Gangem850/hydra-rustdesk/releases/download/<tag>/hydra-rustdesk-android-arm64.apk",
  "sha256": "<hex>",
  "size": 12345678
}
```

## Deep link

```text
hydra://connect?host=10.8.0.12&port=21128&tech_name=Alex%20Rivera&avatar_b64=<b64>&hub=https://hydra.example&wg_config_b64=<optional>
```

The session uses scale-adaptive view. Technician name and avatar stay in RAM for the login handshake.
