import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/config/app_theme.dart';
import 'package:mobile/model/school_membership.dart';
import 'package:mobile/model/school_role.dart';
import 'package:mobile/screens/school_home_screen.dart';

void main() {
  testWidgets('School home shows membership and an honest offline status', (
    tester,
  ) async {
    var configureCalls = 0;
    var leaveCalls = 0;
    await _pumpHome(
      tester,
      onConfigure: () => configureCalls++,
      onLeave: () => leaveCalls++,
    );

    expect(find.text('Twoja szkoła'), findsOneWidget);
    expect(find.text('Szkoła nr 1'), findsOneWidget);
    expect(find.text('Uczeń'), findsOneWidget);
    expect(find.text('Demo offline · tylko na tym telefonie'), findsOneWidget);
    expect(find.text('Brak alarmu'), findsOneWidget);
    expect(find.byKey(const Key('refresh-school-button')), findsNothing);
    await _tap(tester, 'demo-simulate-button');
    expect(find.text('Alarm testowy'), findsOneWidget);
    expect(find.text('Odwołaj alarm'), findsNothing);
    await _tap(tester, 'demo-simulate-button');
    expect(find.text('Alarm odwołany'), findsOneWidget);
    expect(configureCalls, 0);

    await _tap(tester, 'configure-notifications-button');
    expect(configureCalls, 1);
    await _tap(tester, 'leave-school-button');
    expect(leaveCalls, 1);
    expect(find.text('Szkoła nr 1'), findsOneWidget);
  });

  testWidgets('Configured phone and teacher identity are displayed on home', (
    tester,
  ) async {
    await _pumpHome(
      tester,
      membership: const SchoolMembership(
        schoolName: 'Szkoła nr 1',
        role: SchoolRole.teacher,
        firstName: 'Anna',
        lastName: 'Kowalska',
      ),
      configured: true,
    );

    expect(find.text('Nauczyciel'), findsOneWidget);
    expect(find.text('Anna Kowalska'), findsOneWidget);
    expect(find.text('Powiadomienia i dźwięk skonfigurowane'), findsOneWidget);
    expect(find.text('Otwórz ustawienia'), findsOneWidget);
    expect(find.text('Symuluj alarm'), findsOneWidget);
    await _tap(tester, 'demo-simulate-button');
    expect(find.text('Alarm testowy'), findsOneWidget);
    await _tap(tester, 'demo-switch-view-button');
    expect(find.text('Uczeń'), findsOneWidget);
    expect(find.text('Alarm testowy'), findsOneWidget);
    expect(find.text('Odwołaj alarm'), findsNothing);
    expect(
      find.textContaining('Anna Kowalska', findRichText: true),
      findsOneWidget,
    );
    await _tap(tester, 'demo-switch-view-button');
    await _tap(tester, 'demo-cancel-alarm-button');
    expect(find.text('Alarm odwołany'), findsOneWidget);
    await _tap(tester, 'demo-switch-view-button');
    expect(find.text('Alarm odwołany'), findsOneWidget);
    expect(find.text('Uczeń'), findsOneWidget);
  });

  testWidgets(
    'Saving state prevents repeated actions and failures remain visible',
    (tester) async {
      var leaveCalls = 0;
      await _pumpHome(tester, busy: true, onLeave: () => leaveCalls++);
      expect(find.byKey(const Key('school-home-progress')), findsOneWidget);
      expect(
        tester
            .widget<OutlinedButton>(
              find.byKey(const Key('leave-school-button')),
            )
            .onPressed,
        isNull,
      );
      expect(
        tester
            .widget<FilledButton>(
              find.descendant(
                of: find.byKey(const Key('configure-notifications-button')),
                matching: find.byType(FilledButton),
              ),
            )
            .onPressed,
        isNull,
      );
      expect(leaveCalls, 0);

      await _pumpHome(
        tester,
        error: 'Nie udało się opuścić szkoły. Spróbuj ponownie.',
      );
      expect(find.text('Szkoła nr 1'), findsOneWidget);
      expect(
        find.text('Nie udało się opuścić szkoły. Spróbuj ponownie.'),
        findsOneWidget,
      );
      expect(
        tester
            .widget<OutlinedButton>(
              find.byKey(const Key('leave-school-button')),
            )
            .onPressed,
        isNotNull,
      );
    },
  );

  testWidgets('Home actions fit a small screen at twice the text size', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(320, 568);
    tester.view.devicePixelRatio = 1;
    tester.platformDispatcher.textScaleFactorTestValue = 2;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    var configureCalls = 0;
    var leaveCalls = 0;
    await _pumpHome(
      tester,
      configured: true,
      onConfigure: () => configureCalls++,
      onLeave: () => leaveCalls++,
    );

    await _tap(tester, 'configure-notifications-button');
    await _tap(tester, 'leave-school-button');
    expect(configureCalls, 1);
    expect(leaveCalls, 1);
    expect(tester.takeException(), isNull);
  });
}

Future<void> _pumpHome(
  WidgetTester tester, {
  SchoolMembership membership = const SchoolMembership(
    schoolName: 'Szkoła nr 1',
    role: SchoolRole.student,
  ),
  bool configured = false,
  bool busy = false,
  String? error,
  VoidCallback? onConfigure,
  VoidCallback? onLeave,
}) async {
  await tester.pumpWidget(
    MaterialApp(
      theme: buildAppTheme(),
      home: SchoolHomeScreen(
        membership: membership,
        onConfigureNotifications: onConfigure ?? () {},
        onLeaveSchool: onLeave ?? () {},
        notificationsConfigured: configured,
        busy: busy,
        error: error,
      ),
    ),
  );
  if (busy) {
    await tester.pump();
  } else {
    await tester.pumpAndSettle();
  }
}

Future<void> _tap(WidgetTester tester, String key) async {
  final finder = find.byKey(Key(key));
  await tester.ensureVisible(finder);
  await tester.tap(finder);
  await tester.pumpAndSettle();
}
