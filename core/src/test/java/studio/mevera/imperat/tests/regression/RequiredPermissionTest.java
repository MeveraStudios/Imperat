package studio.mevera.imperat.tests.regression;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import studio.mevera.imperat.permissions.CommandPermissionCondition;

/** Platforms check this single name before Imperat does, so it must never be stricter. */
class RequiredPermissionTest {

    @ParameterizedTest
    @CsvSource({
            "a, a",
            "a&b, a",
            "!a&b, b",
            "(a|b)&c, c",
            "(a&b)|(a&c), a",
            "a|b, ",
            "!a, ",
            "(a|b)&!c, ",
    })
    void namesOnlyWhatEveryAllowedSourceHolds(String expression, String expected) {
        assertEquals(expected, CommandPermissionCondition.fromText(expression).requiredPermission().orElse(null));
    }
}
