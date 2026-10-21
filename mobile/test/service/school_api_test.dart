import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/config/api_config.dart';
import 'package:mobile/service/school_api.dart';

void main() {
  for (final entry in [
    (409, 'PUSH_VERIFICATION_REQUIRED', 'sprawdzanie odbioru'),
    (410, 'PUSH_REGISTRATION_EXPIRED', 'automatycznie ponowi'),
    (409, 'PUSH_REGISTRATION_CONFLICT', 'automatycznie ponowi'),
    (409, 'PUSH_TOKEN_ALREADY_REGISTERED', 'aktualizacji'),
    (503, 'PUSH_NOT_CONFIGURED', 'skonfigurowanej wysyłki'),
  ]) {
    test(
      'push ${entry.$2} has an automatic recovery message without the removed admin tool',
      () async {
        final api = HttpSchoolApi(
          ApiConfig(baseUrl: Uri.parse('https://school.example')),
          client: _Client(_Response(entry.$1, {}, {'code': entry.$2})),
        );
        addTearDown(api.close);
        await expectLater(
          api.request('PUT', '/api/devices/me/push-endpoint', body: {}),
          throwsA(
            isA<ApiFailure>()
                .having(
                  (failure) => failure.message,
                  'actionable message',
                  contains(entry.$3),
                )
                .having(
                  (failure) => failure.message,
                  'removed tool',
                  isNot(contains('administrator')),
                ),
          ),
        );
      },
    );
  }

  test(
    'production origin rejects http, credentials, paths and query strings',
    () {
      for (final value in [
        'http://school.example',
        'https://user:secret@school.example',
        'https://school.example/api',
        'https://school.example?key=secret',
      ]) {
        expect(
          () => ApiConfig(baseUrl: Uri.parse(value)),
          throwsFormatException,
        );
      }
      expect(
        ApiConfig(baseUrl: Uri.parse('https://school.example/')).origin,
        'https://school.example',
      );
    },
  );
  test('request uses only configured origin and never follows authenticated redirects', () async {
    final client = _Client(
      _Response(
        302,
        {'Location': 'https://other.example'},
        {'error': 'ignored'},
      ),
    );
    final api = HttpSchoolApi(
      ApiConfig(baseUrl: Uri.parse('https://school.example')),
      client: client,
    );
    addTearDown(api.close);
    await expectLater(
      api.request('GET', '/api/devices/me', token: 'private-token'),
      throwsA(isA<ApiFailure>().having((value) => value.status, 'status', 302)),
    );
    expect(client.uri.toString(), 'https://school.example/api/devices/me');
    expect(client.request.followRedirects, isFalse);
    expect(
      client.request.headers.values['Authorization'.toLowerCase()],
      'Bearer private-token',
    );
    await expectLater(
      api.request(
        'GET',
        'https://other.example/api/test',
        token: 'private-token',
      ),
      throwsA(isA<ApiFailure>()),
    );
    expect(client.opens, 1);
  });
  test(
    'rate limiting exposes Retry-After while masking server diagnostics',
    () async {
      final client = _Client(
        _Response(
          429,
          {'Retry-After': '12'},
          {'code': 'RATE_LIMITED', 'message': 'sensitive diagnostic'},
        ),
      );
      final api = HttpSchoolApi(
        ApiConfig(baseUrl: Uri.parse('https://school.example')),
        client: client,
      );
      addTearDown(api.close);
      await expectLater(
        api.request('POST', '/api/devices/join', body: {'code': 'invitation'}),
        throwsA(
          isA<ApiFailure>()
              .having(
                (value) => value.retryAfter,
                'retryAfter',
                const Duration(seconds: 12),
              )
              .having(
                (value) => value.message,
                'message',
                isNot(contains('sensitive diagnostic')),
              ),
        ),
      );
    },
  );
  test('a timeout aborts the underlying request', () async {
    final client = _Client(_Response(200, {}, {}))
      ..request.delayed = Completer<HttpClientResponse>().future;
    final api = HttpSchoolApi(
      ApiConfig(
        baseUrl: Uri.parse('https://school.example'),
        timeout: const Duration(milliseconds: 30),
      ),
      client: client,
    );
    addTearDown(api.close);
    await expectLater(
      api.request('GET', '/api/devices/me'),
      throwsA(isA<ApiFailure>()),
    );
    expect(client.request.aborted, isTrue);
  });
}

class _Client implements HttpClient {
  _Client(_Response response) : request = _Request(response);
  final _Request request;
  Uri? uri;
  int opens = 0;
  @override
  Duration? connectionTimeout;
  @override
  Duration idleTimeout = Duration.zero;
  @override
  Future<HttpClientRequest> openUrl(String method, Uri url) async {
    opens++;
    uri = url;
    return request;
  }

  @override
  void close({bool force = false}) {}
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Headers implements HttpHeaders {
  final values = <String, String>{};
  @override
  ContentType? contentType;
  @override
  void set(String name, Object value, {bool preserveHeaderCase = false}) {
    values[name.toLowerCase()] = value.toString();
  }

  @override
  String? value(String name) => values[name.toLowerCase()];
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Request implements HttpClientRequest {
  _Request(this.response);
  final _Response response;
  bool aborted = false;
  Future<HttpClientResponse>? delayed;
  @override
  final _Headers headers = _Headers();
  @override
  bool followRedirects = true;
  @override
  void write(Object? object) {}
  @override
  Future<HttpClientResponse> close() async =>
      await (delayed ?? Future.value(response));
  @override
  void abort([Object? exception, StackTrace? stackTrace]) {
    aborted = true;
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Response extends Stream<List<int>> implements HttpClientResponse {
  _Response(this.statusCode, Map<String, String> values, this.body) {
    values.forEach(headers.set);
  }
  final Map<String, dynamic> body;
  @override
  final int statusCode;
  @override
  final _Headers headers = _Headers();
  @override
  StreamSubscription<List<int>> listen(
    void Function(List<int>)? onData, {
    Function? onError,
    void Function()? onDone,
    bool? cancelOnError,
  }) => Stream.value(utf8.encode(jsonEncode(body))).listen(
    onData,
    onError: onError,
    onDone: onDone,
    cancelOnError: cancelOnError,
  );
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}
