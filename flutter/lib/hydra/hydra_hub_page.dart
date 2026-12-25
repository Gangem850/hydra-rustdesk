import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_hbb/hydra/hydra_android.dart';
import 'package:flutter_hbb/hydra/hydra_deeplink.dart';
import 'package:flutter_hbb/mobile/pages/remote_page.dart';
import 'package:flutter_hbb/models/platform_model.dart';

const _canvas = Color(0xFF070B14);
const _panel = Color(0xFF101830);
const _cyan = Color(0xFF00E5FF);
const _ink = Color(0xFFE6EDF7);
const _muted = Color(0xFF8493AE);

class HydraHubPage extends StatefulWidget {
  const HydraHubPage({Key? key}) : super(key: key);

  @override
  State<HydraHubPage> createState() => _HydraHubPageState();
}

class _HydraHubPageState extends State<HydraHubPage> with WidgetsBindingObserver {
  final _hubController = TextEditingController();
  String _hubUrl = '';
  String _vpnState = 'disconnected';
  bool _busy = false;
  String? _error;
  bool _sessionOpen = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    HydraAndroid.channel.setMethodCallHandler(_onNative);
    _restore();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _hubController.dispose();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed && !_sessionOpen && _hubUrl.isNotEmpty) {
      HydraAndroid.showHub(_hubUrl);
    }
  }

  Future<void> _restore() async {
    final saved = await HydraAndroid.getHubUrl();
    if (!mounted) return;
    setState(() {
      _hubUrl = saved;
      _hubController.text = saved;
    });
    await _refreshVpn();
    final pending = await HydraAndroid.consumeDeepLink();
    if (pending != null) {
      await _handleLink(hydraLinkFromMap(pending));
      return;
    }
    if (saved.isNotEmpty) {
      await HydraAndroid.showHub(saved);
    }
  }

  Future<dynamic> _onNative(MethodCall call) async {
    switch (call.method) {
      case 'hydra_deep_link':
        await _handleLink(hydraLinkFromMap(Map<dynamic, dynamic>.from(call.arguments as Map)));
        break;
      case 'launch_remote_desktop':
        final args = Map<dynamic, dynamic>.from(call.arguments as Map);
        await _launchRemote(
          host: (args['host'] ?? '').toString(),
          port: int.tryParse('${args['port'] ?? 21128}') ?? 21128,
          techName: (args['tech_name'] ?? '').toString(),
          avatarB64: (args['avatar_b64'] ?? '').toString(),
          password: (args['password'] ?? '').toString(),
        );
        break;
      case 'hydra_open_settings':
        if (mounted) {
          setState(() {
            _hubUrl = '';
          });
        }
        break;
    }
    return null;
  }

  Future<void> _handleLink(HydraConnectLink? link) async {
    if (link == null) return;
    if (link.hub.isNotEmpty) {
      await _saveHub(link.hub);
    }
    if (link.wgConfigB64.isNotEmpty) {
      final config = HydraAndroid.decodeWgConfigB64(link.wgConfigB64);
      await HydraAndroid.prepareVpn();
      await HydraAndroid.connectVpn(config, 'hydra');
      await _refreshVpn();
    }
    if (link.host.isNotEmpty) {
      await _launchRemote(
        host: link.host,
        port: link.port,
        techName: link.techName,
        avatarB64: link.avatarB64,
        password: link.password,
      );
    }
  }

  Future<void> _saveHub(String raw) async {
    var url = raw.trim();
    if (url.isEmpty) return;
    if (!url.startsWith('http://') && !url.startsWith('https://')) {
      url = 'https://$url';
    }
    await HydraAndroid.setHubUrl(url);
    if (!mounted) return;
    setState(() {
      _hubUrl = url;
      _hubController.text = url;
      _error = null;
    });
    await HydraAndroid.showHub(url);
  }

  Future<void> _refreshVpn() async {
    try {
      final status = await HydraAndroid.vpnStatus();
      if (!mounted) return;
      setState(() {
        _vpnState = (status['state'] ?? 'disconnected').toString();
      });
    } catch (_) {}
  }

  Future<void> _launchRemote({
    required String host,
    required int port,
    required String techName,
    required String avatarB64,
    required String password,
  }) async {
    if (host.trim().isEmpty || !mounted) return;
    _sessionOpen = true;
    await HydraAndroid.hideHub();
    bind.mainSetEnv(key: 'HYDRA_TECH_NAME', value: techName);
    bind.mainSetEnv(key: 'HYDRA_TECH_AVATAR_B64', value: avatarB64);
    final id = host.contains(':') ? host : '$host:$port';
    await Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => RemotePage(
          id: id,
          password: password.isEmpty ? null : password,
        ),
      ),
    );
    bind.mainSetEnv(key: 'HYDRA_TECH_NAME', value: '');
    bind.mainSetEnv(key: 'HYDRA_TECH_AVATAR_B64', value: '');
    _sessionOpen = false;
    if (_hubUrl.isNotEmpty) {
      await HydraAndroid.showHub(_hubUrl);
    }
    await _refreshVpn();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: _canvas,
      body: SafeArea(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              const SizedBox(height: 24),
              const Text(
                'Hydra',
                textAlign: TextAlign.center,
                style: TextStyle(
                  color: _ink,
                  fontSize: 32,
                  fontWeight: FontWeight.w700,
                ),
              ),
              const SizedBox(height: 8),
              const Text(
                'Connect this phone to your Hydra Hub.',
                textAlign: TextAlign.center,
                style: TextStyle(color: _muted, fontSize: 15),
              ),
              const SizedBox(height: 32),
              Container(
                padding: const EdgeInsets.all(16),
                decoration: BoxDecoration(
                  color: _panel,
                  borderRadius: BorderRadius.circular(16),
                  border: Border.all(color: const Color(0xFF1B2440)),
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    const Text('Hub URL', style: TextStyle(color: _ink)),
                    const SizedBox(height: 8),
                    TextField(
                      controller: _hubController,
                      style: const TextStyle(color: _ink),
                      keyboardType: TextInputType.url,
                      decoration: const InputDecoration(
                        hintText: 'https://hydra.gainesvilleeventservices.com',
                        hintStyle: TextStyle(color: _muted),
                        enabledBorder: OutlineInputBorder(
                          borderSide: BorderSide(color: Color(0xFF263252)),
                        ),
                        focusedBorder: OutlineInputBorder(
                          borderSide: BorderSide(color: _cyan),
                        ),
                      ),
                    ),
                    const SizedBox(height: 16),
                    Text(
                      'VPN: ${_vpnState == 'connected' ? 'Connected' : _vpnState == 'connecting' ? 'Connecting' : 'Disconnected'}',
                      style: const TextStyle(color: _muted),
                    ),
                    if (_error != null) ...[
                      const SizedBox(height: 8),
                      Text(_error!, style: const TextStyle(color: Color(0xFFF87171))),
                    ],
                    const SizedBox(height: 16),
                    ElevatedButton(
                      style: ElevatedButton.styleFrom(
                        backgroundColor: _cyan,
                        foregroundColor: const Color(0xFF03141C),
                        padding: const EdgeInsets.symmetric(vertical: 14),
                      ),
                      onPressed: _busy
                          ? null
                          : () async {
                              setState(() => _busy = true);
                              try {
                                await _saveHub(_hubController.text);
                              } catch (e) {
                                setState(() => _error = e.toString());
                              } finally {
                                if (mounted) setState(() => _busy = false);
                              }
                            },
                      child: Text(_hubUrl.isEmpty ? 'Open Hub' : 'Switch Hub'),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
