package pl.schoolalarm.backend.service;

import java.text.Normalizer;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

@Service
public class PersonNameValidator {

    private static final int MAX_LENGTH = 100;
    private static final Pattern NAME = Pattern.compile("\\p{L}[\\p{L}\\p{M}]*(?:[ '\u2019-]\\p{L}[\\p{L}\\p{M}]*)*");
    private static final Pattern SPACES = Pattern.compile("\\p{Zs}+");

    public String normalize(String value) {
        if (value == null || value.codePoints().anyMatch(PersonNameValidator::isControl)) {
            throw new InvalidTeacherDetailsException();
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFC);
        normalized = SPACES.matcher(normalized).replaceAll(" ").strip();
        if (normalized.isEmpty() || normalized.codePointCount(0, normalized.length()) > MAX_LENGTH
                || !NAME.matcher(normalized).matches()) {
            throw new InvalidTeacherDetailsException();
        }
        return normalized;
    }

    private static boolean isControl(int codePoint) {
        int type = Character.getType(codePoint);
        return Character.isISOControl(codePoint)
                || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR;
    }
}
