package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandCoordinator;
import studio.mevera.imperat.command.CommandExecution;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.ExecutionResult;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

/** EXEC-02: the asynchronous result describes the finished handler, and errors are reported once. */
class AsyncExecutionTest {

    private final List<Throwable> reported = new ArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final TestImperat imperat = TestImperatConfig.builder().build();

    @BeforeEach
    void collectReportedErrors() {
        imperat.config().setErrorHandler(RuntimeException.class, (error, context) -> {
            synchronized (reported) {
                reported.add(error);
            }
        });
    }

    @AfterEach
    void shutdown() {
        executor.shutdownNow();
    }

    private void register(CommandCoordinator<TestCommandSource> coordinator, CommandExecution<TestCommandSource> execution) {
        imperat.registerSimpleCommand(Command.create(imperat, "run")
                                              .pathway(CommandPathway.<TestCommandSource>builder()
                                                               .coordinator(coordinator)
                                                               .execute(execution))
                                              .build());
    }

    private CompletableFuture<ExecutionResult<TestCommandSource>> run() {
        return imperat.executeAsync(imperat.createDummySender(), "run").toCompletableFuture();
    }

    private static ExecutionResult<TestCommandSource> get(CompletableFuture<ExecutionResult<TestCommandSource>> future) throws Exception {
        return future.get(10, TimeUnit.SECONDS);
    }

    @Test
    void completesOnlyAfterTheHandlerFinishes() throws Exception {
        var release = new CountDownLatch(1);
        register(CommandCoordinator.async(executor), (source, context) -> await(release));

        var result = run();
        assertThat(result).isNotDone();
        release.countDown();

        assertThat(get(result).hasFailed()).isFalse();
    }

    @Test
    void aHandlerErrorGivesAFailedResultAndIsReportedOnce() throws Exception {
        var boom = new IllegalStateException("boom");
        register(CommandCoordinator.async(executor), (source, context) -> {
            throw boom;
        });

        var result = get(run());

        assertThat(result.hasFailed()).isTrue();
        assertThat(result.getError()).isSameAs(boom);
        assertThat(reported).containsExactly(boom);
    }

    @Test
    void theSynchronousApiStillReportsAsyncHandlerErrorsOnce() throws Exception {
        register(CommandCoordinator.async(executor), (source, context) -> {
            throw new IllegalStateException("boom");
        });

        imperat.execute(imperat.createDummySender(), "run");
        executor.submit(() -> {
        }).get(10, TimeUnit.SECONDS);

        assertThat(reported).hasSize(1);
    }

    @Test
    void aRejectedTaskGivesAFailedResult() throws Exception {
        register(CommandCoordinator.async(executor), (source, context) -> {
        });
        executor.shutdown();

        var result = get(run());

        assertThat(result.getError()).isInstanceOf(RejectedExecutionException.class);
        assertThat(reported).hasSize(1);
    }

    @Test
    void aCancelledTaskGivesAFailedResult() throws Exception {
        register(new CommandCoordinator<>() {
            @Override
            public void coordinate(@NotNull ExecutionContext<TestCommandSource> context,
                    @NotNull CommandExecution<TestCommandSource> execution) {
            }

            @Override
            public CompletionStage<Void> coordinateAsync(@NotNull ExecutionContext<TestCommandSource> context,
                    @NotNull CommandExecution<TestCommandSource> execution) {
                var task = new CompletableFuture<Void>();
                task.cancel(false);
                return task;
            }
        }, (source, context) -> {
        });

        assertThat(get(run()).getError()).isInstanceOf(CancellationException.class);
    }

    @Test
    void theSynchronousCoordinatorCompletesImmediately() {
        register(CommandCoordinator.sync(), (source, context) -> {
        });

        assertThat(run()).isCompleted();
    }

    @Test
    void anUnknownCommandFailsTheStage() {
        var result = run();

        assertThat(result).isCompletedExceptionally();
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("never released");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
