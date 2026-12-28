package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.context.ExecutionResult;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

/** BUG-06: a value flag supplied without its value must fail, not bind {@code null}. */
class MissingFlagValueTest {

    private final List<String> handled = new ArrayList<>();
    private final List<String> messages = new ArrayList<>();
    private final TestCommandSource source = new TestCommandSource(System.out) {
        @Override
        public void sendMsg(String message) {
            messages.add(message);
        }
    };

    @RootCommand("options")
    public class Options {
        @Execute
        public void run(TestCommandSource s, String x, @Flag("mode") String mode, @Flag("n") Integer n,
                        @Switch("v") boolean v) {
            handled.add(x + "," + mode + "," + n + "," + v);
        }
    }

    private TestImperat imperat;

    @BeforeEach
    void setUp() {
        imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(new Options());
    }

    private ExecutionResult<TestCommandSource> run(String line) {
        return imperat.execute(source, line);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "options x -mode", "options -mode", "options x -mode -v", "options x -v -mode", "options x -mode -n 1"
    })
    void aDanglingValueFlagIsReportedAndTheHandlerIsNotCalled(String line) {
        var result = run(line);

        assertThat(result.hasFailed()).isTrue();
        assertThat(result.getError()).isInstanceOfSatisfying(ResponseException.class,
                error -> assertThat(error.getResponseKey()).isEqualTo(ResponseKey.MISSING_FLAG_INPUT));
        assertThat(messages).containsExactly("Please enter the value for flag(s) 'mode'");
        assertThat(handled).isEmpty();
    }

    @Test
    void anOmittedFlagIsStillOptional() {
        assertThat(run("options x").hasFailed()).isFalse();
        assertThat(handled).containsExactly("x,null,null,false");
    }

    @Test
    void anExplicitEmptyInlineValueDoesNotReportAMissingValue() {
        var result = run("options x -mode=");

        assertThat(result.getError() instanceof ResponseException).isFalse();
    }

    @Test
    void aNegativeNumberIsAValueNotAFlag() {
        assertThat(run("options x -n -5").hasFailed()).isFalse();
        assertThat(handled).containsExactly("x,null,-5,false");
    }
}
