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
    TECH_NAME.lock().ok().and_then(|g| g.clone())
}

pub fn tech_avatar_data_uri() -> Option<String> {
    apply_identity();
    TECH_AVATAR.lock().ok().and_then(|g| g.clone())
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

pub fn log_headless_exit() {
    log::info!("Hydra RustDesk: no service or --connect session arguments; exiting without UI");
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
}
