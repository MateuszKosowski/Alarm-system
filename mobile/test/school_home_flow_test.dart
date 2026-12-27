import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/app.dart';
import 'package:mobile/model/notification_settings.dart';
import 'package:mobile/model/school_membership.dart';
import 'package:mobile/model/school_role.dart';
import 'package:mobile/repository/membership_repository.dart';
import 'package:mobile/screens/school_home_screen.dart';
import 'package:mobile/screens/school_invitation_screen.dart';
import 'package:mobile/service/notification_service.dart';
import 'package:mobile/widgets/onboarding_layout.dart';

void main() {
  testWidgets(
    'A demo drill never starts audio, connects push or persists the alarm',
    (tester) async {
      final storage = _FakeMembershipRepository(_teacher);
      final notifications = _FakeNotificationService();
      await _openApp(tester, storage, notifications);
      await _tap(tester, 'demo-simulate-button');
      await _tap(tester, 'demo-switch-view-button');
      await _tap(tester, 'configure-notifications-button');
      expect(find.byKey(const Key('push-connect-button')), findsNothing);
      expect(find.byKey(const Key('remote-push-test-button')), findsNothing);
      await _reopenApp(tester, storage, notifications);
      expect(find.text('Brak alarmu'), findsOneWidget);
      expect(find.text('Nauczyciel'), findsOneWidget);
      expect(notifications.showCalls, 0);
      expect(storage.saveCalls, 0);
    },
  );

  testWidgets('A saved student opens the school home without scanning again', (
    tester,
  ) async {
    final storage = _FakeMembershipRepository(_student);
    final notifications = _FakeNotificationService();

    await _openApp(tester, storage, notifications);

    _expectHome(_student);
    expect(find.text('Uczeń'), findsOneWidget);
    expect(find.byKey(const Key('scan-qr-button')), findsNothing);
    expect(find.byKey(const Key('join-school-button')), findsNothing);
    expect(find.text('Powiadomienia i dźwięk skonfigurowane'), findsOneWidget);
    expect(storage.loadCalls, 1);
    expect(storage.saveCalls, 0);
    expect(notifications.statusCalls, greaterThanOrEqualTo(1));
    expect(notifications.showCalls, 0);
  });

  testWidgets('A saved teacher retains their school and personal details', (
    tester,
  ) async {
    final storage = _FakeMembershipRepository(_teacher);
    await _openApp(tester, storage, _FakeNotificationService());

    _expectHome(_teacher);
    expect(find.text('Nauczyciel'), findsOneWidget);
    expect(find.text('Żaneta Łęcka-Kowalska'), findsOneWidget);
    expect(find.byKey(const Key('first-name-field')), findsNothing);
    expect(find.byKey(const Key('last-name-field')), findsNothing);
  });

  testWidgets('Startup waits for saved membership before offering joining', (
    tester,
  ) async {
    final restored = Completer<SchoolMembership?>();
    final storage = _FakeMembershipRepository(null)
      ..loadResult = restored.future;
    final notifications = _FakeNotificationService();
    await tester.pumpWidget(
      AlarmSystemApp(
        demoMode: true,
        membershipRepository: storage,
        notificationService: notifications,
      ),
    );
    await tester.pump();

    expect(find.byType(SchoolHomeScreen), findsNothing);
    expect(find.byKey(const Key('scan-qr-button')), findsNothing);
    restored.complete(_student);
    await tester.pumpAndSettle();

    _expectHome(_student);
    expect(storage.saveCalls, 0);
  });

  for (final role in SchoolRole.values) {
    testWidgets('Joining as ${role.name} survives recreating the app', (
      tester,
    ) async {
      final storage = _FakeMembershipRepository(null);
      final notifications = _FakeNotificationService();
      await _openApp(tester, storage, notifications);
      expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);

      await _openInvitation(tester, role);
      if (role == SchoolRole.teacher) {
        await _enterName(tester, 'first-name-field', 'Żaneta');
        await _enterName(tester, 'last-name-field', 'Łęcka-Kowalska');
        await _tap(tester, 'teacher-confirmation-checkbox');
      }
      await _tap(tester, 'join-school-button');

      expect(storage.saveCalls, 1);
      expect(storage.membership, isNotNull);
      expect(storage.membership!.role, role);
      expect(
        storage.membership!.firstName,
        role == SchoolRole.teacher ? 'Żaneta' : isNull,
      );
      expect(
        storage.membership!.lastName,
        role == SchoolRole.teacher ? 'Łęcka-Kowalska' : isNull,
      );
      _expectHome(storage.membership!);
      expect(notifications.showCalls, 0);

      await _reopenApp(tester, storage, notifications);

      _expectHome(storage.membership!);
      expect(find.byKey(const Key('scan-qr-button')), findsNothing);
      expect(storage.loadCalls, 2);
      expect(storage.saveCalls, 1);
      if (role == SchoolRole.teacher) {
        expect(find.text('Żaneta Łęcka-Kowalska'), findsOneWidget);
      }
    });
  }

  testWidgets('Canceling departure and an early confirmation preserve school', (
    tester,
  ) async {
    final storage = _FakeMembershipRepository(_student);
    await _openApp(tester, storage, _FakeNotificationService());
    await _tap(tester, 'leave-school-button');

    final confirm = find.byKey(const Key('confirm-leave-school-button'));
    expect(confirm, findsOneWidget);
    expect(tester.widget<ButtonStyleButton>(confirm).onPressed, isNull);
    await tester.tap(confirm);
    await tester.pump();
    expect(find.byType(AlertDialog), findsOneWidget);
    expect(storage.clearCalls, 0);

    await tester.tap(find.text('Zostań'));
    await tester.pumpAndSettle();

    _expectHome(_student);
    expect(storage.membership, same(_student));
    expect(storage.clearCalls, 0);
    expect(find.byType(AlertDialog), findsNothing);
  });

  testWidgets('Explicit departure after waiting clears school across restart', (
    tester,
  ) async {
    final storage = _FakeMembershipRepository(_teacher);
    final notifications = _FakeNotificationService();
    await _openApp(tester, storage, notifications);
    await _confirmDeparture(tester);

    expect(storage.clearCalls, 1);
    expect(storage.membership, isNull);
    expect(find.byType(SchoolHomeScreen), findsNothing);
    expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
    expect(find.textContaining('Żaneta'), findsNothing);
    expect(find.textContaining('Łęcka-Kowalska'), findsNothing);

    await _reopenApp(tester, storage, notifications);

    expect(find.byType(SchoolHomeScreen), findsNothing);
    expect(find.byKey(const Key('scan-qr-button')), findsOneWidget);
    expect(storage.loadCalls, 2);
  });

  testWidgets(
    'A failed membership read reports an error without inventing home',
    (tester) async {
      final storage = _FakeMembershipRepository(_student)
        ..loadFailure = StateError('Storage unavailable.');
      await _openApp(tester, storage, _FakeNotificationService());

      expect(find.byType(SchoolHomeScreen), findsNothing);
      expect(_errorMessages, findsWidgets);
      expect(storage.membership, same(_student));
      expect(storage.saveCalls, 0);
      expect(storage.clearCalls, 0);
    },
  );

  testWidgets('A failed save keeps invitation open and can be retried', (
    tester,
  ) async {
    final storage = _FakeMembershipRepository(null)
      ..saveFailure = StateError('Storage unavailable.');
    await _openApp(tester, storage, _FakeNotificationService());
    await _openInvitation(tester, SchoolRole.student);
    await _tap(tester, 'join-school-button');

    expect(find.byType(SchoolHomeScreen), findsNothing);
    expect(find.byType(SchoolInvitationScreen), findsOneWidget);
    expect(_errorMessages, findsWidgets);
    expect(storage.membership, isNull);
    expect(storage.saveCalls, 1);

    storage.saveFailure = null;
    await _tap(tester, 'join-school-button');

    expect(storage.saveCalls, 2);
    _expectHome(storage.membership!);
    expect(storage.membership!.role, SchoolRole.student);
  });

  testWidgets(
    'A failed departure keeps the current school and reports failure',
    (tester) async {
      final storage = _FakeMembershipRepository(_student)
        ..clearFailure = StateError('Storage unavailable.');
      await _openApp(tester, storage, _FakeNotificationService());
      await _confirmDeparture(tester);

      _expectHome(_student);
      expect(_errorMessages, findsWidgets);
      expect(storage.membership, same(_student));
      expect(storage.clearCalls, 1);
      expect(find.byKey(const Key('scan-qr-button')), findsNothing);
    },
  );

  testWidgets(
    'Home updates readiness when permission is revoked and restored',
    (tester) async {
      final storage = _FakeMembershipRepository(_student);
      final notifications = _FakeNotificationService();
      await _openApp(tester, storage, notifications);
      expect(
        find.text('Powiadomienia i dźwięk skonfigurowane'),
        findsOneWidget,
      );

      notifications.settings = _settings(notificationsEnabled: false);
      await _resumeApp(tester);

      expect(find.text('Powiadomienia i dźwięk skonfigurowane'), findsNothing);
      expect(
        find.text('Powiadomienia nie są jeszcze skonfigurowane'),
        findsOneWidget,
      );

      notifications.settings = _settings();
      await _resumeApp(tester);

      expect(
        find.text('Powiadomienia i dźwięk skonfigurowane'),
        findsOneWidget,
      );
      expect(notifications.showCalls, 0);
      expect(storage.clearCalls, 0);
    },
  );

  testWidgets(
    'Failed Android settings refresh removes an outdated green status',
    (tester) async {
      final storage = _FakeMembershipRepository(_student);
      final notifications = _FakeNotificationService();
      await _openApp(tester, storage, notifications);
      expect(
        find.text('Powiadomienia i dźwięk skonfigurowane'),
        findsOneWidget,
      );

      notifications.statusFailure = StateError('Android status unavailable.');
      await _resumeApp(tester);

      expect(find.text('Powiadomienia i dźwięk skonfigurowane'), findsNothing);
      _expectHome(_student);
      expect(notifications.showCalls, 0);
    },
  );

  testWidgets('Returning from notification settings refreshes school home', (
    tester,
  ) async {
    final storage = _FakeMembershipRepository(_student);
    final notifications = _FakeNotificationService()
      ..settings = _settings(notificationsEnabled: false);
    await _openApp(tester, storage, notifications);
    expect(
      find.text('Powiadomienia nie są jeszcze skonfigurowane'),
      findsOneWidget,
    );

    await _tap(tester, 'configure-notifications-button');
    expect(
      find.byKey(const Key('notification-permission-button')),
      findsOneWidget,
    );
    final previousReads = notifications.statusCalls;
    notifications.settings = _settings();
    await tester.ensureVisible(find.byTooltip('Wstecz'));
    await tester.tap(find.byTooltip('Wstecz'));
    await tester.pumpAndSettle();

    _expectHome(_student);
    expect(find.text('Powiadomienia i dźwięk skonfigurowane'), findsOneWidget);
    expect(notifications.statusCalls, greaterThan(previousReads));
    expect(notifications.showCalls, 0);
  });

  testWidgets(
    'A slow home settings refresh survives disposal of the configuration route',
    (tester) async {
      final storage = _FakeMembershipRepository(_student);
      final notifications = _FakeNotificationService()
        ..settings = _settings(notificationsEnabled: false);
      await _openApp(tester, storage, notifications);
      await _tap(tester, 'configure-notifications-button');

      final refreshed = Completer<NotificationSettings>();
      final previousReads = notifications.statusCalls;
      notifications.statusResult = refreshed.future;
      await tester.ensureVisible(find.byTooltip('Wstecz'));
      await tester.tap(find.byTooltip('Wstecz'));
      await tester.pump();
      // Finish the reverse transition and dispose the old screen before the
      // native read returns. Its stopOnExit must not invalidate the home read.
      await tester.pump(const Duration(seconds: 1));
      await tester.pump();

      _expectHome(_student);
      expect(
        find.byKey(const Key('notification-permission-button')),
        findsNothing,
      );
      expect(notifications.statusCalls, greaterThan(previousReads));
      refreshed.complete(_settings());
      await tester.pumpAndSettle();

      expect(
        find.text('Powiadomienia i dźwięk skonfigurowane'),
        findsOneWidget,
      );
      expect(
        find.text('Powiadomienia nie są jeszcze skonfigurowane'),
        findsNothing,
      );
      expect(notifications.showCalls, 0);
    },
  );
}

