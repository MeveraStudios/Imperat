package studio.mevera.imperat.tests.cooldown;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.CommandParsingMode;
import studio.mevera.imperat.annotations.types.Async;
import studio.mevera.imperat.annotations.types.Cooldown;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Shortcut;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.cooldown.CooldownHandler;
import studio.mevera.imperat.command.cooldown.CooldownKey;
import studio.mevera.imperat.command.cooldown.CooldownRecord;
import studio.mevera.imperat.context.ExecutionResult;
import studio.mevera.imperat.events.types.CommandPostProcessEvent;
import studio.mevera.imperat.events.types.CommandPreProcessEvent;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;
import studio.mevera.imperat.tests.commands.KotlinCooldownCommand;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Cooldowns are kept where the config says, whichever way the command was declared. */
class CooldownStorageTest {

    private final MapCooldownStorage storage = new MapCooldownStorage();
    private final TestImperat imperat = server(storage);
    private final Source source = new Source();

    /** Not the default checker, which would let every source bypass the cooldown. */
    private static TestImperatConfig config() {
        return TestImperatConfig.builder()
                       .permissionChecker((sender, permission) -> permission == null || sender.hasPermission(permission));
    }

    private static TestImperat server(MapCooldownStorage storage) {
        return config().cooldownStorage(storage).build();
    }

    private static Command<TestCommandSource> built(TestImperat imperat, String name, CommandPathway.Builder<TestCommandSource> pathway) {
        return Command.<TestCommandSource>create(imperat, name)
                       .pathway(pathway.execute((sender, context) -> sender.reply("ran")))
                       .build();
    }

    private static CommandPathway.Builder<TestCommandSource> hourly() {
        return CommandPathway.<TestCommandSource>builder().cooldown(1, TimeUnit.HOURS);
    }

    private void assertBlocked(ExecutionResult<TestCommandSource> result) {
        assertThat(result.getError()).isInstanceOfSatisfying(ResponseException.class,
                error -> assertThat(error.getResponseKey()).isEqualTo(ResponseKey.COOLDOWN));
    }

    // ---------------------------------------------------------------- which cooldowns are stored

    @Test
    void anAnnotatedCooldownIsStored() {
        imperat.registerCommand(new Daily());

        assertThat(imperat.execute(source, "daily claim").hasFailed()).isFalse();
        assertBlocked(imperat.execute(source, "daily claim"));

        assertThat(storage.pathways()).containsExactly("daily claim");
        assertThat(storage.calls).containsExactly("tryAcquire", "tryAcquire");
    }

    @Test
    void aCooldownOfTheBuilderIsStored() {
        imperat.registerSimpleCommand(built(imperat, "daily", hourly()));

        assertThat(imperat.execute(source, "daily").hasFailed()).isFalse();
        assertBlocked(imperat.execute(source, "daily"));

        assertThat(storage.pathways()).containsExactly("daily");
    }

    @Test
    void aStorageThatIsSetAfterTheCommandsIsUsed() {
        var imperat = config().build();
        imperat.registerCommand(new Daily());
        imperat.registerSimpleCommand(built(imperat, "weekly", hourly()));

        imperat.config().setCooldownStorage(storage);
        imperat.execute(source, "daily claim");
        imperat.execute(source, "weekly");

        assertThat(storage.pathways()).containsExactly("daily claim", "weekly");
    }

    @ParameterizedTest
    @CsvSource({
            "dailyclaim, daily claim",
            "daily claim, dailyclaim",
            "dailyclaim, dailyclaim",
    })
    void aShortcutSharesTheCooldownOfItsPathway(String first, String second) {
        imperat.registerCommand(new Daily());

        assertThat(imperat.execute(source, first).hasFailed()).isFalse();
        assertBlocked(imperat.execute(source, second));

        assertThat(storage.pathways()).containsExactly("daily claim");
    }

    @ParameterizedTest
    @CsvSource({
            "kcooldown plain x, kcooldown plain y, kcooldown plain <input:java.lang.String>",
            "kcooldown default, kcooldown default x, kcooldown default [input:java.lang.String]",
            "kdefault, kcooldown default, kcooldown default [input:java.lang.String]",
            "kcooldown suspended x, ksuspended x, kcooldown suspended <input:java.lang.String>",
    })
    void aCooldownOfAKotlinCommandIsStored(String first, String second, String pathway) {
        var imperat = TestImperatConfig.builder()
                              .cooldownStorage(storage)
                              .applyOnConfig(config -> {
                                  config.setCommandParsingMode(CommandParsingMode.KOTLIN);
                                  config.setCoroutineScope(kotlinx.coroutines.GlobalScope.INSTANCE);
                              })
                              .build();
        imperat.registerCommand(new KotlinCooldownCommand());

        assertThat(imperat.execute(source, first).hasFailed()).isFalse();
        assertBlocked(imperat.execute(source, second));

        assertThat(storage.pathways()).containsExactly(pathway);
    }

