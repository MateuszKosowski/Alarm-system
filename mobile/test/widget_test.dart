import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:mobile/app.dart';
import 'package:mobile/repository/demo_invitation_repository.dart';
import 'package:mobile/repository/membership_repository.dart';
import 'package:mobile/screens/qr_scanner_screen.dart';

import 'support/connected_fakes.dart';

void main() {
  testWidgets(
    'A fresh installation starts with joining rather than membership',
    (tester) async {
      await _pumpApp(tester);

      expect(find.widgetWithText(FilledButton, 'Wybierz rolę'), findsOneWidget);
      expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
      expect(find.byKey(const Key('manual-code-button')), findsOneWidget);
      expect(find.byKey(const Key('join-school-button')), findsNothing);
      expect(find.byKey(const Key('first-name-field')), findsNothing);
      expect(
        find.text('Powiadomienia nie są jeszcze skonfigurowane'),
        findsNothing,
      );
    },
  );

  testWidgets(
    'The role selector is visible without scrolling on small phones',
    (tester) async {
      tester.view.physicalSize = const Size(320, 568);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      await _pumpApp(tester);
      await tester.tap(find.text('Wybierz rolę'));
      await tester.pumpAndSettle();
      expect(find.text('Nauczyciel'), findsOneWidget);
      expect(find.text('Uczeń'), findsOneWidget);
    },
  );

  testWidgets('An invalid manually entered code does not start joining', (
    tester,
  ) async {
    await _pumpApp(tester);
    await _tap(tester, 'manual-code-button');
    await tester.enterText(
      find.byKey(const Key('join-code-field')),
      'not-a-school-code',
    );
    await _tap(tester, 'verify-code-button');

    expect(find.byKey(const Key('join-code-field')), findsOneWidget);
    expect(find.byKey(const Key('join-school-button')), findsNothing);
    expect(find.text('Szkoła demonstracyjna'), findsNothing);
  });

  testWidgets('Demo rejects an external code without inventing a role', (
    tester,
  ) async {
    await _pumpApp(tester);
    await _tap(tester, 'manual-code-button');
    await tester.enterText(
      find.byKey(const Key('join-code-field')),
      List.filled(43, 'x').join(),
    );
    await _tap(tester, 'verify-code-button');

    expect(find.text('To nie jest kod demo'), findsOneWidget);
    expect(find.byKey(const Key('start-over-button')), findsOneWidget);
    expect(find.text('Szkoła demonstracyjna'), findsNothing);
    expect(find.byKey(const Key('join-school-button')), findsNothing);
    expect(find.byKey(const Key('first-name-field')), findsNothing);
    expect(find.byKey(const Key('last-name-field')), findsNothing);

    await _tap(tester, 'start-over-button');
    expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
  });

  testWidgets('A student can try joining without providing personal details', (
    tester,
  ) async {
    await _pumpApp(tester);
    await _openDemoInvitation(tester, teacher: false);

    expect(find.text('Szkoła demonstracyjna'), findsWidgets);
    expect(find.byKey(const Key('first-name-field')), findsNothing);
    expect(find.byKey(const Key('last-name-field')), findsNothing);
    expect(
      find.byKey(const Key('teacher-confirmation-checkbox')),
      findsNothing,
    );
    expect(_joinEnabled(tester), isTrue);

    await _tap(tester, 'join-school-button');
    _expectDemoMembership();
  });

  testWidgets('A teacher can join the demo with the suggested details', (
    tester,
  ) async {
    await _pumpApp(tester);
    await _openDemoInvitation(tester, teacher: true);

    expect(_joinEnabled(tester), isFalse);
    await _tap(tester, 'teacher-confirmation-checkbox');
    expect(_joinEnabled(tester), isTrue);
    await _tap(tester, 'join-school-button');

    _expectDemoMembership();
    expect(find.text('Anna Nowak'), findsOneWidget);
  });

  testWidgets('Server invitations never suggest a demo identity', (
    tester,
  ) async {
    await tester.pumpWidget(
      AlarmSystemApp(
        demoMode: false,
        api: FakeSchoolApi(teacher: true),
        sessionStore: FakeSessionStore(),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('demo-invitations-button')), findsNothing);
    await _tap(tester, 'manual-code-button');
    expect(find.textContaining('demo'), findsNothing);
    await tester.enterText(find.byKey(const Key('join-code-field')), testCode);
    await _tap(tester, 'verify-code-button');
    await _tap(tester, 'teacher-confirmation-checkbox');

    expect(find.text('Anna'), findsNothing);
    expect(find.text('Nowak'), findsNothing);
    expect(_joinEnabled(tester), isFalse);
    expect(find.text('Dołącz do szkoły'), findsOneWidget);
  });

  testWidgets('Teacher joining requires valid names and UI confirmation', (
    tester,
  ) async {
    await _pumpApp(tester);
    await _openDemoInvitation(tester, teacher: true);

    expect(_joinEnabled(tester), isFalse);
    await _enterName(tester, 'first-name-field', '123');
    await _enterName(tester, 'last-name-field', '<script>');
    await _tap(tester, 'teacher-confirmation-checkbox');
    expect(_joinEnabled(tester), isFalse);

    await _enterName(tester, 'first-name-field', 'Żaneta');
    await _enterName(tester, 'last-name-field', 'Łęcka-Kowalska');
    expect(_joinEnabled(tester), isTrue);

    await _tap(tester, 'teacher-confirmation-checkbox');
    expect(_joinEnabled(tester), isFalse);
    await _tap(tester, 'teacher-confirmation-checkbox');
    await _tap(tester, 'join-school-button');

    _expectDemoMembership();
    expect(find.textContaining('Żaneta'), findsWidgets);
    expect(find.textContaining('Łęcka-Kowalska'), findsWidgets);
  });

  testWidgets('A scanner result opens one invitation and no camera is needed', (
    tester,
  ) async {
    await _pumpApp(
      tester,
      scannerBuilder: (context) => _FakeScanner(
        result: const QrScanResult.code(DemoInvitationRepository.studentCode),
      ),
    );

    await _tap(tester, 'scan-qr-button');
    await _tap(tester, 'fake-scanner-result-button');

    expect(find.byType(_FakeScanner), findsNothing);
    expect(find.byKey(const Key('join-school-button')), findsOneWidget);
    expect(find.byKey(const Key('first-name-field')), findsNothing);

    await _tap(tester, 'join-school-button');
    _expectDemoMembership();
  });

  testWidgets('The scanner can hand off to manual entry', (tester) async {
    await _pumpApp(
      tester,
      scannerBuilder: (context) =>
          const _FakeScanner(result: QrScanResult.manual()),
    );

    await _tap(tester, 'scan-qr-button');
    await _tap(tester, 'fake-scanner-result-button');

    expect(find.byType(_FakeScanner), findsNothing);
    expect(find.byKey(const Key('join-code-field')), findsOneWidget);
    expect(find.byKey(const Key('join-school-button')), findsNothing);
  });

  testWidgets('Cancelling leaving keeps the school and teacher details', (
    tester,
  ) async {
    await _pumpApp(tester);
    await _openDemoInvitation(tester, teacher: true);
    await _enterName(tester, 'first-name-field', 'Anna');
    await _enterName(tester, 'last-name-field', 'Nowak');
    await _tap(tester, 'teacher-confirmation-checkbox');
    await _tap(tester, 'join-school-button');

    await _tap(tester, 'leave-school-button');
    expect(
      find.byKey(const Key('confirm-leave-school-button')),
      findsOneWidget,
    );
    expect(
      tester
          .widget<FilledButton>(
            find.byKey(const Key('confirm-leave-school-button')),
          )
          .onPressed,
      isNull,
    );
    await _tap(tester, 'cancel-leave-school-button');

    expect(find.byKey(const Key('scan-qr-button')), findsNothing);
    expect(find.textContaining('Anna'), findsOneWidget);
    expect(find.textContaining('Nowak'), findsOneWidget);
  });

  testWidgets('Joining remains usable on a small screen with large text', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(320, 568);
    tester.view.devicePixelRatio = 1;
    tester.platformDispatcher.textScaleFactorTestValue = 2;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);

    await _pumpApp(tester);
    await _openDemoInvitation(tester, teacher: true);
    await _enterName(tester, 'first-name-field', 'Anna');
    await _enterName(tester, 'last-name-field', 'Nowak');
    await _tap(tester, 'teacher-confirmation-checkbox');
    await _tap(tester, 'join-school-button');

    _expectDemoMembership();
    expect(tester.takeException(), isNull);
  });
}

