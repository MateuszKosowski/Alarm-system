import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mobile_scanner/mobile_scanner.dart';

import 'package:mobile/screens/qr_scanner_screen.dart';

void main() {
  late MobileScannerPlatform originalPlatform;
  late _CameraPlatform camera;
  late GlobalKey<NavigatorState> navigatorKey;
  late List<QrScanResult?> results;

  setUp(() {
    originalPlatform = MobileScannerPlatform.instance;
    camera = _CameraPlatform();
    MobileScannerPlatform.instance = camera;
    MobileScannerController.resetPlatformSessionOwner();
    navigatorKey = GlobalKey<NavigatorState>();
    results = [];
  });

  tearDown(() async {
    MobileScannerPlatform.instance = originalPlatform;
    MobileScannerController.resetPlatformSessionOwner();
    await camera.close();
  });

  Future<void> openScanner(WidgetTester tester) async {
    await tester.pumpWidget(
      MaterialApp(
        navigatorKey: navigatorKey,
        home: Scaffold(
          body: Builder(
            builder: (context) => TextButton(
              onPressed: () async {
                results.add(
                  await Navigator.of(context).push<QrScanResult>(
                    MaterialPageRoute<QrScanResult>(
                      builder: (_) => const QrScannerScreen(),
                    ),
                  ),
                );
              },
              child: const Text('Open scanner'),
            ),
          ),
        ),
      ),
    );
    expect(camera.startCalls, 0);
    await tester.tap(find.text('Open scanner'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 350));
  }

  Future<void> disposeScanner(WidgetTester tester) async {
    await tester.pumpWidget(const SizedBox.shrink());
    await tester.pump();
  }

  for (final viewport in [const Size(320, 568), const Size(844, 390)]) {
    testWidgets('Scanner frame shares camera bounds at '
        '${viewport.width.toInt()} x ${viewport.height.toInt()}', (
      tester,
    ) async {
      tester.view.devicePixelRatio = 1;
      tester.view.physicalSize = viewport;
      addTearDown(tester.view.resetDevicePixelRatio);
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(() => disposeScanner(tester));

      await openScanner(tester);
      await tester.pumpAndSettle();

      final scanner = find.byType(MobileScanner);
      final overlay = find.descendant(
        of: scanner,
        matching: find.byType(CustomPaint),
      );
      expect(overlay, findsOneWidget);

      final cameraBounds = tester.getRect(scanner);
      final overlayBounds = tester.getRect(overlay);
      expect(overlayBounds.isEmpty, isFalse);
      expect(
        overlayBounds,
        cameraBounds,
        reason: 'The frame must use the camera viewport origin and size.',
      );

      final scanWindow = tester.widget<MobileScanner>(scanner).scanWindow!;
      final localCameraBounds = Offset.zero & cameraBounds.size;
      expect(scanWindow.isEmpty, isFalse);
      expect(scanWindow.center, localCameraBounds.center);
      expect(localCameraBounds.contains(scanWindow.topLeft), isTrue);
      expect(localCameraBounds.contains(scanWindow.bottomRight), isTrue);
      expect(tester.takeException(), isNull);
    });
  }

  testWidgets('Camera opens on demand and returns only the first QR result', (
    tester,
  ) async {
    await openScanner(tester);
    await tester.pumpAndSettle();
    expect(camera.startCalls, 1);
    expect(camera.lastOptions!.formats, [BarcodeFormat.qrCode]);
    expect(camera.lastOptions!.returnImage, isFalse);

    camera.emit([null, ' ', 'first-code']);
    camera.emit(['second-code']);
    await tester.pumpAndSettle();

    expect(results, hasLength(1));
    expect(results.single!.code, 'first-code');
    expect(results.single!.manualEntry, isFalse);
    expect(camera.stopCalls, 1);
    expect(find.text('Open scanner'), findsOneWidget);
    expect(tester.takeException(), isNull);
    await disposeScanner(tester);
  });

  testWidgets('Denied camera access shows an actionable retry', (tester) async {
    camera.startError = const MobileScannerException(
      errorCode: MobileScannerErrorCode.permissionDenied,
    );
    await openScanner(tester);
    await tester.pumpAndSettle();

    expect(find.text('Potrzebny dostęp do aparatu'), findsOneWidget);
    expect(find.text('Wpisz kod ręcznie'), findsOneWidget);
    final torch = tester.widget<TextButton>(
      find.widgetWithText(TextButton, 'Włącz latarkę'),
    );
    expect(torch.onPressed, isNull);

    camera.startError = null;
    await tester.ensureVisible(find.text('Spróbuj ponownie'));
    await tester.tap(find.text('Spróbuj ponownie'));
    await tester.pumpAndSettle();

    expect(camera.startCalls, 2);
    expect(find.text('Potrzebny dostęp do aparatu'), findsNothing);
    expect(camera.running, isTrue);
    expect(tester.takeException(), isNull);
    await disposeScanner(tester);
  });

  testWidgets('A missing camera still permits manual entry', (tester) async {
    camera.startError = const MobileScannerException(
      errorCode: MobileScannerErrorCode.unsupported,
    );
    await openScanner(tester);
    await tester.pumpAndSettle();

    expect(find.text('Aparat jest niedostępny'), findsOneWidget);
    await tester.ensureVisible(find.text('Wpisz kod ręcznie'));
    await tester.tap(find.text('Wpisz kod ręcznie'));
    await tester.pumpAndSettle();

    expect(results, hasLength(1));
    expect(results.single!.manualEntry, isTrue);
    expect(results.single!.code, isNull);
    expect(tester.takeException(), isNull);
    await disposeScanner(tester);
  });

  testWidgets('Camera stops in the background and resumes on return', (
    tester,
  ) async {
    await openScanner(tester);
    await tester.pumpAndSettle();

    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
    await tester.pumpAndSettle();
    expect(camera.running, isFalse);
    expect(camera.stopCalls, 1);
    camera.emit(['background-code']);
    await tester.pump();
    expect(results, isEmpty);

    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await tester.pumpAndSettle();
    expect(camera.startCalls, 2);
    expect(camera.running, isTrue);
    camera.emit(['foreground-code']);
    await tester.pumpAndSettle();
    expect(results.single!.code, 'foreground-code');
    expect(tester.takeException(), isNull);
    await disposeScanner(tester);
  });

  testWidgets('A capture error requires retry before the camera restarts', (
    tester,
  ) async {
    await openScanner(tester);
    await tester.pumpAndSettle();

    camera.failDetection();
    await tester.pumpAndSettle();
    expect(find.text('Nie udało się uruchomić aparatu'), findsOneWidget);
    expect(camera.running, isFalse);
    expect(camera.stopCalls, 1);

    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
    await tester.pumpAndSettle();
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await tester.pumpAndSettle();
    expect(camera.startCalls, 1);
    expect(camera.running, isFalse);
    expect(find.text('Nie udało się uruchomić aparatu'), findsOneWidget);

    await tester.ensureVisible(find.text('Spróbuj ponownie'));
    await tester.tap(find.text('Spróbuj ponownie'));
    await tester.pumpAndSettle();
    expect(camera.startCalls, 2);
    expect(camera.running, isTrue);
    expect(find.text('Nie udało się uruchomić aparatu'), findsNothing);

    camera.emit(['retried-code']);
    await tester.pumpAndSettle();
    expect(results.single!.code, 'retried-code');
    expect(tester.takeException(), isNull);
    await disposeScanner(tester);
  });

  testWidgets('Permission dialog lifecycle does not interrupt camera startup', (
    tester,
  ) async {
    final permission = Completer<MobileScannerViewAttributes>();
    camera.pendingStart = permission;
    await openScanner(tester);
    expect(camera.startCalls, 1);

    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
    await tester.pump();
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await tester.pump();
    expect(camera.stopCalls, 0);
    expect(camera.startCalls, 1);

    permission.complete(_CameraPlatform.attributes);
    await tester.pumpAndSettle();
    expect(camera.running, isTrue);
    expect(camera.startCalls, 1);
    expect(camera.stopCalls, 0);
    expect(tester.takeException(), isNull);
    await disposeScanner(tester);
  });

  testWidgets('Covering the scanner stops capture until it becomes current', (
    tester,
  ) async {
    await openScanner(tester);
    await tester.pumpAndSettle();

    unawaited(
      navigatorKey.currentState!.push<void>(
        MaterialPageRoute<void>(
          builder: (_) => const Scaffold(body: Text('Another screen')),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(camera.running, isFalse);
    camera.emit(['covered-code']);
    await tester.pump();
    expect(find.text('Another screen'), findsOneWidget);
    expect(results, isEmpty);

    navigatorKey.currentState!.pop();
    await tester.pumpAndSettle();
    expect(camera.startCalls, 2);
    expect(camera.running, isTrue);
    camera.emit(['visible-code']);
    await tester.pumpAndSettle();
    expect(results.single!.code, 'visible-code');
    expect(tester.takeException(), isNull);
    await disposeScanner(tester);
  });

  testWidgets(
    'System back during permission request releases the late camera',
    (tester) async {
      final permission = Completer<MobileScannerViewAttributes>();
      camera.pendingStart = permission;
      await openScanner(tester);
      expect(camera.startCalls, 1);

      navigatorKey.currentState!.pop();
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 400));
      expect(results, [null]);
      permission.complete(_CameraPlatform.attributes);
      await tester.pumpAndSettle();

      expect(camera.running, isFalse);
      expect(camera.stopCalls, 1);
      expect(camera.disposeCalls, 1);
      expect(find.text('Open scanner'), findsOneWidget);
      expect(tester.takeException(), isNull);
      await disposeScanner(tester);
    },
  );

  testWidgets('Torch is offered only when the camera supports it', (
    tester,
  ) async {
    camera.torchAvailable = false;
    await openScanner(tester);
    await tester.pumpAndSettle();

    final torch = tester.widget<TextButton>(
      find.widgetWithText(TextButton, 'Włącz latarkę'),
    );
    expect(torch.onPressed, isNull);
    expect(camera.torchCalls, 0);
    expect(tester.takeException(), isNull);
    await disposeScanner(tester);
  });
}

class _CameraPlatform extends MobileScannerPlatform {
  static const attributes = MobileScannerViewAttributes(
    cameraDirection: CameraFacing.back,
    currentTorchMode: TorchState.off,
    size: Size(640, 480),
    numberOfCameras: 1,
    initialDeviceOrientation: DeviceOrientation.portraitUp,
  );

  final _barcodes = StreamController<BarcodeCapture?>.broadcast(sync: true);
  final _torch = StreamController<TorchState>.broadcast(sync: true);
  final _zoom = StreamController<double>.broadcast(sync: true);
  MobileScannerException? startError;
  Completer<MobileScannerViewAttributes>? pendingStart;
  StartOptions? lastOptions;
  int startCalls = 0;
  int stopCalls = 0;
  int disposeCalls = 0;
  int torchCalls = 0;
  bool running = false;
  bool torchAvailable = true;

  @override
  Stream<BarcodeCapture?> get barcodesStream => _barcodes.stream;

  @override
  Stream<TorchState> get torchStateStream => _torch.stream;

  @override
  Stream<double> get zoomScaleStateStream => _zoom.stream;

  void emit(List<String?> codes) {
    _barcodes.add(
      BarcodeCapture(
        barcodes: codes
            .map(
              (code) => Barcode(rawValue: code, format: BarcodeFormat.qrCode),
            )
            .toList(),
      ),
    );
  }

  void failDetection() {
    _barcodes.addError(StateError('Simulated barcode detection failure'));
  }

  @override
  Future<MobileScannerViewAttributes> start(StartOptions options) async {
    startCalls++;
    lastOptions = options;
    final error = startError;
    if (error != null) throw error;
    final pending = pendingStart;
    final result = pending == null ? attributes : await pending.future;
    running = true;
    return torchAvailable
        ? result
        : const MobileScannerViewAttributes(
            cameraDirection: CameraFacing.back,
            currentTorchMode: TorchState.unavailable,
            size: Size(640, 480),
            numberOfCameras: 1,
            initialDeviceOrientation: DeviceOrientation.portraitUp,
          );
  }

  @override
  Widget buildCameraView() => const ColoredBox(color: Colors.black);

  @override
  Future<void> updateScanWindow(Rect? window) async {}

  @override
  Future<void> stop() async {
    stopCalls++;
    running = false;
  }

  @override
  Future<void> toggleTorch() async {
    torchCalls++;
    _torch.add(TorchState.on);
  }

  @override
  Future<void> dispose() async {
    disposeCalls++;
    running = false;
  }

  Future<void> close() async {
    await _barcodes.close();
    await _torch.close();
    await _zoom.close();
  }
}