const _student = SchoolMembership(
  schoolName: 'Szkoła Podstawowa nr 7',
  role: SchoolRole.student,
);
const _teacher = SchoolMembership(
  schoolName: 'Liceum nr 4',
  role: SchoolRole.teacher,
  firstName: 'Żaneta',
  lastName: 'Łęcka-Kowalska',
);

final _errorMessages = find.byWidgetPredicate(
  (widget) => widget is InfoMessage && widget.isError,
);

Future<void> _openApp(
  WidgetTester tester,
  MembershipRepository storage,
  NotificationService notifications,
) async {
  await tester.pumpWidget(
    AlarmSystemApp(
      demoMode: true,
      membershipRepository: storage,
      notificationService: notifications,
    ),
  );
  await tester.pumpAndSettle();
}

Future<void> _reopenApp(
  WidgetTester tester,
  MembershipRepository storage,
  NotificationService notifications,
) async {
  await tester.pumpWidget(const SizedBox.shrink());
  await tester.pumpAndSettle();
  await _openApp(tester, storage, notifications);
}

void _expectHome(SchoolMembership membership) {
  expect(find.byType(SchoolHomeScreen), findsOneWidget);
  expect(find.text('Twoja szkoła'), findsOneWidget);
  expect(find.text(membership.schoolName), findsOneWidget);
  expect(find.byKey(const Key('leave-school-button')), findsOneWidget);
}

