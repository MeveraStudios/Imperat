package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.Imperat;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.annotations.types.Default;
import studio.mevera.imperat.annotations.types.ExceptionHandler;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.InheritedArg;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandCoordinator;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.Either;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.ExecutionResult;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.context.internal.ContextFactory;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.exception.CommandExceptionHandler;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;
import studio.mevera.imperat.util.TypeWrap;

/** A {@code CompletableFuture} argument that cannot be parsed fails its future, and its sender is told once. */
class FutureArgumentFailureTest {

    private static final String UNHANDLED = "unhandled";

    /** What the inner type of the futures below produces: {@code ok}, or a failure for any other input. */
    record Lookup(String key) {

    }

    static final class LookupException extends CommandException {

        LookupException(String key) {
            super("no result for " + key);
        }
    }

    static final class HandlerException extends CommandException {

        HandlerException(Throwable cause) {
            super("handler gave up", cause);
        }
    }

    @FunctionalInterface
    interface Handler {

        void accept(CompletableFuture<Lookup> value) throws Exception;
    }

    /** When the parse fails, relative to the start of the handler. */
    enum Failure {
        BEFORE_THE_HANDLER,
        WHILE_THE_HANDLER_RUNS
    }

    private final List<String> messages = new CopyOnWriteArrayList<>();
    private final List<Throwable> printed = new CopyOnWriteArrayList<>();
    private final CountDownLatch parseMayFinish = new CountDownLatch(1);
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final TestCommandSource sender = new TestCommandSource(System.out) {
        @Override
        public void sendMsg(String message) {
            messages.add(message);
        }
    };

    private boolean parseWaits;
    private RuntimeException sharedFailure;
    private volatile CompletableFuture<Lookup> received;
    private volatile Object receivedOther;
    private Handler handler = value -> {
    };
    private TestImperat imperat;

    @BeforeEach
    void setUp() {
        imperat = imperat(TestImperatConfig.builder());
    }

    @AfterEach
    void shutdown() {
        parseMayFinish.countDown();
        executor.shutdownNow();
    }

    private TestImperat imperat(TestImperatConfig config) {
        var built = config
                            .throwablePrinter(printed::add)
                            .unhandledExceptionMessage(UNHANDLED)
                            .exceptionHandler(LookupException.class, (error, context) -> context.source().error(error.getMessage()))
                            .argType(Lookup.class, new LookupType())
                            .build();
        built.registerCommand(new Single());
        return built;
    }

    private final class LookupType extends SimpleArgumentType<TestCommandSource, Lookup> {

