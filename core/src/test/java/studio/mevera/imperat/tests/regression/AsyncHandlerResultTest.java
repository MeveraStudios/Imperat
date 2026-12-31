package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.annotations.types.ExceptionHandler;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.ExplicitReturnResolver;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Shortcut;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandCoordinator;
import studio.mevera.imperat.command.CommandExecution;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.command.returns.BaseReturnResolver;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.ExecutionResult;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** A handler that returns a {@link CompletionStage} has finished when that stage has, and its failure is reported once. */
class AsyncHandlerResultTest {

    private static final String UNHANDLED = "unhandled";

    static final class BanException extends CommandException {

        BanException(String message) {
            super(message);
        }
    }

    private final List<String> messages = new CopyOnWriteArrayList<>();
    private final List<Throwable> printed = new CopyOnWriteArrayList<>();
    private final List<Object> resolved = new CopyOnWriteArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final CompletableFuture<String> pending = new CompletableFuture<>();
    private final TestCommandSource sender = new TestCommandSource(System.out) {
        @Override
        public void sendMsg(String message) {
            messages.add(message);
        }
    };

    /** What the handlers below return. */
    private CompletableFuture<String> returned = pending;
    private UnaryOperator<CompletableFuture<String>> onArgument = UnaryOperator.identity();
    private TestImperat imperat;

    @BeforeEach
    void setUp() {
        imperat = imperat(config -> {
        });
    }

    @AfterEach
    void shutdown() {
        executor.shutdownNow();
    }

    private TestImperat imperat(Consumer<TestImperatConfig> customization) {
        var config = TestImperatConfig.builder()
                             .throwablePrinter(printed::add)
                             .unhandledExceptionMessage(UNHANDLED)
                             .exceptionHandler(BanException.class, (error, context) -> context.source().error(error.getMessage()));
        customization.accept(config);
        var built = config.build();
        built.registerCommand(new Ban());
        return built;
    }

    private void coordinatedBy(CommandCoordinator<TestCommandSource> coordinator) {
        var ban = imperat.getCommand("ban");
        ban.getDedicatedPathways().forEach(pathway -> pathway.setCoordinator(coordinator));
        ban.getSubCommands().forEach(sub -> sub.getDedicatedPathways().forEach(pathway -> pathway.setCoordinator(coordinator)));
    }

    @RootCommand("ban")
    public final class Ban {

        @Execute
        public CompletableFuture<String> run(TestCommandSource source) {
            return returned;
        }

        @SubCommand("stage")
        @Shortcut("banstage")
        public CompletionStage<String> stage(TestCommandSource source) {
            return returned.minimalCompletionStage();
        }

        @SubCommand("throw")
        public CompletableFuture<String> fail(TestCommandSource source) throws BanException {
            throw new BanException("thrown");
        }

        @SubCommand("nothing")
        public void nothing(TestCommandSource source) {
            messages.add("ran");
        }

        @SubCommand("text")
        public String text(TestCommandSource source) {
            messages.add("ran");
            return "text";
        }
    }

    private CompletableFuture<ExecutionResult<TestCommandSource>> executeAsync(String line) {
        return imperat.executeAsync(sender, line).toCompletableFuture();
    }

    private ExecutionResult<TestCommandSource> resultOf(String line) throws Exception {
        return get(executeAsync(line));
    }

    private static <T> T get(CompletableFuture<T> future) throws Exception {
        return future.get(10, TimeUnit.SECONDS);
    }

    /** Waits for what the single worker has been given so far. */
    private void settleExecutor() throws Exception {
        executor.submit(() -> {
        }).get(10, TimeUnit.SECONDS);
    }

    private void assertFailedAndReportedOnce(ExecutionResult<TestCommandSource> result, Throwable error, String message) {
        assertThat(result.hasFailed()).isTrue();
        assertThat(result.getError()).isSameAs(error);
        assertThat(messages).containsExactly(message);
        assertThat(printed).isEmpty();
    }

    // executeAsync

