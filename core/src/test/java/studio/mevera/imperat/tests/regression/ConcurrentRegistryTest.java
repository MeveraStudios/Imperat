package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.RepeatedTest;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

/** CON-02: readers must always see a complete registry, and no concurrent registration may be lost. */
class ConcurrentRegistryTest {

    private static final int WRITERS = 4;
    private static final int PER_WRITER = 100;

    private static Command<TestCommandSource> command(TestImperat imperat, String name) {
        return Command.create(imperat, name)
                       .pathway(CommandPathway.<TestCommandSource>builder().execute((source, context) -> {
                       }))
                       .build();
    }

    @RepeatedTest(5)
    void concurrentRegistrationAndLookup() throws Exception {
        var imperat = TestImperatConfig.builder().build();
        imperat.registerSimpleCommand(command(imperat, "stable"));
        List<List<Command<TestCommandSource>>> batches = new ArrayList<>();
        for (int w = 0; w < WRITERS; w++) {
            List<Command<TestCommandSource>> batch = new ArrayList<>();
            for (int i = 0; i < PER_WRITER; i++) {
                batch.add(command(imperat, "w" + w + "c" + i));
            }
            batches.add(batch);
        }

        var executor = Executors.newFixedThreadPool(WRITERS + 1);
        try {
            var barrier = new CyclicBarrier(WRITERS + 1);
            var writers = batches.stream().map(batch -> CompletableFuture.runAsync(() -> {
                await(barrier);
                batch.forEach(imperat::registerSimpleCommand);
            }, executor)).toArray(CompletableFuture[]::new);
            var reader = CompletableFuture.runAsync(() -> {
                await(barrier);
                for (int i = 0; i < 2_000; i++) {
                    assertThat(imperat.getCommand("stable")).isNotNull();
                    for (var registered : imperat.getRegisteredCommands()) {
                        assertThat(registered).isNotNull();
                    }
                }
            }, executor);

            CompletableFuture.allOf(writers).get(60, TimeUnit.SECONDS);
            reader.get(60, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(imperat.getRegisteredCommands()).hasSize(WRITERS * PER_WRITER + 1);
    }

    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
