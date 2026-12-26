use hbb_common::{config, log};
use std::sync::{Mutex, Once};

/// Isolation identity used for config dirs, IPC names, and the Windows service.
pub const APP_ID: &str = "HydraRustDesk";
/// User-facing product name.
pub const DISPLAY_NAME: &str = "Hydra RustDesk";
/// Default direct-IP listener; still overridden by `direct-access-port`.
pub const DEFAULT_DIRECT_PORT: i32 = 21128;
pub const ENV_TECH_NAME: &str = "HYDRA_TECH_NAME";
pub const ENV_TECH_AVATAR_B64: &str = "HYDRA_TECH_AVATAR_B64";
pub const ARG_TECH_NAME: &str = "--hydra-tech-name";
pub const ARG_TECH_AVATAR_B64: &str = "--hydra-tech-avatar-b64";

const MAX_AVATAR_B64_LEN: usize = 256 * 1024;

static INIT: Once = Once::new();
static TECH_NAME: Mutex<Option<String>> = Mutex::new(None);
static TECH_AVATAR: Mutex<Option<String>> = Mutex::new(None);

/// Apply Hydra identity before any Config path is resolved.
pub fn apply_identity() {
    INIT.call_once(|| {
        *config::APP_NAME.write().unwrap() = APP_ID.to_owned();
        load_tech_identity_from_env_and_args();
    });
}

pub fn display_name() -> &'static str {
    DISPLAY_NAME
}

pub fn default_direct_port() -> i32 {
    DEFAULT_DIRECT_PORT
}

fn load_tech_identity_from_env_and_args() {
    let mut name = std::env::var(ENV_TECH_NAME)
        .ok()
        .filter(|s| !s.trim().is_empty());
    let mut avatar = std::env::var(ENV_TECH_AVATAR_B64)
        .ok()
        .filter(|s| !s.trim().is_empty());
    let args: Vec<String> = std::env::args().collect();
    let mut i = 0;
    while i < args.len() {
        if args[i] == ARG_TECH_NAME {
            if let Some(v) = args.get(i + 1) {
                if !v.trim().is_empty() {
                    name = Some(v.clone());
                }
            }
            i += 2;
            continue;
        }
        if let Some(v) = args[i].strip_prefix(&format!("{ARG_TECH_NAME}=")) {
            if !v.trim().is_empty() {
                name = Some(v.to_owned());
            }
        }
        if args[i] == ARG_TECH_AVATAR_B64 {
            if let Some(v) = args.get(i + 1) {
                if !v.trim().is_empty() {
                    avatar = Some(v.clone());
                }
            }
            i += 2;
            continue;
        }
        if let Some(v) = args[i].strip_prefix(&format!("{ARG_TECH_AVATAR_B64}=")) {
            if !v.trim().is_empty() {
                avatar = Some(v.to_owned());
            }
        }
        i += 1;
    }
    if let Ok(mut slot) = TECH_NAME.lock() {
        *slot = name.map(|s| s.trim().to_owned());
    }
    if let Ok(mut slot) = TECH_AVATAR.lock() {
        *slot = avatar.and_then(|s| normalize_avatar_data_uri(&s));
    }
}

pub fn tech_display_name() -> Option<String> {
    apply_identity();
    live_tech_name()
}

pub fn tech_avatar_data_uri() -> Option<String> {
    apply_identity();
    live_tech_avatar()
}

fn live_tech_name() -> Option<String> {
    match std::env::var(ENV_TECH_NAME) {
        Ok(v) => {
            let trimmed = v.trim();
            if trimmed.is_empty() {
                None
            } else {
                Some(trimmed.to_owned())
            }
        }
        Err(_) => TECH_NAME.lock().ok().and_then(|g| g.clone()),
    }
}

fn live_tech_avatar() -> Option<String> {
    match std::env::var(ENV_TECH_AVATAR_B64) {
        Ok(v) => normalize_avatar_data_uri(&v),
        Err(_) => TECH_AVATAR.lock().ok().and_then(|g| g.clone()),
    }
}