    @Test
    void aHandlerThatWasSetOnThePathwayKeepsItsOwnCooldowns() {
        CooldownHandler<TestCommandSource> own = CooldownHandler.createShared(new CooldownRecord(1, TimeUnit.HOURS, null));
        imperat.registerSimpleCommand(built(imperat, "one", hourly().cooldownHandler(own)));
        imperat.registerSimpleCommand(built(imperat, "two", CommandPathway.<TestCommandSource>builder().cooldownHandler(own)));

        assertThat(imperat.execute(source, "one").hasFailed()).isFalse();
        assertBlocked(imperat.execute(source, "two"));

        assertThat(storage.calls).isEmpty();
    }

    @Test
    void aHandlerThatWrapsTheOneOfTheBuilderStillUsesTheStorage() {
        var pathway = hourly();
        var wrapper = new Wrapper(pathway.getCooldownHandler());
        imperat.registerSimpleCommand(built(imperat, "wrapped", pathway.cooldownHandler(wrapper)));

        assertThat(imperat.execute(source, "wrapped").hasFailed()).isFalse();
        assertBlocked(imperat.execute(source, "wrapped"));

        assertThat(storage.pathways()).containsExactly("wrapped");
    }

    @Test
    void aPathwayThatIsBuiltForTwoCommandsSharesItsCooldown() {
        var shared = hourly();
        imperat.registerSimpleCommand(built(imperat, "one", shared));
        imperat.registerSimpleCommand(built(imperat, "two", shared));

        assertThat(imperat.execute(source, "two").hasFailed()).isFalse();
        assertBlocked(imperat.execute(source, "one"));

        assertThat(storage.pathways()).containsExactly("one");
    }

    @Test
    void withoutAStorageEveryPathwayKeepsItsOwnInMemory() {
        var first = config().build();
        first.registerCommand(new Daily());
        var second = config().build();
        second.registerCommand(new Daily());

        assertThat(first.config().getCooldownStorage()).isNull();
        assertThat(first.execute(source, "daily claim").hasFailed()).isFalse();
        assertBlocked(first.execute(source, "daily claim"));
        assertBlocked(first.execute(source, "dailyclaim"));
        assertThat(second.execute(source, "daily claim").hasFailed()).isFalse();
    }

    @Test
    void theHandlerOfABuilderWorksBeforeThePathwayIsBuilt() {
        CooldownHandler<TestCommandSource> handler = hourly().getCooldownHandler();

        assertThat(handler.tryAcquire(source)).isEmpty();
        assertThat(handler.tryAcquire(source)).isPresent();
        assertThat(handler.hasCooldown(source)).isTrue();
    }

    @Test
    void theStorageCannotBeNull() {
        assertThatThrownBy(() -> TestImperatConfig.builder().cooldownStorage(null)).isInstanceOf(NullPointerException.class);
    }

    // ---------------------------------------------------------------- what the storage decides

    @Test
    void aCooldownSurvivesARestart() {
        imperat.registerCommand(new Daily());
        imperat.execute(source, "daily claim");

        var restarted = server(storage);
        restarted.registerCommand(new Daily());

        assertBlocked(restarted.execute(source, "daily claim"));
        assertThat(restarted.execute(new Source(), "daily claim").hasFailed()).isFalse();
    }

    @RepeatedTest(20)
    void onlyOneOfManyConcurrentCallsOnSeveralServersRuns() throws Exception {
        int callers = 8;
        var runs = new AtomicInteger();
        var barrier = new CyclicBarrier(callers);
        List<Callable<Boolean>> attempts = new ArrayList<>();
        for (int i = 0; i < callers; i++) {
            var server = server(storage);
            server.registerSimpleCommand(Command.<TestCommandSource>create(server, "daily")
                                                 .pathway(hourly().execute((sender, context) -> runs.incrementAndGet()))
                                                 .build());
            attempts.add(() -> {
                barrier.await();
                return server.execute(source, "daily").hasFailed();
            });
        }

        int failed = 0;
        try (var executor = Executors.newFixedThreadPool(callers)) {
            for (var attempt : executor.invokeAll(attempts)) {
                failed += attempt.get() ? 1 : 0;
            }
        }

        assertThat(runs).hasValue(1);
        assertThat(failed).isEqualTo(callers - 1);
    }

