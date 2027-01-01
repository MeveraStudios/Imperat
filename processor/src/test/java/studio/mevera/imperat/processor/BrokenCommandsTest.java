package studio.mevera.imperat.processor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static studio.mevera.imperat.processor.CommandSources.file;
import static studio.mevera.imperat.processor.CommandSources.plain;
import static studio.mevera.imperat.processor.CommandSources.root;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.Locale;
import java.util.stream.Stream;

/** Whatever is an error has to keep the class from being registered too. */
class BrokenCommandsTest {

    private static Arguments broken(String name, String message, String source) {
        return Arguments.of(name, message, source);
    }

    static Stream<Arguments> brokenCommands() {
        return Stream.of(names(), methods(), handlers(), arguments(), classes()).flatMap(examples -> examples);
    }

    private static Stream<Arguments> names() {
        return Stream.of(
                broken("space in the name of a class", "'a b' contains a space", file("""
                        @RootCommand({"a", "a b"}) //!
                        public class Commands {
                        }
                        """)),
                broken("space in the name of a method", "'give item' contains a space", root("""
                        @SubCommand("give item") //!
                        public void give(TestCommandSource source) {}
                        """)),
                broken("space in the name of a root method", "contains a space", plain("""
                        @RootCommand(" give") //!
                        public void give(TestCommandSource source) {}
                        """)),
                broken("space in a nested class that is not registered itself", "contains a space", plain("""
                        @SubCommand("group") public static class Group {
                            @SubCommand("give item") //!
                            public void give(TestCommandSource source) {}
                        }
                        """)),
                broken("root class without a name", "@RootCommand needs at least one name", file("""
                        @RootCommand({}) //!
                        public class Commands {
                        }
                        """)),
                broken("subcommand without a name", "@SubCommand needs at least one name", root("""
                        @SubCommand({}) //!
                        public void give(TestCommandSource source) {}
                        """)),
                broken("nested class without a name", "@SubCommand needs at least one name", root("""
                        @SubCommand({}) //!
                        public static class Give {}
                        """)),
                broken("two methods for one root", "'GIVE' is already declared by 'one(", plain("""
                        @RootCommand("give") public void one(TestCommandSource source, int amount) {}
                        @RootCommand("GIVE") //!
                        public void two(TestCommandSource source, String name) {}
                        """)),
                broken("nested class with the root of its class", "'r' is already declared", root("""
                        @RootCommand("r") //!
                        public static class Nested {}
                        """)),
                broken("two roots with the same alias", "'x' is already declared", plain("""
                        @RootCommand({"one", "x"}) public void one(TestCommandSource source) {}
                        public static class Group {
                            @RootCommand({"two", "x"}) //!
                            public void two(TestCommandSource source) {}
                        }
                        """)),
                broken("empty shortcut", "cannot be empty", root("""
                        @Shortcut("") //!
                        @Execute public void run(TestCommandSource source) {}
                        """)),
                broken("shortcut with a space", "'quick run' contains a space", root("""
                        @Shortcut({"quick", "quick run"}) //!
                        @Execute public void run(TestCommandSource source) {}
                        """))
        );
    }