Future<void> _pumpApp(
  WidgetTester tester, {
  WidgetBuilder? scannerBuilder,
}) async {
  await tester.pumpWidget(
    AlarmSystemApp(
      demoMode: true,
      membershipRepository: MemoryMembershipRepository(),
      scannerBuilder: scannerBuilder,
    ),
  );
  await tester.pumpAndSettle();
}

Future<void> _tap(WidgetTester tester, String key) async {
  final finder = find.byKey(Key(key));
  await tester.ensureVisible(finder);
  await tester.tap(finder);
  await tester.pumpAndSettle();
}

Future<void> _openDemoInvitation(
  WidgetTester tester, {
  required bool teacher,
}) async {
  await _tap(tester, 'demo-invitations-button');
  await _tap(tester, teacher ? 'demo-teacher-button' : 'demo-student-button');
}

Future<void> _enterName(WidgetTester tester, String key, String name) async {
  final finder = find.byKey(Key(key));
  await tester.ensureVisible(finder);
  await tester.enterText(finder, name);
  await tester.pumpAndSettle();
}

bool _joinEnabled(WidgetTester tester) =>
    tester
        .widget<ButtonStyleButton>(find.byKey(const Key('join-school-button')))
        .onPressed !=
    null;

void _expectDemoMembership() {
  expect(find.text('Demo offline · tylko na tym telefonie'), findsOneWidget);
  expect(find.text('Twoja szkoła'), findsOneWidget);
  expect(find.text('Szkoła demonstracyjna'), findsWidgets);
  expect(
    find.text('Powiadomienia nie są jeszcze skonfigurowane'),
    findsOneWidget,
  );
  expect(find.byKey(const Key('join-school-button')), findsNothing);
}

class _FakeScanner extends StatelessWidget {
  const _FakeScanner({required this.result});

  final QrScanResult result;

  @override
  Widget build(BuildContext context) => Scaffold(
    body: Center(
      child: FilledButton(
        key: const Key('fake-scanner-result-button'),
        onPressed: () => Navigator.of(context).pop(result),
        child: const Text('Return scan result'),
      ),
    ),
  );
}
