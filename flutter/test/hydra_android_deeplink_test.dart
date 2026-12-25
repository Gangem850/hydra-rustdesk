import 'package:flutter_hbb/hydra/hydra_deeplink.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('parses hydra:// connect query', () {
    final link = parseHydraConnectUri(
      'hydra://connect?host=10.8.0.12&port=21128&tech_name=Alex%20Rivera&hub=https://hydra.example',
    );
    expect(link, isNotNull);
    expect(link!.host, '10.8.0.12');
    expect(link.port, 21128);
    expect(link.techName, 'Alex Rivera');
    expect(link.hub, 'https://hydra.example');
    expect(link.peerId, '10.8.0.12:21128');
  });

  test('parses hydra-rustdesk:// connect query', () {
    final link = parseHydraConnectUri(
      'hydra-rustdesk://connect?host=10.8.0.20&tech_name=Sam',
    );
    expect(link, isNotNull);
    expect(link!.host, '10.8.0.20');
    expect(link.port, 21128);
  });

  test('rejects rustdesk:// and missing host', () {
    expect(parseHydraConnectUri('rustdesk://connect?host=10.0.0.1'), isNull);
    expect(parseHydraConnectUri('hydra://connect?port=21128'), isNull);
  });
}
