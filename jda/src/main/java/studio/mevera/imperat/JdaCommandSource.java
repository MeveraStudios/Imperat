package studio.mevera.imperat;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.unions.MessageChannelUnion;
import net.dv8tion.jda.api.events.GenericEvent;
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.requests.RestAction;
import net.dv8tion.jda.api.utils.messages.MessageCreateData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.context.CommandSource;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The Discord user who ran a command, either as a slash command or as a text message
 * ({@link JdaTextCommands}).
 *
 * <p>Commands that answer through {@link #send}, {@link #sendPrivately} and {@link #reply} work the
 * same way for both. Slash-only features (modals on the command itself) are reached through
 * {@link #slashEvent()}, which is {@code null} for a text command.</p>
 *
 * <p>Ephemeral messages only exist as an answer to an interaction, and a text message is not one.
 * {@link #sendPrivately} therefore hands text commands to the configured {@link JdaPrivateReplier}
 * (by default a "Show" button whose click answers ephemerally).</p>
 *
 * <p>While a member still fills in the options of a slash command, suggestion providers and permission checks get a
 * source as well ({@link #isAutoComplete()}). It cannot answer, as Discord only takes suggestions then.</p>
 */
public final class JdaCommandSource implements CommandSource {

    private final @Nullable SlashCommandInteractionEvent slash;
    private final @Nullable MessageReceivedEvent message;
    private final @Nullable CommandAutoCompleteInteractionEvent autoComplete;
    private final @Nullable JdaPrivateReplier privateReplier;
    private final String label;
    private final String commandPath;
    /** What Discord answered when it was asked for a user before the command ran; empty if it gave none. */
    private final Map<Long, Optional<User>> lookedUpUsers;
    /** Only set while {@link JdaUserLookup} finds out which users the command needs. */
    private final @Nullable MissingUsers missingUsers;
    /** Slash only: completes once JDA has the latest answer. JDA sends answers in the order it gets them. */
    private final AtomicReference<CompletableFuture<Void>> latestAnswer =
            new AtomicReference<>(CompletableFuture.completedFuture(null));
    /**
     * Slash only: whether the deferred "thinking…" response is gone. As long as it is there, Discord puts the
     * next answer in its place, as visible as it was. Only the answer whose turn it is reads or replaces this.
     */
    private CompletableFuture<Boolean> thinkingGone = CompletableFuture.completedFuture(false);

    private JdaCommandSource(
            @Nullable SlashCommandInteractionEvent slash,
            @Nullable MessageReceivedEvent message,
            @Nullable CommandAutoCompleteInteractionEvent autoComplete,
            @Nullable JdaPrivateReplier privateReplier,
            String label,
            String commandPath,
            Map<Long, Optional<User>> lookedUpUsers,
            @Nullable MissingUsers missingUsers
    ) {
        this.slash = slash;
        this.message = message;
        this.autoComplete = autoComplete;
        this.privateReplier = privateReplier;
        this.label = label;
        this.commandPath = commandPath;
        this.lookedUpUsers = lookedUpUsers;
        this.missingUsers = missingUsers;
    }

    private JdaCommandSource(
            @Nullable SlashCommandInteractionEvent slash,
            @Nullable MessageReceivedEvent message,
            @Nullable JdaPrivateReplier privateReplier,
            String label,
            String commandPath
    ) {
        this(slash, message, null, privateReplier, label, commandPath, new ConcurrentHashMap<>(), null);
    }

    /** A slash command source. */
    public static @NotNull JdaCommandSource ofSlash(@NotNull SlashCommandInteractionEvent event) {
        Objects.requireNonNull(event, "event");
        return new JdaCommandSource(event, null, null, event.getName(), event.getFullCommandName());
    }

    /**
     * A text command source.
     *
     * @param event          the message that ran the command
     * @param label          the word the member typed to run it (a command name, alias or custom trigger)
     * @param commandPath    the command it ran, written like a slash command's full name ({@code "ticket staff add"})
     * @param privateReplier how {@link #sendPrivately} answers; {@code null} answers in the channel
     */
    public static @NotNull JdaCommandSource ofMessage(
            @NotNull MessageReceivedEvent event,
            @NotNull String label,
            @NotNull String commandPath,
            @Nullable JdaPrivateReplier privateReplier
    ) {
        Objects.requireNonNull(event, "event");
        return new JdaCommandSource(null, event, privateReplier, label, commandPath);
    }

    /**
     * The source of a member who still fills in the options of a slash command.
     *
     * @since 4.5.0
     */
    public static @NotNull JdaCommandSource ofAutoComplete(@NotNull CommandAutoCompleteInteractionEvent event) {
        Objects.requireNonNull(event, "event");
        return new JdaCommandSource(
                null, null, event, null, event.getName(), event.getFullCommandName(), new ConcurrentHashMap<>(), null);
    }

    static JdaCommandSource dummy() {
        return new JdaCommandSource(null, null, null, "", "");
    }

    /** The same source for a trial parse: it notes the users that have to be fetched, and has none of them. */
    JdaCommandSource noting(MissingUsers missing) {
        return new JdaCommandSource(slash, message, autoComplete, privateReplier, label, commandPath, lookedUpUsers, missing);
    }

    // ---------------------------------------------------------------- what ran the command

    /** @return whether the command ran as a slash command */
    public boolean isSlash() {
        return slash != null;
    }

    /** @return whether the command ran from a text message */
    public boolean isMessage() {
        return message != null;
    }

    /**
     * @return whether nothing runs yet, and a member who fills in a slash command gets suggestions. Answers are not
     * possible then: {@link #reply}, {@link #warn} and {@link #error} do nothing, and the futures of {@link #send} and
     * {@link #sendPrivately} fail.
     * @since 4.5.0
     */
    public boolean isAutoComplete() {
        return autoComplete != null;
    }

    /**
     * @return the event that asks for suggestions, or {@code null} if a command runs. Imperat answers it, with what
     * the suggestion providers return.
     * @since 4.5.0
     */
    public @Nullable CommandAutoCompleteInteractionEvent autoCompleteEvent() {
        return autoComplete;
    }

    /** @return the slash command event, or {@code null} for a text command */
    public @Nullable SlashCommandInteractionEvent slashEvent() {
        return slash;
    }

    /** @return the message event, or {@code null} for a slash command */
    public @Nullable MessageReceivedEvent messageEvent() {
        return message;
    }

    /** @return the message that ran a text command, or {@code null} for a slash command */
    public @Nullable Message message() {
        return message == null ? null : message.getMessage();
    }

    /**
     * @return the event that ran the command: a {@link SlashCommandInteractionEvent} or a {@link MessageReceivedEvent}.
     * While the command is only filled in, it is the {@link CommandAutoCompleteInteractionEvent}.
     */
    @Override
    public GenericEvent origin() {
        return slash != null ? slash : message != null ? message : autoComplete;
    }

    /** @return the word used to run the command: the slash command's name, or what the member typed */
    public @NotNull String label() {
        return label;
    }

    /**
     * @return the command that ran, written like a slash command's full name: {@code "ban"},
     * {@code "ticket staff"}, {@code "ticket staff add"}. Text commands resolve their subcommands the same way.
     */
    public @NotNull String commandPath() {
        return commandPath;
    }

    @Override
    public String name() {
        return user().getName();
    }

    @Override
    public boolean isConsole() {
        return guild() == null;
    }

    @Override
    public UUID uuid() {
        return UUID.nameUUIDFromBytes(user().getId().getBytes());
    }

    public @NotNull User user() {
        if (autoComplete != null) return autoComplete.getUser();
        return slash != null ? slash.getUser() : requireMessage().getAuthor();
    }

    public @Nullable Member member() {
        if (autoComplete != null) return autoComplete.getMember();
        return slash != null ? slash.getMember() : requireMessage().getMember();
    }

    public @Nullable Guild guild() {
        if (autoComplete != null) return autoComplete.getGuild();
        if (slash != null) return slash.getGuild();
        return requireMessage().isFromGuild() ? message.getGuild() : null;
    }

    public @NotNull MessageChannelUnion channel() {
        if (autoComplete != null) return autoComplete.getChannel();
        return slash != null ? slash.getChannel() : requireMessage().getChannel();
    }

    public @NotNull JDA jda() {
        if (autoComplete != null) return autoComplete.getJDA();
        return slash != null ? slash.getJDA() : requireMessage().getJDA();
    }

    // ---------------------------------------------------------------- entities the command already carries

    /**
     * A user the invocation already resolved: a slash option's user or a mentioned user.
     * Falls back to the JDA cache, then to the users that were fetched from Discord for this command's arguments.
     */
    public @Nullable User findUser(long id) {
        User found = fromInvocation(id, OptionMapping::getAsUser, m -> m.getMentions().getUsers());
        if (found == null) {
            found = jda().getUserById(id);
        }
        return found != null ? found : lookedUpUsers.getOrDefault(id, Optional.empty()).orElse(null);
    }

    /**
     * Whether Discord was asked for this user before the command ran. If {@link #findUser} has no such user then,
     * Discord does not know them or did not answer in time, and there is no point in asking again.
     *
     * <p>Also {@code true} while Imperat parses a command only to find out which users to ask for. It notes the ID then.</p>
     *
     * <p>This is for {@link studio.mevera.imperat.type.UserArgument}. A type of your own gets its users best by
     * delegating to that one.</p>
     *
     * @param id the user's ID
     * @return whether an argument type must not fetch the user itself
     * @since 4.5.0
     */
    public boolean hasLookedUpUser(long id) {
        if (lookedUpUsers.containsKey(id)) {
            return true;
        }
        if (missingUsers == null) {
            return false;
        }
        missingUsers.add(id);
        return true;
    }

    /** Takes what Discord answered when it was asked for a user, {@code null} if it gave none. */
    void addLookedUpUser(long id, @Nullable User user) {
        lookedUpUsers.put(id, Optional.ofNullable(user));
    }

    /** A member the invocation already resolved, falling back to the server's member cache. */
    public @Nullable Member findMember(long id) {
        Member found = fromInvocation(id, OptionMapping::getAsMember, m -> m.getMentions().getMembers());
        if (found != null) return found;
        Guild guild = guild();
        return guild == null ? null : guild.getMemberById(id);
    }

    /** A role the invocation already resolved, falling back to the server's roles. */
    public @Nullable Role findRole(long id) {
        Role found = fromInvocation(id, option -> option.getType() == OptionType.ROLE || option.getType() == OptionType.MENTIONABLE
                                                       ? option.getAsRole() : null,
                m -> m.getMentions().getRoles());
        if (found != null) return found;
        Guild guild = guild();
        return guild == null ? null : guild.getRoleById(id);
    }

    private <T extends net.dv8tion.jda.api.entities.ISnowflake> @Nullable T fromInvocation(
            long id,
            Function<OptionMapping, T> fromOption,
            Function<Message, java.util.List<T>> fromMentions
    ) {
        if (slash != null) {
            for (OptionMapping option : slash.getOptions()) {
                OptionType type = option.getType();
                if (type != OptionType.USER && type != OptionType.ROLE && type != OptionType.MENTIONABLE) continue;
                T value;
                try {
                    value = fromOption.apply(option);
                } catch (IllegalStateException wrongType) {
                    continue;
                }
                if (value != null && value.getIdLong() == id) return value;
            }
            return null;
        }
        if (message != null) {
            for (T mentioned : fromMentions.apply(message.getMessage())) {
                if (mentioned.getIdLong() == id) return mentioned;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- answering

    /**
     * Answers the command where everyone can see it. A slash command's first answer replaces its
     * "thinking…" response; a text command's answer replies to the member's message.
     */
    public @NotNull CompletableFuture<Message> send(@NotNull MessageCreateData data) {
        if (autoComplete != null) {
            return cannotAnswer();
        }
        if (slash != null) {
            return answerPublicly(() -> slash.isAcknowledged()
                                                ? slash.getHook().sendMessage(data).submit()
                                                : slash.reply(data).submit().thenCompose(hook -> hook.retrieveOriginal().submit()));
        }
        return requireMessage().getMessage().reply(data)
                       .mentionRepliedUser(false)
                       .failOnInvalidReply(false)
                       .submit();
    }

    /**
     * Answers the command so only the member sees it. A slash command answers ephemerally (removing
     * the public "thinking…" response first); a text command goes through the {@link JdaPrivateReplier}.
     *
     * <p>If the "thinking…" response cannot be removed, the answer is sent all the same, and Discord shows it
     * in place of that response, to everyone.</p>
     *
     * <p>Without the "thinking…" response the command has no original response anymore, and
     * {@link InteractionHook#editOriginal(String)} fails. Give later answers through this source: it sends them
     * after the removal, while an answer given through the hook in the meantime can be removed as well. An answer
     * the command gave through the hook before stays, provided it has reached Discord by then.</p>
     */
    public @NotNull CompletableFuture<Void> sendPrivately(@NotNull MessageCreateData data) {
        if (autoComplete != null) {
            return cannotAnswer();
        }
        if (slash != null) {
            return answerPrivately(data);
        }
        MessageReceivedEvent event = requireMessage();
        if (privateReplier == null) {
            return send(data).thenApply(ignored -> null);
        }
        return privateReplier.send(event, data);
    }

    /** Answers publicly with plain text. */
    @Override
    public void reply(String message) {
        if (autoComplete != null) {
            return;
        }
        MessageCreateData data = MessageCreateData.fromContent(message);
        if (slash != null) {
            logFailure(answerPublicly(() -> submit(data, false)));
        } else {
            send(data);
        }
    }

    /**
     * A warning: ephemeral for slash commands, a reply for text commands. As a slash command's first answer it
     * removes the "thinking…" response, with the consequences described at {@link #sendPrivately}.
     */
    @Override
    public void warn(String message) {
        alert("⚠️ " + message);
    }

    /**
     * An error: ephemeral for slash commands, a reply for text commands. As a slash command's first answer it
     * removes the "thinking…" response, with the consequences described at {@link #sendPrivately}.
     */
    @Override
    public void error(String message) {
        alert("❌ " + message);
    }

    private void alert(String message) {
        if (autoComplete != null) {
            return;
        }
        MessageCreateData data = MessageCreateData.fromContent(message);
        if (slash != null) {
            logFailure(answerPrivately(data));
        } else {
            send(data);
        }
    }

    private static <T> CompletableFuture<T> cannotAnswer() {
        return CompletableFuture.failedFuture(
                new IllegalStateException("The command does not run yet. Discord only takes suggestions for its options now."));
    }

    // ---------------------------------------------------------------- answering a slash command

    /**
     * Answers right away, unless a private answer before it still waits for the "thinking…" response to go.
     * The caller gets a future of its own, so the answers after this one do not notice when it times out.
     */
    private <T> CompletableFuture<T> answerPublicly(Supplier<CompletableFuture<T>> answer) {
        CompletableFuture<T> outcome = new CompletableFuture<>();
        CompletableFuture<Void> handedOver = new CompletableFuture<>();
        CompletableFuture<Void> earlier = latestAnswer.getAndSet(handedOver);
        if (earlier.isDone()) {
            return handOver(handedOver, () -> submitPublicly(answer, outcome));
        }
        earlier.thenRun(() -> handOver(handedOver, () -> submitPublicly(answer, outcome))).exceptionally(failure -> {
            outcome.completeExceptionally(causeOf(failure));
            return null;
        });
        return outcome;
    }

    private CompletableFuture<Void> answerPrivately(MessageCreateData data) {
        CompletableFuture<Void> handedOver = new CompletableFuture<>();
        return latestAnswer.getAndSet(handedOver)
                       .thenCompose(ignored -> removeThinking())
                       .thenCompose(ignored -> handOver(handedOver, () -> submit(data, true)))
                       .copy(); // cancelling or timing out the stage above would keep it from handing over
    }

    /** Submits a public answer and reports to its caller, who can still cancel the request. */
    private <T> CompletableFuture<T> submitPublicly(Supplier<CompletableFuture<T>> answer, CompletableFuture<T> outcome) {
        if (outcome.isCancelled()) {
            return outcome;
        }
        CompletableFuture<T> request = answer.get();
        CompletableFuture<Boolean> shown = new CompletableFuture<>();
        thinkingGone = thinkingGone.thenCompose(gone -> gone ? CompletableFuture.completedFuture(true) : shown);
        request.whenComplete((result, failure) -> {
            shown.complete(failure == null);
            if (failure == null) {
                outcome.complete(result);
            } else {
                outcome.completeExceptionally(failure);
            }
        });
        outcome.whenComplete((ignored, failure) -> {
            if (outcome.isCancelled()) {
                request.cancel(true);
            }
        });
        return outcome;
    }

    private CompletableFuture<Void> submit(MessageCreateData data, boolean ephemeral) {
        RestAction<?> answer = slash.isAcknowledged()
                                       ? slash.getHook().sendMessage(data).setEphemeral(ephemeral)
                                       : slash.reply(data).setEphemeral(ephemeral);
        return answer.submit().thenApply(ignored -> null);
    }

    /** Gives JDA an answer and lets the next one follow, also when JDA does not take it. */
    private static <T> T handOver(CompletableFuture<Void> handedOver, Supplier<T> answer) {
        try {
            return answer.get();
        } finally {
            handedOver.complete(null);
        }
    }

    /**
     * Makes sure the next answer decides its own visibility. Never fails: an answer that turns out public is
     * better than a lost one.
     */
    private CompletableFuture<Boolean> removeThinking() {
        thinkingGone = thinkingGone
                               .thenCompose(gone -> gone || !slash.isAcknowledged()
                                                            ? CompletableFuture.completedFuture(null)
                                                            : deleteThinking(slash.getHook()))
                               .handle((ignored, failure) -> true);
        return thinkingGone;
    }

    /**
     * Deletes the original response, unless the command already answered with it through the event's hook.
     * Without an answer to that question it is deleted: it nearly always still says "thinking…", and leaving it
     * would show the private answer to everyone.
     */
    private static CompletableFuture<Void> deleteThinking(InteractionHook hook) {
        return hook.retrieveOriginal().submit()
                       .handle((original, failure) -> original == null || original.getFlags().contains(Message.MessageFlag.LOADING))
                       .thenCompose(thinking -> thinking
                                                        ? hook.deleteOriginal().submit()
                                                        : CompletableFuture.completedFuture(null));
    }

    /** Reports a failure the way {@link RestAction#queue()} does. */
    private static void logFailure(CompletableFuture<?> sent) {
        sent.whenComplete((ignored, failure) -> {
            if (failure != null) {
                RestAction.getDefaultFailure().accept(causeOf(failure));
            }
        });
    }

    private static Throwable causeOf(Throwable failure) {
        return failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
    }

    private MessageReceivedEvent requireMessage() {
        if (message == null) {
            throw new IllegalStateException("This source has no event (a dummy source)");
        }
        return message;
    }

    /** The users a trial parse would have to fetch. */
    static final class MissingUsers {

        private final Thread parsing = Thread.currentThread();
        private final Set<Long> ids = new LinkedHashSet<>();

        /** A {@code CompletableFuture} argument asks on a worker thread. Its handler starts without the user, so nobody waits for that one. */
        private void add(long id) {
            if (Thread.currentThread() == parsing) {
                ids.add(id);
            }
        }

        Set<Long> ids() {
            return ids;
        }
    }
}