pub fn normalize_avatar_data_uri(raw: &str) -> Option<String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.len() > MAX_AVATAR_B64_LEN {
        return None;
    }
    if trimmed.starts_with("data:image/") {
        return Some(trimmed.to_owned());
    }
    let b64 = trimmed.replace(['\n', '\r', ' '], "");
    if b64.is_empty() || b64.len() > MAX_AVATAR_B64_LEN {
        return None;
    }
    let mime = mime_from_b64(&b64).unwrap_or("image/png");
    Some(format!("data:{mime};base64,{b64}"))
}

fn mime_from_b64(b64: &str) -> Option<&'static str> {
    if b64.starts_with("iVBOR") {
        Some("image/png")
    } else if b64.starts_with("UklGR") {
        Some("image/webp")
    } else if b64.starts_with("/9j/") {
        Some("image/jpeg")
    } else {
        None
    }
}

/// Strip Hydra identity flags so later CLI parsers do not treat them as peers.
pub fn strip_hydra_args(args: &mut Vec<String>) {
    let mut out = Vec::with_capacity(args.len());
    let mut i = 0;
    while i < args.len() {
        let arg = &args[i];
        if arg == ARG_TECH_NAME || arg == ARG_TECH_AVATAR_B64 {
            i += 2;
            continue;
        }
        if arg.starts_with(&format!("{ARG_TECH_NAME}="))
            || arg.starts_with(&format!("{ARG_TECH_AVATAR_B64}="))
        {
            i += 1;
            continue;
        }
        out.push(arg.clone());
        i += 1;
    }
    *args = out;
}

pub fn is_session_ui_arg(arg: &str) -> bool {
    matches!(
        arg,
        "--connect"
            | "--play"
            | "--file-transfer"
            | "--view-camera"
            | "--port-forward"
            | "--terminal"
            | "--terminal-admin"
            | "--rdp"
            | "--cm"
    ) || arg.contains("://connect/")
        || arg.contains("://play/")
        || arg.contains("://file-transfer/")
        || arg.contains("://view-camera/")
        || arg.contains("://port-forward/")
        || arg.contains("://terminal/")
        || arg.contains("://rdp/")
}

pub fn allows_flutter_ui(args: &[String]) -> bool {
    args.iter()
        .any(|a| is_session_ui_arg(a) || a == "--install")
}

/// CLI flags that must run without a Flutter/Sciter window.
/// `--password` here is the permanent unattended password, not a `--connect` secret.
pub fn is_headless_cli_arg(arg: &str) -> bool {
    matches!(
        arg,
        "--password"
            | "--get-id"
            | "--set-id"
            | "--install-service"
            | "--uninstall-service"
            | "--service"
            | "--config"
            | "--server"
            | "--option"
            | "--import-config"
            | "--version"
            | "--build-date"
    ) || arg.starts_with("--password=")
}

pub fn allows_headless_cli(args: &[String]) -> bool {
    args.first().is_some_and(|a| is_headless_cli_arg(a))
}

pub fn is_permanent_password_cli(args: &[String]) -> bool {
    matches!(args.first().map(String::as_str), Some("--password"))
        || args.first().is_some_and(|a| a.starts_with("--password="))
}

/// Read `--password <pw>` / `--password=<pw>` for the permanent-password CLI.
/// The returned secret must never be written to logs or stdout.
pub fn permanent_password_from_args(args: &[String]) -> Result<String, String> {
    if args.is_empty() {
        return Err("Missing --password value".into());
    }
    if let Some(value) = args[0].strip_prefix("--password=") {
        return Ok(value.to_owned());
    }
    if args[0] != "--password" {
        return Err("Missing --password value".into());
    }
    match args.get(1) {
        Some(value) => Ok(value.clone()),
        None => Err("Missing --password value".into()),
    }
}

#[cfg(not(any(target_os = "android", target_os = "ios")))]
fn local_permanent_password_is_stored(password: &str) -> bool {
    let (storage, salt) = config::Config::get_local_permanent_password_storage_and_salt();
    if password.is_empty() {
        storage.is_empty()
    } else {
        !storage.is_empty() && !salt.is_empty()
    }
}