Future<void> _openInvitation(WidgetTester tester, SchoolRole role) async {
  await _tap(tester, 'demo-invitations-button');
  await _tap(
    tester,
    role == SchoolRole.teacher ? 'demo-teacher-button' : 'demo-student-button',
  );
}

Future<void> _enterName(WidgetTester tester, String key, String value) async {
  final field = find.byKey(Key(key));
  await tester.ensureVisible(field);
  await tester.enterText(field, value);
  await tester.pumpAndSettle();
}

Future<void> _tap(WidgetTester tester, String key) async {
  final finder = find.byKey(Key(key));
  await tester.ensureVisible(finder);
  await tester.tap(finder);
  await tester.pumpAndSettle();
}

Future<void> _confirmDeparture(WidgetTester tester) async {
  await _tap(tester, 'leave-school-button');
  final confirm = find.byKey(const Key('confirm-leave-school-button'));
  expect(tester.widget<ButtonStyleButton>(confirm).onPressed, isNull);
  await tester.pump(const Duration(seconds: 5));
  await tester.pump();
  expect(tester.widget<ButtonStyleButton>(confirm).onPressed, isNotNull);
  await tester.tap(confirm);
  await tester.pumpAndSettle();
}

Future<void> _resumeApp(WidgetTester tester) async {
  tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
  tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.paused);
  await tester.pump();
  tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
  await tester.pumpAndSettle();
}

