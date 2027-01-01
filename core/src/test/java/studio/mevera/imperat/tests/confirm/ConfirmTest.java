package studio.mevera.imperat.tests.confirm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import studio.mevera.imperat.CommandParsingMode;
import studio.mevera.imperat.annotations.types.Async;
import studio.mevera.imperat.annotations.types.Confirm;
import studio.mevera.imperat.annotations.types.Cooldown;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.Range;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Shortcut;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.Confirmation;
import studio.mevera.imperat.context.ExecutionResult;
import studio.mevera.imperat.events.types.CommandPostProcessEvent;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.exception.PermissionDeniedException;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.placeholders.Placeholder;
import studio.mevera.imperat.providers.SourceProvider;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;
import studio.mevera.imperat.tests.commands.KotlinConfirmCommand;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/** A command with {@link Confirm} has to be entered twice. */
class ConfirmTest {

    private final List<String> runs = Collections.synchronizedList(new ArrayList<>());
    private final Source source = new Source(UUID.randomUUID());
    private final CompletableFuture<Void> later = new CompletableFuture<>();
    private TestImperat imperat;

    /** Notes how it is told something. */
    private static final class Source extends TestCommandSource {

        private final UUID uuid;
        private final List<String> messages = Collections.synchronizedList(new ArrayList<>());

        Source(UUID uuid) {
            super(System.out);
            this.uuid = uuid;
        }

        @Override
        public UUID uuid() {
            return uuid;
        }

        @Override
        public void reply(String message) {
            messages.add("reply: " + message);
        }

        @Override
        public void warn(String message) {
            messages.add("warn: " + message);
        }

        @Override
        public void error(String message) {
            messages.add("error: " + message);
        }
    }

    public record Player(TestCommandSource source) {
    }

    @RootCommand({"arena", "ar"})
    public final class Arena {

        @SubCommand({"reset", "clear"})
        @Shortcut("resetarena")
        @Confirm(value = 15, unit = TimeUnit.SECONDS)
        public void reset(TestCommandSource source, @Named("arena") String arena, @Switch("force") boolean force) {
            runs.add("reset " + arena + (force ? " force" : ""));
        }

        @SubCommand("delete")
        @Confirm
        public void delete(TestCommandSource source, @Named("arena") String arena) {
            runs.add("delete " + arena);
        }

        @SubCommand("limited")
        @Confirm
        @Permission("arena.limited")
        public void limited(TestCommandSource source) {
            runs.add("limited");
        }

        @SubCommand("bypassed")
        @Confirm(permission = "arena.%bypass%")
        public void bypassed(TestCommandSource source) {
            runs.add("bypassed");
        }

        @SubCommand("size")
        @Confirm
        public void size(TestCommandSource source, @Named("size") @Range(min = 1, max = 5) int size) {
            runs.add("size " + size);
        }

        @SubCommand("describe")
        @Confirm
        public void describe(TestCommandSource source, @Named("text") @Greedy String text) {
            runs.add("describe " + text);
        }

        @SubCommand("fly")
        @Confirm
        public void fly(Player player) {
            runs.add("fly");
        }

        @SubCommand("rare")
        @Confirm
        @Cooldown(value = 1, unit = TimeUnit.HOURS, permission = "arena.rare")
        public void rare(TestCommandSource source, @Named("arena") String arena) {
            runs.add("rare " + arena);
        }

        @SubCommand("async")
        @Confirm
        @Async
        public void async(TestCommandSource source) {
            runs.add("async");
        }

        @SubCommand("later")
        @Confirm
        public CompletableFuture<Void> later(TestCommandSource source) {
            runs.add("later");
            return later;
        }

        @SubCommand("fail")
        @Confirm
        public void fail(TestCommandSource source) {
            runs.add("fail");
            throw new IllegalStateException("expected");
        }

        @SubCommand("harmless")
        public void harmless(TestCommandSource source, @Named("arena") String arena) {
            runs.add("harmless " + arena);
        }
    }

    @BeforeEach
    void setUp() {
        imperat = TestImperatConfig.builder()
                          .permissionChecker((source, permission) -> permission == null || source.hasPermission(permission))
                          .sourceProvider(Player.class, SourceProvider.onlyFor(source -> source.hasPermission("player"), source -> {
                              if (!source.hasPermission("player")) {
                                  throw new CommandException("Only players");
                              }
                              return new Player(source);
                          }))
                          .placeholder(Placeholder.builder("bypass").resolver(id -> "fast").build())
                          .build();
        imperat.registerCommand(new Arena());
    }

