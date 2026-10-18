/// An opaque invitation code. The code itself contains no school or role data.
final class JoinCode {
  const JoinCode._(this.value);

  factory JoinCode.parse(String raw) {
    final value = raw.trim();
    if (!_format.hasMatch(value)) {
      throw const FormatException(
        'Kod musi zawierać 43 znaki: litery, cyfry, myślnik lub podkreślenie.',
      );
    }
    return JoinCode._(value);
  }

  static final RegExp _format = RegExp(r'^[A-Za-z0-9_-]{43}$');

  final String value;
}
