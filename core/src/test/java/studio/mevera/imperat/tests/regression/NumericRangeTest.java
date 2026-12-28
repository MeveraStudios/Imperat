package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Range;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

/** BUG-09: a maximum-only range must not impose a positive minimum. */
class NumericRangeTest {

    @RootCommand("decimal")
    public static class Decimal {
        @Execute
        public void run(TestCommandSource source, @Range(max = 10) double x) {
        }
    }

    @RootCommand("whole")
    public static class Whole {
        @Execute
        public void run(TestCommandSource source, @Range(max = 10) int x) {
        }
    }

    @RootCommand("negative")
    public static class NegativeMaximum {
        @Execute
        public void run(TestCommandSource source, @Range(max = -5) int x) {
        }
    }

    @RootCommand("positive")
    public static class PositiveMinimum {
        @Execute
        public void run(TestCommandSource source, @Range(min = 1) double x) {
        }
    }

    @ParameterizedTest
    @CsvSource({
            "decimal -1000000, true", "decimal -1, true", "decimal 0, true", "decimal 1, true", "decimal 10, true",
            "decimal 11, false",
            "whole -1, true", "whole 0, true", "whole 10, true", "whole 11, false",
            "negative -6, true", "negative -5, true", "negative -4, false", "negative 0, false",
            "positive 0, false", "positive 0.5, false", "positive 1, true"
    })
    void enforcesOnlyTheDeclaredBounds(String line, boolean accepted) {
        var imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(new Decimal());
        imperat.registerCommand(new Whole());
        imperat.registerCommand(new NegativeMaximum());
        imperat.registerCommand(new PositiveMinimum());

        var result = imperat.execute(new TestCommandSource(System.out), line);

        assertThat(!result.hasFailed()).isEqualTo(accepted);
    }
}