    private static Stream<Arguments> methods() {
        return Stream.of(
                broken("package-private method", "must be public", root("""
                        @Execute
                        void run(TestCommandSource source) {} //!
                        """)),
                broken("private subcommand", "must be public", root("""
                        @SubCommand("give")
                        private void give(TestCommandSource source) {} //!
                        """)),
                broken("protected root method", "must be public", plain("""
                        @RootCommand("give")
                        protected void give(TestCommandSource source) {} //!
                        """)),
                broken("private static pathway", "must be public", plain("""
                        @PathwayCommand("give")
                        private static void give(TestCommandSource source) {} //!
                        """)),
                broken("no source", "needs the command source", root("""
                        @Execute
                        public void run() {} //!
                        """)),
                broken("pathway without a source", "needs the command source", plain("""
                        @PathwayCommand("give item")
                        public void give() {} //!
                        """)),
                broken("pathway that is a subcommand", "cannot be combined with @SubCommand", root("""
                        @SubCommand("home")
                        @PathwayCommand("home <name>") //!
                        public void home(TestCommandSource source, String name) {}
                        """)),
                broken("pathway that is a subcommand of nothing", "cannot be combined with @SubCommand", plain("""
                        @SubCommand("home")
                        @PathwayCommand("home <name> [world]") //!
                        public void home(TestCommandSource source, @Optional String world, String name) {}
                        """)),
                broken("pathway in a command that is run by @Execute too", "'name' cannot follow", root("""
                        @Execute @PathwayCommand("r home <name> [world]")
                        public void home(TestCommandSource source, @Optional String world,
                                String name) {} //!
                        """)),
                broken("unknown argument in a pathway", "'<itm>' in the syntax 'give <itm>' belongs to no parameter", plain("""
                        @PathwayCommand("give <itm>") //!
                        public void give(TestCommandSource source, String item) {}
                        """)),
                broken("renamed argument in a pathway", "'[item]'", plain("""
                        @PathwayCommand("give to|for [item]") //!
                        public void give(TestCommandSource source, @Named("thing") String item) {}
                        """)),
                broken("endless cooldown", "too long", root("""
                        @Cooldown(value = Long.MAX_VALUE, unit = TimeUnit.DAYS) //!
                        @Execute public void run(TestCommandSource source) {}
                        """)),
                broken("no time to confirm", "within a time limit of 0", root("""
                        @Confirm(0) //!
                        @Execute public void run(TestCommandSource source) {}
                        """)),
                broken("negative time to confirm", "within a time limit of -5", plain("""
                        @Confirm(value = -5, unit = TimeUnit.MINUTES) //!
                        @PathwayCommand("give item") public void run(TestCommandSource source) {}
                        """)),
                broken("endless time to confirm", "too long", root("""
                        @Confirm(value = Long.MAX_VALUE, unit = TimeUnit.DAYS) //!
                        @SubCommand("give") public void run(TestCommandSource source) {}
                        """)),
                broken("return resolver without a result", "returns something", root("""
                        @ExplicitReturnResolver(Resolver.class) //!
                        public void run(TestCommandSource source) {}
                        public static class Resolver extends studio.mevera.imperat.command.returns.BaseReturnResolver<TestCommandSource, String> {
                            public Resolver() { super(String.class); }
                            public void handle(ExecutionContext<TestCommandSource> context,
                                    studio.mevera.imperat.annotations.base.element.MethodElement method, String value) {}
                        }
                        """))
        );
    }

    private static Stream<Arguments> handlers() {
        return Stream.of(
                broken("private processor", "must be public", root("""
                        @Processor
                        private void before(CommandContext<TestCommandSource> context) {} //!
                        """)),
                broken("processor without a context", "takes exactly one parameter", root("""
                        @Processor //!
                        public void before(TestCommandSource source) {}
                        """)),
                broken("processor without parameters", "takes exactly one parameter", root("""
                        @Processor //!
                        public void before() {}
                        """)),
                broken("processor with an argument", "takes exactly one parameter", root("""
                        @Processor //!
                        public void before(CommandContext<TestCommandSource> context, String text) {}
                        """)),
                broken("processor of a subcommand", "Only the class of a @RootCommand", root("""
                        @SubCommand("give") public static class Give {
                            @Processor //!
                            public void before(CommandContext<TestCommandSource> context) {}
                        }
                        """)),
                broken("exception handler without a context", "exactly two parameters", root("""
                        @ExceptionHandler(IllegalStateException.class) //!
                        public void handle(IllegalStateException error) {}
                        """)),
                broken("exception handler with another second parameter", "exactly two parameters", root("""
                        @ExceptionHandler(IllegalStateException.class) //!
                        public void handle(IllegalStateException error, String context) {}
                        """)),
                broken("exception handler for another error", "java.lang.IllegalStateException", root("""
                        @ExceptionHandler(IllegalStateException.class) //!
                        public void handle(RuntimeException error, CommandContext<TestCommandSource> context) {}
                        """))
        );
    }