    @ParameterizedTest
    @ValueSource(strings = {"ban", "ban stage", "banstage"})
    void theResultWaitsForTheReturnedStage(String line) throws Exception {
        var result = executeAsync(line);
        assertThat(result).isNotDone();

        pending.complete("done");

        assertThat(get(result).hasFailed()).isFalse();
        assertThat(messages).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ban", "ban stage", "banstage"})
    void aStageThatFailsLaterFailsTheResult(String line) throws Exception {
        var error = new BanException("database is down");
        var result = executeAsync(line);
        assertThat(messages).isEmpty();

        pending.completeExceptionally(error);

        assertFailedAndReportedOnce(get(result), error, "database is down");
    }

    @Test
    void aStageThatHasFailedBeforeItIsReturned() throws Exception {
        var error = new BanException("database is down");
        returned = CompletableFuture.failedFuture(error);

        assertFailedAndReportedOnce(resultOf("ban"), error, "database is down");
    }

    @Test
    void theResultHoldsWhatACompletionExceptionWraps() throws Exception {
        var error = new BanException("database is down");
        returned = pending.thenApply(String::trim).thenApply(String::length).thenApply(String::valueOf);
        var result = executeAsync("ban");

        pending.completeExceptionally(error);

        assertFailedAndReportedOnce(get(result), error, "database is down");
    }

    @Test
    void theResultHoldsWhatNestedCompletionExceptionsWrap() throws Exception {
        var error = new BanException("database is down");
        returned = CompletableFuture.failedFuture(new CompletionException(new CompletionException(error)));

        assertFailedAndReportedOnce(resultOf("ban"), error, "database is down");
    }

    @Test
    void aCompletionExceptionWithoutACauseIsTheErrorItself() throws Exception {
        var error = new CompletionException("no cause", null);
        returned = CompletableFuture.failedFuture(error);

        var result = resultOf("ban");

        assertThat(result.getError()).isSameAs(error);
        assertThat(printed).containsExactly(error);
        assertThat(messages).containsExactly(UNHANDLED);
    }

    @Test
    void anErrorThatNobodyHandlesIsPrintedOnce() throws Exception {
        var error = new IllegalStateException("bug");
        returned = CompletableFuture.failedFuture(error);

        assertThat(resultOf("ban").getError()).isSameAs(error);

        assertThat(printed).containsExactly(error);
        assertThat(messages).containsExactly(UNHANDLED);
    }

    @Test
    void aCancelledStageIsAFailure() throws Exception {
        var result = executeAsync("ban");

        pending.cancel(false);

        assertThat(get(result).getError()).isInstanceOf(CancellationException.class);
        assertThat(printed).singleElement().isInstanceOf(CancellationException.class);
        assertThat(messages).containsExactly(UNHANDLED);
    }

    @Test
    void aPluginMayKeepQuietAboutACancelledStage() throws Exception {
        imperat.config().setErrorHandler(CancellationException.class, (error, context) -> {
        });
        returned = pending.thenApply(String::trim);
        var result = executeAsync("ban");

        pending.cancel(false);

        assertThat(get(result).getError()).isInstanceOf(CancellationException.class);
        assertThat(printed).isEmpty();
        assertThat(messages).isEmpty();
    }

    @Test
    void aHandlerThatReturnsNullHasFinished() throws Exception {
        returned = null;

        assertThat(resultOf("ban").hasFailed()).isFalse();
        assertThat(imperat.execute(sender, "ban").hasFailed()).isFalse();

        assertThat(messages).isEmpty();
        assertThat(printed).isEmpty();
    }

    @Test
    void aHandlerThatThrowsInsteadOfReturningAStage() throws Exception {
        var result = resultOf("ban throw");

        assertThat(result.getError()).isInstanceOf(BanException.class);
        assertThat(imperat.execute(sender, "ban throw").getError()).isInstanceOf(BanException.class);
        assertThat(messages).containsExactly("thrown", "thrown");
    }

    @Test
    void cancellingTheResultDoesNotCancelTheStageOfTheHandler() {
        executeAsync("ban").cancel(true);

        assertThat(pending).isNotDone();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ban nothing", "ban text"})
    void aHandlerThatReturnsSomethingElseHasFinishedWhenItReturns(String line) {
        assertThat(executeAsync(line)).isCompletedWithValueMatching(result -> !result.hasFailed());
        assertThat(imperat.execute(sender, line).hasFailed()).isFalse();

        assertThat(messages).containsExactly("ran", "ran");
    }

    // execute

    @ParameterizedTest
    @ValueSource(strings = {"ban", "ban stage", "banstage"})
    void theSynchronousApiDoesNotWaitAndReportsTheFailureOnce(String line) {
        assertThat(imperat.execute(sender, line).hasFailed()).isFalse();
        assertThat(messages).isEmpty();

        pending.completeExceptionally(new BanException("database is down"));

        assertThat(messages).containsExactly("database is down");
        assertThat(printed).isEmpty();
    }

    @Test
    void theSynchronousApiReportsAStageThatHasFailedBeforeItIsReturned() {
        returned = CompletableFuture.failedFuture(new CompletionException(new BanException("database is down")));

        assertThat(imperat.execute(sender, "ban").hasFailed()).isFalse();

        assertThat(messages).containsExactly("database is down");
        assertThat(printed).isEmpty();
    }

    @Test
    void theSynchronousApiHandsTheUnwrappedErrorToTheErrorHandling() {
        var error = new IllegalStateException("bug");
        returned = pending.thenApply(String::trim);
        imperat.execute(sender, "ban");

        pending.completeExceptionally(error);

        assertThat(printed).containsExactly(error);
        assertThat(messages).containsExactly(UNHANDLED);
    }

    @Test
    void theSynchronousApiSaysNothingAboutAStageThatSucceeds() {
        imperat.execute(sender, "ban");

        pending.complete("done");

        assertThat(messages).isEmpty();
        assertThat(printed).isEmpty();
    }

    /** Nobody could see that error otherwise: it is thrown on the thread that completes the stage. */
    @Test
    void anErrorHandlerThatThrowsIsPrinted() {
        imperat.config().setErrorHandler(BanException.class, (error, context) -> {
            throw new IllegalStateException("broken error handler");
        });
        imperat.execute(sender, "ban");

        pending.completeExceptionally(new BanException("database is down"));

        assertThat(printed).singleElement().satisfies(error -> assertThat(error).hasMessage("broken error handler"));
    }

    // Coordinators

    @Test
    void anExecutorCoordinatorWaitsWithoutOccupyingItsThread() throws Exception {
        coordinatedBy(CommandCoordinator.async(executor));

        var result = executeAsync("ban");
        settleExecutor();
        assertThat(result).isNotDone();
        var error = new BanException("database is down");
        pending.completeExceptionally(error);

        assertFailedAndReportedOnce(get(result), error, "database is down");
    }

    @Test
    void anExecutorCoordinatorReportsTheFailureToTheSynchronousApi() throws Exception {
        coordinatedBy(CommandCoordinator.async(executor));

        imperat.execute(sender, "ban");
        settleExecutor();
        pending.completeExceptionally(new BanException("database is down"));

        assertThat(messages).containsExactly("database is down");
    }

    /** As plugins that were compiled against an earlier version have them. */
    private enum CustomCoordinator implements CommandCoordinator<TestCommandSource> {
        RUNS_THE_HANDLER {
            @Override
            public void coordinate(@NotNull ExecutionContext<TestCommandSource> context,
                    @NotNull CommandExecution<TestCommandSource> execution) throws CommandException {
                execution.execute(context.source(), context);
            }
        },
        TELLS_WHEN_THE_HANDLER_HAS_RETURNED {
            @Override
            public void coordinate(@NotNull ExecutionContext<TestCommandSource> context,
                    @NotNull CommandExecution<TestCommandSource> execution) {
                coordinateAsync(context, execution);
            }

            @Override
            public CompletionStage<Void> coordinateAsync(@NotNull ExecutionContext<TestCommandSource> context,
                    @NotNull CommandExecution<TestCommandSource> execution) {
                var returned = new CompletableFuture<Void>();
                ForkJoinPool.commonPool().execute(() -> {
                    try {
                        execution.execute(context.source(), context);
                        returned.complete(null);
                    } catch (Throwable error) {
                        returned.completeExceptionally(error);
                    }
                });
                return returned;
            }
        }
    }

    @ParameterizedTest
    @EnumSource
    void aCoordinatorOfAPluginNeedsNoChange(CustomCoordinator coordinator) throws Exception {
        coordinatedBy(coordinator);

        var result = executeAsync("ban");
        assertThat(ForkJoinPool.commonPool().awaitQuiescence(10, TimeUnit.SECONDS)).isTrue();
        assertThat(result).isNotDone();
        var error = new BanException("database is down");
        pending.completeExceptionally(error);

        assertFailedAndReportedOnce(get(result), error, "database is down");
    }

    @ParameterizedTest
    @EnumSource
    void aCoordinatorOfAPluginReportsToTheSynchronousApi(CustomCoordinator coordinator) {
        coordinatedBy(coordinator);

        imperat.execute(sender, "ban");
        assertThat(ForkJoinPool.commonPool().awaitQuiescence(10, TimeUnit.SECONDS)).isTrue();
        pending.completeExceptionally(new BanException("database is down"));

        assertThat(messages).containsExactly("database is down");
    }

    /** For example to let the next command of a player start only when the last one has finished. */
    @Test
    void aCoordinatorThatWaitsForTheStageItself() throws Exception {
        List<String> events = new ArrayList<>();
        coordinatedBy(new CommandCoordinator<>() {
            @Override
            public void coordinate(@NotNull ExecutionContext<TestCommandSource> context,
                    @NotNull CommandExecution<TestCommandSource> execution) {
                throw new AssertionError("not used");
            }

            @Override
            public CompletionStage<Void> coordinateAsync(@NotNull ExecutionContext<TestCommandSource> context,
                    @NotNull CommandExecution<TestCommandSource> execution) {
                try {
                    return execution.executeAsync(context.source(), context).whenComplete((ignored, error) -> events.add("finished"));
                } catch (CommandException e) {
                    return CompletableFuture.failedFuture(e);
                }
            }
        });

        var result = executeAsync("ban");
        assertThat(result).isNotDone();
        assertThat(events).isEmpty();
        var error = new BanException("database is down");
        pending.completeExceptionally(error);

        assertFailedAndReportedOnce(get(result), error, "database is down");
        assertThat(events).containsExactly("finished");
    }

    /** Like {@code CompletableFuture.get()} and {@code join()}, which wrap a failure once more. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aCoordinatorThatWrapsTheFailureOfAResolver(boolean wrappedTwice) throws Exception {
        imperat.config().registerReturnResolver(CompletableFuture.class, new Recorder<CompletableFuture<?>>(CompletableFuture.class));
        coordinatedBy(new CommandCoordinator<>() {
            @Override
            public void coordinate(@NotNull ExecutionContext<TestCommandSource> context,
                    @NotNull CommandExecution<TestCommandSource> execution) {
                throw new AssertionError("not used");
            }

            @Override
            public CompletionStage<Void> coordinateAsync(@NotNull ExecutionContext<TestCommandSource> context,
                    @NotNull CommandExecution<TestCommandSource> execution) {
                try {
                    return execution.executeAsync(context.source(), context).handle((ignored, error) -> {
                        var wrapped = new ExecutionException(error);
                        throw new CompletionException(wrappedTwice ? new CompletionException(wrapped) : wrapped);
                    });
                } catch (CommandException e) {
                    return CompletableFuture.failedFuture(e);
                }
            }
        });
        var error = new BanException("database is down");

        var result = executeAsync("ban");
        pending.completeExceptionally(error);

        assertThat(get(result).getError()).isSameAs(error);
        assertThat(messages).containsExactly("resolver: database is down");
        assertThat(printed).isEmpty();
    }

    /** Nothing says when such a handler starts, so its result cannot wait. The failure must not get lost, though. */
    @Test
    void aCoordinatorThatRunsTheHandlerLaterWithoutSayingSo() throws Exception {
        List<Callable<?>> later = new ArrayList<>();
        coordinatedBy((context, execution) -> later.add(() -> {
            execution.execute(context.source(), context);
            return null;
        }));

        assertThat(resultOf("ban").hasFailed()).isFalse();
        later.getFirst().call();
        pending.completeExceptionally(new BanException("database is down"));

        assertThat(messages).containsExactly("database is down");
    }

    @Test
    void aCoordinatorThatDoesNotRunTheHandler() throws Exception {
        coordinatedBy((context, execution) -> {
        });

        assertThat(resultOf("ban").hasFailed()).isFalse();
    }

    @Test
    void aCoordinatorThatDealsWithWhatTheHandlerThrows() throws Exception {
        coordinatedBy((context, execution) -> {
            try {
                execution.execute(context.source(), context);
            } catch (BanException e) {
                context.source().reply("coordinator: " + e.getMessage());
            }
        });

        assertThat(resultOf("ban throw").hasFailed()).isFalse();

        assertThat(messages).containsExactly("coordinator: thrown");
    }

    @Test
    void aCoordinatorThatRunsTheHandlerTwiceReportsEveryFailure() throws Exception {
        coordinatedBy((context, execution) -> {
            execution.execute(context.source(), context);
            returned = CompletableFuture.failedFuture(new BanException("second"));
            execution.execute(context.source(), context);
        });
        returned = CompletableFuture.failedFuture(new BanException("first"));

        assertThat(resultOf("ban").getError()).hasMessage("first");

        assertThat(messages).containsExactlyInAnyOrder("first", "second");
    }

    /** Runs the handler up to three times, until it does not throw. */
    private static void retry(ExecutionContext<TestCommandSource> context, CommandExecution<TestCommandSource> execution)
            throws CommandException {
        for (int attempt = 1; ; attempt++) {
            try {
                execution.execute(context.source(), context);
                return;
            } catch (BanException e) {
                if (attempt == 3) {
                    throw e;
                }
            }
        }
    }

    /** Its first attempts throw, and the next one returns the pending stage. */
    @RootCommand("flaky")
    public final class Flaky {

        private int failingAttempts;

        @Execute
        public CompletableFuture<String> run(TestCommandSource source) throws BanException {
            if (failingAttempts-- > 0) {
                throw new BanException("try again");
            }
            return returned;
        }
    }

    private void registerFlaky(int failingAttempts) {
        var flaky = new Flaky();
        flaky.failingAttempts = failingAttempts;
        imperat.registerCommand(flaky);
        imperat.getCommand("flaky").getDedicatedPathways()
                .forEach(pathway -> pathway.setCoordinator(AsyncHandlerResultTest::retry));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void theResultWaitsForTheAttemptThatDoesNotThrow(int failingAttempts) throws Exception {
        registerFlaky(failingAttempts);

        var result = executeAsync("flaky");
        assertThat(result).isNotDone();
        pending.complete("done");

        assertThat(get(result).hasFailed()).isFalse();
        assertThat(messages).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void theResultFailsWithTheAttemptThatDoesNotThrow(int failingAttempts) throws Exception {
        registerFlaky(failingAttempts);
        var error = new BanException("database is down");

        var result = executeAsync("flaky");
        pending.completeExceptionally(error);

        assertFailedAndReportedOnce(get(result), error, "database is down");
    }

    @Test
    void aCoordinatorThatGivesUpRetrying() throws Exception {
        registerFlaky(3);

        assertThat(resultOf("flaky").getError()).hasMessage("try again");

        assertThat(messages).containsExactly("try again");
    }

    /** The result already waits for that run, which has nothing left to wait for when it throws. */
    @Test
    void aHandlerThatThrowsAfterItsCoordinatorIsDone() throws Exception {
        var started = new CompletableFuture<Void>();
        var release = new CompletableFuture<Void>();
        imperat.registerSimpleCommand(Command.create(imperat, "custom").pathway(
                CommandPathway.<TestCommandSource>builder().execute((source, context) -> {
                    started.complete(null);
                    release.join();
                    throw new BanException("thrown");
                })).build());
        imperat.getCommand("custom").getDedicatedPathways().forEach(pathway -> pathway.setCoordinator((context, execution) -> {
            executor.submit(() -> {
                execution.execute(context.source(), context);
                return null;
            });
            started.join();
        }));

        var result = executeAsync("custom");
        assertThat(result).isNotDone();
        release.complete(null);

        assertThat(get(result).hasFailed()).isFalse();
    }

    /** For example because of a deadline. The result does not wait any longer, so the failure is reported on its own. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aStageThatFailsAfterItsCoordinatorHas(boolean resolved) throws Exception {
        if (resolved) {
            imperat.config().registerReturnResolver(CompletableFuture.class, new Recorder<CompletableFuture<?>>(CompletableFuture.class));
        }
        imperat.config().setErrorHandler(IllegalStateException.class, (error, context) -> context.source().error(error.getMessage()));
        coordinatedBy((context, execution) -> {
            execution.execute(context.source(), context);
            throw new IllegalStateException("too late");
        });

        assertThat(resultOf("ban").getError()).hasMessage("too late");
        assertThat(messages).containsExactly("too late");
        pending.completeExceptionally(new BanException("database is down"));

        assertThat(messages).containsExactly("too late", resolved ? "resolver: database is down" : "database is down");
        assertThat(printed).isEmpty();
    }

    // Programmatic commands

    @Test
    void anExecutionThatTellsWhenItHasFinished() throws Exception {
        imperat.registerSimpleCommand(Command.create(imperat, "custom").pathway(
                CommandPathway.<TestCommandSource>builder().execute(new CommandExecution<>() {
                    @Override
                    public void execute(TestCommandSource source, ExecutionContext<TestCommandSource> context) {
                        messages.add("not used");
                    }

                    @Override
                    public CompletionStage<Void> executeAsync(TestCommandSource source, ExecutionContext<TestCommandSource> context) {
                        return pending.thenAccept(value -> {
                        });
                    }
                })).build());

        var result = executeAsync("custom");
        assertThat(result).isNotDone();
        var error = new BanException("database is down");
        pending.completeExceptionally(error);

        assertFailedAndReportedOnce(get(result), error, "database is down");
    }

    // Return resolvers

    private final class Recorder<T> extends BaseReturnResolver<TestCommandSource, T> {

        Recorder(Class<?> type) {
            super(type);
        }

        @Override
        public void handle(ExecutionContext<TestCommandSource> context, MethodElement method, T value) {
            resolved.add(value);
            if (value instanceof CompletableFuture<?> future) {
                future.exceptionally(error -> {
                    context.source().error("resolver: " + error.getMessage());
                    return null;
                });
            }
        }
    }

    @Test
    void aReturnResolverReportsTheFailureItself() {
        imperat.config().registerReturnResolver(CompletableFuture.class, new Recorder<CompletableFuture<?>>(CompletableFuture.class));

        assertThat(imperat.execute(sender, "ban").hasFailed()).isFalse();
        pending.completeExceptionally(new BanException("database is down"));

        assertThat(resolved).singleElement().isSameAs(pending);
        assertThat(messages).containsExactly("resolver: database is down");
        assertThat(printed).isEmpty();
    }

    @Test
    void theResultWaitsForAStageThatAReturnResolverDealsWith() throws Exception {
        imperat.config().registerReturnResolver(CompletableFuture.class, new Recorder<CompletableFuture<?>>(CompletableFuture.class));

        var result = executeAsync("ban");
        assertThat(resolved).singleElement().isSameAs(pending);
        assertThat(result).isNotDone();
        var error = new BanException("database is down");
        pending.completeExceptionally(error);

        assertFailedAndReportedOnce(get(result), error, "resolver: database is down");
    }

    @Test
    void aReturnResolverOfAnotherTypeDoesNotDealWithTheStage() throws Exception {
        imperat.config().registerReturnResolver(String.class, new Recorder<String>(String.class));
        var error = new BanException("database is down");
        returned = CompletableFuture.failedFuture(error);

        assertFailedAndReportedOnce(resultOf("ban"), error, "database is down");
        assertThat(resolved).isEmpty();
        assertThat(resultOf("ban text").hasFailed()).isFalse();
        assertThat(resolved).containsExactly("text");
    }

    @Test
    void aReturnResolverGetsNull() throws Exception {
        List<Object> values = new ArrayList<>();
        imperat.config().registerReturnResolver(CompletableFuture.class,
                new BaseReturnResolver<TestCommandSource, CompletableFuture<?>>(CompletableFuture.class) {
                    @Override
                    public void handle(ExecutionContext<TestCommandSource> context, MethodElement method, CompletableFuture<?> value) {
                        values.add(value);
                    }
                });
        returned = null;

        assertThat(resultOf("ban").hasFailed()).isFalse();

        assertThat(values).hasSize(1).containsOnlyNulls();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aReturnResolverThatThrows(boolean async) throws Exception {
        var error = new IllegalStateException("broken resolver");
        imperat.config().registerReturnResolver(CompletableFuture.class,
                new BaseReturnResolver<TestCommandSource, CompletableFuture<?>>(CompletableFuture.class) {
                    @Override
                    public void handle(ExecutionContext<TestCommandSource> context, MethodElement method, CompletableFuture<?> value) {
                        throw error;
                    }
                });

        var result = async ? resultOf("ban") : imperat.execute(sender, "ban");

        assertThat(result.getError()).isSameAs(error);
        assertThat(printed).containsExactly(error);
        assertThat(messages).containsExactly(UNHANDLED);
    }

    public static final class QuietResolver extends BaseReturnResolver<TestCommandSource, CompletableFuture<?>> {

        public QuietResolver() {
            super(CompletableFuture.class);
        }

        @Override
        public void handle(ExecutionContext<TestCommandSource> context, MethodElement method, CompletableFuture<?> value) {
            context.source().reply("resolved");
        }
    }

    @RootCommand("explicit")
    public final class Explicit {

        @Execute
        @ExplicitReturnResolver(QuietResolver.class)
        public CompletableFuture<String> run(TestCommandSource source) {
            return returned;
        }
    }

    @Test
    void anExplicitReturnResolverIsLeftAlone() throws Exception {
        imperat.registerCommand(new Explicit());
        var error = new BanException("database is down");

        imperat.execute(sender, "explicit");
        var result = executeAsync("explicit");
        assertThat(result).isNotDone();
        pending.completeExceptionally(error);

        assertThat(get(result).getError()).isSameAs(error);
        assertThat(messages).containsExactly("resolved", "resolved");
        assertThat(printed).isEmpty();
    }

    // Error handlers of commands

    @RootCommand("parent")
    public final class WithSubCommand {

        @SubCommand("child")
        public final class Child {

            @Execute
            public CompletableFuture<String> run(TestCommandSource source) {
                return returned;
            }

            @ExceptionHandler(BanException.class)
            public void onFailure(BanException error, CommandContext<TestCommandSource> context) {
                context.source().error("child: " + error.getMessage());
            }
        }
    }

    @Test
    void theHandlerOfTheSubCommandReportsTheFailure() {
        imperat.registerCommand(new WithSubCommand());

        imperat.execute(sender, "parent child");
        pending.completeExceptionally(new BanException("database is down"));

        assertThat(messages).containsExactly("child: database is down");
    }

    // The failure of a future argument

    private final class NameType extends SimpleArgumentType<TestCommandSource, String> {

        @Override
        public String parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull String input) throws CommandException {
            throw new BanException("no player named " + input);
        }
    }

    @RootCommand("lookup")
    public final class WithFutureArgument {

        @Execute
        public CompletableFuture<String> run(TestCommandSource source, @Named("name") CompletableFuture<String> name) {
            returned = onArgument.apply(name);
            return returned;
        }
    }

    private void registerLookup() {
        imperat = imperat(config -> config.argType(String.class, new NameType()));
        imperat.registerCommand(new WithFutureArgument());
    }

    private static List<UnaryOperator<CompletableFuture<String>>> uses() {
        return List.of(
                UnaryOperator.identity(),
                name -> name.thenApply(String::trim).thenApply(String::strip),
                name -> CompletableFuture.supplyAsync(name::join),
                name -> CompletableFuture.allOf(name, name.thenApply(String::trim)).thenApply(ignored -> "done")
        );
    }

    @ParameterizedTest
    @MethodSource("uses")
    void aFailedArgumentThatTheHandlerReturnsIsReportedOnce(UnaryOperator<CompletableFuture<String>> use) throws Exception {
        registerLookup();
        onArgument = use;

        var result = resultOf("lookup bob");

        assertThat(result.getError()).isInstanceOf(BanException.class).hasMessage("no player named bob");
        assertThat(ForkJoinPool.commonPool().awaitQuiescence(10, TimeUnit.SECONDS)).isTrue();
        assertThat(messages).containsExactly("no player named bob");
        assertThat(printed).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("uses")
    void aFailedArgumentThatTheHandlerReturnsIsReportedOnceByTheSynchronousApi(UnaryOperator<CompletableFuture<String>> use) {
        registerLookup();
        onArgument = use;

        assertThat(imperat.execute(sender, "lookup bob").hasFailed()).isFalse();

        assertThat(returned).failsWithin(10, TimeUnit.SECONDS);
        assertThat(ForkJoinPool.commonPool().awaitQuiescence(10, TimeUnit.SECONDS)).isTrue();
        assertThat(messages).containsExactly("no player named bob");
        assertThat(printed).isEmpty();
    }

    @Test
    void anErrorThatTheStageRaisesBecauseOfAFailedArgument() throws Exception {
        registerLookup();
        onArgument = name -> name.handle((value, failure) -> {
            throw new CompletionException(new BanException("cannot ban nobody"));
        });

        assertThat(resultOf("lookup bob").getError()).hasMessage("cannot ban nobody");

        assertThat(messages).containsExactly("no player named bob", "cannot ban nobody");
    }
}
