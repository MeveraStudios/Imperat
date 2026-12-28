package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

/** BUG-07: flag-value providers must not run for a sender who may not use the flag. */
class SuggestionAuthorizationTest {

    private static final AtomicInteger CALLS = new AtomicInteger();

    public static final class Counting implements studio.mevera.imperat.providers.SuggestionProvider<TestCommandSource> {
        @Override
        public List<String> provide(SuggestionContext<TestCommandSource> context, Argument<TestCommandSource> argument) {
            CALLS.incrementAndGet();
            return List.of("private1", "private2");
        }
    }

    @RootCommand("visible")
    public static class Visible {
        @Execute
        public void run(TestCommandSource source, String x,
                        @Flag({"detail", "d"}) @Permission("detail") @SuggestionProvider(Counting.class) String detail) {
        }
    }

    private TestImperat imperat;

    @BeforeEach
    void setUp() {
        CALLS.set(0);
        imperat = TestImperatConfig.builder().permissionChecker(TestCommandSource::hasPermission).build();
        imperat.registerCommand(new Visible());
    }

    private List<String> complete(TestCommandSource source, String line) {
        return imperat.autoComplete(source, line).join();
    }

    @ParameterizedTest
    @ValueSource(strings = {"visible x -detail ", "visible x -d ", "visible x -detail=", "visible x -d=pri"})
    void aDeniedSenderGetsNothingAndTheProviderNeverRuns(String line) {
        assertThat(complete(new TestCommandSource(System.out), line)).doesNotContain("private1", "-detail=private1", "-d=private1");
        assertThat(CALLS).hasValue(0);
    }

    @Test
    void aPermittedSenderStillGetsValues() {
        var permitted = new TestCommandSource(System.out).withPerm("detail");

        assertThat(complete(permitted, "visible x -detail ")).containsExactly("private1", "private2");
        assertThat(complete(permitted, "visible x -d=")).containsExactly("-d=private1", "-d=private2");
    }
}