        @Override
        public Lookup parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull String input) throws CommandException {
            if (parseWaits) {
                await(parseMayFinish);
            }
            return switch (input) {
                case "ok" -> new Lookup(input);
                case "bug" -> throw new IllegalStateException("bug in the type");
                case "error" -> throw new AssertionError("error in the type");
                case "shared" -> throw sharedFailure;
                default -> throw new LookupException(input);
            };
        }
    }

    @RootCommand("lookup")
    public final class Single {

        @Execute
        public void run(TestCommandSource source, @Named("value") CompletableFuture<Lookup> value) throws Exception {
            received = value;
            handler.accept(value);
        }
    }

    private ExecutionResult<TestCommandSource> run(String line) {
        return imperat.execute(sender, line);
    }

    /** Lets the parse fail before the handler starts, or only once the handler has started. */
    private void failing(Failure when, Handler handler) {
        if (when == Failure.WHILE_THE_HANDLER_RUNS) {
            parseWaits = true;
            this.handler = value -> {
                assertThat(value).isNotDone();
                parseMayFinish.countDown();
                handler.accept(value);
            };
            return;
        }
        this.handler = handler;
        imperat.getCommand("lookup").addPostProcessor(context -> settle(context.getArgument("value")));
    }

    /** Waits for the parse and for everything it triggers. */
    private static void settle(CompletableFuture<?> future) {
        catchThrowable(() -> future.get(10, TimeUnit.SECONDS));
        settle();
    }

    private static void settle() {
        assertThat(ForkJoinPool.commonPool().awaitQuiescence(10, TimeUnit.SECONDS)).isTrue();
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private void assertReportedOnce(String key) {
        settle();
        assertThat(messages).containsExactly("no result for " + key);
        assertThat(printed).isEmpty();
    }

    @Test
    void theFutureFailsWithTheOriginalException() {
        run("lookup missing");
        settle(received);

        assertThat(catchThrowable(received::join))
                .isInstanceOf(CompletionException.class)
                .cause().isInstanceOf(LookupException.class);
        assertThat(catchThrowable(received::get))
                .isInstanceOf(ExecutionException.class)
                .cause().isInstanceOf(LookupException.class);
        assertThat(received.handle((value, failure) -> failure).join()).isInstanceOf(LookupException.class);
    }

    @Test
    void theBuiltInNumberMessageIsSentOnce() {
        imperat.registerCommand(new Number());

        assertThat(run("fut notanint").hasFailed()).isFalse();
        var number = (CompletableFuture<?>) receivedOther;
        settle(number);

        assertThat(number).isCompletedExceptionally();
        assertThat(messages).containsExactly("Invalid integer format 'notanint'");
    }

    @RootCommand("fut")
    public final class Number {

        @Execute
        public void run(TestCommandSource source, @Named("number") CompletableFuture<Integer> number) {
            receivedOther = number;
        }
    }

    @Test
    void aValidArgumentStillCompletesItsFuture() {
        assertThat(run("lookup ok").hasFailed()).isFalse();

        assertThat(received.join()).isEqualTo(new Lookup("ok"));
        assertThat(messages).isEmpty();
    }

    @ParameterizedTest
    @EnumSource
    void aHandlerThatIgnoresTheFuture(Failure when) {
        failing(when, value -> {
        });

        assertThat(run("lookup missing").hasFailed()).isFalse();

        settle(received);
        assertReportedOnce("missing");
    }

    @ParameterizedTest
    @EnumSource
    void aHandlerThatDealsWithTheFailure(Failure when) {
        failing(when, value -> receivedOther = value.exceptionally(failure -> new Lookup("fallback")).join());

        assertThat(run("lookup missing").hasFailed()).isFalse();

        assertThat(receivedOther).isEqualTo(new Lookup("fallback"));
        assertReportedOnce("missing");
    }

    @ParameterizedTest
    @EnumSource
    void aHandlerThatLetsJoinThrow(Failure when) {
        failing(when, CompletableFuture::join);

        var result = run("lookup missing");

        assertThat(result.hasFailed()).isTrue();
        assertThat(result.getError()).hasRootCauseInstanceOf(LookupException.class);
        assertReportedOnce("missing");
    }

    @ParameterizedTest
    @EnumSource
    void aHandlerThatLetsGetThrow(Failure when) {
        failing(when, CompletableFuture::get);

        assertThat(run("lookup missing").hasFailed()).isTrue();

        assertReportedOnce("missing");
    }

    @ParameterizedTest
    @EnumSource
    void aHandlerThatJoinsAStageBuiltOnTheFuture(Failure when) {
        failing(when, value -> value.thenApply(Lookup::key).thenApply(String::length).join());

        assertThat(run("lookup missing").hasFailed()).isTrue();

        assertReportedOnce("missing");
    }

    @ParameterizedTest
    @EnumSource
    void aHandlerThatRethrowsTheOriginalException(Failure when) {
        failing(when, value -> {
            try {
                value.join();
            } catch (CompletionException e) {
                throw (LookupException) e.getCause();
            }
        });

        assertThat(run("lookup missing").getError()).isInstanceOf(LookupException.class);

        assertReportedOnce("missing");
    }

    @Test
    void aHandlerThatWrapsTheFailureInAnUnhandledException() {
        handler = value -> {
            try {
                value.join();
            } catch (CompletionException e) {
                throw new IllegalStateException("lookup failed", e);
            }
        };

        assertThat(run("lookup missing").getError()).isInstanceOf(IllegalStateException.class);

        assertReportedOnce("missing");
    }

    @Test
    void anExceptionTheHandlerRaisesItselfIsStillReported() {
        imperat.config().setErrorHandler(HandlerException.class, (error, context) -> context.source().error(error.getMessage()));
        handler = value -> {
            try {
                value.join();
            } catch (CompletionException e) {
                throw new HandlerException(e);
            }
        };

        assertThat(run("lookup missing").getError()).isInstanceOf(HandlerException.class);

        settle();
        assertThat(messages).containsExactly("no result for missing", "handler gave up");
        assertThat(printed).isEmpty();
    }

    @Test
    void anUnrelatedHandlerErrorIsStillReported() {
        handler = value -> {
            settle(value);
            throw new IllegalStateException("unrelated");
        };

        run("lookup missing");

        assertThat(messages).containsExactly("no result for missing", UNHANDLED);
        assertThat(printed).singleElement().satisfies(error -> assertThat(error).hasMessage("unrelated"));
    }

    @Test
    void aFailureTheHandlerPutsIntoTheFutureIsNotAParseFailure() {
        parseWaits = true;
        handler = value -> catchThrowable(() -> value.orTimeout(1, TimeUnit.MILLISECONDS).get(10, TimeUnit.SECONDS));

        assertThat(run("lookup ok").hasFailed()).isFalse();
        parseMayFinish.countDown();

        settle();
        assertThat(received.handle((value, failure) -> failure).join()).isInstanceOf(TimeoutException.class);
        assertThat(messages).isEmpty();
        assertThat(printed).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"bug", "error"})
    void anUnexpectedErrorOfTheTypeIsPrintedOnceAndFailsTheFuture(String input) {
        handler = CompletableFuture::join;

        var result = run("lookup " + input);

        settle();
        assertThat(result.hasFailed()).isTrue();
        assertThat(messages).containsExactly(UNHANDLED);
        assertThat(printed).singleElement().satisfies(error -> assertThat(error).hasMessage(input + " in the type"));
        assertThat(catchThrowable(received::join)).hasCause(printed.getFirst());
    }

    @Test
    void anErrorHandlerThatThrowsDoesNotReplaceTheFailure() {
        imperat.config().setErrorHandler(LookupException.class, (error, context) -> {
            throw new IllegalStateException("broken error handler");
        });

        assertThat(run("lookup missing").hasFailed()).isFalse();
        settle(received);

        assertThat(catchThrowable(received::join)).hasCauseInstanceOf(LookupException.class);
        assertThat(printed).singleElement().satisfies(error -> assertThat(error).hasMessage("broken error handler"));
    }

    // Error handlers

    @Test
    void aCatchAllHandlerIsCalledOnceWithTheOriginalException() {
        List<Throwable> handled = new CopyOnWriteArrayList<>();
        CommandExceptionHandler<Throwable, TestCommandSource> catchAll = (error, context) -> handled.add(error);
        imperat.getCommand("lookup").setErrorHandler(Throwable.class, catchAll);
        imperat.config().setErrorHandler(Throwable.class, catchAll);
        handler = CompletableFuture::join;

        run("lookup missing");

        settle();
        assertThat(handled).singleElement().isInstanceOf(LookupException.class);
    }

    @RootCommand("parent")
    public final class WithSubCommand {

        @SubCommand("child")
        public final class Child {

            @Execute
            public void run(TestCommandSource source, @Named("value") CompletableFuture<Lookup> value) {
                received = value;
                value.join();
            }

            @ExceptionHandler(LookupException.class)
            public void onFailure(LookupException error, CommandContext<TestCommandSource> context) {
                context.source().error("child: " + error.getMessage());
            }
        }
    }

    @Test
    void theHandlerOfTheSubCommandReportsTheFailure() {
        imperat.registerCommand(new WithSubCommand());

        assertThat(run("parent child missing").hasFailed()).isTrue();

        settle();
        assertThat(messages).containsExactly("child: no result for missing");
    }

    // Asynchronous handlers

    @ParameterizedTest
    @EnumSource
    void anAsynchronousHandlerThatLetsJoinThrow(Failure when) throws Exception {
        imperat = imperat(TestImperatConfig.builder().globalCoordinator(CommandCoordinator.async(executor)));
        failing(when, CompletableFuture::join);

        run("lookup missing");
        executor.submit(() -> {
        }).get(10, TimeUnit.SECONDS);

        assertReportedOnce("missing");
    }

    @ParameterizedTest
    @EnumSource
    void executeAsyncReturnsTheFailureOfTheHandler(Failure when) throws Exception {
        imperat = imperat(TestImperatConfig.builder().globalCoordinator(CommandCoordinator.async(executor)));
        failing(when, CompletableFuture::join);

        var result = imperat.executeAsync(sender, "lookup missing").toCompletableFuture().get(10, TimeUnit.SECONDS);

        assertThat(result.hasFailed()).isTrue();
        assertThat(result.getError()).isInstanceOf(LookupException.class);
        assertReportedOnce("missing");
    }

    @Test
    void theHandlerDoesNotWaitForTheParse() {
        parseWaits = true;

        assertThat(run("lookup missing").hasFailed()).isFalse();
        assertThat(received).isNotDone();
        assertThat(messages).isEmpty();
        parseMayFinish.countDown();

        settle(received);
        assertReportedOnce("missing");
    }

    // Futures inside other types

    @RootCommand("wrapped")
    public final class Wrapped {

        @SubCommand("optional")
        public void optional(TestCommandSource source, @Named("value") Optional<CompletableFuture<Lookup>> value) {
            value.orElseThrow().join();
        }

        @SubCommand("either")
        public void either(TestCommandSource source, @Named("value") Either<CompletableFuture<Lookup>, Integer> value) {
            value.getPrimary().orElseThrow().join();
        }

        @SubCommand("inner")
        public void inner(TestCommandSource source, @Named("value") CompletableFuture<Optional<Lookup>> value) {
            value.join();
        }

        @SubCommand("map")
        public void map(TestCommandSource source, @Named("value") Map<String, CompletableFuture<Lookup>> value) {
            value.get("key").join();
        }

        @SubCommand("array")
        public void array(TestCommandSource source, @Named("value") CompletableFuture<Lookup>[] value) {
            value[0].join();
        }

        @SubCommand("flag")
        public void flag(TestCommandSource source, @Flag("value") CompletableFuture<Lookup> value) {
            value.join();
        }

        @SubCommand("list")
        public void list(TestCommandSource source, @Named("value") List<CompletableFuture<Lookup>> value) {
            receivedOther = List.copyOf(value);
            CompletableFuture.allOf(value.toArray(CompletableFuture[]::new)).join();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"optional missing", "either missing", "inner missing", "map key,missing", "array missing", "flag -value missing"})
    void aWrappedFuture(String input) {
        imperat.registerCommand(new Wrapped());

        assertThat(run("wrapped " + input).hasFailed()).isTrue();

        assertReportedOnce("missing");
    }

    @Test
    void everyFailedFutureOfACollectionIsReported() {
        imperat.registerCommand(new Wrapped());

        assertThat(run("wrapped list first ok second").hasFailed()).isTrue();

        settle();
        assertThat(messages).containsExactlyInAnyOrder("no result for first", "no result for second");
        assertThat(printed).isEmpty();
        assertThat((List<?>) receivedOther).extracting(future -> ((CompletableFuture<?>) future).isCompletedExceptionally())
                .containsExactly(true, false, true);
    }

    /** A type of a plugin that keeps the future in an object of its own. */
    record Holder(CompletableFuture<Lookup> future) {

    }

    private class HolderType extends SimpleArgumentType<TestCommandSource, Holder> {

        final ArgumentType<TestCommandSource, CompletableFuture<Lookup>> futures = ArgumentTypes.future(new TypeWrap<>() {
        }, new LookupType());

        @Override
        public Holder parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull String input) throws CommandException {
            return new Holder(futures.parse(context, argument, Cursor.single(context, input)));
        }
    }

    /** Parses its future as an argument that no command knows. */
    private final class PrivateArgumentHolderType extends HolderType {

        private final Argument<TestCommandSource> own = Argument.required("own", futures).build();

        @Override
        public Holder parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull String input) throws CommandException {
            return super.parse(context, own, input);
        }
    }

    /** Creates its future on a thread of its own. */
    private final class ThreadedHolderType extends HolderType {

        @Override
        public Holder parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull String input) {
            return CompletableFuture.supplyAsync(() -> {
                try {
                    return super.parse(context, argument, input);
                } catch (CommandException e) {
                    throw new CompletionException(e);
                }
            }, executor).join();
        }
    }

    @RootCommand("held")
    public final class Held {

        @Execute
        public void run(TestCommandSource source, @Named("value") Holder value) {
            received = value.future();
        }
    }

    private Stream<ArgumentType<TestCommandSource, Holder>> holderTypes() {
        return Stream.of(new HolderType(), new PrivateArgumentHolderType(), new ThreadedHolderType());
    }

    @TestFactory
    Stream<DynamicTest> aFutureInsideACustomTypeIsReported() {
        return holderTypes().map(type -> dynamicTest(type.getClass().getSimpleName(), () -> {
            messages.clear();
            imperat = imperat(TestImperatConfig.builder().argType(Holder.class, type));
            imperat.registerCommand(new Held());

            assertThat(run("held missing").hasFailed()).isFalse();

            settle(received);
            assertThat(received).isCompletedExceptionally();
            assertReportedOnce("missing");
        }));
    }

    @RootCommand("nested")
    public final class Nested {

        @Execute
        public void run(TestCommandSource source, @Named("value") CompletableFuture<Holder> value) {
            received = value.join().future();
        }

        @SubCommand("sub")
        public void number(TestCommandSource source, @Named("number") int number) {
            receivedOther = number;
        }
    }

    @Test
    void aFutureThatAnotherFutureHoldsIsReported() {
        imperat.config().registerArgType(Holder.class, new PrivateArgumentHolderType());
        imperat.registerCommand(new Nested());

        assertThat(run("nested missing").hasFailed()).isFalse();

        settle(received);
        assertThat(received).isCompletedExceptionally();
        assertReportedOnce("missing");
    }

    @Test
    void aFutureThatAnotherFutureHoldsIsNotReportedForAnotherPathway() {
        imperat.config().registerArgType(Holder.class, new PrivateArgumentHolderType());
        imperat.registerCommand(new Nested());

        assertThat(run("nested sub 5").hasFailed()).isFalse();

        settle();
        assertThat(receivedOther).isEqualTo(5);
        assertThat(messages).isEmpty();
    }

    @RootCommand("inherited")
    public final class Inherited {

        @Execute
        public void parent(TestCommandSource source, @Named("value") CompletableFuture<Lookup> value) {
        }

        @SubCommand(value = "child", attachTo = "<value>")
        public void child(TestCommandSource source, @InheritedArg @Named("value") CompletableFuture<Lookup> value) {
            received = value;
            value.join();
        }
    }

    @Test
    void anInheritedFuture() {
        imperat.registerCommand(new Inherited());

        assertThat(run("inherited missing child").hasFailed()).isTrue();

        assertThat(received).isNotNull();
        assertReportedOnce("missing");
    }

    // Omitted arguments and defaults

    @RootCommand("optional")
    public final class OptionalFuture {

        @Execute
        public void run(TestCommandSource source,
                @Named("value") @studio.mevera.imperat.annotations.types.Optional CompletableFuture<Lookup> value) {
            received = value;
        }
    }

    @RootCommand("defaulted")
    public final class DefaultedFutures {

        @SubCommand("valid")
        public void valid(TestCommandSource source, @Named("value") @Default("ok") CompletableFuture<Lookup> value) {
            received = value;
        }

        @SubCommand("invalid")
        public void invalid(TestCommandSource source, @Named("value") @Default("missing") CompletableFuture<Lookup> value) {
            value.join();
        }

        @SubCommand("flag")
        public void flag(TestCommandSource source, @Flag("value") @Default("missing") CompletableFuture<Lookup> value) {
            value.join();
        }
    }

    @Test
    void anOmittedOptionalFutureIsNoFailure() {
        imperat.registerCommand(new OptionalFuture());

        assertThat(run("optional").hasFailed()).isFalse();

        settle();
        assertThat(received).isNull();
        assertThat(messages).isEmpty();
    }

    @Test
    void anOptionalFutureThatIsPresentFails() {
        imperat.registerCommand(new OptionalFuture());

        assertThat(run("optional missing").hasFailed()).isFalse();

        settle(received);
        assertThat(received).isCompletedExceptionally();
        assertReportedOnce("missing");
    }

    @Test
    void aDefaultValueIsParsedLikeInput() {
        imperat.registerCommand(new DefaultedFutures());

        run("defaulted valid");
        assertThat(received.join()).isEqualTo(new Lookup("ok"));
        assertThat(messages).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"invalid", "flag"})
    void anInvalidDefaultValueIsReportedOnce(String subCommand) {
        imperat.registerCommand(new DefaultedFutures());

        assertThat(run("defaulted " + subCommand).hasFailed()).isTrue();

        assertReportedOnce("missing");
    }

    // Parses whose future never reaches a handler

    @RootCommand("overloaded")
    public final class Overloaded {

        @Execute
        public void future(TestCommandSource source, @Named("value") CompletableFuture<Lookup> value) {
            receivedOther = value;
        }

        @SubCommand("sub")
        public void number(TestCommandSource source, @Named("number") int number) {
            receivedOther = number;
        }
    }

    @RootCommand("message")
    public final class GreedyThenFuture {

        @Execute
        public void run(TestCommandSource source, @Named("text") @Greedy(limit = 3) String text, @Named("value") CompletableFuture<Lookup> value) {
            received = value;
            value.join();
        }
    }

    @RootCommand("two")
    public final class FutureAndNumber {

        @Execute
        public void run(TestCommandSource source, @Named("value") CompletableFuture<Lookup> value, @Named("number") int number) {
            received = value;
        }
    }

    @Test
    void anotherPathwayRunsWithoutTheFailureOfTheFuture() {
        imperat.registerCommand(new Overloaded());

        assertThat(run("overloaded sub 5").hasFailed()).isFalse();

        settle();
        assertThat(receivedOther).isEqualTo(5);
        assertThat(messages).isEmpty();
    }

    @Test
    void aFutureAfterAGreedyArgumentIsReportedOnce() {
        imperat.registerCommand(new GreedyThenFuture());

        run("message hello missing");

        assertThat(received).isNotNull();
        assertReportedOnce("missing");
    }

    /** An inner type that takes every remaining token, so that the one-token probe of a greedy argument sees other input. */
    record Words(List<String> words) {

    }

    private static final class WordsType extends ArgumentType<TestCommandSource, Words> {

        WordsType() {
            super(Words.class);
        }

        @Override
        public Words parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull Cursor<TestCommandSource> cursor) throws CommandException {
            List<String> words = new ArrayList<>();
            while (cursor.hasNext()) {
                words.add(cursor.next());
            }
            if (words.size() < 2 || words.contains("bad")) {
                throw new LookupException(String.join(" ", words));
            }
            return new Words(words);
        }

        @Override
        public boolean isGreedy(Argument<TestCommandSource> argument) {
            return true;
        }
    }

    @RootCommand("greedy")
    public final class GreedyThenGreedyFuture {

        @Execute
        public void run(TestCommandSource source, @Named("text") @Greedy(limit = 3) String text, @Named("words") CompletableFuture<Words> words) {
            receivedOther = words;
        }
    }

    @Test
    void theProbeOfAGreedyArgumentIsNotReported() {
        imperat.config().registerArgType(Words.class, new WordsType());
        imperat.registerCommand(new GreedyThenGreedyFuture());

        assertThat(run("greedy hello one two").hasFailed()).isFalse();

        settle();
        assertThat(((CompletableFuture<?>) receivedOther).join()).isEqualTo(new Words(List.of("one", "two")));
        assertThat(messages).isEmpty();
    }

    @Test
    void onlyTheParseAfterTheProbeOfAGreedyArgumentIsReported() {
        imperat.config().registerArgType(Words.class, new WordsType());
        imperat.registerCommand(new GreedyThenGreedyFuture());

        assertThat(run("greedy hello one bad").hasFailed()).isFalse();

        assertThat((CompletableFuture<?>) receivedOther).isNotNull();
        assertReportedOnce("one bad");
    }

    // A command whose root has an optional argument is parsed twice: with that argument, and without it.

    @RootCommand("item")
    public final class NumberAfterAnOptionalPage {

        @Execute
        public void list(TestCommandSource source, @Named("page") @studio.mevera.imperat.annotations.types.Optional Integer page) {
        }

        @Execute
        public void rename(TestCommandSource source, @Named("id") CompletableFuture<Integer> id, @Named("name") String name) {
            receivedOther = "rename " + id.join() + " to " + name;
        }
    }

    @Test
    void aValidCommandReportsNothingForTheOtherPosition() {
        imperat.registerCommand(new NumberAfterAnOptionalPage());

        assertThat(run("item 5 sword").hasFailed()).isFalse();

        settle();
        assertThat(receivedOther).isEqualTo("rename 5 to sword");
        assertThat(messages).isEmpty();
        assertThat(printed).isEmpty();
    }

    private void registerWithAnOptionalPage(String name, List<Argument<TestCommandSource>> arguments) {
        Argument<TestCommandSource> page = Argument.<TestCommandSource>optionalInt("page").build();
        imperat.registerSimpleCommand(
                Command.create(imperat, name)
                        .pathway(CommandPathway.<TestCommandSource>builder().arguments(page).execute((source, context) -> {
                        }))
                        .pathway(CommandPathway.<TestCommandSource>builder().arguments(arguments)
                                         .execute((source, context) -> receivedOther = context.getArgument("value")))
                        .build()
        );
    }

    private Map<String, ArgumentType<TestCommandSource, ?>> typesWithAFuture() {
        return Map.of(
                "future", ArgumentTypes.future(new TypeWrap<CompletableFuture<Lookup>>() {
                }, new LookupType()),
                "optional", ArgumentTypes.optional(new TypeWrap<Optional<CompletableFuture<Lookup>>>() {
                }, ArgumentTypes.future(new TypeWrap<>() {
                }, new LookupType())),
                "either", ArgumentTypes.either(new TypeWrap<Either<CompletableFuture<Lookup>, Integer>>() {
                }, new TypeWrap<>() {
                }, new TypeWrap<>() {
                }),
                "holder", new HolderType(),
                "private", new PrivateArgumentHolderType()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"future", "optional", "either", "holder", "private"})
    void onlyTheFailureAtThePositionTheHandlerReceivesIsReported(String type) {
        Argument<TestCommandSource> value = Argument.required("value", typesWithAFuture().get(type)).build();
        Argument<TestCommandSource> text = Argument.<TestCommandSource>requiredText("text").build();
        registerWithAnOptionalPage("first", List.of(value, text));
        registerWithAnOptionalPage("second", List.of(value));

        assertThat(run("first 5 missing").hasFailed()).isFalse();
        assertThat(receivedOther).isNotNull();
        assertReportedOnce("5");

        messages.clear();
        receivedOther = null;
        assertThat(run("second 5 missing").hasFailed()).isFalse();
        assertThat(receivedOther).isNotNull();
        assertReportedOnce("missing");
    }

    @RootCommand("repeated")
    public final class RepeatedFlag {

        @Execute
        public void parent(TestCommandSource source, @Flag("value") CompletableFuture<Lookup> value) {
        }

        @SubCommand("sub")
        public void sub(TestCommandSource source, @Named("number") int number, @Flag("value") CompletableFuture<Lookup> value) {
            received = value;
        }
    }

    @Test
    void aFlagValueThatALaterOneReplacesIsNotReported() {
        imperat.registerCommand(new RepeatedFlag());

        assertThat(run("repeated -value missing sub 5 -value ok").hasFailed()).isFalse();
        settle();
        assertThat(received.join()).isEqualTo(new Lookup("ok"));
        assertThat(messages).isEmpty();

        assertThat(run("repeated -value ok sub 5 -value missing").hasFailed()).isFalse();
        settle(received);
        assertThat(received).isCompletedExceptionally();
        assertReportedOnce("missing");
    }

    // A line whose flag value can take several tokens is read more than once, until the rest of the line matches.

    @RootCommand("tagged")
    public final class FutureNextToAFlagOfSeveralTokens {

        @Execute
        public void run(TestCommandSource source, @Named("value") CompletableFuture<Lookup> value, @Flag("tags") List<String> tags) {
            received = value;
            receivedOther = tags;
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"tagged -tags a b missing", "tagged missing -tags a b"})
    void aFutureNextToAFlagOfSeveralTokensIsReportedOnce(String line) {
        imperat.registerCommand(new FutureNextToAFlagOfSeveralTokens());

        assertThat(run(line).hasFailed()).isFalse();

        assertThat(receivedOther).isEqualTo(List.of("a", "b"));
        settle(received);
        assertThat(received).isCompletedExceptionally();
        assertReportedOnce("missing");
    }

    @RootCommand("lookups")
    public final class FlagWithSeveralFutures {

        @Execute
        public void run(TestCommandSource source, @Named("number") int number, @Flag("values") List<CompletableFuture<Lookup>> values) {
            receivedOther = List.copyOf(values);
        }
    }

    @Test
    void onlyTheFuturesOfTheFlagValueThatTheHandlerReceivesAreReported() {
        imperat.registerCommand(new FlagWithSeveralFutures());

        assertThat(run("lookups -values first ok second 5").hasFailed()).isFalse();

        settle();
        assertThat((List<?>) receivedOther).hasSize(3);
        assertThat(messages).containsExactlyInAnyOrder("no result for first", "no result for second");
        assertThat(printed).isEmpty();
    }

    @RootCommand("samename")
    public final class FlagAndArgumentWithTheSameName {

        @Execute
        public void run(TestCommandSource source, @Named("value") CompletableFuture<Lookup> value, @Named("number") int number,
                @Flag("value") CompletableFuture<Lookup> flag) {
            received = value;
            receivedOther = flag;
        }
    }

    @Test
    void aFlagWithTheNameOfAnArgumentDoesNotReplaceIt() {
        imperat.registerCommand(new FlagAndArgumentWithTheSameName());

        assertThat(run("samename first 5 -value second").hasFailed()).isFalse();

        settle();
        assertThat(received).isNotSameAs(receivedOther);
        assertThat(messages).containsExactlyInAnyOrder("no result for first", "no result for second");
    }

    /** Runs another command while its own argument is parsed. */
    private final class NestedCommandType extends SimpleArgumentType<TestCommandSource, Integer> {

        @Override
        public Integer parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull String input) {
            run("lookup " + input);
            return 1;
        }
    }

    @Test
    void aCommandThatRunsWhileAnotherIsParsedReportsItsFailure() {
        imperat.registerSimpleCommand(
                Command.create(imperat, "outer")
                        .pathway(CommandPathway.<TestCommandSource>builder()
                                         .arguments(Argument.required("value", new NestedCommandType()).build())
                                         .execute((source, context) -> receivedOther = context.getArgument("value")))
                        .build()
        );
        handler = CompletableFuture::join;

        assertThat(run("outer missing").hasFailed()).isFalse();

        assertThat(receivedOther).isEqualTo(1);
        assertReportedOnce("missing");
    }

    @Test
    void anInvocationThatNeverReachesItsHandlerReportsOnlyItsOwnError() {
        imperat.registerCommand(new FutureAndNumber());

        assertThat(run("two missing notanumber").hasFailed()).isTrue();

        settle();
        assertThat(received).isNull();
        assertThat(messages).containsExactly("Invalid integer format 'notanumber'");
    }

    @Test
    void tabCompletionReportsNothing() {
        imperat.registerCommand(new FutureAndNumber());

        imperat.autoComplete(sender, "two missing ").join();
        imperat.autoComplete(sender, "lookup missing").join();

        settle();
        assertThat(messages).isEmpty();
        assertThat(printed).isEmpty();
    }

    @Test
    void aFailureAProcessorLetsEscapeIsReportedOnce() {
        imperat.getCommand("lookup").addPostProcessor(context -> context.<CompletableFuture<Lookup>>getArgument("value").join());

        assertThat(run("lookup missing").hasFailed()).isTrue();

        assertThat(received).isNull();
        assertReportedOnce("missing");
    }

    // Repeated invocations

    @Test
    void parsesThatFailAtTheSameTimeAreEachReportedOnce() {
        imperat.registerCommand(new Wrapped());
        List<String> expected = new ArrayList<>();

        for (int run = 0; run < 200; run++) {
            String prefix = run + "-";
            List<String> keys = IntStream.range(0, 20).mapToObj(index -> prefix + index).toList();
            keys.forEach(key -> expected.add("no result for " + key));
            assertThat(run("wrapped list " + String.join(" ", keys)).hasFailed()).isTrue();
        }

        settle();
        assertThat(messages).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(printed).isEmpty();
    }

    @Test
    void everyInvocationReportsItsOwnFailure() {
        sharedFailure = new IllegalStateException("shared");
        imperat.config().setErrorHandler(IllegalStateException.class, (error, context) -> context.source().error(error.getMessage()));
        handler = CompletableFuture::join;

        run("lookup shared");
        run("lookup shared");

        settle();
        assertThat(messages).containsExactly("shared", "shared");
    }

    /** Each of them failed, although an exception that its type reuses cannot tell them apart. */
    @Test
    void argumentsThatFailWithTheSameExceptionAreEachReported() {
        sharedFailure = new IllegalStateException("shared");
        imperat.config().setErrorHandler(IllegalStateException.class, (error, context) -> context.source().error(error.getMessage()));
        imperat.registerCommand(new Wrapped());

        assertThat(run("wrapped list shared shared shared").hasFailed()).isTrue();

        settle();
        assertThat(messages).containsExactly("shared", "shared", "shared");
        assertThat(printed).isEmpty();
    }

    /** A plugin may bring its own class for the context that a command is executed with. */
    private static final class CustomContextFactory extends ContextFactory<TestCommandSource> {

        private final ContextFactory<TestCommandSource> defaults = ContextFactory.defaultFactory();

        private record CustomContext(CommandContext<TestCommandSource> context) implements CommandContext<TestCommandSource> {

            @Override
            public Imperat<TestCommandSource> imperat() {
                return context.imperat();
            }

            @Override
            public ImperatConfig<TestCommandSource> imperatConfig() {
                return context.imperatConfig();
            }

            @Override
            public @NotNull Command<TestCommandSource> command() {
                return context.command();
            }

            @Override
            public @NotNull TestCommandSource source() {
                return context.source();
            }

            @Override
            public String getRootCommandLabelUsed() {
                return context.getRootCommandLabelUsed();
            }

            @Override
            public ArgumentInput arguments() {
                return context.arguments();
            }
        }

        @Override
        public @NotNull CommandContext<TestCommandSource> createContext(@NotNull Imperat<TestCommandSource> imperat,
                @NotNull TestCommandSource source, Command<TestCommandSource> command, @NotNull String label, @NotNull ArgumentInput queue) {
            return new CustomContext(defaults.createContext(imperat, source, command, label, queue));
        }

        @Override
        public SuggestionContext<TestCommandSource> createSuggestionContext(@NotNull Imperat<TestCommandSource> imperat,
                @NotNull TestCommandSource source, @NotNull Command<TestCommandSource> command, @NotNull String label,
                @NotNull ArgumentInput queue) {
            return defaults.createSuggestionContext(imperat, source, command, label, queue);
        }

        @Override
        public ExecutionContext<TestCommandSource> createExecutionContext(@NotNull CommandContext<TestCommandSource> plainContext,
                CommandPathway<TestCommandSource> pathway, @NotNull Command<TestCommandSource> lastCommand) {
            return defaults.createExecutionContext(plainContext, pathway, lastCommand);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aContextOfAPluginReportsOnce(boolean async) throws Exception {
        imperat = imperat(TestImperatConfig.builder().contextFactory(new CustomContextFactory()));
        handler = CompletableFuture::join;

        var result = async
                             ? imperat.executeAsync(sender, "lookup missing").toCompletableFuture().get(10, TimeUnit.SECONDS)
                             : run("lookup missing");

        assertThat(result.hasFailed()).isTrue();
        assertReportedOnce("missing");
    }

    @Test
    void aContextOfAPluginReportsOnceIfTheHandlerWrapsTheFailure() {
        imperat = imperat(TestImperatConfig.builder().contextFactory(new CustomContextFactory()));
        handler = value -> {
            try {
                value.join();
            } catch (CompletionException e) {
                throw new IllegalStateException("lookup failed", e);
            }
        };

        assertThat(run("lookup missing").getError()).isInstanceOf(IllegalStateException.class);

        assertReportedOnce("missing");
    }

    @Test
    void anErrorHandlerThatThrowsForAHandlerErrorIsCalledOnce() {
        List<Throwable> handled = new CopyOnWriteArrayList<>();
        imperat.config().setErrorHandler(HandlerException.class, (error, context) -> {
            handled.add(error);
            throw new IllegalStateException("broken error handler");
        });
        handler = value -> {
            throw new HandlerException(null);
        };

        assertThat(catchThrowable(() -> run("lookup ok"))).hasMessage("broken error handler");

        assertThat(handled).hasSize(1);
    }

    @Test
    void aContextThatIsExecutedTwiceReportsTwice() {
        handler = CompletableFuture::join;
        var context = imperat.config().getContextFactory()
                              .createContext(imperat, sender, imperat.getCommand("lookup"), "lookup", ArgumentInput.parse("missing"));

        assertThat(imperat.execute(context).hasFailed()).isTrue();
        assertThat(imperat.execute(context).hasFailed()).isTrue();

        settle();
        assertThat(messages).containsExactly("no result for missing", "no result for missing");
        assertThat(printed).isEmpty();
    }

    /** Some callers run the stages of an execution themselves. */
    @Test
    void anExecutionThatIsDrivenByHand() throws Throwable {
        var contexts = imperat.config().getContextFactory();
        var command = imperat.getCommand("lookup");
        var context = contexts.createExecutionContext(
                contexts.createContext(imperat, sender, command, "lookup", ArgumentInput.parse("missing")), null, command);
        var match = command.execute(context);
        context.setTreeMatch(match);
        context.setDetectedPathway(match.pathway());
        context.parse(match.parsedNodes());
        settle();
        assertThat(messages).isEmpty();

        match.pathway().execute(imperat, sender, context);

        settle(received);
        assertThat(received).isCompletedExceptionally();
        assertReportedOnce("missing");
    }
}
