package studio.mevera.imperat;

import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.dv8tion.jda.api.requests.RestAction;
import net.dv8tion.jda.api.requests.restaction.WebhookMessageDeleteAction;
import net.dv8tion.jda.api.utils.messages.MessageCreateData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import studio.mevera.imperat.annotations.types.Context;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.exception.UnsupportedInvocationException;
import studio.mevera.imperat.responses.JdaResponseKey;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static studio.mevera.imperat.SlashInvoker.text;

/** What the channel gets to see of a slash command's answers. */
@DisplayName("Slash command answers")
final class SlashAnswerTest {

    private final Consumer<? super Throwable> jdaFailureHandler = RestAction.getDefaultFailure();
    private final List<Throwable> loggedFailures = new CopyOnWriteArrayList<>();

    private final FakeInteraction interaction = FakeInteraction.deferred();
    private final JdaCommandSource source = JdaCommandSource.ofSlash(interaction.event());

    @BeforeEach
    void collectLoggedFailures() {
        RestAction.setDefaultFailure(loggedFailures::add);
    }

    @AfterEach
    void restoreFailureHandler() {
        RestAction.setDefaultFailure(jdaFailureHandler);
    }

    // ---------------------------------------------------------------- the first answer

    @Test
    void anErrorAsTheFirstAnswerIsPrivate() {
        source.error("no");

        assertThat(interaction.channel()).containsExactly("private ❌ no");
        assertThat(interaction.requests()).containsExactly("defer", "get original", "delete original", "send ❌ no");
    }

    @Test
    void aWarningAsTheFirstAnswerIsPrivate() {
        source.warn("careful");

        assertThat(interaction.channel()).containsExactly("private ⚠️ careful");
        assertThat(interaction.requests()).containsExactly("defer", "get original", "delete original", "send ⚠️ careful");
    }

    @Test
    void aReplyAsTheFirstAnswerReplacesTheThinkingMessage() {
        source.reply("hi");

        assertThat(interaction.channel()).containsExactly("public hi");
        assertThat(interaction.requests()).containsExactly("defer", "send hi");
    }

    @Test
    void anErrorBeforeTheAcknowledgementIsTheResponseItself() {
        var unacknowledged = new FakeInteraction();
        var source = JdaCommandSource.ofSlash(unacknowledged.event());

        source.error("one");
        source.warn("two");
        source.reply("three");

        assertThat(unacknowledged.channel()).containsExactly("private ❌ one", "private ⚠️ two", "public three");
        assertThat(unacknowledged.requests()).containsExactly("respond ❌ one", "send ⚠️ two", "send three");
    }

    @Test
    void aReplyBeforeTheAcknowledgementStaysNextToALaterError() {
        var unacknowledged = new FakeInteraction();
        var source = JdaCommandSource.ofSlash(unacknowledged.event());

        source.reply("one");
        source.error("two");

        assertThat(unacknowledged.channel()).containsExactly("public one", "private ❌ two");
        assertThat(unacknowledged.requests()).doesNotContain("delete original");
    }

    @Test
    void anAcceptedReplyIsKeptWhenItsMessageCannotBeLookedUp() {
        var unacknowledged = new FakeInteraction().refuse("get original");
        var source = JdaCommandSource.ofSlash(unacknowledged.event());

        var first = source.send(MessageCreateData.fromContent("one"));
        source.error("two");

        assertThat(first).as("there is no message to hand out").isCompletedExceptionally();
        assertThat(unacknowledged.channel()).containsExactly("public one", "private ❌ two");
        assertThat(unacknowledged.requests()).containsExactly("respond one", "get original", "send ❌ two");
    }

    @Test
    void aReplyThatIsTheResponseItselfStaysWhenItsCallerGivesUp() {
        var unacknowledged = new FakeInteraction();
        var source = JdaCommandSource.ofSlash(unacknowledged.event());

        unacknowledged.hold();
        source.send(MessageCreateData.fromContent("one")).cancel(true);
        source.error("two");
        unacknowledged.answerAll();

        assertThat(unacknowledged.channel()).as("JDA sends nothing else without the response")
                .containsExactly("public one", "private ❌ two");
    }

    // ---------------------------------------------------------------- several answers

