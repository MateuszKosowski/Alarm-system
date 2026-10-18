import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/config/app_theme.dart';
import 'package:mobile/widgets/leave_school_dialog.dart';

void main() {
  testWidgets('Leaving requires five seconds and an explicit confirmation', (
    tester,
  ) async {
    bool? result;
    await _pumpDialogLauncher(tester, onResult: (value) => result = value);
    await _openDialog(tester);

    expect(find.text('Opuść szkołę (5 s)'), findsOneWidget);
    expect(_confirmButton(tester).onPressed, isNull);

    await tester.pump(const Duration(milliseconds: 4999));
    expect(_confirmButton(tester).onPressed, isNull);
    expect(find.text('Opuść szkołę (1 s)'), findsOneWidget);
    expect(result, isNull);

    await tester.pump(const Duration(milliseconds: 1));
    expect(_confirmButton(tester).onPressed, isNotNull);
    expect(find.text('Opuść szkołę'), findsOneWidget);
    expect(find.byType(LeaveSchoolDialog), findsOneWidget);
    expect(result, isNull);

    await tester.tap(find.byKey(const Key('confirm-leave-school-button')));
    await tester.pumpAndSettle();
    expect(result, isTrue);
    expect(find.byType(LeaveSchoolDialog), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'Staying cancels removal and opening again resets the countdown',
    (tester) async {
      final results = <bool>[];
      await _pumpDialogLauncher(tester, onResult: results.add);
      await _openDialog(tester);
      await tester.pump(const Duration(seconds: 4));
      expect(find.text('Opuść szkołę (1 s)'), findsOneWidget);

      await tester.tap(find.byKey(const Key('cancel-leave-school-button')));
      await tester.pumpAndSettle();
      expect(results, [false]);
      expect(find.byType(LeaveSchoolDialog), findsNothing);

      await _openDialog(tester);
      expect(find.text('Opuść szkołę (5 s)'), findsOneWidget);
      expect(_confirmButton(tester).onPressed, isNull);

      await tester.tap(find.byKey(const Key('cancel-leave-school-button')));
      await tester.pumpAndSettle();
      await tester.pump(const Duration(seconds: 6));
      expect(results, [false, false]);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('Reusable dialog treats system back as staying', (tester) async {
    bool? result;
    await tester.pumpWidget(
      MaterialApp(
        theme: buildAppTheme(),
        home: Builder(
          builder: (context) => Scaffold(
            body: TextButton(
              onPressed: () async {
                result = await showLeaveSchoolDialog(context);
              },
              child: const Text('Otwórz'),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('Otwórz'));
    await tester.pumpAndSettle();
    expect(find.byType(LeaveSchoolDialog), findsOneWidget);

    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(result, isFalse);
    expect(find.byType(LeaveSchoolDialog), findsNothing);
    await tester.pump(const Duration(seconds: 6));
    expect(tester.takeException(), isNull);
  });

  testWidgets('Leave confirmation fits a small screen at twice the text size', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(320, 568);
    tester.view.devicePixelRatio = 1;
    tester.platformDispatcher.textScaleFactorTestValue = 2;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    bool? result;
    await _pumpDialogLauncher(tester, onResult: (value) => result = value);
    await _openDialog(tester);
    expect(tester.takeException(), isNull);

    await tester.pump(const Duration(seconds: 5));
    final confirm = find.byKey(const Key('confirm-leave-school-button'));
    await tester.ensureVisible(confirm);
    await tester.tap(confirm);
    await tester.pumpAndSettle();
    expect(result, isTrue);
    expect(tester.takeException(), isNull);
  });
}

Future<void> _pumpDialogLauncher(
  WidgetTester tester, {
  required ValueChanged<bool> onResult,
}) => tester.pumpWidget(
  MaterialApp(
    theme: buildAppTheme(),
    home: Builder(
      builder: (context) => Scaffold(
        body: TextButton(
          onPressed: () async {
            final result = await showDialog<bool>(
              context: context,
              builder: (_) => const LeaveSchoolDialog(),
            );
            onResult(result ?? false);
          },
          child: const Text('Otwórz'),
        ),
      ),
    ),
  ),
);

Future<void> _openDialog(WidgetTester tester) async {
  await tester.tap(find.text('Otwórz'));
  await tester.pump();
}

FilledButton _confirmButton(WidgetTester tester) => tester.widget<FilledButton>(
  find.byKey(const Key('confirm-leave-school-button')),
);