    private ExecutionResult<TestCommandSource> run(String line) {
        return imperat.execute(source, line);
    }

    private static ResponseKey keyOf(ExecutionResult<?> result) {
        assertThat(result.hasFailed()).isTrue();
        assertThat(result.getExecutionContext()).isNull();
        assertThat(result.getError()).isInstanceOf(ResponseException.class);
        return ((ResponseException) result.getError()).getResponseKey();
    }

    private static void assertAsked(ExecutionResult<?> result) {
        assertThat(keyOf(result)).isSameAs(ResponseKey.CONFIRMATION_REQUIRED);
    }

    private static void assertRan(ExecutionResult<?> result) {
        assertThat(result.getError()).isNull();
        assertThat(result.hasFailed()).isFalse();
    }

    // ---------------------------------------------------------------- asking and confirming

    @Test
    void everySecondRunExecutesTheCommand() {
        assertAsked(run("arena reset one"));
        assertThat(runs).isEmpty();

        assertRan(run("arena reset one"));
        assertThat(runs).containsExactly("reset one");

        assertAsked(run("arena reset one"));
        assertThat(runs).containsExactly("reset one");
    }

    @Test
    void theSourceIsToldWhatToDoOnce() {
        run("ar reset one -force");

        assertThat(source.messages).containsExactly(
                "warn: Are you sure? Run '/ar reset one -force' again within 15 second(s) to confirm.");

        run("ar reset one -force");
        assertThat(source.messages).hasSize(1);
    }

    @Test
    void theMessageCanBeTranslated() {
        imperat.config().setResponseContentResolver((key, context, text) ->
                key == ResponseKey.CONFIRMATION_REQUIRED ? context.source().name() + ": %command_line% (%seconds%s)" : null);

        run("arena delete one");

        assertThat(source.messages).containsExactly("warn: CONSOLE: /arena delete one (30s)");
    }

    @Test
    void aTimeLimitBelowASecondIsNotShownAsZero() {
        register(pathway().confirm(500, TimeUnit.MILLISECONDS));

        run("built");

        assertThat(source.messages).singleElement().asString().contains("within 1 second(s)");
    }

    @Test
    void aFailedHandlerUsesTheConfirmationUp() {
        assertAsked(run("arena fail"));
        assertThat(run("arena fail").getError()).isInstanceOf(IllegalStateException.class);
        assertAsked(run("arena fail"));
        assertThat(runs).containsExactly("fail");
    }

    // ---------------------------------------------------------------- what is the same command

    @Test
    void otherArgumentsDoNotConfirm() {
        assertAsked(run("arena reset one"));
        assertAsked(run("arena reset two"));
        assertAsked(run("arena reset one -force"));

        // What was asked about first can still be confirmed.
        assertRan(run("arena reset one"));
        assertRan(run("arena reset two"));
        assertThat(runs).containsExactly("reset one", "reset two");
    }

