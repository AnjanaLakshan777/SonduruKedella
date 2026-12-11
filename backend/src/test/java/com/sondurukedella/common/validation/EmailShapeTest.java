package com.sondurukedella.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.Random;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EmailShapeTest {

    // the regexes EmailShape replaced; it has to give exactly the same answers.
    // Only ever fed strings of 8 chars or less here, so the backtracking doesn't matter.
    private static final Pattern ONE_AT = Pattern.compile("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"); // NOSONAR test oracle, short input only
    private static final Pattern ANY_AT = Pattern.compile("\\S+@\\S+\\.\\S+"); // NOSONAR test oracle, short input only

    @ParameterizedTest
    @ValueSource(strings = {"dilani.j@gmail.com", "admin@rajaratatrust.lk", "a@b.c", "a@.b.c", "a@b..c"})
    void normalAddressesPass(String email) {
        assertThat(EmailShape.withOneAtSign(email)).isTrue();
        assertThat(EmailShape.withAnyAtSigns(email)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "x", "@gmail.com", "name@host", "name@.lk", "name@host.", "two words@gmail.com", "a@b.c\t"})
    void brokenAddressesFail(String email) {
        assertThat(EmailShape.withOneAtSign(email)).isFalse();
        assertThat(EmailShape.withAnyAtSigns(email)).isFalse();
    }

    @Test
    void onlyTheLooseCheckAllowsASecondAtSign() {
        assertThat(EmailShape.withOneAtSign("a@b@c.lk")).isFalse();
        assertThat(EmailShape.withAnyAtSigns("a@b@c.lk")).isTrue();
        assertThat(EmailShape.withAnyAtSigns("@a@b.lk")).isTrue();
    }

    // random short strings from the characters that matter, compared with the old regexes
    @Test
    void givesTheSameAnswerAsTheOldRegexes() {
        Random random = new Random(42);
        char[] alphabet = {'a', 'b', '@', '.', ' ', '\t', 'é', ' '};
        for (int n = 0; n < 200_000; n++) {
            StringBuilder s = new StringBuilder();
            int length = random.nextInt(9);
            for (int i = 0; i < length; i++) {
                s.append(alphabet[random.nextInt(alphabet.length)]);
            }
            String value = s.toString();
            assertThat(EmailShape.withOneAtSign(value)).as("one @: [%s]", value).isEqualTo(ONE_AT.matcher(value).matches());
            assertThat(EmailShape.withAnyAtSigns(value)).as("any @: [%s]", value).isEqualTo(ANY_AT.matcher(value).matches());
        }
    }

    @Test
    void longInputIsStillQuick() {
        String nasty = "a@" + "b".repeat(200_000) + "@";
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> {
            assertThat(EmailShape.withOneAtSign(nasty)).isFalse();
            assertThat(EmailShape.withAnyAtSigns(nasty)).isFalse();
        });
    }
}
