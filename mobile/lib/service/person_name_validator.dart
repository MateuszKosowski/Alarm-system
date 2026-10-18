import 'package:unorm_dart/unorm_dart.dart' as unorm;

/// Mirrors the backend's Unicode name rules for immediate form feedback.
/// A future server connection must still validate all submitted values.
final class PersonNameValidator {
  static final _spaces = RegExp(r'\p{Zs}+', unicode: true);
  static final _outerSpaces = RegExp(r'^ +| +$');
  static final _controls = RegExp(r'[\u0000-\u001F\u007F-\u009F\u2028\u2029]');
  static final _name = RegExp(
    r"^\p{L}[\p{L}\p{M}]*(?:[ '\u2019-]\p{L}[\p{L}\p{M}]*)*$",
    unicode: true,
  );

  static String normalize(String value) =>
      unorm.nfc(value).replaceAll(_spaces, ' ').replaceAll(_outerSpaces, '');

  static String? validate(String? value) {
    if (value == null || value.isEmpty) {
      return 'Uzupełnij to pole.';
    }
    if (_controls.hasMatch(value)) {
      return 'Wpisz dane w jednym wierszu, bez znaków sterujących.';
    }
    final normalized = normalize(value);
    if (normalized.isEmpty) {
      return 'Uzupełnij to pole.';
    }
    if (normalized.runes.length > 100) {
      return 'To pole może zawierać maksymalnie 100 znaków.';
    }
    if (!_name.hasMatch(normalized)) {
      return 'Użyj liter; człony możesz oddzielić spacją, myślnikiem lub apostrofem.';
    }
    return null;
  }
}