    private static Stream<Arguments> arguments() {
        return Stream.of(
                broken("required after optional", "'name' cannot follow the optional argument 'amount'", root("""
                        @Execute public void run(TestCommandSource source, @Default("1") int amount,
                                String name) {} //!
                        """)),
                broken("required behind a flag and an optional", "'name' cannot follow the optional argument 'n'", root("""
                        @SubCommand("give") public void give(TestCommandSource source, @Named("n") @Optional String nick, @Switch("s") boolean silent,
                                String name) {} //!
                        """)),
                broken("text in the middle", "'text' takes the rest of the input", root("""
                        @Execute public void run(TestCommandSource source,
                                @Greedy String text, //!
                                int amount) {}
                        """)),
                broken("text before an optional argument", "'text' takes the rest of the input", plain("""
                        @RootCommand("say") public void say(TestCommandSource source, int first,
                                @Greedy java.util.Optional<String> text, //!
                                @Switch("s") boolean silent, @Optional Integer amount) {}
                        """)),
                broken("mode on a switch", "@ReadAs works only on a String", root("""
                        @Execute public void run(TestCommandSource source,
                                @Switch("s") @ReadAs(StringMode.DOUBLE_QUOTED_ONLY) boolean silent) {} //!
                        """)),
                broken("greedy with a quoted mode", "cannot be read as DOUBLE_QUOTED_ONLY", root("""
                        @Execute public void run(TestCommandSource source,
                                @Greedy @ReadAs(StringMode.DOUBLE_QUOTED_ONLY) String text) {} //!
                        """)),
                broken("greedy flag value", "The value of a flag cannot be greedy", root("""
                        @Execute public void run(TestCommandSource source,
                                @Flag("r") @ReadAs(StringMode.GREEDY) String reason) {} //!
                        """)),
                broken("greedy number with a quoted mode", "cannot be read as DOUBLE_QUOTED_ONLY", root("""
                        @Execute public void run(TestCommandSource source,
                                @Greedy @ReadAs(StringMode.DOUBLE_QUOTED_ONLY) int amount) {} //!
                        """)),
                broken("greedy number flag value", "The value of a flag cannot be greedy", root("""
                        @Execute public void run(TestCommandSource source,
                                @Flag("r") @ReadAs(StringMode.GREEDY) int amount) {} //!
                        """)),
                broken("text read as greedy in the middle", "'text' takes the rest of the input", root("""
                        @Execute public void run(TestCommandSource source,
                                @ReadAs(StringMode.GREEDY) String text, //!
                                int amount) {}
                        """)),
                broken("flag and switch", "both @Flag and @Switch", root("""
                        @Execute public void run(TestCommandSource source,
                                @Flag("a") @Switch("a") boolean a) {} //!
                        """)),
                broken("flag with an argument type", "@ArgType cannot be used", plain("""
                        @PathwayCommand("give item") public void run(TestCommandSource source,
                                @Flag("a") @ArgType(Words.class) String a) {} //!
                        public static class Words extends studio.mevera.imperat.command.arguments.type.SimpleArgumentType<TestCommandSource, String> {
                            public String parse(CommandContext<TestCommandSource> context, Argument<TestCommandSource> argument, String input) {
                                return input;
                            }
                        }
                        """)),
                broken("flag without a name", "at least one name", root("""
                        @Execute public void run(TestCommandSource source,
                                @Flag({}) String a) {} //!
                        """)),
                broken("switch without a name in a helper", "at least one name", root("""
                        private void help(
                                @Switch({}) boolean a) {} //!
                        """)),
                broken("default provider with parameters", "'Provider' has to be a concrete class", root("""
                        @Execute public void run(TestCommandSource source,
                                @DefaultProvider(Provider.class) String value) {} //!
                        public static class Provider implements DefaultValueProvider {
                            public Provider(String value) {}
                            public <S extends CommandSource> String provide(ExecutionContext<S> context, Argument<S> argument) { return ""; }
                        }
                        """)),
                broken("inner class as default provider", "'Provider' has to be a concrete class", root("""
                        @Execute public void run(TestCommandSource source,
                                @Flag("a") @DefaultProvider(Provider.class) String value) {} //!
                        public class Provider implements DefaultValueProvider {
                            public <S extends CommandSource> String provide(ExecutionContext<S> context, Argument<S> argument) { return ""; }
                        }
                        """)),
                broken("interface as default provider", "'DefaultValueProvider' has to be a concrete class", root("""
                        @Execute public void run(TestCommandSource source,
                                @DefaultProvider(DefaultValueProvider.class) String value) {} //!
                        """))
        );
    }

    private static Stream<Arguments> classes() {
        return Stream.of(
                broken("final dependency", "cannot be final", plain("""
                        @Dependency //!
                        private final Runnable runnable = null;
                        """)),
                broken("external class without annotation", "'Helper' is listed in @ExternalSubCommand", file("""
                        @ExternalSubCommand({Give.class, Helper.class}) //!
                        @RootCommand("r") public class Commands {
                        }
                        @SubCommand("give") class Give {
                        }
                        class Helper {
                        }
                        """)),
                broken("method that is a root and a subcommand", "cannot be combined", root("""
                        @SubCommand("one")
                        @RootCommand("two") //!
                        public void run(TestCommandSource source) {}
                        """)),
                broken("class that is a root and a subcommand", "cannot be combined", root("""
                        @SubCommand("one")
                        @RootCommand("two") //!
                        public static class Both {}
                        """))
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("brokenCommands")
    void anErrorMeansThatRegisteringFails(String name, String message, String source) {
        Compilation checked = Compilation.of(source);

        assertThat(checked.errors()).singleElement().satisfies(error -> {
            assertThat(error.getMessage(Locale.ROOT)).contains(message);
            assertThat(CommandSources.markedLines(source)).containsExactly(error.getLineNumber());
        });
        assertThat(checked.warnings()).isEmpty();

        TestImperat imperat = TestImperatConfig.builder().build();
        Object command = Compilation.withoutProcessor(source).create("Commands");
        assertThatThrownBy(() -> imperat.registerCommand(command)).isInstanceOf(RuntimeException.class);
    }
}
