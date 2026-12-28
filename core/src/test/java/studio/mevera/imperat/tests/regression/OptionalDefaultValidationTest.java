package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Validators;
import studio.mevera.imperat.annotations.types.Values;
import studio.mevera.imperat.command.arguments.validator.ArgValidator;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.ParsedArgument;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;
import studio.mevera.imperat.util.priority.Priority;

/** Validators apply to what the user typed, not to the value of an omitted optional argument. */
class OptionalDefaultValidationTest {

    private static final List<String> SEEN = new ArrayList<>();
    private static final List<String> HANDLED = new ArrayList<>();

    public static final class Recording implements ArgValidator<TestCommandSource> {
        @Override
        public void validate(CommandContext<TestCommandSource> context, ParsedArgument<TestCommandSource> argument) {
            SEEN.add(argument.getArgumentRawInput());
        }

        @Override
        public @NotNull Priority getPriority() {
            return Priority.NORMAL;
        }
    }

    @RootCommand("first")
    public static class First {
        @Execute
        public void run(TestCommandSource source,
                        @Values({"one", "two"}) @Default("other") String mode) {
            HANDLED.add(mode);
        }
    }

    @RootCommand("mode")
    public static class WithDefault {
        @Execute
        public void run(TestCommandSource source, String name,
                        @Values({"one", "two"}) @Default("other") String mode) {
            HANDLED.add(name + "," + mode);
        }
    }

    @RootCommand("extra")
    public static class NoDefault {
        @Execute
        public void run(TestCommandSource source, String name,
                        @Optional @Values({"a", "b"}) String extra) {
            HANDLED.add(name + "," + extra);
        }
    }

    @RootCommand("tag")
    public static class Validated {
        @Execute
        public void run(TestCommandSource source, String name,
                        @Validators(Recording.class) @Default("quiet") String tag) {
            HANDLED.add(name + "," + tag);
        }
    }

    private TestImperat imperat;

    @BeforeEach
    void setUp() {
        SEEN.clear();
        HANDLED.clear();
        imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(new First());
        imperat.registerCommand(new WithDefault());
        imperat.registerCommand(new NoDefault());
        imperat.registerCommand(new Validated());
    }

    private boolean run(String line) {
        return !imperat.execute(imperat.createDummySender(), line).hasFailed();
    }

    @Test
    void anOmittedArgumentTakesItsDefaultEvenOutsideTheValues() {
        assertThat(run("first")).isTrue();
        assertThat(HANDLED).containsExactly("other");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"mode alex|alex,other", "extra alex|alex,null", "tag alex|alex,quiet"})
    void omittedArgumentsAfterARequiredOneAreNotValidated(String line, String handled) {
        assertThat(run(line)).isTrue();
        assertThat(HANDLED).containsExactly(handled);
        assertThat(SEEN).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"first nope", "mode alex nope", "extra alex nope"})
    void suppliedValuesAreStillValidated(String line) {
        assertThat(run(line)).isFalse();
        assertThat(HANDLED).isEmpty();
    }

    @Test
    void suppliedValuesReachValidators() {
        assertThat(run("tag alex loud")).isTrue();
        assertThat(SEEN).containsExactly("loud");
    }
}
