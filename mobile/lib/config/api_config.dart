import 'package:flutter/services.dart' show appFlavor;

/// Public build configuration. Credentials never belong in dart-define values.
class ApiConfig {
  ApiConfig({required Uri baseUrl, this.timeout = const Duration(seconds: 90)})
    : baseUrl = _validate(baseUrl);

  factory ApiConfig.fromEnvironment() {
    const value = String.fromEnvironment('API_BASE_URL');
    if (value.isEmpty) {
      throw const FormatException('Brak konfiguracji adresu serwera.');
    }
    const seconds = int.fromEnvironment(
      'API_TIMEOUT_SECONDS',
      defaultValue: 90,
    );
    if (seconds < 5 || seconds > 180) {
      throw const FormatException('Nieprawidłowy czas oczekiwania na serwer.');
    }
    return ApiConfig(
      baseUrl: Uri.parse(value),
      timeout: const Duration(seconds: seconds),
    );
  }

  static const demoMode = appFlavor != 'connected';
  final Uri baseUrl;
  final Duration timeout;

  static Uri _validate(Uri uri) {
    if (uri.scheme != 'https' ||
        uri.host.isEmpty ||
        uri.userInfo.isNotEmpty ||
        uri.hasQuery ||
        uri.hasFragment ||
        (uri.path.isNotEmpty && uri.path != '/')) {
      throw const FormatException(
        'Adres serwera musi być adresem HTTPS bez ścieżki i danych logowania.',
      );
    }
    return uri.replace(path: '');
  }

  String get origin => baseUrl.origin;
}
