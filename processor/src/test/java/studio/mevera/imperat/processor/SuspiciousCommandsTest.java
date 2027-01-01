package studio.mevera.imperat.processor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static studio.mevera.imperat.processor.CommandSources.plain;
import static studio.mevera.imperat.processor.CommandSources.root;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.exception.AmbiguousCommandException;
import studio.mevera.imperat.exception.InvalidCommandClassException;
import studio.mevera.imperat.exception.UnknownCommandException;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.Locale;
import java.util.stream.Stream;

/** What is only a warning, and what the command does that deserves it. */
class SuspiciousCommandsTest {

    /**
     * @param input  a command line that shows the problem
     * @param output what the source gets to read
     */
    private static Arguments suspicious(String name, String message, String source, String input, String output) {
        return Arguments.of(name, message, source, input, output);
    }

    static Stream<Arguments> acceptedByTheRegistration() {
        return Stream.of(
                suspicious("empty subcommand name", "can never be typed", root("""
                        @SubCommand("") //!
                        public void run(TestCommandSource source) { source.reply("ran"); }
                        """), "r", "Invalid command usage"),
                suspicious("tab in a name", "contains whitespace", root("""
                        @SubCommand("a\\tb") //!
                        public void run(TestCommandSource source) { source.reply("ran"); }
                        """), "r a b", "Invalid command usage"),
                suspicious("switch that is no boolean", "cannot be passed as 'java.lang.String'", root("""
                        @Execute public void run(TestCommandSource source,
                                @Switch("s") String silent) { source.reply("ran"); } //!
                        """), "r", "internal error"),
                suspicious("switch that is a number", "cannot be passed as 'int'", root("""
                        @Execute public void run(TestCommandSource source,
                                @Switch("s") int silent) { source.reply("ran"); } //!
                        """), "r -s", "internal error"),
                suspicious("default that is no number", "'ten' is no valid 'int'", root("""
                        @Execute public void run(TestCommandSource source,
                                @Default("ten") int amount) { source.reply("ran"); } //!
                        """), "r", "Invalid integer format 'ten'"),
                suspicious("default that is too large", "'300' is no valid 'java.lang.Byte'", root("""
                        @Execute public void run(TestCommandSource source,
                                @Default("300") java.util.Optional<Byte> amount) { source.reply("ran"); } //!
                        """), "r", "Invalid byte format '300'"),
                suspicious("default that is no boolean", "'1' is no valid 'boolean'", root("""
                        @Execute public void run(TestCommandSource source,
                                @Flag("a") @Default("1") boolean all) { source.reply("ran"); } //!
                        """), "r", "1"),
                suspicious("default that is no constant", "'seconds' is no valid 'java.util.concurrent.TimeUnit'", root("""
                        @Execute public void run(TestCommandSource source,
                                @Default("seconds") TimeUnit unit) { source.reply("ran"); } //!
                        """), "r", "'seconds'"),
                suspicious("default that is no single character", "'ab' is no valid 'char'", root("""
                        @Execute public void run(TestCommandSource source,
                                @Default("ab") char letter) { source.reply("ran"); } //!
                        """), "r", "'ab'"),
                suspicious("default that is no character at all", "'' is no valid 'char'", root("""
                        @Execute public void run(TestCommandSource source,
                                @Default("") char letter) { source.reply("ran"); } //!
                        """), "r", "internal error"),
                suspicious("range of a text", "@Range has no effect on 'java.lang.String'", root("""
                        @Execute public void run(TestCommandSource source,
                                @Range(min = 1, max = 2) String text) { source.reply("ran"); } //!
                        """), "r text", "ran"),
                suspicious("range of a big number", "@Range has no effect on 'java.math.BigInteger'", root("""
                        @Execute public void run(TestCommandSource source,
                                @Range(max = 2) java.math.BigInteger amount) { source.reply("ran"); } //!
                        """), "r 99", "ran"),
                suspicious("range of a flag", "@Range has no effect on a flag", root("""
                        @Execute public void run(TestCommandSource source,
                                @Flag("a") @Range(max = 2) int amount) { source.reply("ran"); } //!
                        """), "r -a 99", "ran"),
                suspicious("range without numbers", "No number is between 10.0 and 2.0", root("""
                        @Execute public void run(TestCommandSource source,
                                @Range(min = 10, max = 2) int amount) { source.reply("ran"); } //!
                        """), "r 5", "must be within"),
                suspicious("no cooldown", "A cooldown of 0 has no effect", root("""
                        @Cooldown(value = 0, unit = TimeUnit.SECONDS) //!
                        @Execute public void run(TestCommandSource source) { source.reply("ran"); }
                        """), "r", "ran"),
                suspicious("two arguments with one name", "'x' already belongs to parameter 'first'", root("""
                        @Execute public void run(TestCommandSource source, @Named("x") String first,
                                @Named("x") String second) { source.reply(first + second); } //!
                        """), "r a b", "bb"),
                suspicious("two flags with one alias", "'a' already belongs to parameter 'first'", root("""
                        @Execute public void run(TestCommandSource source, @Flag({"one", "a"}) String first,
                                @Flag({"two", "a"}) String second) { source.reply(first + second); } //!
                        """), "r -a x", "nullx"),
                suspicious("first name of a named flag", "'a' already belongs to parameter 'first'", root("""
                        @Execute public void run(TestCommandSource source, @Named("one") @Flag("a") String first,
                                @Flag({"two", "a"}) String second) { source.reply(first + second); } //!
                        """), "r -a x", "nullx"),
                suspicious("alias that is the name of another flag", "'a' already belongs to parameter 'first'", root("""
                        @Execute public void run(TestCommandSource source, @Switch({"all", "a"}) boolean first,
                                @Flag("a") String second) { source.reply(first + second); } //!
                        """), "r -a x", "falsex")
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("acceptedByTheRegistration")
    void aWarningMeansThatTheCommandDoesNotDoWhatItSays(String name, String message, String source, String input, String output) {
        assertWarning(source, message);

        TestImperat imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(Compilation.withoutProcessor(source).create("Commands"));
        assertThat(execute(imperat, input)).contains(output);
    }

    static Stream<Arguments> ignored() {
        return Stream.of(
                Arguments.of("@Execute is ignored, because class 'Commands'", plain("""
                        @Execute //!
                        public void run(TestCommandSource source) {}
                        """)),
                Arguments.of("@SubCommand is ignored, because class 'Commands'", plain("""
                        @SubCommand({}) //!
                        void give() {}
                        """)),
                Arguments.of("@Processor is ignored, because class 'Commands'", plain("""
                        @Processor //!
                        public void before() {}
                        """))
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("ignored")
    void warnsAboutMethodsThatAreIgnored(String message, String source) {
        assertWarning(source, message);

        TestImperat imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(Compilation.withoutProcessor(source).create("Commands"));
        assertThat(imperat.getRegisteredCommands()).isEmpty();
    }

    @Test
    void aBlankRootCannotBeTyped() {
        String source = plain("""
                @RootCommand("") //!
                public void run(TestCommandSource source) {}
                """);
        assertWarning(source, "can never be typed");

        TestImperat imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(Compilation.withoutProcessor(source).create("Commands"));
        assertThatThrownBy(() -> execute(imperat, " ")).isInstanceOf(UnknownCommandException.class);
    }

    /** The plugin decides at runtime what a source is. */
    @Test
    void theSourceMayBeAnythingWithAProvider() {
        String source = root("""
                @Execute public void run(
                        String source, int amount) { System.setProperty("ran-with", source); } //!
                """);
        assertWarning(source, "'java.lang.String' is none unless a provider is registered");
        Object command = Compilation.withoutProcessor(source).create("Commands");

        assertThatThrownBy(() -> TestImperatConfig.builder().build().registerCommand(command))
                .isInstanceOf(InvalidCommandClassException.class);

        TestImperat imperat = TestImperatConfig.builder().sourceProvider(String.class, TestCommandSource::name).build();
        imperat.registerCommand(command);
        assertThat(imperat.getCommand("r")).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"List<String>", "java.util.Optional<List<String>>"})
    void aCollectionTakesEverythingThatFollows(String type) {
        String source = root("""
                @Execute public void run(TestCommandSource source,
                        %s names, //!
                        int amount) {}
                """.formatted(type));
        assertWarning(source, "'names' takes the rest of the input");

        assertThatThrownBy(() -> TestImperatConfig.builder().build()
                                         .registerCommand(Compilation.withoutProcessor(source).create("Commands")))
                .isInstanceOf(AmbiguousCommandException.class);
    }

    /** Which of the methods comes first is up to the JVM or @ParseOrder, and the first one decides about the argument. */
    @Test
    void anOverloadMayMakeAGreedyArgumentANormalOne() {
        String source = root("""
                @ParseOrder(1) @Execute public void one(TestCommandSource source, String text) {}
                @ParseOrder(2) @Execute public void two(TestCommandSource source,
                        @Greedy String text, //!
                        int amount) {}
                """);
        assertWarning(source, "'text' takes the rest of the input");

        TestImperat imperat = TestImperatConfig.builder().build();
        imperat.registerCommand(Compilation.withoutProcessor(source).create("Commands"));
        assertThat(imperat.getCommand("r")).isNotNull();
    }

    private static void assertWarning(String source, String message) {
        Compilation checked = Compilation.of(source);
        assertThat(checked.errors()).isEmpty();
        assertThat(checked.warnings()).singleElement().satisfies(warning -> {
            assertThat(warning.getMessage(Locale.ROOT)).contains(message);
            assertThat(CommandSources.markedLines(source)).containsExactly(warning.getLineNumber());
        });
    }

    private static String execute(TestImperat imperat, String input) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        imperat.execute(new TestCommandSource(new PrintStream(output, true)), input);
        return output.toString();
    }
}
