package studio.mevera.imperat.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import studio.mevera.imperat.CommandLineConfigBuilder;
import studio.mevera.imperat.CommandLineImperat;
import studio.mevera.imperat.ConsoleCommandSource;
import studio.mevera.imperat.ConsoleLogger;
import studio.mevera.imperat.annotations.types.Context;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.exception.UnknownCommandException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.stream.IntStream;

/** Reading commands line by line from the stream given to {@link CommandLineImperat#builder}. */
@Timeout(30)
final class CommandLineExecutionTest {

    private final RecordingLogger logger = new RecordingLogger();

    @Test
    void everyCallRunsExactlyOneLine() {
        CommandLineImperat<ConsoleCommandSource> imperat = reading("say one\nsay two\nsay three\n");

        imperat.execute(logger);
        assertEquals(List.of("one"), logger.infos);

        imperat.execute(logger);
        assertEquals(List.of("one", "two"), logger.infos);

        imperat.execute(logger);
        assertEquals(List.of("one", "two", "three"), logger.infos);
    }

    @Test
    void readsWindowsLineEndingsAndALastLineWithoutOne() {
        CommandLineImperat<ConsoleCommandSource> imperat = reading("say one\r\nsay two");

        imperat.execute(logger);
        imperat.execute(logger);

        assertEquals(List.of("one", "two"), logger.infos);
        assertFalse(imperat.executeNextLine(logger));
    }

    @Test
    void decodesTheWholeLineWithTheDefaultCharset() {
        String text = new String("h\u00e9llo \u4e16\u754c".getBytes(Charset.defaultCharset()), Charset.defaultCharset());

        reading("say " + text + "\n").execute(logger);

        assertEquals(List.of(text), logger.infos);
    }

    @Test
    void passesGreedyTextAsItWasTyped() {
        reading("say  it's  \"so  bad\" C:\\temp \n").execute(logger);

        assertEquals(List.of("it's  \"so  bad\" C:\\temp"), logger.infos);
    }

    @Test
    void doesNotCloseTheInput() {
        var input = new TrackedInput("say one\nsay two\n");
        CommandLineImperat<ConsoleCommandSource> imperat = reading(input);

        while (imperat.executeNextLine(logger)) {
            assertFalse(input.closed);
        }

        assertFalse(input.closed);
        assertEquals(List.of("one", "two"), logger.infos);
    }

    @Test
    void leavesTheRestOfTheInputToWhoeverReadsItNext() throws IOException {
        InputStream input = stream("say one\nnot a command\n");

        reading(input).execute(logger);

        assertEquals("not a command\n", new String(input.readAllBytes(), Charset.defaultCharset()));
    }

    @Test
    void aCommandCanReadItsAnswerFromTheInput() {
        CommandLineImperat<ConsoleCommandSource> imperat = reading("ask\ny\nsay done\n");

        imperat.execute(logger);
        imperat.execute(logger);

        assertEquals(List.of("answered y", "done"), logger.infos);
    }

    @Test
    void runsALineAsSoonAsItIsComplete() throws IOException {
        try (var terminal = new PipedOutputStream(); var input = new PipedInputStream(terminal)) {
            CommandLineImperat<ConsoleCommandSource> imperat = reading(input);

            terminal.write(bytes("say one\n"));
            imperat.execute(logger);
            assertEquals(List.of("one"), logger.infos);

            terminal.write(bytes("say two\n"));
            imperat.execute(logger);
            assertEquals(List.of("one", "two"), logger.infos);
        }
    }

    @Test
    void executeFailsClearlyAtTheEndOfTheInput() {
        CommandLineImperat<ConsoleCommandSource> imperat = reading("say one\n");
        imperat.execute(logger);

        assertThrows(NoSuchElementException.class, () -> imperat.execute(logger));
        assertThrows(NoSuchElementException.class, () -> imperat.execute(logger));
        assertThrows(NoSuchElementException.class, () -> reading("").execute(logger));
        assertEquals(List.of("one"), logger.infos);
    }

    @Test
    void executeNextLineTellsWhetherThereWasALine() {
        CommandLineImperat<ConsoleCommandSource> imperat = reading("say one\n\nsay two\n");

        assertTrue(imperat.executeNextLine(logger));
        assertTrue(imperat.executeNextLine(logger), "a blank line is not the end of the input");
        assertTrue(imperat.executeNextLine(logger));
        assertFalse(imperat.executeNextLine(logger));
        assertFalse(imperat.executeNextLine(logger));
        assertEquals(List.of("one", "two"), logger.infos);
    }

    @Test
    void thereIsNoInputAfterShutdown() {
        CommandLineImperat<ConsoleCommandSource> imperat = reading("say one\n");
        imperat.shutdownPlatform();

        assertFalse(imperat.executeNextLine(logger));
        assertThrows(NoSuchElementException.class, () -> imperat.execute(logger));
    }

    @Test
    void readFailureKeepsItsCause() {
        var failure = new IOException("disk on fire");
        CommandLineImperat<ConsoleCommandSource> imperat = reading(new InputStream() {
            @Override
            public int read() throws IOException {
                throw failure;
            }
        });

        assertSame(failure, assertThrows(RuntimeException.class, () -> imperat.execute(logger)).getCause());
        assertSame(failure, assertThrows(RuntimeException.class, () -> imperat.executeNextLine(logger)).getCause());
    }

    @Test
    void blankLinesRunNothing() {
        CommandLineImperat<ConsoleCommandSource> imperat = reading("\n  \t \nsay one\n");

        imperat.execute(logger);
        imperat.execute(logger);
        assertEquals(List.of(), logger.infos);

        imperat.execute(logger);
        assertEquals(List.of("one"), logger.infos);
        assertEquals(List.of(), logger.errors);
    }