    @Test
    void theSourceIsToldTheRemainingTimeOfTheStorage() {
        imperat.registerCommand(new Daily());
        storage.ends.put(new CooldownKey(source.uuid(), "daily claim"), Instant.now().plus(Duration.ofMinutes(10)));

        var result = imperat.execute(source, "daily claim");

        assertBlocked(result);
        assertThat(source.messages).singleElement().asString().matches("Please wait (59\\d|600) second\\(s\\).*");
    }

    @Test
    void aStoredCooldownThatIsOverDoesNotBlock() {
        imperat.registerCommand(new Daily());
        storage.ends.put(new CooldownKey(source.uuid(), "daily claim"), Instant.now().minusMillis(1));

        assertThat(imperat.execute(source, "daily claim").hasFailed()).isFalse();
        assertBlocked(imperat.execute(source, "daily claim"));
    }

    @Test
    void theHandlerOfThePathwayReadsAndChangesTheStorage() {
        var command = built(imperat, "daily", hourly());
        imperat.registerSimpleCommand(command);
        var handler = command.getDefaultPathway().getCooldownHandler();
        var key = new CooldownKey(source.uuid(), "daily");

        assertThat(handler.hasCooldown(source)).isFalse();
        assertThat(handler.getLastTimeExecuted(source)).isEmpty();
        assertThat(handler.getUsageCooldown()).contains(new CooldownRecord(1, TimeUnit.HOURS, null));

        var before = Instant.now();
        handler.registerExecutionMoment(source);
        assertThat(handler.hasCooldown(source)).isTrue();
        assertThat(handler.getLastTimeExecuted(source)).hasValueSatisfying(last -> assertThat(last).isBetween(before, Instant.now()));
        assertThat(handler.tryAcquire(source)).isEqualTo(handler.getLastTimeExecuted(source));

        handler.removeCooldown(source);
        assertThat(storage.ends).isEmpty();
        assertThat(imperat.execute(source, "daily").hasFailed()).isFalse();

        storage.ends.put(key, Instant.now().minusMillis(1));
        assertThat(handler.hasCooldown(source)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -5})
    void aCooldownWithoutALengthIsNotStored(long value) {
        imperat.registerSimpleCommand(built(imperat, "free", CommandPathway.<TestCommandSource>builder().cooldown(value, TimeUnit.SECONDS)));

        assertThat(imperat.execute(source, "free").hasFailed()).isFalse();
        assertThat(imperat.execute(source, "free").hasFailed()).isFalse();

        assertThat(storage.calls).isEmpty();
    }

    // ---------------------------------------------------------------- when it is asked

    @Test
    void aSourceThatBypassesTheCooldownIsStillRecorded() {
        imperat.registerCommand(new Daily());
        source.withPerm("daily.bypass");

        assertThat(imperat.execute(source, "daily claim").hasFailed()).isFalse();
        assertThat(imperat.execute(source, "daily claim").hasFailed()).isFalse();
        assertThat(storage.calls).containsExactly("start", "start");

        source.loseEveryPermission();
        assertBlocked(imperat.execute(source, "daily claim"));
    }

