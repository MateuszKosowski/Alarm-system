package pl.schoolalarm.backend.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PersonNameValidatorTest {

    private final PersonNameValidator validator = new PersonNameValidator();

    @Test
    void normalizesComposedUnicodeAndCollapsesUnicodeSpaces() {
        assertThat(validator.normalize("  Z\u0307aneta\u00a0\u2002 Maria  ")).isEqualTo("Żaneta Maria");
        assertThat(validator.normalize("  Anna Maria  ")).isEqualTo("Anna Maria");
    }

    @Test
    void acceptsSingleLettersInternationalNamesAndCommonSurnameSeparators() {
        for (String name : new String[]{"Q", "李", "Łukasz", "Kowalska-Nowak", "O'Connor", "D’Ávila", "Jean Luc"}) {
            assertThat(validator.normalize(name)).isEqualTo(name);
        }
    }

    @Test
    void rejectsControlsIncludingAtTheEdgesAndInvisibleDirectionChanges() {
        for (String name : new String[]{"\tJan", "Jan\n", "Jan\u0000", "Jan\u2028Maria", "Jan\u2029Maria",
                "Jan\u202e", "Jan\u200b", "\u0301"}) {
            assertThatThrownBy(() -> validator.normalize(name)).isInstanceOf(InvalidTeacherDetailsException.class);
        }
    }

    @Test
    void rejectsMissingNamesMarkupDigitsAndBrokenSeparators() {
        for (String name : new String[]{null, "", " \u00a0 ", "Jan2", "<script>Jan</script>", "Jan😀",
                "-Jan", "Jan-", "Jan--Maria", "O''Connor"}) {
            assertThatThrownBy(() -> validator.normalize(name)).isInstanceOf(InvalidTeacherDetailsException.class);
        }
    }

    @Test
    void enforcesTheLengthOfTheNormalizedNameInUnicodeCodePoints() {
        assertThat(validator.normalize("A".repeat(100))).hasSize(100);
        assertThatThrownBy(() -> validator.normalize("A".repeat(101)))
                .isInstanceOf(InvalidTeacherDetailsException.class);
        String supplementaryLetter = "\uD801\uDC00";
        assertThat(validator.normalize(supplementaryLetter.repeat(100))).isEqualTo(supplementaryLetter.repeat(100));
        assertThatThrownBy(() -> validator.normalize(supplementaryLetter.repeat(101)))
                .isInstanceOf(InvalidTeacherDetailsException.class);
    }
}