#[cfg(not(any(target_os = "android", target_os = "ios")))]
fn store_permanent_password_locally(password: &str) -> Result<(), String> {
    match crate::trusted_devices::config::set_password(password) {
        Ok(true) => Ok(()),
        Ok(false) => Err("Permanent password was not updated".into()),
        Err(_) => Err("Failed to store permanent password".into()),
    }
}

/// Write `password`/`salt` locally, then notify a running `--server` if IPC is up.
#[cfg(not(any(target_os = "android", target_os = "ios")))]
pub fn apply_headless_permanent_password(password: &str) -> Result<(), String> {
    crate::common::init_sodium();
    if config::Config::is_disable_change_permanent_password() {
        return Err("Changing permanent password is disabled".into());
    }
    store_permanent_password_locally(password)?;
    if !local_permanent_password_is_stored(password) {
        return Err("Permanent password storage was not written".into());
    }
    if let Err(err) = crate::ipc::set_permanent_password(password.to_owned()) {
        log::warn!("Failed to notify running service of permanent password update: {err}");
    }
    log::info!("Permanent password updated");
    Ok(())
}

pub fn log_headless_exit() {
    log::info!("Hydra RustDesk: no service or --connect session arguments; exiting without UI");
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HydraConnectLink {
    pub host: String,
    pub port: i32,
    pub tech_name: String,
    pub avatar_b64: String,
    pub hub: String,
    pub wg_config_b64: String,
    pub password: String,
}

pub fn parse_hydra_connect_uri(raw: &str) -> Option<HydraConnectLink> {
    let trimmed = raw.trim();
    let rest = trimmed
        .strip_prefix("hydra://")
        .or_else(|| trimmed.strip_prefix("hydra-rustdesk://"))?;
    let (authority_and_path, query) = match rest.split_once('?') {
        Some((left, right)) => (left, right),
        None => (rest, ""),
    };
    let action = authority_and_path.trim_matches('/');
    if action != "connect" && !action.starts_with("connect/") {
        return None;
    }
    let mut host = String::new();
    let mut port = DEFAULT_DIRECT_PORT;
    let mut tech_name = String::new();
    let mut avatar_b64 = String::new();
    let mut hub = String::new();
    let mut wg_config_b64 = String::new();
    let mut password = String::new();
    if let Some(path_host) = action.strip_prefix("connect/") {
        if !path_host.is_empty() {
            host = path_host.to_owned();
        }
    }
    for pair in query.split('&') {
        if pair.is_empty() {
            continue;
        }
        let (key, value) = pair.split_once('=').unwrap_or((pair, ""));
        let decoded = urlencoding_decode(value);
        match key {
            "host" => host = decoded,
            "port" => {
                if let Ok(parsed) = decoded.parse::<i32>() {
                    if parsed > 0 {
                        port = parsed;
                    }
                }
            }
            "tech_name" => tech_name = decoded,
            "avatar_b64" => avatar_b64 = decoded,
            "hub" => hub = decoded,
            "wg_config_b64" => wg_config_b64 = decoded,
            "password" => password = decoded,
            _ => {}
        }
    }
    if host.trim().is_empty() {
        return None;
    }
    Some(HydraConnectLink {
        host: host.trim().to_owned(),
        port,
        tech_name,
        avatar_b64,
        hub,
        wg_config_b64,
        password,
    })
}

fn urlencoding_decode(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        match bytes[i] {
            b'+' => {
                out.push(b' ');
                i += 1;
            }
            b'%' if i + 2 < bytes.len() => {
                let hex = &input[i + 1..i + 3];
                if let Ok(v) = u8::from_str_radix(hex, 16) {
                    out.push(v);
                    i += 3;
                } else {
                    out.push(bytes[i]);
                    i += 1;
                }
            }
            other => {
                out.push(other);
                i += 1;
            }
        }
    }
    String::from_utf8_lossy(&out).into_owned()
}

