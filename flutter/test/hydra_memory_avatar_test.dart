import 'package:flutter/material.dart';
import 'package:flutter_hbb/common.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets('hydra avatar rejects network URLs and uses memory for data URIs',
      (tester) async {
    const fallback = Text('initials');
    await tester.pumpWidget(MaterialApp(
      home: Column(
        children: [
          buildHydraMemoryAvatar(
                avatar: 'https://example.invalid/avatar.png',
                size: 32,
                fallback: fallback,
              ) ??
              fallback,
          buildHydraMemoryAvatar(
                avatar:
                    'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==',
                size: 32,
                fallback: fallback,
              ) ??
              fallback,
        ],
      ),
    ));

    expect(find.text('initials'), findsOneWidget);
    expect(find.byType(Image), findsOneWidget);
  });
}
