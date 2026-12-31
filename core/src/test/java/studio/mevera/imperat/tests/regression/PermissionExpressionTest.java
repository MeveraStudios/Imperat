package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.exception.InvalidCommandClassException;
import studio.mevera.imperat.permissions.CommandPermissionCondition;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

/** BUG-02: a malformed permission expression must be rejected, never turned into "always allowed". */
class PermissionExpressionTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "a||b", "a&&b", "a|", "|a", "a&", "&a", "a||", "!", "a|!", "()", "a|()", "a&( )",
            "(a", "a)", "(a|b", "a|b)", ")a(", "(a)(b)", "a(b)", "!(a|)", "((a)|b"
    })
    void rejectsMalformedExpressions(String expression) {
        assertThatThrownBy(() -> CommandPermissionCondition.fromText(expression))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(expression);
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "a; true", "b; false", "!b; true", "a|b; true", "a&b; false",
            "(a|b)&a; true", "!(a&b); true", " a | (b & c) ; true", "!!a; true", "((a)); true"
    })
    void keepsPrecedenceAndNegationForValidExpressions(String expression, boolean expected) {
        var source = new TestCommandSource(System.out).withPerm("a");
        assertThat(CommandPermissionCondition.fromText(expression).has(source, TestCommandSource::hasPermission))
                .isEqualTo(expected);
    }

    @RootCommand("broken")
    public static class BrokenPermission {
        @Execute
        @Permission("a|")
        public void run(TestCommandSource source) {
        }
    }

    @Test
    void anAnnotatedCommandWithAMalformedRuleIsNotRegistered() {
        var imperat = TestImperatConfig.builder().build();

        assertThatThrownBy(() -> imperat.registerCommand(BrokenPermission.class))
                .isInstanceOf(InvalidCommandClassException.class)
                .hasMessageContaining("'a|'")
                .hasCauseInstanceOf(IllegalArgumentException.class);

        assertThat(imperat.getCommand("broken")).isNull();
    }

    @Test
    void blankExpressionStaysUnrestricted() {
        var nobody = new TestCommandSource(System.out);
        assertThat(CommandPermissionCondition.fromText("  ").has(nobody, TestCommandSource::hasPermission)).isTrue();
    }
}