pub fn validate_wg_quick_config(config: &str) -> Result<(), String> {
    let text = config.trim();
    if text.is_empty() {
        return Err("WireGuard config is empty".into());
    }
    let lower = text.to_ascii_lowercase();
    if !lower.contains("[interface]") {
        return Err("WireGuard config is missing [Interface]".into());
    }
    if !lower.contains("[peer]") {
        return Err("WireGuard config is missing [Peer]".into());
    }
    for key in [
        "privatekey",
        "address",
        "publickey",
        "endpoint",
        "allowedips",
    ] {
        if !lower.contains(key) {
            return Err(format!("WireGuard config is missing {key}"));
        }
    }
    Ok(())
}

pub fn wg_quick_from_hub_fields(
    private_key: &str,
    address: &str,
    peer_public: &str,
    endpoint: &str,
    allowed_ips: &str,
) -> Result<String, String> {
    let config = format!(
        "[Interface]\nPrivateKey = {private_key}\nAddress = {address}\n\n[Peer]\nPublicKey = {peer_public}\nEndpoint = {endpoint}\nAllowedIPs = {allowed_ips}\n"
    );
    validate_wg_quick_config(&config)?;
    Ok(config)
}

pub fn manifest_has_windows_fields(json: &str) -> bool {
    json.contains("\"upstream_version\"")
        && json.contains("\"version\"")
        && json.contains("\"sha256\"")
        && json.contains("\"download_url\"")
}

