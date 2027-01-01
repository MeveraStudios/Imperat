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
    void greedyCannotBeTheGlobalMode() {
        assertThrows(IllegalArgumentException.class, () -> TestImperatConfig.builder().stringMode(GREEDY));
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
