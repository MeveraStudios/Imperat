package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Validators;
import studio.mevera.imperat.annotations.types.Values;
import studio.mevera.imperat.command.arguments.validator.ArgValidator;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.ParsedArgument;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

/** BUG-05: validators declared on a value flag must apply to the supplied value. */
class FlagValidationTest {

    private static final List<String> SEEN = new ArrayList<>();
    private static final List<String> HANDLED = new ArrayList<>();

    public static final class Recording implements ArgValidator<TestCommandSource> {
        @Override
        public void validate(CommandContext<TestCommandSource> context, ParsedArgument<TestCommandSource> argument) {
            SEEN.add(argument.getArgumentRawInput());
        }

        @Override
        public @NotNull studio.mevera.imperat.util.priority.Priority getPriority() {
            return studio.mevera.imperat.util.priority.Priority.NORMAL;
        }
    }

    @RootCommand("options")
    public static class Options {
        @Execute
        public void run(TestCommandSource source, String x,
                        @Flag("mode") @Values({"one", "two"}) String mode,
                        @Flag("tag") @Validators(Recording.class) String tag) {
            HANDLED.add(mode + "," + tag);
        }
    }

    @RootCommand("defaults")
    public static class Defaults {
        @Execute
        public void run(TestCommandSource source,
                        @Flag("mode") @Values({"one", "two"}) @Default("two") String mode,
                        @Flag("blank") @Values({"one"}) @Default("") String blank) {
            HANDLED.add(mode + "," + blank);
        }
    }

    private TestImperat imperat;

    @BeforeEach
    void setUp() {
        SEEN.clear();
        HANDLED.clear();
        imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(new Options());
        imperat.registerCommand(new Defaults());
    }

    private boolean run(String line) {
        return !imperat.execute(new TestCommandSource(System.out), line).hasFailed();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "options x -mode invalid", "options x -mode=invalid", "options -mode invalid x", "options -mode=invalid x"
    })
    void aValueOutsideTheAllowedListNeverReachesTheHandler(String line) {
        assertThat(run(line)).isFalse();
        assertThat(HANDLED).isEmpty();
    }

    @Test
    void anAllowedValueIsAccepted() {
        assertThat(run("options x -mode one")).isTrue();
        assertThat(HANDLED).containsExactly("one,null");
    }

    @ParameterizedTest
    @ValueSource(strings = {"options x -tag a", "options x -tag=a", "options -tag a x"})
    void aCustomValidatorRunsExactlyOnce(String line) {
        assertThat(run(line)).isTrue();
        assertThat(SEEN).containsExactly("a");
    }

    @Test
    void anOmittedFlagIsNotValidated() {
        assertThat(run("options x")).isTrue();
        assertThat(SEEN).isEmpty();
    }

    @Test
    void declaredDefaultsAreNotValidated() {
        assertThat(run("defaults")).isTrue();
        assertThat(HANDLED).containsExactly("two,null");
    }
}
