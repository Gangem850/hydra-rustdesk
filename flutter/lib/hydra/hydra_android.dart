import 'dart:convert';

import 'package:flutter/services.dart';

class HydraAndroid {
  static const channel = MethodChannel('com.hydra.rustdesk/hydra');

  static Future<String> getHubUrl() async {
    return (await channel.invokeMethod<String>('getHubUrl')) ?? '';
  }

  static Future<void> setHubUrl(String url) async {
    await channel.invokeMethod('setHubUrl', {'url': url});
  }

  static Future<void> showHub([String? url]) async {
    await channel.invokeMethod('showHub', {'url': url});
  }

  static Future<void> hideHub() async {
    await channel.invokeMethod('hideHub');
  }

  static Future<bool> prepareVpn() async {
    return (await channel.invokeMethod<bool>('prepareVpn')) ?? false;
  }

  static Future<Map<String, dynamic>> connectVpn(
      String wgConfig, String tunnelName) async {
    final raw = await channel.invokeMethod('connectVpn', {
      'wgConfig': wgConfig,
      'tunnelName': tunnelName,
    });
    return Map<String, dynamic>.from(raw as Map);
  }

  static Future<Map<String, dynamic>> disconnectVpn() async {
    final raw = await channel.invokeMethod('disconnectVpn');
    return Map<String, dynamic>.from(raw as Map);
  }

  static Future<Map<String, dynamic>> vpnStatus() async {
    final raw = await channel.invokeMethod('vpnStatus');
    return Map<String, dynamic>.from(raw as Map);
  }

  static Future<Map<String, dynamic>?> consumeDeepLink() async {
    final raw = await channel.invokeMethod('consumeDeepLink');
    if (raw is Map) return Map<String, dynamic>.from(raw);
    return null;
  }

  static String decodeWgConfigB64(String raw) {
    final trimmed = raw.trim();
    if (trimmed.isEmpty) return '';
    try {
      return utf8.decode(base64.decode(trimmed.replaceAll('\n', '')));
    } catch (_) {
      return trimmed;
    }
  }
}
