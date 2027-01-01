package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.exception.InvalidCommandClassException;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.List;

/** A parameter type that nobody reads is named in the error, and matters only for the methods of a command. */
class UnknownParameterTypeTest {

    @ParameterizedTest
    @ValueSource(classes = {AnyObject.class, AnyComparable.class, Generic.class})
    void isNamed(Class<?> command) {
        assertThatThrownBy(() -> TestImperatConfig.builder().build().registerCommand(command))
                .isInstanceOf(InvalidCommandClassException.class)
                .hasMessageContaining("Unknown type: ")
                .hasMessageContaining("parameter 'value'");
    }

    @RootCommand("object")
    public static final class AnyObject {

        @Execute
        public void run(TestCommandSource source, Object value) {
        }
    }

    @RootCommand("comparable")
    public static final class AnyComparable {

        @Execute
        public void run(TestCommandSource source, Comparable<String> value) {
        }
    }

    @RootCommand("generic")
    public static final class Generic {

        @Execute
        public <T> void run(TestCommandSource source, T value) {
        }
    }

    @Test
    void aGenericHelperMethodIsNoPartOfTheCommand() {
        var imperat = TestImperatConfig.builder().build();
        var command = new Helped();
        imperat.registerCommand(command);

        imperat.execute(new TestCommandSource(System.out), "helped x");

        assertThat(command.seen).isEqualTo("x[x]");
    }

    @RootCommand("helped")
    public static final class Helped {

        String seen;

        @Execute
        public void run(TestCommandSource source, Character letter) {
            seen = describe(letter, List.of(letter), letter);
        }

        @SafeVarargs
        private <T, E extends Comparable<E>> String describe(T first, List<? extends T> all, E... more) {
            return first + all.toString();
        }
    }
}
