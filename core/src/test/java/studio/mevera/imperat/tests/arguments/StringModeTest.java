package studio.mevera.imperat.tests.arguments;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static studio.mevera.imperat.command.arguments.StringMode.ANY_QUOTED;
import static studio.mevera.imperat.command.arguments.StringMode.DOUBLE_QUOTED_ONLY;
import static studio.mevera.imperat.command.arguments.StringMode.GREEDY;
import static studio.mevera.imperat.command.arguments.StringMode.SINGLE_QUOTED_ONLY;

import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.ReadAs;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.command.arguments.StringMode;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.ExecutionResult;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

class StringModeTest {

    private static String seen;

    private static ExecutionResult<TestCommandSource> run(StringMode global, String line) {
        seen = null;
        TestImperat imperat = TestImperatConfig.builder().stringMode(global).build();
        imperat.registerCommand(new Tag());
        imperat.registerCommand(new Say());
        imperat.registerCommand(new Loose());
        imperat.registerCommand(new Maybe());
        imperat.registerCommand(new Later());
        imperat.registerCommand(new Many());
        imperat.registerCommand(new Pair());
        imperat.registerCommand(new Reason());
        imperat.registerCommand(new Between());
        return imperat.execute(new TestCommandSource(System.out), line);
    }

    private static void assertReads(StringMode global, String line, String expected) {
        ExecutionResult<TestCommandSource> result = run(global, line);
        assertFalse(result.hasFailed(), () -> String.valueOf(result.getError()));
        assertEquals(expected, seen);
    }

    private static void assertWrongQuote(StringMode global, String line) {
        ExecutionResult<TestCommandSource> result = run(global, line);
        assertTrue(result.hasFailed(), () -> "read as " + seen);
        // The failure of a CompletableFuture argument reaches the command inside the future.
        Throwable cause = result.getError() instanceof CompletionException failed ? failed.getCause() : result.getError();
        ResponseException error = assertInstanceOf(ResponseException.class, cause);
        assertEquals(ResponseKey.WRONG_QUOTE.getKey(), error.getResponseKey().getKey());
    }

    @Test
    void doubleQuotedOnly() {
        assertReads(DOUBLE_QUOTED_ONLY, "tag \"a b\"", "a b");
        assertReads(DOUBLE_QUOTED_ONLY, "tag hello", "hello");
        assertReads(DOUBLE_QUOTED_ONLY, "tag don't", "don't");
        assertWrongQuote(DOUBLE_QUOTED_ONLY, "tag 'a b'");
    }

    @Test
    void singleQuotedOnly() {
        assertReads(SINGLE_QUOTED_ONLY, "tag 'a b'", "a b");
        assertReads(SINGLE_QUOTED_ONLY, "tag \"hello", "\"hello");
        assertWrongQuote(SINGLE_QUOTED_ONLY, "tag \"a\"");
    }

    @Test
    void emptyQuotesAreStillEmptyInput() {
        assertTrue(run(DOUBLE_QUOTED_ONLY, "tag \"\"").hasFailed());
    }

    @Test
    void anyQuotedAcceptsBoth() {
        assertReads(ANY_QUOTED, "tag 'a b'", "a b");
        assertReads(ANY_QUOTED, "tag \"a b\"", "a b");
    }

    @Test
    void theParameterWinsOverTheGlobalMode() {
        assertReads(DOUBLE_QUOTED_ONLY, "loose 'a'", "a");
    }

    @Test
    void greedyTextStaysAsTyped() {
        assertReads(SINGLE_QUOTED_ONLY, "say \"a b\"", "\"a b\"");
    }

    @Test
    void wrappedStringsFollowTheMode() {
        assertWrongQuote(DOUBLE_QUOTED_ONLY, "maybe 'a'");
        assertWrongQuote(DOUBLE_QUOTED_ONLY, "later 'a'");
        assertReads(DOUBLE_QUOTED_ONLY, "many 'a'", "[a]");
    }

    @Test
    void wrongQuoteOnAnOptionalDoesNotMoveTheValue() {
        assertWrongQuote(DOUBLE_QUOTED_ONLY, "pair 'x' 5");
    }

    @Test
    void flagValues() {
        assertReads(DOUBLE_QUOTED_ONLY, "reason -r \"a b\"", "a b");
        assertWrongQuote(DOUBLE_QUOTED_ONLY, "reason -r 'a b'");
    }

    @Test
    void valuesAroundAFlag() {
        assertReads(DOUBLE_QUOTED_ONLY, "between \"a\" -r \"b\" \"c\"", "a|b|c");
        assertWrongQuote(DOUBLE_QUOTED_ONLY, "between 'a' -r \"b\" \"c\"");
        assertWrongQuote(DOUBLE_QUOTED_ONLY, "between \"a\" -r 'b' \"c\"");
        assertWrongQuote(DOUBLE_QUOTED_ONLY, "between \"a\" -r \"b\" 'c'");
    }

    @Test
    void inlineFlagValuesFollowTheMode() {
        assertReads(DOUBLE_QUOTED_ONLY, "reason -r=\"a b\"", "a b");
        assertReads(DOUBLE_QUOTED_ONLY, "reason -r=hello", "hello");
        assertWrongQuote(DOUBLE_QUOTED_ONLY, "reason -r='hello'");
        assertWrongQuote(DOUBLE_QUOTED_ONLY, "reason -r='a b'");
        assertReads(SINGLE_QUOTED_ONLY, "reason -r='a b'", "a b");
        assertWrongQuote(SINGLE_QUOTED_ONLY, "reason -r=\"hello\"");
        assertReads(ANY_QUOTED, "reason -r='a b'", "a b");
    }

