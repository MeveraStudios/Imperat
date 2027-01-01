package studio.mevera.imperat.tests.arguments;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.command.arguments.validator.ConstrainedValueValidator;
import studio.mevera.imperat.tests.TestCommandSource;

/** Platforms that show the values of {@code @Values} ahead of the input read them from the validator. */
class ConstrainedValueValidatorTest {

    private static ConstrainedValueValidator<TestCommandSource> validator(boolean caseSensitive) {
        return new ConstrainedValueValidator<>(new LinkedHashSet<>(List.of("Hard", "Easy")), caseSensitive);
    }

    @Test
    void itTellsTheValuesInTheOrderTheyWereDeclared() {
        assertThat(validator(true).getAllowedValues()).containsExactly("Hard", "Easy");
        assertThat(validator(true).getAllowedValues()).isUnmodifiable();
    }

    @Test
    void itTellsWhichInputItAllows() {
        assertThat(validator(true).allows("Easy")).isTrue();
        assertThat(validator(true).allows("easy")).isFalse();
        assertThat(validator(false).allows("easy")).isTrue();
        assertThat(validator(false).allows("medium")).isFalse();
    }
}