    @Test
    void severalPrivateAnswersKeepTheirOrder() {
        interaction.hold();

        source.error("one");
        source.warn("two");
        var third = source.sendPrivately(MessageCreateData.fromContent("three"));
        source.error("four");
        assertThat(interaction.requests()).as("nothing is sent before the thinking message is gone")
                .containsExactly("defer", "get original");
        interaction.answerAll();

        assertThat(interaction.channel()).containsExactly("private ❌ one", "private ⚠️ two", "private three", "private ❌ four");
        assertThat(interaction.requests()).containsExactly(
                "defer", "get original", "delete original", "send ❌ one", "send ⚠️ two", "send three", "send ❌ four");
        assertThat(third).isCompletedWithValue(null);
    }

    @Test
    void publicAnswersAfterAnErrorStayPublic() {
        interaction.hold();

        source.error("one");
        source.reply("two");
        var third = source.send(MessageCreateData.fromContent("three"));
        interaction.answerAll();

        assertThat(interaction.channel()).containsExactly("private ❌ one", "public two", "public three");
        assertThat(interaction.requests()).containsExactly(
                "defer", "get original", "delete original", "send ❌ one", "send two", "send three");
        assertThat(third.join().getContentRaw()).isEqualTo("three");
    }

    @Test
    void anErrorAfterAReplyIsPrivateAndKeepsTheReply() {
        interaction.hold();

        source.reply("one");
        source.error("two");
        source.reply("three");
        interaction.answerAll();

        assertThat(interaction.channel()).containsExactly("public one", "private ❌ two", "public three");
        assertThat(interaction.requests()).containsExactly("defer", "send one", "send ❌ two", "send three");
    }

    @Test
    void repliesDoNotWaitForEachOther() {
        interaction.hold();

        source.reply("one");
        source.reply("two");

        assertThat(interaction.requests()).containsExactly("defer", "send one", "send two");
    }

    @Test
    void answersOfSeveralThreadsAreAllPrivate() throws Exception {
        int threadCount = 8;
        int answersEach = 5;
        var start = new CyclicBarrier(threadCount);
        var threads = IntStream.range(0, threadCount).mapToObj(number -> new Thread(() -> {
            await(start);
            for (int answer = 0; answer < answersEach; answer++) {
                source.error(number + "-" + answer);
            }
        })).toList();

        interaction.hold();
        threads.forEach(Thread::start);
        for (Thread thread : threads) {
            thread.join();
        }
        interaction.answerAll();

        assertThat(interaction.channel()).hasSize(threadCount * answersEach).allMatch(message -> message.startsWith("private "));
        assertThat(interaction.requests()).containsOnlyOnce("delete original");
        for (int number = 0; number < threadCount; number++) {
            String ofThread = "private ❌ " + number + "-";
            assertThat(interaction.channel()).filteredOn(message -> message.startsWith(ofThread))
                    .containsExactlyElementsOf(IntStream.range(0, answersEach).mapToObj(answer -> ofThread + answer).toList());
        }
    }