    @Test
    void inlineFlagValuesAroundOtherArguments() {
        assertReads(DOUBLE_QUOTED_ONLY, "between -r=\"b b\" a c", "a|b b|c");
        assertReads(DOUBLE_QUOTED_ONLY, "between a -r=\"b b\" c", "a|b b|c");
        assertReads(DOUBLE_QUOTED_ONLY, "between a c -r=\"b b\"", "a|b b|c");
        assertWrongQuote(DOUBLE_QUOTED_ONLY, "between a -r='b' c");
        assertWrongQuote(DOUBLE_QUOTED_ONLY, "between a c -r='b'");
    }

    /** The word behind --name=value does not belong to the flag. */
    @Test
    void theWordBehindAnInlineValueIsNotItsValue() {
        ExecutionResult<TestCommandSource> result = run(ANY_QUOTED, "reason -r=a b");
        assertTrue(result.hasFailed() || "a".equals(seen), () -> "read as " + seen);
    }

    /** A quote that does not surround the whole value is a part of it, like in any other word. */
    @Test
    void quotesInsideAnInlineValueStay() {
        assertReads(ANY_QUOTED, "reason -r='it's'", "'it's'");
        assertReads(ANY_QUOTED, "reason -r='it\\'s'", "it's");
        assertReads(ANY_QUOTED, "reason -r='a'b", "'a'b");
        assertReads(ANY_QUOTED, "reason -r=a'b'", "a'b'");
        assertReads(ANY_QUOTED, "reason -r='open", "'open");
        assertReads(DOUBLE_QUOTED_ONLY, "tag key='v'", "key='v'");
    }

    /** A type that reads the typed text gets the value of a flag without its quotes, as it did before. */
    @Test
    void aFlagValueReadAsTypedHasNoQuotes() {
        seen = null;
        TestImperat imperat = TestImperatConfig.builder().argType(Raw.class, new RawType()).build();
        imperat.registerCommand(new RawFlag());

        assertFalse(imperat.execute(new TestCommandSource(System.out), "raw -m \"a b\"").hasFailed());
        assertEquals("a b", seen);
        assertFalse(imperat.execute(new TestCommandSource(System.out), "raw -m=\"c d\"").hasFailed());
        assertEquals("c d", seen);
    }

    /** What was found for the same words in other quotes does not count for these. */
    @Test
    void modeOfATypeMappedFromAString() {
        seen = null;
        TestImperat imperat = TestImperatConfig.builder()
                                      .argType(Integer.class, ArgumentTypes.<TestCommandSource>string()
                                                                      .map(Integer.class, (String text) -> Integer.parseInt(text)))
                                      .build();
        imperat.registerCommand(new Mapped());

        assertTrue(imperat.execute(new TestCommandSource(System.out), "mapped '5'").hasFailed());
        assertFalse(imperat.execute(new TestCommandSource(System.out), "mapped \"5\"").hasFailed());
        assertEquals("5", seen);
    }

    @Test
    void greedyCannotBeTheGlobalMode() {
        assertThrows(IllegalArgumentException.class, () -> TestImperatConfig.builder().stringMode(GREEDY));
    }

    @Test
    void globalModeCannotBeNull() {
        assertThrows(NullPointerException.class, () -> TestImperatConfig.builder().stringMode(null));
    }

    public record Raw(String text) {
    }

    public static class RawType extends ArgumentType<TestCommandSource, Raw> {

        @Override
        public Raw parse(CommandContext<TestCommandSource> context, Argument<TestCommandSource> argument, Cursor<TestCommandSource> cursor) {
            return new Raw(cursor.collectRemainingAsTyped());
        }
    }

    @RootCommand("raw")
    public static class RawFlag {

        @Execute
        public void run(TestCommandSource source, @Flag("m") Raw message) {
            seen = message.text();
        }
    }

    @RootCommand("mapped")
    public static class Mapped {

        @Execute
        public void run(TestCommandSource source, @ReadAs(DOUBLE_QUOTED_ONLY) int number) {
            seen = String.valueOf(number);
        }
    }

    @RootCommand("tag")
    public static class Tag {

        @Execute
        public void run(TestCommandSource source, String name) {
            seen = name;
        }
    }

    @RootCommand("say")
    public static class Say {

        @Execute
        public void run(TestCommandSource source, @Greedy String message) {
            seen = message;
        }
    }

    @RootCommand("loose")
    public static class Loose {

        @Execute
        public void run(TestCommandSource source, @ReadAs(ANY_QUOTED) String name) {
            seen = name;
        }
    }

    @RootCommand("maybe")
    public static class Maybe {

        @Execute
        public void run(TestCommandSource source, java.util.Optional<String> name) {
            seen = name.orElse(null);
        }
    }

    @RootCommand("later")
    public static class Later {

        @Execute
        public void run(TestCommandSource source, CompletableFuture<String> name) {
            seen = name.join();
        }
    }

    @RootCommand("many")
    public static class Many {

        @Execute
        public void run(TestCommandSource source, List<String> names) {
            seen = names.toString();
        }
    }

    @RootCommand("pair")
    public static class Pair {

        @Execute
        public void run(TestCommandSource source, @Optional String note, @Optional Integer count) {
            seen = note + "|" + count;
        }
    }

    @RootCommand("reason")
    public static class Reason {

        @Execute
        public void run(TestCommandSource source, @Flag("r") String reason) {
            seen = reason;
        }
    }

    @RootCommand("between")
    public static class Between {

        @Execute
        public void run(TestCommandSource source, String first, String second, @Flag("r") String reason) {
            seen = first + "|" + reason + "|" + second;
        }
    }
}
