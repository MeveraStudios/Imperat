package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.SuggestionProvider;
import studio.mevera.imperat.annotations.types.Switch;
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

    /** Arguments of what the sender may not run say something about it as well. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            warp secret        | secret
            warp secret a      | secret
            warp deep inner    | deep
            warp deep inner    | inner
            warp deep inner    | deep;inner
            warp method        | method
            warp maybe         | maybe
            warp flagged       | flagged
            warp limit         | limit
            guarded            | guarded
            guarded open       | guarded
            """)
    void argumentsOfADeniedCommandAreNotOffered(String typed, String missing) {
        imperat.registerCommands(new Warp(), new Guarded());
        var denied = new TestCommandSource(System.out);
        var allowed = new TestCommandSource(System.out);
        List<String> missingOnes = List.of(missing.split(";"));
        for (String permission : List.of("secret", "deep", "inner", "method", "maybe", "flagged", "limit", "guarded")) {
            allowed.withPerm(permission);
            if (!missingOnes.contains(permission)) {
                denied.withPerm(permission);
            }
        }

        assertThat(complete(denied, typed + " ")).isEmpty();
        assertThat(complete(allowed, typed + " ")).isNotEmpty();
    }

    @Test
    void anOverloadThatIsPermittedKeepsItsArguments() {
        imperat.registerCommand(new Overloads());

        assertThat(complete(new TestCommandSource(System.out), "overloads ")).containsExactly("free1");
        assertThat(complete(new TestCommandSource(System.out), "overloads free1 ")).isEmpty();
        assertThat(complete(new TestCommandSource(System.out).withPerm("long"), "overloads free1 ")).containsExactly("long1");
    }

    @RootCommand("overloads")
    public static class Overloads {

        @Execute
        public void brief(TestCommandSource source, @Suggest("free1") String name) {
        }

        @Execute
        @Permission("long")
        public void full(TestCommandSource source, @Suggest("free1") String name, @Suggest("long1") String more) {
        }
    }

    @RootCommand("guarded")
    @Permission("guarded")
    public static class Guarded {

        @Execute
        public void run(TestCommandSource source, @Optional @Suggest("own") String name) {
        }

        @SubCommand("open")
        public void open(TestCommandSource source, @Suggest("open1") String name) {
        }
    }

    @RootCommand("warp")
    public static class Warp {

        @Execute
        public void run(TestCommandSource source) {
        }

        @SubCommand("method")
        @Permission("method")
        public void method(TestCommandSource source, @Suggest("m1") String name) {
        }

        @SubCommand("maybe")
        @Permission("maybe")
        public void maybe(TestCommandSource source, @Optional @Suggest("o1") String name) {
        }

        @SubCommand("flagged")
        @Permission("flagged")
        public void flagged(TestCommandSource source, @Switch("quiet") boolean quiet) {
        }

        @SubCommand("limit")
        public void limit(TestCommandSource source, @Permission("limit") @Suggest("l1") String name) {
        }

        @SubCommand("secret")
        @Permission("secret")
        public static class Secret {

            @Execute
            public void run(TestCommandSource source, @Suggest({"a", "b"}) String name, @Optional @Suggest("c") String more) {
            }
        }

        @SubCommand("deep")
        @Permission("deep")
        public static class Deep {

            @SubCommand("inner")
            @Permission("inner")
            public static class Inner {

                @Execute
                public void run(TestCommandSource source, @Optional @Suggest("d") String name) {
                }
            }
        }
    }
}
