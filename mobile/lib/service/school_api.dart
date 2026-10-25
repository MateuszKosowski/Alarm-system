import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';

import '../config/api_config.dart';

class ApiFailure implements Exception {
  const ApiFailure(this.message, {this.status, this.code, this.retryAfter});
  final String message;
  final int? status;
  final String? code;
  final Duration? retryAfter;
  bool get unauthorized => status == 401;
  bool get uncertain => status == null || status! >= 500;
}

abstract interface class SchoolApi {
  String get origin;
  Future<Map<String, dynamic>> request(
    String method,
    String path, {
    Map<String, dynamic>? body,
    String? token,
  });
  void close();
}

/// The destination is fixed at construction. Redirects never carry credentials.
class HttpSchoolApi implements SchoolApi {
  HttpSchoolApi(this.config, {HttpClient? client})
    : _client = client ?? HttpClient() {
    _client.connectionTimeout = config.timeout;
    _client.idleTimeout = const Duration(seconds: 15);
  }
  final ApiConfig config;
  final HttpClient _client;
  @override
  String get origin => config.origin;

  @override
  Future<Map<String, dynamic>> request(
    String method,
    String path, {
    Map<String, dynamic>? body,
    String? token,
  }) async {
    if (!path.startsWith('/api/') ||
        path.contains('?') ||
        path.contains('#') ||
        path.contains('..')) {
      throw const ApiFailure('Nieprawidłowe żądanie aplikacji.');
    }
    HttpClientRequest? outbound;
    try {
      return await (() async {
        outbound = await _client.openUrl(
          method,
          config.baseUrl.replace(path: path),
        );
        outbound!.followRedirects = false;
        outbound!.headers.set(HttpHeaders.acceptHeader, 'application/json');
        if (token != null) {
          outbound!.headers.set(
            HttpHeaders.authorizationHeader,
            'Bearer $token',
          );
        }
        if (body != null) {
          outbound!.headers.contentType = ContentType.json;
          outbound!.write(jsonEncode(body));
        }
        final response = await outbound!.close();
        final bytes = <int>[];
        await for (final chunk in response) {
          if (bytes.length + chunk.length > 1024 * 1024) {
            throw const ApiFailure('Odpowiedź serwera jest zbyt duża.');
          }
          bytes.addAll(chunk);
        }
        Map<String, dynamic> data = {};
        try {
          if (bytes.isNotEmpty) {
            final decoded = jsonDecode(utf8.decode(bytes));
            if (decoded is Map<String, dynamic>) data = decoded;
          }
        } on FormatException {
          if (response.statusCode < 400) {
            throw const ApiFailure('Serwer zwrócił nieprawidłową odpowiedź.');
          }
        }
        if (response.statusCode >= 200 && response.statusCode < 300) {
          return data;
        }
        final retry = _retryAfter(
          response.headers.value(HttpHeaders.retryAfterHeader),
        );
        throw ApiFailure(
          _message(response.statusCode, data['code'], retry),
          status: response.statusCode,
          code: data['code'] as String?,
          retryAfter: retry,
        );
      })().timeout(
        config.timeout,
        onTimeout: () {
          outbound?.abort();
          throw const ApiFailure(
            'Serwer nie odpowiedział na czas. Może się właśnie uruchamiać. Spróbuj ponownie; operacja nie zostanie wykonana podwójnie.',
          );
        },
      );
    } on ApiFailure {
      rethrow;
    } on SocketException catch (failure) {
      if (kDebugMode) {
        // Keep transport diagnosis useful without logging URLs, tokens or raw errors.
        debugPrint(
          'AlarmSystem API socket failure: errno=${failure.osError?.errorCode ?? 'unknown'}',
        );
      }
      throw const ApiFailure(
        'Brak połączenia z serwerem. Sprawdź internet i spróbuj ponownie.',
      );
    } on HandshakeException {
      throw const ApiFailure(
        'Nie można potwierdzić bezpiecznego połączenia z serwerem. Sprawdź datę telefonu.',
      );
    } on HttpException {
      throw const ApiFailure(
        'Połączenie z serwerem zostało przerwane. Spróbuj ponownie.',
      );
    } on FormatException {
      throw const ApiFailure('Serwer zwrócił nieprawidłowe dane.');
    }
  }

  static String _message(
    int status,
    Object? code,
    Duration? retry,
  ) => switch (status) {
    401 => 'Dostęp tej instalacji wygasł lub został wyłączony. Dołącz ponownie do szkoły.',
    403 => 'Nie masz uprawnień do tej operacji.',
    410 when code == 'PUSH_REGISTRATION_EXPIRED' => 'Upłynął czas potwierdzenia odbioru powiadomień. Aplikacja automatycznie ponowi połączenie.',
    404 || 410 => 'Nie znaleziono zaproszenia lub danych. Kod mógł wygasnąć.',
    409 when code == 'JOIN_ATTEMPT_REVOKED' => 'Poprzednie dołączenie zostało unieważnione. Zeskanuj aktualny kod szkoły i dołącz ponownie.',
    409 when code == 'JOIN_ATTEMPT_CONFLICT' =>
      'Poprzednia próba dołączenia ma inne dane. Zeskanuj ponownie kod szkoły.',
    409 when code == 'ALARM_ALREADY_ACTIVE' =>
      'W tej szkole trwa już alarm testowy. Odświeżono jego status.',
    409 when code == 'ALARM_EXPIRED' =>
      'Ten alarm już wygasł. Odświeżono jego status.',
    409 when code == 'PUSH_VERIFICATION_REQUIRED' => 'Trwa sprawdzanie odbioru powiadomień na tym telefonie. Poczekaj na automatyczne potwierdzenie.',
    409 when code == 'PUSH_REGISTRATION_CONFLICT' => 'Przypisanie odbiornika zmieniło się. Aplikacja automatycznie ponowi potwierdzenie odbioru.',
    409 =>
      code == 'PUSH_TOKEN_ALREADY_REGISTERED' ||
              code == 'PUSH_TOKEN_CONFLICT' ||
              code == 'PUSH_ENDPOINT_CONFLICT'
          ? 'Serwer wymaga aktualizacji obsługi ponownego przypisania powiadomień. Spróbuj ponownie po aktualizacji serwera.'
          : 'Dane zmieniły się lub operacja jest w konflikcie. Odśwież widok i spróbuj ponownie.',
    429 =>
      'Zbyt wiele prób. Spróbuj ponownie ${retry == null ? 'za chwilę' : 'za ${retry.inSeconds} s'}.',
    400 || 422 => 'Sprawdź kod i dane formularza. Serwer odrzucił żądanie.',
    503 when code == 'PUSH_NOT_CONFIGURED' => 'Serwer nie ma jeszcze skonfigurowanej wysyłki powiadomień. Spróbuj ponownie później.',
    >= 500 => 'Serwer jest chwilowo niedostępny. Spróbuj ponownie.',
    >= 300 && < 400 =>
      'Serwer próbuje przekierować żądanie. Sprawdź konfigurację aplikacji.',
    _ => 'Nie udało się wykonać operacji. Spróbuj ponownie.',
  };

  static Duration? _retryAfter(String? value) {
    if (value == null) return null;
    final seconds = int.tryParse(value);
    if (seconds != null && seconds >= 0) return Duration(seconds: seconds);
    try {
      final delay = HttpDate.parse(value).difference(DateTime.now().toUtc());
      return delay.isNegative ? Duration.zero : delay;
    } on FormatException {
      return null;
    }
  }

  @override
  void close() => _client.close(force: true);
}