pub fn manifest_android_arm64_ok(json: &str) -> bool {
    json.contains("\"android_arm64\"")
        && json.contains("\"download_url\"")
        && json.contains("\"sha256\"")
        && json.contains("\"size\"")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn avatar_wraps_raw_png_base64() {
        let uri = normalize_avatar_data_uri("iVBORw0KGgoAAAANSUhEUgAAAAEAAAAB").unwrap();
        assert!(uri.starts_with("data:image/png;base64,"));
        assert!(uri.contains("iVBORw0KGgo"));
    }

    #[test]
    fn avatar_keeps_data_uri() {
        let raw = "data:image/webp;base64,UklGRiQAAABXRUJQVlA4";
        assert_eq!(normalize_avatar_data_uri(raw).as_deref(), Some(raw));
    }

    #[test]
    fn avatar_rejects_empty_and_oversize() {
        assert!(normalize_avatar_data_uri("").is_none());
        assert!(normalize_avatar_data_uri(&"A".repeat(MAX_AVATAR_B64_LEN + 1)).is_none());
    }

    #[test]
    fn session_args_allow_connect_and_cm_only() {
        assert!(allows_flutter_ui(&["--connect".into(), "10.0.0.2".into()]));
        assert!(allows_flutter_ui(&["--cm".into()]));
        assert!(allows_flutter_ui(&[
            "hydrarustdesk://connect/10.0.0.2".into()
        ]));
        assert!(!allows_flutter_ui(&[]));
        assert!(!allows_flutter_ui(&["--server".into()]));
        assert!(!allows_flutter_ui(&["--password".into(), "secret".into()]));
    }

    #[test]
    fn headless_cli_flags_are_not_ui_sessions() {
        for flag in [
            "--password",
            "--get-id",
            "--install-service",
            "--uninstall-service",
            "--service",
            "--config",
            "--server",
        ] {
            assert!(is_headless_cli_arg(flag), "{flag}");
            assert!(!allows_flutter_ui(&[flag.into()]), "{flag}");
            assert!(allows_headless_cli(&[flag.into()]), "{flag}");
        }
        assert!(is_headless_cli_arg("--password=secret"));
        assert!(allows_headless_cli(&["--password".into(), "secret".into()]));
        assert!(!allows_headless_cli(&[]));
        assert!(!allows_headless_cli(&[
            "--connect".into(),
            "10.0.0.2".into()
        ]));
        assert!(!allows_headless_cli(&[
            "--connect".into(),
            "10.0.0.2".into(),
            "--password".into(),
            "secret".into()
        ]));
        assert!(!is_permanent_password_cli(&[
            "--connect".into(),
            "10.0.0.2".into(),
            "--password".into(),
            "secret".into()
        ]));
        assert!(is_permanent_password_cli(&[
            "--password".into(),
            "secret".into()
        ]));
    }

    #[test]
    fn permanent_password_cli_reads_value_without_using_connect_password() {
        assert_eq!(
            permanent_password_from_args(&["--password".into(), "s3cret".into()]).unwrap(),
            "s3cret"
        );
        assert_eq!(
            permanent_password_from_args(&["--password=s3cret".into()]).unwrap(),
            "s3cret"
        );
        assert!(permanent_password_from_args(&["--password".into()]).is_err());
        let err = permanent_password_from_args(&["--password".into()]).unwrap_err();
        assert!(!err.contains("s3cret"));
    }

    #[cfg(not(any(target_os = "android", target_os = "ios")))]
    #[test]
    fn headless_password_writes_storage_and_salt() {
        static INIT: std::sync::Once = std::sync::Once::new();
        INIT.call_once(|| {
            *config::APP_NAME.write().unwrap() =
                format!("HydraRustDeskPwdTest{}", std::process::id());
        });
        let password = "hydra-headless-password";
        apply_headless_permanent_password(password).unwrap();
        let (storage, salt) = config::Config::get_local_permanent_password_storage_and_salt();
        assert!(!storage.is_empty());
        assert!(!salt.is_empty());
        assert!(!storage.contains(password));
        assert!(config::Config::has_local_permanent_password());
    }

    #[test]
    fn strip_hydra_flags() {
        let mut args = vec![
            "--connect".into(),
            "10.0.0.2".into(),
            "--hydra-tech-name".into(),
            "Alex Tech".into(),
            "--hydra-tech-avatar-b64=abc".into(),
        ];
        strip_hydra_args(&mut args);
        assert_eq!(args, vec!["--connect".to_string(), "10.0.0.2".to_string()]);
    }

    #[test]
    fn default_direct_port_is_non_conflicting() {
        assert_eq!(default_direct_port(), 21128);
        assert_eq!(APP_ID, "HydraRustDesk");
    }

    #[test]
    fn parse_hydra_connect_query_link() {
        let link = parse_hydra_connect_uri(
            "hydra://connect?host=10.8.0.12&port=21128&tech_name=Alex%20Rivera&hub=https%3A%2F%2Fhydra.example",
        )
        .unwrap();
        assert_eq!(link.host, "10.8.0.12");
        assert_eq!(link.port, 21128);
        assert_eq!(link.tech_name, "Alex Rivera");
        assert_eq!(link.hub, "https://hydra.example");
    }

    #[test]
    fn parse_hydra_rustdesk_connect_link() {
        let link = parse_hydra_connect_uri("hydra-rustdesk://connect?host=10.8.0.20&tech_name=Sam")
            .unwrap();
        assert_eq!(link.host, "10.8.0.20");
        assert_eq!(link.port, 21128);
        assert_eq!(link.tech_name, "Sam");
    }

    #[test]
    fn parse_hydra_connect_rejects_missing_host() {
        assert!(parse_hydra_connect_uri("hydra://connect?port=21128").is_none());
        assert!(parse_hydra_connect_uri("rustdesk://connect?host=10.0.0.1").is_none());
    }

    #[test]
    fn wireguard_quick_config_requires_interface_and_peer() {
        let cfg = wg_quick_from_hub_fields(
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            "10.80.0.2/32",
            "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
            "hydra.example:51820",
            "10.8.0.12/32",
        )
        .unwrap();
        assert!(validate_wg_quick_config(&cfg).is_ok());
        assert!(validate_wg_quick_config("PrivateKey = x").is_err());
    }

    #[test]
    fn manifest_schema_keeps_windows_keys_and_android_object() {
        let json = r#"{
            "upstream_version": "1.5.5",
            "version": "1.5.5-hydra.1",
            "sha256": "abc",
            "download_url": "https://example/windows.exe",
            "android_arm64": {
                "download_url": "https://example/hydra-rustdesk-android-arm64.apk",
                "sha256": "def",
                "size": 123
            }
        }"#;
        assert!(manifest_has_windows_fields(json));
        assert!(manifest_android_arm64_ok(json));
        assert!(!manifest_android_arm64_ok(
            r#"{"upstream_version":"1.5.5","version":"1","sha256":"a","download_url":"u"}"#
        ));
    }
}