NotificationSettings _settings({bool notificationsEnabled = true}) =>
    NotificationSettings(
      supported: true,
      notificationsEnabled: notificationsEnabled,
      policyAccessGranted: true,
      channelCreated: true,
      channelEnabled: true,
      channelBypassesDnd: true,
      soundEnabled: true,
      vibrationEnabled: true,
      hasVibrator: true,
      alarmVolume: 5,
      alarmVolumeMax: 7,
      interruptionFilter: 1,
      channelImportance: 4,
      soundUsage: 4,
      alarmStreamMuted: false,
    );

class _FakeMembershipRepository implements MembershipRepository {
  _FakeMembershipRepository(this.membership);

  SchoolMembership? membership;
  Future<SchoolMembership?>? loadResult;
  Object? loadFailure;
  Object? saveFailure;
  Object? clearFailure;
  int loadCalls = 0;
  int saveCalls = 0;
  int clearCalls = 0;

  @override
  Future<SchoolMembership?> load() async {
    loadCalls++;
    if (loadFailure != null) throw loadFailure!;
    return loadResult == null ? membership : await loadResult!;
  }

  @override
  Future<void> save(SchoolMembership value) async {
    saveCalls++;
    if (saveFailure != null) throw saveFailure!;
    membership = value;
  }

  @override
  Future<void> clear() async {
    clearCalls++;
    if (clearFailure != null) throw clearFailure!;
    membership = null;
  }
}

class _FakeNotificationService implements NotificationService {
  NotificationSettings settings = _settings();
  Future<NotificationSettings>? statusResult;
  Object? statusFailure;
  int statusCalls = 0;
  int showCalls = 0;

  @override
  Future<NotificationSettings> getStatus() async {
    statusCalls++;
    if (statusFailure != null) throw statusFailure!;
    return statusResult == null ? settings : await statusResult!;
  }

  @override
  Future<void> requestPermission() async {}

  @override
  Future<void> openPolicySettings() async {}

  @override
  Future<void> openDndExceptionSettings() async {}

  @override
  Future<void> openChannelSettings() async {}
  @override
  Future<void> openVisualChannelSettings() async {}
  @override
  Future<void> openAppNotificationSettings() async {}

  @override
  Future<void> openSoundSettings() async {}

  @override
  Future<NotificationSettings> showTest() async {
    showCalls++;
    throw StateError('School home must not start an alarm automatically.');
  }

  @override
  Future<void> stopTestVibration() async {}

  @override
  Future<void> cancelTest() async {}
}
