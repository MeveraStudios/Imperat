package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.exception.DuplicateCommandException;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

/** BUG-08: every label belongs to exactly one command, and removal releases all of them. */
class RegistrationLifecycleTest {

    @RootCommand({"sample", "sm", "SMP"})
    public static class Sample {
        @Execute
        public void run(TestCommandSource source) {
        }
    }

    @RootCommand({"other", "sm"})
    public static class Clashing {
        @Execute
        public void run(TestCommandSource source) {
        }
    }

    private TestImperat imperat;

    @BeforeEach
    void setUp() {
        imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(new Sample());
    }

    @ParameterizedTest
    @ValueSource(strings = {"sample", "sm", "smp", "SM", "plugin:sm"})
    void removingAnyLabelReleasesTheWholeRegistration(String label) {
        imperat.unregisterCommand(label);

        assertThat(imperat.getCommand("sample")).isNull();
        assertThat(imperat.getCommand("sm")).isNull();
        assertThat(imperat.getCommand("smp")).isNull();
        assertThat(imperat.getRegisteredCommands()).isEmpty();
        imperat.unregisterCommand(label);
    }

    @Test
    void aSecondCommandClaimingATakenLabelIsRejectedAndChangesNothing() {
        var original = imperat.getCommand("sample");

        assertThatThrownBy(() -> imperat.registerCommand(new Clashing()))
                .isInstanceOf(DuplicateCommandException.class)
                .hasMessageContaining("'sm'");

        assertThat(imperat.getCommand("sm")).isSameAs(original);
        assertThat(imperat.getCommand("other")).isNull();
    }

    @Test
    void registeringTheSameCommandAgainIsAllowed() {
        var command = imperat.getCommand("sample");

        imperat.registerSimpleCommand(command);

        assertThat(imperat.getCommand("sm")).isSameAs(command);
    }

    @Test
    void aReleasedLabelCanBeClaimedByAnotherCommand() {
        imperat.unregisterCommand("sample");

        imperat.registerCommand(new Clashing());

        assertThat(imperat.getCommand("sm")).isNotNull().isSameAs(imperat.getCommand("other"));
    }

    @Test
    void lookupDoesNotDependOnTheDefaultLocale() {
        var previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            imperat.unregisterCommand("sample");
            imperat.registerCommand(new Sample());

            assertThat(imperat.getCommand("SM")).isNotNull();
        } finally {
            Locale.setDefault(previous);
        }
    }
}