    @Test
    void otherCommandsInBetweenChangeNothing() {
        assertAsked(run("arena reset one"));
        assertRan(run("arena harmless one"));
        assertThat(run("arena nothing").hasFailed()).isTrue();
        assertAsked(run("arena delete one"));

        assertRan(run("arena reset one"));
        assertRan(run("arena delete one"));
        assertThat(runs).containsExactly("harmless one", "reset one", "delete one");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "arena describe a b | arena describe \"a b\"",
            "arena describe a b | arena describe a  b",
            "arena reset one | arena clear one",
            "arena reset one | arena reset ONE",
            "arena reset one | resetarena one",
            "resetarena one | arena reset one"
    })
    void aCommandThatIsTypedDifferentlyAsksAgain(String first, String second) {
        assertAsked(run(first));
        assertAsked(run(second));
        assertThat(runs).isEmpty();
    }

    @Test
    void anAliasOfTheRootIsTheSameCommand() {
        assertAsked(run("arena reset one"));
        assertRan(run("ar reset one "));
    }

    @Test
    void aShortcutAsksToo() {
        assertAsked(run("resetarena one"));
        assertRan(run("resetarena one"));
        assertThat(runs).containsExactly("reset one");
    }

    /** Pathways are equal to each other if their arguments are. */
    @Test
    void anotherCommandWithTheSameArgumentsDoesNotConfirm() {
        imperat.registerSimpleCommand(Command.create(imperat, "left").pathway(pathway().confirm(1, TimeUnit.HOURS)).build());
        imperat.registerSimpleCommand(Command.create(imperat, "right").pathway(pathway().confirm(1, TimeUnit.HOURS)).build());

        assertAsked(run("left"));
        assertAsked(run("right"));
        assertRan(run("left"));
    }

    @Test
    void onlyTheSourceThatWasAskedCanConfirm() {
        assertAsked(run("arena reset one"));
        assertAsked(imperat.execute(new Source(UUID.randomUUID()), "arena reset one"));
        // A platform may wrap the sender again for every command.
        assertRan(imperat.execute(new Source(source.uuid()), "arena reset one"));
    }

    // ---------------------------------------------------------------- what comes before the question

    @Test
    void aCommandThatIsNotPermittedIsNotAskedAbout() {
        assertThat(run("arena limited").getError()).isInstanceOf(PermissionDeniedException.class);

        source.withPerm("arena.limited");
        assertAsked(run("arena limited"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"arena size many", "arena size 9", "arena size", "arena size 3 4"})
    void wrongArgumentsAreNotAskedAbout(String line) {
        for (int i = 0; i < 2; i++) {
            var error = run(line).getError();
            assertThat(error).isNotNull();
            if (error instanceof ResponseException response) {
                assertThat(response.getResponseKey()).isNotSameAs(ResponseKey.CONFIRMATION_REQUIRED);
            }
        }
        assertThat(runs).isEmpty();
    }

    /** Like a command for players that the console runs. */
    @Test
    void aSourceThatTheHandlerDoesNotTakeIsNotAsked() {
        assertThat(run("arena fly").getError()).hasMessage("Only players");

        source.withPerm("player");
        assertAsked(run("arena fly"));
        assertRan(run("arena fly"));
    }

    @Test
    void aCancelledRunNeitherAsksNorConfirms() {
        boolean[] cancel = {true};
        int[] events = {0};
        imperat.listen(CommandPostProcessEvent.class, event -> {
            events[0]++;
            event.setCancelled(cancel[0]);
        });

        assertThat(run("arena reset one").getError()).isNull();
        assertThat(source.messages).isEmpty();

        cancel[0] = false;
        assertAsked(run("arena reset one"));
        cancel[0] = true;
        assertThat(run("arena reset one").hasFailed()).isTrue();
        cancel[0] = false;
        assertRan(run("arena reset one"));

        assertThat(events[0]).isEqualTo(4);
        assertThat(runs).containsExactly("reset one");
    }

    // ---------------------------------------------------------------- cooldowns

    @Test
    void theCooldownStartsWhenTheCommandIsConfirmed() {
        assertAsked(run("arena rare one"));
        assertAsked(run("arena rare two"));
        assertRan(run("arena rare one"));

        assertThat(keyOf(run("arena rare one"))).isSameAs(ResponseKey.COOLDOWN);
        assertThat(keyOf(run("arena rare two"))).isSameAs(ResponseKey.COOLDOWN);
        assertThat(source.messages.getLast()).startsWith("reply: Please wait 3").doesNotContain("%");
        assertThat(runs).containsExactly("rare one");
    }

    @Test
    void whoBypassesTheCooldownStillHasToConfirm() {
        source.withPerm("arena.rare");
        for (int i = 0; i < 2; i++) {
            assertAsked(run("arena rare one"));
            assertRan(run("arena rare one"));
        }
    }

    // ---------------------------------------------------------------- bypass

    @Test
    void thePermissionMakesTheQuestionUnnecessary() {
        assertAsked(run("arena bypassed"));
        source.withPerm("arena.fast");
        assertRan(run("arena bypassed"));
        assertRan(run("arena bypassed"));
    }

    // ---------------------------------------------------------------- asynchronous runs

    @Test
    void executeAsyncFailsAtOnceWhenItAsksAndWaitsForTheHandlerOtherwise() {
        var asked = imperat.executeAsync(source, "arena later").toCompletableFuture();
        assertThat(asked).isCompleted();
        assertAsked(asked.join());

        var confirmed = imperat.executeAsync(source, "arena later").toCompletableFuture();
        assertThat(runs).containsExactly("later");
        assertThat(confirmed).isNotDone();
        later.complete(null);
        assertRan(confirmed.orTimeout(5, TimeUnit.SECONDS).join());
    }

    @Test
    void anAsyncHandlerIsAskedAboutBeforeItIsSubmitted() {
        assertAsked(imperat.executeAsync(source, "arena async").toCompletableFuture().join());
        assertRan(imperat.executeAsync(source, "arena async").toCompletableFuture().orTimeout(5, TimeUnit.SECONDS).join());
        assertThat(runs).containsExactly("async");
    }

    @RepeatedTest(20)
    void twoConfirmationsAtOnceExecuteTheCommandOnce() {
        assertAsked(run("arena reset one"));
        var start = new CyclicBarrier(2);
        List<CompletableFuture<ExecutionResult<TestCommandSource>>> confirmations = Stream.generate(
                () -> CompletableFuture.supplyAsync(() -> {
                    try {
                        start.await(10, TimeUnit.SECONDS);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                    return run("arena reset one");
                }, task -> new Thread(task).start())).limit(2).toList();

        assertThat(confirmations.stream().map(CompletableFuture::join).filter(ExecutionResult::hasFailed)).hasSize(1);
        assertThat(runs).containsExactly("reset one");
    }

    // ---------------------------------------------------------------- other ways to declare a command

    @ParameterizedTest
    @CsvSource({
            "kconfirm plain x, plain x",
            "kconfirm default, default hello",
            "kconfirmdefault x, default x",
            "kconfirm suspended x, suspended x",
            "kconfirmsuspended x, suspended x",
    })
    void kotlinCommandsAskToo(String line, String run) {
        imperat = TestImperatConfig.builder()
                          .applyOnConfig(config -> {
                              config.setCommandParsingMode(CommandParsingMode.KOTLIN);
                              config.setCoroutineScope(kotlinx.coroutines.GlobalScope.INSTANCE);
                          })
                          .build();
        imperat.registerCommand(new KotlinConfirmCommand(runs));

        assertAsked(run(line));
        assertThat(runs).isEmpty();
        assertRan(imperat.executeAsync(source, line).toCompletableFuture().orTimeout(5, TimeUnit.SECONDS).join());
        assertThat(runs).containsExactly(run);
    }

    public final class Guild {

        @PathwayCommand("guild <name> delete")
        @Confirm
        public void delete(TestCommandSource source, @Named("name") String name) {
            runs.add("delete " + name);
        }
    }

    @Test
    void aPathwayCommandAsksOnlyForItsHandler() {
        imperat.registerCommand(new Guild());

        // Runs nothing, so there is nothing to confirm.
        run("guild one");
        assertThat(source.messages).noneMatch(message -> message.contains("Are you sure"));

        assertAsked(run("guild one delete"));
        assertRan(run("guild one delete"));
        assertThat(runs).containsExactly("delete one");
    }

    @RootCommand("danger")
    public final class Danger {

        @Execute
        @Confirm
        public void run(TestCommandSource source) {
            runs.add("danger");
        }
    }

    @Test
    void aRootCommandAsksToo() {
        imperat.registerCommand(new Danger());

        assertAsked(run("danger"));
        assertRan(run("danger"));
        assertThat(runs).containsExactly("danger");
    }

    // ---------------------------------------------------------------- builder

    private CommandPathway.Builder<TestCommandSource> pathway() {
        return CommandPathway.<TestCommandSource>builder().execute((source, context) -> runs.add("built"));
    }

    private CommandPathway<TestCommandSource> register(CommandPathway.Builder<TestCommandSource> pathway) {
        imperat.registerSimpleCommand(Command.create(imperat, "built").pathway(pathway).build());
        return imperat.getCommand("built").getDefaultPathway();
    }

    @Test
    void theBuilderDeclaresTheSame() {
        var pathway = register(pathway().confirm(2, TimeUnit.MINUTES, "fast"));

        assertThat(pathway.getConfirmation()).isEqualTo(new Confirmation(Duration.ofMinutes(2), "fast"));
        assertAsked(run("built"));
        assertRan(run("built"));
        source.withPerm("fast");
        assertRan(run("built"));
    }

    @Test
    void aConfirmationCanBeTakenBack() {
        var pathway = register(pathway().confirm(2, TimeUnit.MINUTES).confirmation(null));

        assertThat(pathway.getConfirmation()).isNull();
        assertRan(run("built"));
    }

    @Test
    void afterTheTimeLimitTheSourceIsAskedAgain() throws InterruptedException {
        register(pathway().confirm(1, TimeUnit.MILLISECONDS));

        assertAsked(run("built"));
        Thread.sleep(20);
        assertAsked(run("built"));
    }

    @Test
    void theTimeLimitMayBeAsLongAsADuration() {
        register(pathway().confirm(Long.MAX_VALUE, TimeUnit.SECONDS));

        assertAsked(run("built"));
        assertRan(run("built"));
    }

    @Test
    void aTimeLimitThatNobodyCanKeepIsRefused() {
        for (long value : new long[]{0, -1}) {
            assertThatIllegalArgumentException().isThrownBy(() -> pathway().confirm(value, TimeUnit.SECONDS));
        }
    }
}