    @Test
    void errorsOfTwoThreadsBeforeTheAcknowledgementAreBothPrivate() throws Exception {
        for (int round = 0; round < 50; round++) {
            var unacknowledged = new FakeInteraction();
            var source = JdaCommandSource.ofSlash(unacknowledged.event());
            var start = new CyclicBarrier(2);
            var threads = List.of(
                    new Thread(() -> { await(start); source.error("one"); }),
                    new Thread(() -> { await(start); source.warn("two"); }));
            threads.forEach(Thread::start);
            for (Thread thread : threads) {
                thread.join();
            }

            assertThat(unacknowledged.channel()).containsExactlyInAnyOrder("private ❌ one", "private ⚠️ two");
        }
        assertThat(loggedFailures).isEmpty();
    }

    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await();
        } catch (Exception interrupted) {
            throw new IllegalStateException(interrupted);
        }
    }

    // ---------------------------------------------------------------- a caller that does not wait for its answer

    @ParameterizedTest
    @EnumSource
    void anAbandonedPrivateAnswerDoesNotHoldUpTheNext(Abandon how) {
        interaction.hold();

        how.accept(source.sendPrivately(MessageCreateData.fromContent("one")));
        source.error("two");
        source.reply("three");
        var fourth = source.send(MessageCreateData.fromContent("four"));
        var fifth = source.sendPrivately(MessageCreateData.fromContent("five"));
        interaction.answerAll();

        assertThat(interaction.channel())
                .containsExactly("private one", "private ❌ two", "public three", "public four", "private five");
        assertThat(interaction.requests()).containsExactly("defer", "get original", "delete original",
                "send one", "send ❌ two", "send three", "send four", "send five");
        assertThat(fourth).isCompleted();
        assertThat(fifth).isCompleted();
        assertThat(loggedFailures).isEmpty();
    }

    @ParameterizedTest
    @EnumSource
    void anAbandonedPrivateAnswerBehindAReplyDoesNotHoldUpTheNext(Abandon how) {
        interaction.hold();

        source.reply("one");
        how.accept(source.sendPrivately(MessageCreateData.fromContent("two")));
        source.error("three");
        source.reply("four");
        interaction.answerAll();

        assertThat(interaction.channel()).containsExactly("public one", "private two", "private ❌ three", "public four");
        assertThat(interaction.requests()).containsExactly("defer", "send one", "send two", "send ❌ three", "send four");
    }

    @ParameterizedTest
    @EnumSource
    void anAbandonedPublicAnswerInTurnDoesNotHoldUpTheNext(Abandon how) {
        interaction.hold();

        source.error("one");
        how.accept(source.send(MessageCreateData.fromContent("two")));
        source.error("three");
        source.reply("four");
        interaction.answerAll();

        assertThat(interaction.channel()).filteredOn(message -> !message.equals("public two"))
                .containsExactly("private ❌ one", "private ❌ three", "public four");
        assertThat(interaction.channel().contains("public two")).as("only a cancelled answer is taken back")
                .isEqualTo(how != Abandon.CANCEL);
    }

    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "CANCEL")
    void anErrorWaitsForAPublicAnswerItsCallerGaveUpOn(Abandon how) {
        interaction.hold();

        how.accept(source.send(MessageCreateData.fromContent("slow")));
        source.error("two");
        assertThat(interaction.requests()).as("the slow answer is not taken for the thinking message")
                .containsExactly("defer", "send slow");
        interaction.answerAll();

        assertThat(interaction.channel()).containsExactly("public slow", "private ❌ two");
        assertThat(interaction.requests()).containsExactly("defer", "send slow", "send ❌ two");
    }

    @Test
    void cancellingAPublicAnswerCancelsItsRequest() {
        interaction.hold();

        source.send(MessageCreateData.fromContent("one")).cancel(true);
        source.error("two");
        interaction.answerAll();

        assertThat(interaction.channel()).containsExactly("private ❌ two");
    }

    @Test
    void anErrorGivenOnceAReplyHasArrivedIsSentRightAway() {
        interaction.hold();
        var requestsOfTheCallback = new ArrayList<String>();

        source.send(MessageCreateData.fromContent("one")).thenRun(() -> {
            source.error("two");
            requestsOfTheCallback.addAll(interaction.requests());
        });
        interaction.answerAll();

        assertThat(requestsOfTheCallback).containsExactly("defer", "send one", "send ❌ two");
    }

    /** The ways a caller can complete the future it got before Discord does. */
    enum Abandon implements Consumer<CompletableFuture<?>> {
        CANCEL {
            @Override
            public void accept(CompletableFuture<?> answer) {
                assertThat(answer.cancel(true)).isTrue();
            }
        },
        TIME_OUT {
            @Override
            public void accept(CompletableFuture<?> answer) {
                assertThat(answer.orTimeout(1, TimeUnit.MILLISECONDS)).failsWithin(10, TimeUnit.SECONDS);
            }
        },
        TIME_OUT_WITH_A_DEFAULT {
            @Override
            public void accept(CompletableFuture<?> answer) {
                assertThat(answer.completeOnTimeout(null, 1, TimeUnit.MILLISECONDS)).succeedsWithin(10, TimeUnit.SECONDS);
            }
        }
    }

    // ---------------------------------------------------------------- answers the command sent past its source

    @Test
    void anAnswerSentThroughTheHookIsNotDeleted() {
        interaction.event().getHook().editOriginal("done").queue();

        source.error("but the DM failed");

        assertThat(interaction.channel()).containsExactly("public done", "private ❌ but the DM failed");
    }

    @Test
    void aMessageIsAsPrivateAsTheCommandMadeItsHook() {
        source.sendPrivately(MessageCreateData.fromContent("first"));
        source.slashEvent().getHook().setEphemeral(true);
        source.send(MessageCreateData.fromContent("second"));
        source.slashEvent().getHook().setEphemeral(false);
        source.send(MessageCreateData.fromContent("third"));

        assertThat(interaction.channel()).containsExactly("private first", "private second", "public third");
    }

    @Test
    void aPlainReplyIsPublicWhateverTheHookIsSetTo() {
        source.reply("first");
        source.slashEvent().getHook().setEphemeral(true);
        source.reply("second");

        assertThat(interaction.channel()).containsExactly("public first", "public second");
    }

    @Test
    void anErrorAfterTheCommandDeletedTheOriginalIsPrivate() {
        interaction.event().getHook().deleteOriginal().queue();

        source.error("one");
        source.error("two");

        assertThat(interaction.channel()).containsExactly("private ❌ one", "private ❌ two");
        assertThat(loggedFailures).isEmpty();
    }

    // ---------------------------------------------------------------- failures

    @Test
    void aFailedRemovalDoesNotLoseTheMessages() {
        interaction.refuse("delete original");

        source.error("one");
        source.error("two");
        source.reply("three");

        assertThat(interaction.requests()).endsWith("send ❌ one", "send ❌ two", "send three");
        assertThat(interaction.channel()).hasSize(3).endsWith("private ❌ two", "public three");
        assertThat(loggedFailures).as("the first error is visible to everyone, which is logged once").singleElement()
                .satisfies(failure -> assertThat(failure).hasMessageContaining("everyone")
                                              .hasRootCauseMessage("delete original"));
    }

    @Test
    void theThinkingMessageIsRemovedWhenItCannotBeLookedAt() {
        interaction.refuse("get original");

        source.error("one");

        assertThat(interaction.channel()).containsExactly("private ❌ one");
    }

    @Test
    void aRemovalJdaRejectsDoesNotLoseTheMessages() {
        InteractionHook hook = interaction.event().getHook();
        WebhookMessageDeleteAction rejected = mock(WebhookMessageDeleteAction.class);
        when(rejected.submit()).thenThrow(new RejectedExecutionException("stopped"));
        when(hook.deleteOriginal()).thenReturn(rejected);

        source.error("one");
        source.error("two");

        assertThat(interaction.requests()).endsWith("send ❌ one", "send ❌ two");
    }

    @Test
    void aFailedAnswerIsLoggedAndDoesNotHoldUpTheNext() {
        interaction.hold().refuse("send ❌ one").refuse("send two");

        source.error("one");
        source.reply("two");
        source.error("three");
        interaction.answerAll();

        assertThat(interaction.channel()).containsExactly("private ❌ three");
        assertThat(loggedFailures).extracting(Throwable::getMessage).containsExactly("send ❌ one", "send two");
        assertThat(loggedFailures).allMatch(FakeInteraction.Refused.class::isInstance);
    }

    @Test
    void anErrorAboutAFailedReplyIsPrivate() {
        interaction.hold().refuse("send hi");

        source.reply("hi");
        source.error("could not answer");
        interaction.answerAll();

        assertThat(interaction.channel()).containsExactly("private ❌ could not answer");
        assertThat(loggedFailures).hasSize(1);
    }

    @Test
    void aTextDiscordCannotTakeIsReportedToTheCaller() {
        String tooLong = "x".repeat(Message.MAX_CONTENT_LENGTH + 1);

        assertThatThrownBy(() -> source.reply(tooLong)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> source.error(tooLong)).isInstanceOf(IllegalArgumentException.class);
        source.error("too long");
        assertThatThrownBy(() -> source.reply("")).isInstanceOf(IllegalStateException.class);

        assertThat(interaction.channel()).containsExactly("private ❌ too long");
    }

    @Test
    void theFutureOfAPublicAnswerFailsWithDiscordsOwnError() {
        interaction.hold().refuse("send at once").refuse("send in turn");
        var failures = new ArrayList<Throwable>();

        source.send(MessageCreateData.fromContent("at once")).whenComplete((sent, failure) -> failures.add(failure));
        interaction.answerAll();
        source.sendPrivately(MessageCreateData.fromContent("one"));
        source.send(MessageCreateData.fromContent("in turn")).whenComplete((sent, failure) -> failures.add(failure));
        interaction.answerAll();

        assertThat(failures).hasSize(2).allMatch(FakeInteraction.Refused.class::isInstance);
        assertThat(loggedFailures).as("the caller has the future").isEmpty();
    }

    // ---------------------------------------------------------------- what the framework reports

    @Test
    void aRefusedCommandAnswersPrivately() {
        var invoker = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda()).permissionChecker((source, permission) -> false))
                              .register("purge", new Purge());

        assertThat(channelAfter(invoker, "purge", "ok"))
                .containsExactly("private ❌ You don't have permission to use this command.");
    }

    @Test
    void anUnexpectedExceptionAnswersPrivately() {
        var invoker = new SlashInvoker().register("purge", new Purge());

        assertThat(channelAfter(invoker, "purge", "crash")).singleElement().asString().startsWith("private ❌ ");
        assertThat(channelAfter(invoker, "purge", "reply and crash")).hasSize(2)
                .startsWith("public working").last().asString().startsWith("private ❌ ");
    }

    @Test
    void theModulesOwnErrorsArePrivate() {
        var invoker = new SlashInvoker().register("purge", new Purge());

        assertThat(channelAfter(invoker, "purge", "text only")).containsExactly("private ❌ only as text");
    }

    @Test
    void theModulesOwnErrorsCanBeTranslated() {
        var translations = Map.of(
                JdaResponseKey.NO_PERMISSION.getKey(), "Keine Rechte",
                JdaResponseKey.ONLY_TEXT_COMMAND.getKey(), "Nur als Textbefehl",
                JdaResponseKey.ONLY_GUILD.getKey(), "Nur auf einem Server");
        var allowed = new AtomicBoolean(true);
        var german = new AtomicBoolean();
        var invoker = new SlashInvoker(JdaImperat.builder(SlashInvoker.jda())
                                               .permissionChecker((source, permission) -> allowed.get())
                                               .responseContentResolver((key, context, defaultText) ->
                                                       german.get() && context.command().getName().equals("where")
                                                               ? translations.get(key.getKey()) : null))
                              .register("where", new Where());

        assertThat(channelAfter(invoker, "where text", "")).containsExactly("private ❌ This command only works as a text command.");
        assertThat(channelAfter(invoker, "where member", ""))
                .containsExactly("private ❌ RootCommand is only available in the dedicated discord server, not DMs");
        german.set(true);
        assertThat(channelAfter(invoker, "where text", "")).containsExactly("private ❌ Nur als Textbefehl");
        assertThat(channelAfter(invoker, "where member", "")).containsExactly("private ❌ Nur auf einem Server");
        allowed.set(false);
        assertThat(channelAfter(invoker, "where text", "")).containsExactly("private ❌ Keine Rechte");
    }

    private static List<String> channelAfter(SlashInvoker invoker, String command, String how) {
        var interaction = new FakeInteraction();
        when(interaction.event().getMember()).thenReturn(null); // a private chat
        invoker.invoke(interaction.event(), command, Map.of("how", text(how)));
        return interaction.channel();
    }

    @RootCommand("purge")
    @Permission("purge")
    public static final class Purge {

        @Execute
        public void purge(JdaCommandSource source, @Named("how") String how) throws UnsupportedInvocationException {
            switch (how) {
                case "reply and crash" -> {
                    source.reply("working");
                    throw new IllegalArgumentException("crash");
                }
                case "crash" -> throw new IllegalArgumentException("crash");
                case "text only" -> throw new UnsupportedInvocationException("only as text");
                default -> source.reply("purged");
            }
        }
    }

    @RootCommand("where")
    @Permission("where")
    public static final class Where {

        @SubCommand("text")
        public void text(JdaCommandSource source, @Context MessageReceivedEvent event) {
            source.reply("text");
        }

        @SubCommand("member")
        public void member(JdaCommandSource source, @Context Member member) {
            source.reply("member");
        }
    }
}
