import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:mobile_scanner/mobile_scanner.dart';

final class QrScanResult {
  const QrScanResult.code(this.code) : manualEntry = false;

  const QrScanResult.manual() : code = null, manualEntry = true;

  final String? code;
  final bool manualEntry;
}

class QrScannerScreen extends StatefulWidget {
  const QrScannerScreen({super.key});

  @override
  State<QrScannerScreen> createState() => _QrScannerScreenState();
}

class _QrScannerScreenState extends State<QrScannerScreen>
    with WidgetsBindingObserver {
  static const _background = Color(0xFF101F30);
  static const _accent = Color(0xFF6BE0CE);

  final _controller = MobileScannerController(
    autoStart: false,
    formats: const [BarcodeFormat.qrCode],
    detectionSpeed: DetectionSpeed.noDuplicates,
    returnImage: false,
  );

  StreamSubscription<BarcodeCapture>? _subscription;
  Future<void> _cameraOperation = Future<void>.value();
  AppLifecycleState _appState = AppLifecycleState.resumed;
  bool _routeIsCurrent = false;
  bool _finishing = false;
  bool _unexpectedCameraError = false;

  bool get _canScan =>
      mounted &&
      !_finishing &&
      !_unexpectedCameraError &&
      _routeIsCurrent &&
      _appState == AppLifecycleState.resumed;

  @override
  void initState() {
    super.initState();
    _appState =
        WidgetsBinding.instance.lifecycleState ?? AppLifecycleState.resumed;
    WidgetsBinding.instance.addObserver(this);
    _subscription = _controller.barcodes.listen(
      _onBarcode,
      onError: (Object error, StackTrace stackTrace) {
        if (_canScan) {
          setState(() => _unexpectedCameraError = true);
          _queueCamera(start: false);
        }
      },
    );
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final isCurrent = ModalRoute.of(context)?.isCurrent ?? false;
    if (_routeIsCurrent == isCurrent) return;
    _routeIsCurrent = isCurrent;

    // Start only after the scanner widget has attached to the controller.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _queueCamera(start: _canScan);
    });
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    _appState = state;

    // Android's permission dialog also causes an inactive/resumed cycle.
    // Let the initial start finish instead of interrupting that request.
    if (!_controller.value.hasCameraPermission) return;
    _queueCamera(start: state == AppLifecycleState.resumed && _canScan);
  }

  void _queueCamera({required bool start}) {
    // Serialize camera operations, including permission requests, to avoid
    // starting a second session while the first one is still initializing.
    _cameraOperation = _cameraOperation
        .then((_) async {
          if (start) {
            if (!_canScan) return;
            await _controller.start();
            if (!_canScan) await _controller.stop();
          } else {
            await _controller.stop();
          }
        })
        .catchError((Object error, StackTrace stackTrace) {
          if (_canScan) setState(() => _unexpectedCameraError = true);
        });
  }

  void _retryCamera() {
    setState(() => _unexpectedCameraError = false);
    _queueCamera(start: true);
  }

  void _onBarcode(BarcodeCapture capture) {
    if (!_canScan) return;
    for (final barcode in capture.barcodes) {
      final rawValue = barcode.rawValue;
      if (rawValue != null && rawValue.trim().isNotEmpty) {
        unawaited(_finish(QrScanResult.code(rawValue)));
        return;
      }
    }
  }

  Future<void> _finish(QrScanResult? result) async {
    if (!mounted || _finishing || !_routeIsCurrent) return;
    setState(() => _finishing = true);
    _queueCamera(start: false);
    await _cameraOperation;

    // A system back gesture may have popped this route while stopping.
    if (mounted && (ModalRoute.of(context)?.isCurrent ?? false)) {
      Navigator.of(context).pop(result);
    }
  }

  Future<void> _toggleTorch() async {
    try {
      if (_canScan) await _controller.toggleTorch();
    } on Exception {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Nie udało się włączyć latarki.')),
        );
      }
    }
  }

  @override
  void dispose() {
    _finishing = true;
    WidgetsBinding.instance.removeObserver(this);
    unawaited(_subscription?.cancel());
    // A permission request can still be completing when the user goes back.
    // Release the session after that operation rather than leaving it running.
    unawaited(_cameraOperation.then((_) => _controller.dispose()));
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return PopScope<QrScanResult>(
      onPopInvokedWithResult: (didPop, result) {
        if (didPop) {
          _finishing = true;
          _queueCamera(start: false);
        }
      },
      child: Scaffold(
        backgroundColor: _background,
        appBar: AppBar(
          backgroundColor: _background,
          foregroundColor: Colors.white,
          surfaceTintColor: Colors.transparent,
          systemOverlayStyle: SystemUiOverlayStyle.light,
          leading: IconButton(
            tooltip: 'Wróć',
            onPressed: _finishing ? null : () => _finish(null),
            icon: const Icon(Icons.arrow_back_rounded),
          ),
          title: const Text('Zeskanuj kod QR'),
          titleTextStyle: Theme.of(context).textTheme.titleLarge
              ?.copyWith(color: Colors.white, fontWeight: FontWeight.w700),
        ),
        body: SafeArea(
          child: Center(
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 520),
              child: SingleChildScrollView(
                padding: const EdgeInsets.fromLTRB(24, 20, 24, 28),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    const Text(
                      'KOD TWOJEJ SZKOŁY',
                      textAlign: TextAlign.center,
                      style: TextStyle(
                        color: _accent,
                        fontSize: 12,
                        fontWeight: FontWeight.w700,
                        letterSpacing: 1.8,
                      ),
                    ),
                    const SizedBox(height: 12),
                    const Text(
                      'Skieruj aparat na kod QR otrzymany od szkoły. '
                      'Umieść go w ramce i przytrzymaj telefon.',
                      textAlign: TextAlign.center,
                      style: TextStyle(
                        color: Color(0xFFD0DCE7),
                        fontSize: 16,
                        height: 1.5,
                      ),
                    ),
                    const SizedBox(height: 28),
                    _buildCamera(),
                    const SizedBox(height: 20),
                    Center(child: _buildTorchButton()),
                    const SizedBox(height: 32),
                    OutlinedButton.icon(
                      style: OutlinedButton.styleFrom(
                        foregroundColor: Colors.white,
                        disabledForegroundColor: Colors.white38,
                        side: const BorderSide(color: Color(0xFF4C6175)),
                        padding: const EdgeInsets.symmetric(
                          horizontal: 18,
                          vertical: 17,
                        ),
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(16),
                        ),
                      ),
                      onPressed: _finishing
                          ? null
                          : () => _finish(const QrScanResult.manual()),
                      icon: const Icon(Icons.keyboard_rounded),
                      label: const Text(
                        'Wpisz kod ręcznie',
                        textAlign: TextAlign.center,
                      ),
                    ),
                    const SizedBox(height: 18),
                    const Text(
                      'Aparat służy wyłącznie do odczytania kodu. '
                      'Aplikacja nie zapisuje zdjęć.',
                      textAlign: TextAlign.center,
                      style: TextStyle(
                        color: Color(0xFFA6B7C8),
                        fontSize: 13,
                        height: 1.5,
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildCamera() {
    return AspectRatio(
      aspectRatio: 1,
      child: ClipRRect(
        borderRadius: BorderRadius.circular(24),
        child: LayoutBuilder(
          builder: (context, constraints) {
            final scanWindow = Rect.fromCenter(
              center: constraints.biggest.center(Offset.zero),
              width: constraints.maxWidth * .76,
              height: constraints.maxHeight * .76,
            );

            return Stack(
              fit: StackFit.expand,
              children: [
                MobileScanner(
                  controller: _controller,
                  useAppLifecycleState: false,
                  scanWindow: scanWindow,
                  placeholderBuilder: (_) => const ColoredBox(
                    color: Color(0xFF192D40),
                    child: Center(
                      child: CircularProgressIndicator(color: _accent),
                    ),
                  ),
                  errorBuilder: (context, error) => _buildCameraError(
                    permissionDenied:
                        error.errorCode ==
                        MobileScannerErrorCode.permissionDenied,
                    unsupported:
                        error.errorCode == MobileScannerErrorCode.unsupported,
                  ),
                  overlayBuilder: (context, constraints) => CustomPaint(
                    // The plugin centers loose overlays, so match the preview size.
                    size: constraints.biggest,
                    painter: _ScannerFramePainter(
                      window: scanWindow,
                      color: _accent,
                    ),
                  ),
                ),
                if (_unexpectedCameraError) _buildCameraError(),
              ],
            );
          },
        ),
      ),
    );
  }

  Widget _buildTorchButton() {
    return ValueListenableBuilder<MobileScannerState>(
      valueListenable: _controller,
      builder: (context, state, child) {
        final available =
            state.isRunning && state.torchState != TorchState.unavailable;
        final isOn = state.torchState == TorchState.on;

        return TextButton.icon(
          style: TextButton.styleFrom(
            foregroundColor: Colors.white,
            disabledForegroundColor: const Color(0xFF7D91A4),
            padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 12),
          ),
          onPressed: available && !_finishing ? _toggleTorch : null,
          icon: Icon(isOn ? Icons.flashlight_off : Icons.flashlight_on),
          label: Text(isOn ? 'Wyłącz latarkę' : 'Włącz latarkę'),
        );
      },
    );
  }

  Widget _buildCameraError({
    bool permissionDenied = false,
    bool unsupported = false,
  }) {
    final title = permissionDenied
        ? 'Potrzebny dostęp do aparatu'
        : unsupported
        ? 'Aparat jest niedostępny'
        : 'Nie udało się uruchomić aparatu';
    final message = permissionDenied
        ? 'Zezwól na aparat, aby zeskanować QR. Jeśli prośba już się nie '
              'pojawia, zmień uprawnienie w ustawieniach telefonu. '
              'Możesz też wpisać kod ręcznie.'
        : 'Spróbuj ponownie lub skorzystaj z przycisku „Wpisz kod ręcznie” '
              'poniżej.';

    return ColoredBox(
      color: const Color(0xFF192D40),
      child: Center(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(
                permissionDenied
                    ? Icons.no_photography_outlined
                    : Icons.camera_alt_outlined,
                color: _accent,
                size: 38,
              ),
              const SizedBox(height: 14),
              Text(
                title,
                textAlign: TextAlign.center,
                style: const TextStyle(
                  color: Colors.white,
                  fontSize: 18,
                  fontWeight: FontWeight.w700,
                ),
              ),
              const SizedBox(height: 10),
              Text(
                message,
                textAlign: TextAlign.center,
                style: const TextStyle(
                  color: Color(0xFFD0DCE7),
                  fontSize: 14,
                  height: 1.45,
                ),
              ),
              const SizedBox(height: 16),
              TextButton(
                style: TextButton.styleFrom(foregroundColor: _accent),
                onPressed: _finishing ? null : _retryCamera,
                child: const Text('Spróbuj ponownie'),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _ScannerFramePainter extends CustomPainter {
  const _ScannerFramePainter({required this.window, required this.color});

  final Rect window;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final shade = Path()
      ..fillType = PathFillType.evenOdd
      ..addRect(Offset.zero & size)
      ..addRRect(RRect.fromRectAndRadius(window, const Radius.circular(18)));
    canvas.drawPath(shade, Paint()..color = const Color(0x99101F30));

    final paint = Paint()
      ..color = color
      ..style = PaintingStyle.stroke
      ..strokeWidth = 4
      ..strokeCap = StrokeCap.round;
    const length = 34.0;
    const radius = Radius.circular(18);

    final corners = Path()
      ..moveTo(window.left, window.top + length)
      ..lineTo(window.left, window.top + 18)
      ..arcToPoint(Offset(window.left + 18, window.top), radius: radius)
      ..lineTo(window.left + length, window.top)
      ..moveTo(window.right - length, window.top)
      ..lineTo(window.right - 18, window.top)
      ..arcToPoint(Offset(window.right, window.top + 18), radius: radius)
      ..lineTo(window.right, window.top + length)
      ..moveTo(window.right, window.bottom - length)
      ..lineTo(window.right, window.bottom - 18)
      ..arcToPoint(Offset(window.right - 18, window.bottom), radius: radius)
      ..lineTo(window.right - length, window.bottom)
      ..moveTo(window.left + length, window.bottom)
      ..lineTo(window.left + 18, window.bottom)
      ..arcToPoint(Offset(window.left, window.bottom - 18), radius: radius)
      ..lineTo(window.left, window.bottom - length);
    canvas.drawPath(corners, paint);
  }

  @override
  bool shouldRepaint(covariant _ScannerFramePainter oldDelegate) =>
      window != oldDelegate.window || color != oldDelegate.color;
}