    @Test
    void anInvocationThatDoesNotReachTheHandlerDoesNotAskTheStorage() {
        imperat.registerCommand(new Daily());
        boolean[] cancel = {true, false};
        imperat.listen(CommandPreProcessEvent.class, event -> event.setCancelled(cancel[0]));
        imperat.listen(CommandPostProcessEvent.class, event -> event.setCancelled(cancel[1]));

        imperat.execute(source, "daily claim");
        cancel[0] = false;
        cancel[1] = true;
        imperat.execute(source, "daily claim");
        cancel[1] = false;
        assertThat(imperat.execute(source, "daily secret").hasFailed()).isTrue();
        assertThat(imperat.execute(source, "daily amount many").hasFailed()).isTrue();
        imperat.autoComplete(source, "daily claim ").join();

        assertThat(storage.calls).isEmpty();
        assertThat(imperat.execute(source, "daily claim").hasFailed()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void theStorageIsAskedOnTheExecutingThread(boolean async) throws Exception {
        imperat.registerCommand(new Daily());

        var result = async ? imperat.executeAsync(source, "daily async").toCompletableFuture().get(10, TimeUnit.SECONDS)
                             : imperat.execute(source, "daily async");

        assertThat(result.hasFailed()).isFalse();
        assertThat(source.repliedOn.get(10, TimeUnit.SECONDS)).isNotSameAs(Thread.currentThread());
        assertThat(storage.threads).containsExactly(Thread.currentThread());
    }

    // ---------------------------------------------------------------- when it fails

    private static final class Unreachable extends RuntimeException {
    }

    private static final class BrokenStorage extends MapCooldownStorage {

        boolean broken = true;

        @Override
        void called(String method) {
            super.called(method);
            if (broken) {
                throw new Unreachable();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aStorageThatFailsStopsTheCommandWithAnError(boolean async) throws Exception {
        var broken = new BrokenStorage();
        var imperat = server(broken);
        imperat.registerCommand(new Daily());

        var result = async ? imperat.executeAsync(source, "daily claim").toCompletableFuture().get(10, TimeUnit.SECONDS)
                             : imperat.execute(source, "daily claim");

        assertThat(result.hasFailed()).isTrue();
        assertThat(result.getError()).isInstanceOf(Unreachable.class);
        assertThat(source.messages).containsExactly(imperat.config().getUnhandledExceptionMessage());

        broken.broken = false;
        assertThat(imperat.execute(source, "daily claim").hasFailed()).isFalse();
    }

    @Test
    void theErrorOfAStorageReachesTheHandlerForItsType() {
        var imperat = config()
                              .cooldownStorage(new BrokenStorage())
                              .exceptionHandler(Unreachable.class, (error, context) -> context.source().error("try again later"))
                              .build();
        imperat.registerCommand(new Daily());

        assertThat(imperat.execute(source, "daily claim").hasFailed()).isTrue();

        assertThat(source.messages).containsExactly("try again later");
    }

    @Test
    void aStorageThatFailsToRecordASourceStopsTheCommandToo() {
        var imperat = server(new BrokenStorage());
        imperat.registerCommand(new Daily());
        source.withPerm("daily.bypass");

        assertThat(imperat.execute(source, "daily claim").getError()).isInstanceOf(Unreachable.class);

        assertThat(source.messages).containsExactly(imperat.config().getUnhandledExceptionMessage());
    }

    // ---------------------------------------------------------------- fixtures

    private static final class Source extends TestCommandSource {

        final List<String> messages = Collections.synchronizedList(new ArrayList<>());
        final CompletableFuture<Thread> repliedOn = new CompletableFuture<>();
        private final UUID uuid = UUID.randomUUID();
        private boolean trusted = true;

        Source() {
            super(System.out);
        }

        void loseEveryPermission() {
            trusted = false;
        }

        @Override
        public boolean hasPermission(String permission) {
            return trusted && super.hasPermission(permission);
        }

        @Override
        public void sendMsg(String message) {
            messages.add(message);
            repliedOn.complete(Thread.currentThread());
        }

        @Override
        public UUID uuid() {
            return uuid;
        }
    }

    /** A plugin's own handler around the built-in one, for example to log. */
    private record Wrapper(CooldownHandler<TestCommandSource> delegate) implements CooldownHandler<TestCommandSource> {

        @Override
        public void registerExecutionMoment(TestCommandSource source) {
            delegate.registerExecutionMoment(source);
        }

        @Override
        public Optional<Instant> tryAcquire(TestCommandSource source) {
            return delegate.tryAcquire(source);
        }

        @Override
        public Optional<CooldownRecord> getUsageCooldown() {
            return delegate.getUsageCooldown();
        }

        @Override
        public void removeCooldown(TestCommandSource source) {
            delegate.removeCooldown(source);
        }

        @Override
        public Optional<Instant> getLastTimeExecuted(TestCommandSource source) {
            return delegate.getLastTimeExecuted(source);
        }
    }

    @RootCommand("daily")
    public static class Daily {

        @SubCommand("claim")
        @Shortcut("dailyclaim")
        @Cooldown(value = 1, unit = TimeUnit.HOURS, permission = "daily.bypass")
        public void claim(TestCommandSource source) {
            source.reply("ran");
        }

        @SubCommand("async")
        @Async
        @Cooldown(value = 1, unit = TimeUnit.HOURS)
        public void async(TestCommandSource source) {
            source.reply("ran");
        }

        @SubCommand("secret")
        @Permission("daily.secret")
        @Cooldown(value = 1, unit = TimeUnit.HOURS)
        public void secret(TestCommandSource source) {
            source.reply("ran");
        }

        @SubCommand("amount")
        public static class Amount {

            @Execute
            @Cooldown(value = 1, unit = TimeUnit.HOURS)
            public void amount(TestCommandSource source, @Named("amount") int amount) {
                source.reply("ran");
            }
        }
    }
}
