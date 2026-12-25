class HydraConnectLink {
  HydraConnectLink({
    required this.host,
    this.port = 21128,
    this.techName = '',
    this.avatarB64 = '',
    this.hub = '',
    this.wgConfigB64 = '',
    this.password = '',
  });

  final String host;
  final int port;
  final String techName;
  final String avatarB64;
  final String hub;
  final String wgConfigB64;
  final String password;

  String get peerId => host.contains(':') ? host : '$host:$port';
}

HydraConnectLink? parseHydraConnectUri(String raw) {
  final uri = Uri.tryParse(raw.trim());
  if (uri == null) return null;
  return parseHydraConnect(uri);
}

HydraConnectLink? parseHydraConnect(Uri uri) {
  final scheme = uri.scheme.toLowerCase();
  if (scheme != 'hydra' && scheme != 'hydra-rustdesk') return null;
  final action = (uri.host.isNotEmpty ? uri.host : uri.path.replaceAll('/', ''))
      .toLowerCase();
  if (action != 'connect' && !action.startsWith('connect')) return null;
  var host = uri.queryParameters['host'] ?? '';
  if (host.isEmpty) {
    final path = uri.path.startsWith('/') ? uri.path.substring(1) : uri.path;
    if (path.startsWith('connect/')) {
      host = path.substring('connect/'.length);
    }
  }
  if (host.trim().isEmpty) return null;
  final port = int.tryParse(uri.queryParameters['port'] ?? '') ?? 21128;
  return HydraConnectLink(
    host: host.trim(),
    port: port > 0 ? port : 21128,
    techName: uri.queryParameters['tech_name'] ?? '',
    avatarB64: uri.queryParameters['avatar_b64'] ?? '',
    hub: uri.queryParameters['hub'] ?? '',
    wgConfigB64: uri.queryParameters['wg_config_b64'] ?? '',
    password: uri.queryParameters['password'] ?? '',
  );
}

HydraConnectLink? hydraLinkFromMap(Map<dynamic, dynamic>? raw) {
  if (raw == null) return null;
  final host = (raw['host'] ?? '').toString().trim();
  if (host.isEmpty) return null;
  final port = int.tryParse('${raw['port'] ?? 21128}') ?? 21128;
  return HydraConnectLink(
    host: host,
    port: port > 0 ? port : 21128,
    techName: (raw['tech_name'] ?? raw['techName'] ?? '').toString(),
    avatarB64: (raw['avatar_b64'] ?? raw['avatarB64'] ?? '').toString(),
    hub: (raw['hub'] ?? '').toString(),
    wgConfigB64: (raw['wg_config_b64'] ?? '').toString(),
    password: (raw['password'] ?? '').toString(),
  );
}
