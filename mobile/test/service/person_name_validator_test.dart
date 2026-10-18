import 'package:flutter_test/flutter_test.dart';
import 'package:mobile/service/person_name_validator.dart';

void main() {
  group('PersonNameValidator', () {
    test('accepts international names with the supported separators', () {
      for (final name in [
        'Łukasz',
        'Żółć',
        'Anna Maria',
        'Kowalska-Nowak',
        "O'Connor",
        'O’Connor',
        '李',
        'Марія',
        'محمد',
        '𐐀',
      ]) {
        expect(PersonNameValidator.validate(name), isNull, reason: name);
      }
    });

    test('normalizes NFC and Unicode space separators', () {
      expect(
        PersonNameValidator.normalize('  Jose\u0301\u00a0\u2003Maria  '),
        'José Maria',
      );
      expect(PersonNameValidator.validate(' Jose\u0301\u00a0Maria '), isNull);
    });

    test('rejects malformed names and non-letter input', () {
      for (final name in [
        '',
        '   ',
        'Anna1',
        '<Anna>',
        'Anna_Nowak',
        'Anna/Nowak',
        '-Anna',
        'Anna-',
        'Anna--Maria',
        'Anna -Maria',
        'A🙂',
        '\u0301Anna',
        '\ufeffAnna',
      ]) {
        expect(PersonNameValidator.validate(name), isNotNull, reason: name);
      }
      expect(PersonNameValidator.validate(null), isNotNull);
    });

    test('rejects controls even at the outer edges', () {
      for (final codePoint in [0, 9, 10, 13, 31, 127, 133, 159, 8232, 8233]) {
        final control = String.fromCharCode(codePoint);
        expect(PersonNameValidator.validate('${control}Anna'), isNotNull);
        expect(PersonNameValidator.validate('Anna${control}Maria'), isNotNull);
        expect(PersonNameValidator.validate('Anna$control'), isNotNull);
      }
    });

    test(
      'limits Unicode code points after normalization, not UTF-16 units',
      () {
        expect(PersonNameValidator.validate('𐐀' * 100), isNull);
        expect(PersonNameValidator.validate('𐐀' * 101), isNotNull);
        expect(PersonNameValidator.validate('e\u0301' * 100), isNull);
        expect(PersonNameValidator.validate('e\u0301' * 101), isNotNull);
      },
    );
  });
}