    @Test
    void ignoresWhitespaceAroundTheCommandAndTheCommandPrefix() {
        CommandLineImperat<ConsoleCommandSource> imperat = reading("  say one  \n/say two\n \t/say /three\n/ say four\n");

        while (imperat.executeNextLine(logger)) {
            // runs every line
        }

        assertEquals(List.of("one", "two", "/three", "four"), logger.infos);
    }

    @Test
    void usesTheConfiguredCommandPrefix() {
        CommandLineImperat<ConsoleCommandSource> imperat = register(CommandLineImperat.builder(stream("!say one\nsay two\n/say three\n"))
                                                                            .commandPrefix("!"));

        imperat.execute(logger);
        imperat.execute(logger);
        assertEquals(List.of("one", "two"), logger.infos);

        assertEquals("/say", assertThrows(UnknownCommandException.class, () -> imperat.execute(logger)).getCommand());
    }

    @Test
    void theCommandPrefixMayContainASpace() {
        CommandLineImperat<ConsoleCommandSource> imperat = register(CommandLineImperat.builder(stream("bot say one\nsay two\n"))
                                                                            .commandPrefix("bot "));

        imperat.execute(logger);
        imperat.execute(logger);

        assertEquals(List.of("one", "two"), logger.infos);
    }

    @Test
    void worksWithoutACommandPrefix() {
        for (String prefix : new String[]{"", null}) {
            var output = new RecordingLogger();
            register(CommandLineImperat.builder(stream("say one\n")).commandPrefix(prefix)).execute(output);
            assertEquals(List.of("one"), output.infos);
        }
    }

    @Test
    void aCommandWhoseNameStartsWithThePrefixKeepsWorking() {
        CommandLineImperat<ConsoleCommandSource> imperat = reading("/quit\n");
        imperat.registerCommand(new SlashQuitCommand());

        imperat.execute(logger);

        assertEquals(List.of("bye"), logger.infos);
    }

    @Test
    void anUnknownCommandOnlyCostsItsOwnLine() {
        CommandLineImperat<ConsoleCommandSource> imperat = reading("nope\n/\nsay one\n");

        assertEquals("nope", assertThrows(UnknownCommandException.class, () -> imperat.execute(logger)).getCommand());
        assertEquals("/", assertThrows(UnknownCommandException.class, () -> imperat.execute(logger)).getCommand());
        imperat.execute(logger);

        assertEquals(List.of("one"), logger.infos);
    }

    @Test
    void messagesGoToTheLoggerOfTheCall() {
        CommandLineImperat<ConsoleCommandSource> imperat = reading("say one\nsay two\nsay\n");
        var other = new RecordingLogger();

        imperat.execute(logger);
        imperat.execute(other);
        assertEquals(List.of("one"), logger.infos);
        assertEquals(List.of("two"), other.infos);

        imperat.execute(other);
        assertFalse(other.errors.isEmpty(), "the missing argument should be reported to the given logger");
        assertEquals(List.of(), logger.errors);
    }

    @RepeatedTest(20)
    void parallelCallsNeverShareALine() {
        int lines = 500;
        var input = new StringBuilder();
        IntStream.range(0, lines).forEach(number -> input.append("say ").append(number).append('\n'));
        CommandLineImperat<ConsoleCommandSource> imperat = reading(input.toString());

        IntStream.range(0, lines).parallel().forEach(ignored -> imperat.execute(logger));

        List<Integer> numbers = logger.infos.stream().map(Integer::valueOf).sorted().toList();
        assertEquals(IntStream.range(0, lines).boxed().toList(), numbers);
    }

    private static CommandLineImperat<ConsoleCommandSource> reading(String input) {
        return reading(stream(input));
    }

    private static CommandLineImperat<ConsoleCommandSource> reading(InputStream input) {
        return register(CommandLineImperat.builder(input));
    }

    private static CommandLineImperat<ConsoleCommandSource> register(CommandLineConfigBuilder<ConsoleCommandSource> builder) {
        CommandLineImperat<ConsoleCommandSource> imperat = builder.build();
        imperat.registerCommand(new SayCommand());
        imperat.registerCommand(new AskCommand());
        return imperat;
    }

    private static InputStream stream(String input) {
        return new ByteArrayInputStream(bytes(input));
    }

    private static byte[] bytes(String input) {
        return input.getBytes(Charset.defaultCharset());
    }

    @RootCommand("say")
    public static final class SayCommand {

        @Execute
        public void say(ConsoleCommandSource source, @Named("text") @Greedy String text) {
            source.reply(text);
        }
    }

    @RootCommand("ask")
    public static final class AskCommand {

        @Execute
        public void ask(ConsoleCommandSource source, @Context InputStream input) throws IOException {
            source.reply("answered " + (char) input.read());
            input.read();
        }
    }

    @RootCommand("/quit")
    public static final class SlashQuitCommand {

        @Execute
        public void quit(ConsoleCommandSource source) {
            source.reply("bye");
        }
    }

    private static final class RecordingLogger implements ConsoleLogger {

        final List<String> infos = Collections.synchronizedList(new ArrayList<>());
        final List<String> errors = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void info(String message) {
            infos.add(message);
        }

        @Override
        public void error(String message) {
            errors.add(message);
        }
    }

    private static final class TrackedInput extends ByteArrayInputStream {

        boolean closed;

        TrackedInput(String input) {
            super(bytes(input));
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
