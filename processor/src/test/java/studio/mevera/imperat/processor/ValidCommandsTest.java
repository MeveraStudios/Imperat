package studio.mevera.imperat.processor;

import static org.assertj.core.api.Assertions.assertThat;
import static studio.mevera.imperat.processor.CommandSources.file;
import static studio.mevera.imperat.processor.CommandSources.plain;
import static studio.mevera.imperat.processor.CommandSources.root;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.stream.Stream;

/** What looks like a mistake but is none. */
class ValidCommandsTest {

    static Stream<Arguments> validCommands() {
        return Stream.of(
                Arguments.of("static method", root("""
                        @Execute public static void run(TestCommandSource source) {}
                        """)),
                Arguments.of("overloaded subcommand", root("""
                        @SubCommand("give") public void one(TestCommandSource source) {}
                        @SubCommand("give") public void two(TestCommandSource source, int amount) {}
                        @SubCommand("give") public static class Give {
                            @Execute public void run(TestCommandSource source, int amount, String name) {}
                        }
                        """)),
                Arguments.of("arguments that may follow a greedy one", root("""
                        @Execute public void run(TestCommandSource source, @Greedy String text, @Switch("s") boolean silent,
                                @Flag({"a", "amount"}) Integer amount, @Context CommandContext<TestCommandSource> context) {}
                        """)),
                Arguments.of("greedy argument with a limit", root("""
                        @Execute public void run(TestCommandSource source, @Greedy(limit = 2) String text, int amount) {}
                        """)),
                Arguments.of("greedy number, which reads one word", root("""
                        @Execute public void run(TestCommandSource source, @Greedy int amount, String text) {}
                        """)),
                Arguments.of("greedy optional before an optional", root("""
                        @Execute public void run(TestCommandSource source, @Optional @Greedy String text, @Optional String more) {}
                        """)),
                Arguments.of("flags and injected values between arguments", root("""
                        @Execute public void run(TestCommandSource source, int first, @Flag("f") @Default("") Integer flag,
                                @Switch("s") Boolean silent, String second, @Default("yes") boolean last) {}
                        """)),
                Arguments.of("inherited argument behind an optional one", root("""
                        @Execute public void run(TestCommandSource source, String name) {}
                        @SubCommand(value = "give", attachTo = "<name>")
                        public void give(TestCommandSource source, @Default("1") int amount, @InheritedArg String name) {}
                        """)),
                Arguments.of("commands to confirm", root("""
                        @Confirm @SubCommand("one") public void one(TestCommandSource source) {}
                        @Confirm(Long.MAX_VALUE) @SubCommand("two") public void two(TestCommandSource source) {}
                        @Confirm(value = 1, unit = TimeUnit.NANOSECONDS, permission = "three")
                        @SubCommand("three") public void three(TestCommandSource source) {}
                        """)),
                Arguments.of("placeholders", root("""
                        @SubCommand({"%give%", "g"}) @Shortcut("%quick%")
                        public void give(TestCommandSource source, @Named("%item%") String item) {}
                        @RootCommand("%give%") public void one(TestCommandSource source) {}
                        @RootCommand("%other%") public void two(TestCommandSource source) {}
                        @PathwayCommand("give2 item") public void three(TestCommandSource source) {}
                        """)),
                Arguments.of("default values", root("""
                        @Execute public void run(TestCommandSource source, @Flag("a") @Default("-1") long a, @Flag("b") @Default("1e3") double b,
                                @Flag("c") @Default("TRUE") boolean c, @Flag("d") @Default("SECONDS") TimeUnit d, @Flag("e") @Default(" ") int e,
                                @Default("ten") String f, @Default("7") @Range(min = 1) java.util.Optional<Integer> g) {}
                        """)),
                Arguments.of("private helpers and global handlers", plain("""
                        @ExceptionHandler(IllegalStateException.class) void handle(IllegalStateException error) {}
                        private void help(@Named("a") String a, @Named("a") String b) {}
                        """)),
                Arguments.of("handlers", root("""
                        @Processor public void before(CommandContext<TestCommandSource> context) {}
                        @Processor public static void after(ExecutionContext<TestCommandSource> context) {}
                        @ExceptionHandler(IllegalStateException.class)
                        public void handle(IllegalStateException error, CommandContext<TestCommandSource> context) {}
                        @ExceptionHandler(RuntimeException.class)
                        public void handleAll(RuntimeException error, ExecutionContext<TestCommandSource> context) {}
                        """)),
                Arguments.of("classes that are skipped", root("""
                        @SubCommand("base item") public abstract static class Base {
                            @Execute void run() {}
                        }
                        public interface Contract {
                            @Execute void run();
                        }
                        public enum Kind { ONE; @Execute void run() {} }
                        """)),
                Arguments.of("external classes", file("""
                        @ExternalSubCommand({Others.Give.class, Others.Pathways.class, Others.Group.class})
                        @RootCommand("r") public class Commands {
                        }
                        class Others {
                            @SubCommand("give") public static class Give {}
                            public static class Pathways {
                                @PathwayCommand("other set <value>") public void set(TestCommandSource source, String value) {}
                            }
                            public static class Group {
                                @RootCommand("nested") public static class Nested {}
                            }
                        }
                        """)),
                Arguments.of("roots that are registered one by one", plain("""
                        public static class One {
                            @RootCommand("one") public static class Root {}
                        }
                        @RootCommand({"two", "TWO", "second"}) public static class Two {}
                        """)),
                Arguments.of("pathways", plain("""
                        @PathwayCommand({"set-home|sh to <home> [flag]", "sethome -f <home>"})
                        public void set(TestCommandSource source, @Named("home") String name, @Optional String flag, @Flag("f") Integer f) {}
                        """)),
                Arguments.of("pathway whose syntax has another order than the method, where @Execute is ignored", plain("""
                        @Execute @PathwayCommand("home <name> [world]")
                        public void home(TestCommandSource source, @Optional String world, String name) {}
                        @Execute @PathwayCommand("say <times> <text>")
                        public void say(TestCommandSource source, @Greedy String text, int times) {}
                        """)),
                Arguments.of("pathway in a command whose syntax has another order than the method", root("""
                        @PathwayCommand("home <name> [world]")
                        public void home(TestCommandSource source, @Optional String world, String name) {}
                        """)),
                Arguments.of("helper classes that are no part of the command", root("""
                        public static class Helper {
                            @Dependency private final Runnable task = null;
                            @ExplicitReturnResolver(Resolver.class) void nothing() {}
                            void help(@Flag({}) String flag) {}
                            public static class Inner { @Dependency private final Runnable task = null; }
                            public abstract static class Resolver
                                    implements studio.mevera.imperat.command.returns.ReturnResolver<TestCommandSource, String> {}
                        }
                        """)),
                Arguments.of("named flags", root("""
                        @Execute public void run(TestCommandSource source, @Named("amount") @Flag({"a", "amount"}) Integer amount,
                                @Named("silent") @Switch({}) boolean silent, @Named("x") @Flag("x") String x) {}
                        """)),
                Arguments.of("default provider with a private constructor", file("""
                        @RootCommand("r") public class Commands {
                            @Execute public void run(TestCommandSource source, @DefaultProvider(Provider.class) String value) {}
                        }
                        class Provider implements DefaultValueProvider {
                            private Provider() {}
                            public <S extends CommandSource> String provide(ExecutionContext<S> context, Argument<S> argument) { return ""; }
                        }
                        """))
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("validCommands")
    void saysNothing(String name, String source) {
        assertThat(Compilation.of(source).problems()).isEmpty();

        TestImperat imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(Compilation.withoutProcessor(source).create("Commands"));
    }

    /** Types are registered at runtime. */
    @Test
    void doesNotJudgeUnknownTypes() {
        assertThat(Compilation.of(root("""
                @Execute public void run(Thread source, @Range(min = 1) StringBuilder text, @Default("main") Runnable runnable) {}
                """)).problems()).isEmpty();
    }

    /** The same name in classes that are only grouped, like in a test, which registers one of them at a time. */
    @Test
    void doesNotCompareRootsOfAGroup() {
        assertThat(Compilation.of(plain("""
                @RootCommand("same") public static class One {}
                @RootCommand("same") public static class Two {}
                """)).problems()).isEmpty();
    }
}
