# Hydra RustDesk

Hydra RustDesk is an AGPLv3 fork of [RustDesk](https://github.com/rustdesk/rustdesk) branded and isolated for Hydra Hub. Upstream copyright and the `LICENCE` file are preserved.

## Identity and side-by-side isolation

| Item | Value |
| --- | --- |
| Product name | Hydra RustDesk |
| Windows binary | `hydra-rustdesk.exe` |
| Linux binary | `hydra-rustdesk` |
| Windows service | `HydraRustDesk` |
| Windows config | `%APPDATA%\HydraRustDesk\config` (`HydraRustDesk.toml`, `HydraRustDesk2.toml`) |
| Linux config | `~/.config/hydrarustdesk/` |
| Windows IPC | `\\.\pipe\HydraRustDesk\query…` |
| Linux IPC | `/tmp/HydraRustDesk-<uid>/` and `/tmp/HydraRustDesk-service/` |
| Default direct-IP port | `21128` (override with config `direct-access-port` or `host:port`) |

Stock RustDesk keeps `RustDesk` / `rustdesk`, service `RustDesk`, and port `21118`. Uninstalling stock RustDesk does not remove Hydra files, service, or config.

## Hydra Tech Background Service

Pass the technician identity when launching a viewer session:

```text
HYDRA_TECH_NAME=Alex Rivera
HYDRA_TECH_AVATAR_B64=<png-or-webp-base64>
hydra-rustdesk.exe --connect 10.8.0.12:21128 --password <pw> --hydra-tech-name "Alex Rivera" --hydra-tech-avatar-b64 <base64>
```

CLI flags override the environment variables. If the name is unset, the OS username is used. The avatar stays in memory and is sent in the login handshake as a `data:image/...;base64,...` URI. It is never written to the client disk.

Default `view_style` is `adaptive` unless that peer already has an explicit saved style.

## Hydra Client / Tech background services

`HydraClientBackgroundService` and `HydraTechBackgroundService` should:

- Install or launch the binary as service name `HydraRustDesk`
- Use config directory `HydraRustDesk` (Windows) / `hydrarustdesk` (Linux)
- Start the listener with `--server` (and `--service` on Windows if registering the OS service)
- Connect technicians with `--connect <vpn-ip>:21128`
- Rely on Hub to end sessions by dropping the VPN path

Launching `hydra-rustdesk` with no service/`--connect`/`--cm` arguments exits without opening the home dashboard. There is no Hydra tray icon and no upstream update check.

The client PC shows a read-only **Technician Connected** banner (`--cm`) with Hub name, RAM-only avatar (initials fallback), Connected status, and a live timer. Permission toggles and Disconnect are removed.

## Android

The combined technician APK is documented in [hydra/ANDROID.md](hydra/ANDROID.md). Package ID `com.hydra.rustdesk`, label Hydra, embedded Hub WebView, L3 WireGuard, and biometric unlock. Windows Hydra RustDesk behavior is unchanged.

## Windows release artifacts

GitHub Release `hydra-rustdesk-windows-x86_64.exe` is a self-extracting portable pack. Hub installers can ship that single file, or unpack/copy the zip `hydra-rustdesk-windows-x86_64.zip`, which contains:

- `hydra-rustdesk.exe`
- `librustdesk.dll`
- Flutter runtime DLLs (`flutter_windows.dll` and plugin DLLs)
- `data/`
- optional privacy/printer helper files when the CI bundle includes them

`hydra-rustdesk-manifest.json` fields: `upstream_version`, `version`, `sha256`, `download_url`. Android adds `android_arm64` (`download_url`, `sha256`, `size`) without changing those Windows keys.

## First cloud build

1. Merge Hydra RustDesk changes to `master`. The release workflow runs automatically for `src/**`, `flutter/**`, `libs/**`, `Cargo.toml`, `build.py`, `hydra/UPSTREAM`, and the workflow file itself.
2. Or open **Actions → Hydra RustDesk Release → Run workflow**.
3. Or wait for the daily schedule (`0 6 * * *` UTC).

If a newer stable `rustdesk/rustdesk` tag changes files this fork patches and a merge would conflict, the workflow opens a GitHub Issue and skips the release.
