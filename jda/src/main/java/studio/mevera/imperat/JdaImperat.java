package studio.mevera.imperat;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.EventListener;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.events.Event;
import studio.mevera.imperat.events.types.CommandPostProcessEvent;
import studio.mevera.imperat.providers.CommandSourceMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

public final class JdaImperat<S extends JdaCommandSource> extends BaseImperat<S> {

    private final JDA jda;
    private final JdaSlashCommandListener listener;
    private final @Nullable JdaTextCommands textCommands;
    private final List<EventListener> textListeners = new ArrayList<>();
    private final JdaCommandSettings settings;
    private final SlashCommandMapper slashCommandMapper;
    private final PublishedMappings<SlashCommandMapper.SlashMapping> slashMappings = new PublishedMappings<>();
    private final JdaUserLookup<S> userLookup = new JdaUserLookup<>(this);
    private final AtomicBoolean syncRequested = new AtomicBoolean(false);
    private final AtomicBoolean syncRunning = new AtomicBoolean(false);

    JdaImperat(
            @NotNull JDA jda,
            @NotNull ImperatConfig<S> config,
            @Nullable JdaTextCommands textCommands,
            @NotNull JdaCommandSettings settings
    ) {
        super(config);
        this.jda = jda;
        this.settings = settings;
        this.slashCommandMapper = new SlashCommandMapper(settings);
        this.textCommands = textCommands;
        this.listener = new JdaSlashCommandListener(this);
        this.jda.addEventListener(listener);
        if (textCommands != null) {
            textListeners.add(new JdaTextCommandListener(this));
            textListeners.add(JdaRevealReplier.listener());
            if (textCommands.privateReplier() instanceof EventListener own) {
                textListeners.add(own);
            }
            textListeners.forEach(this.jda::addEventListener);
        }
    }

    public static JdaConfigBuilder<JdaCommandSource> builder(@NotNull JDA jda) {
        return new JdaConfigBuilder<>(jda, JdaCommandSource.class, CommandSourceMapper.identity());
    }

    public static <S extends JdaCommandSource> JdaConfigBuilder<S> builder(
            @NotNull JDA jda, Class<S> sourceClass, CommandSourceMapper<JdaCommandSource, S> mapper
    ) {
        return new JdaConfigBuilder<>(jda, sourceClass, mapper);
    }

    @Override
    public void registerSimpleCommand(Command<S> command) {
        super.registerSimpleCommand(command);
        scheduleSync();
    }

    @SafeVarargs
    @Override
    public final void registerCommands(Command<S>... commands) {
        for (final var command : commands) {
            super.registerSimpleCommand(command);
        }
        scheduleSync();
    }

    @Override
    public void registerCommands(Class<?>... commands) {
        for (final var command : commands) {
            this.registerCommand(command);
        }
        scheduleSync();
    }

    @Override
    public void registerCommands(Object... commandInstances) {
        for (var obj : commandInstances) {
            super.registerCommand(obj);
        }
        scheduleSync();
    }

    @Override
    public void unregisterCommand(String name) {
        super.unregisterCommand(name);
        scheduleSync();
    }

    @Override
    public void unregisterAllCommands() {
        super.unregisterAllCommands();
        scheduleSync();
    }

    /** Fails for default permissions Discord cannot apply. The commands themselves are sent to Discord later. */
    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    protected void publishToPlatform(@NotNull Command<S> command) {
        settings.defaultPermissionsOf((Command<JdaCommandSource>) (Command) command);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Lets a text command reply privately if the overload its input matches does. This event is the first to know it.
     * A listener would be too weak for that, as the event bus may run it later or not at all.</p>
     */
    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public <E extends Event> void publishEvent(E event) {
        if (event instanceof CommandPostProcessEvent<?> matched
                    && matched.getContext().source() instanceof JdaCommandSource source && source.isMessage()
                    && settings.repliesPrivately((CommandPathway) matched.getContext().getDetectedPathway())) {
            source.replyPrivately();
        }
        super.publishEvent(event);
    }

    @Override
    public JDA getPlatform() {
        return jda;
    }

    @Override
    public void shutdownPlatform() {
        jda.removeEventListener(listener);
        textListeners.forEach(jda::removeEventListener);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public S createDummySender() {
        JdaCommandSource platform = JdaCommandSource.dummy();
        CommandSourceMapper mapper = config().sourceMapper();
        return (S) mapper.wrap(platform);
    }

    /**
     * Wraps a {@link SlashCommandInteractionEvent}, a {@link CommandAutoCompleteInteractionEvent} or an existing
     * {@link JdaCommandSource}.
     * Text command sources are made by {@link #dispatchText}, which knows the trigger and path.
     */
    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public S wrapSender(Object sender) {
        JdaCommandSource platform;
        if (sender instanceof JdaCommandSource source) {
            platform = source;
        } else if (sender instanceof SlashCommandInteractionEvent event) {
            platform = JdaCommandSource.ofSlash(event);
        } else if (sender instanceof CommandAutoCompleteInteractionEvent event) {
            platform = JdaCommandSource.ofAutoComplete(event);
        } else {
            throw new IllegalArgumentException("Cannot make a command source from " + sender);
        }
        CommandSourceMapper mapper = config().sourceMapper();
        return (S) mapper.wrap(platform);
    }

    /** @return the text command settings, or {@code null} when text commands are off */
    public @Nullable JdaTextCommands getTextCommands() {
        return textCommands;
    }

    /**
     * Runs the text command in {@code event}, if it is one. The registered listener calls this for
     * every received message; call it yourself to feed messages from elsewhere.
     *
     * <p>The command has run when this returns, unless it needs a user that has to be fetched from Discord first.
     * Then it runs on another thread as soon as the user is there.</p>
     *
     * @return whether the message ran (or tried to run) a command
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public boolean dispatchText(@NotNull MessageReceivedEvent event) {
        JdaTextCommands text = textCommands;
        if (text == null || !text.accepts(event)) {
            return false;
        }
        JdaTextInvocation.Typed typed = JdaTextInvocation.read(
                event.getMessage().getContentRaw(),
                text.prefixes(event),
                text.mentionPrefix() ? event.getJDA().getSelfUser().getId() : null
        );
        if (typed == null) {
            return false;
        }

        String path = text.triggers().resolve(event, typed.trigger());
        if (path == null && text.commandNames()) {
            Command<S> named = getCommand(typed.trigger());
            path = named == null ? null : named.getName();
        }
        if (path == null) {
            return false;
        }
        List<String> names = JdaTextInvocation.pathNames(path);
        if (names.isEmpty()) {
            return false;
        }
        Command<S> root = getCommand(names.get(0));
        if (root == null) {
            return false;
        }

        JdaTextInvocation.Resolved resolved = JdaTextInvocation.resolve(
                (Command<JdaCommandSource>) (Command) root, names, typed.remainder());
        if (text.replyTargets()) {
            net.dv8tion.jda.api.entities.Message replied = event.getMessage().getReferencedMessage();
            if (replied != null && replied.getAuthor().getIdLong() != event.getJDA().getSelfUser().getIdLong()) {
                resolved = JdaTextInvocation.withReplyTarget(resolved, replied.getAuthor().getIdLong());
            }
        }
        S source = wrapSender(JdaCommandSource.ofMessage(event, typed.trigger(), resolved.commandPath(), text.privateReplier()));
        // Permissions are checked while executing; a refusal goes to the PermissionDeniedException handler.
        if (text.typing()) {
            event.getChannel().sendTyping().queue(null, ignored -> { });
        }
        executeReceived(config().getContextFactory().createContext(
                this, source, root, root.getName(), ArgumentInput.parse(resolved.input())));
        return true;
    }

    /** Runs a command on the thread that received it, or on another one if it needs users from Discord first. */
    void executeReceived(CommandContext<S> context) {
        userLookup.beforeRunning(context, () -> execute(context));
    }

    SlashCommandMapper.SlashMapping getSlashMapping(String name) {
        return slashMappings.get(name.toLowerCase(Locale.ROOT));
    }

    private void scheduleSync() {
        syncRequested.set(true);

        if (syncRunning.compareAndSet(false, true)) {
            startSyncWorker();
        }
    }

    private void startSyncWorker() {
        CompletableFuture.runAsync(this::drainSync)
                .whenComplete((ignored, error) -> {
                    if (error != null) {
                        System.err.println("Failed to synchronize Discord commands: "
                                                   + error.getMessage());
                    }
                });
    }

    private void drainSync() {
        try {
            while (syncRequested.getAndSet(false)) {
                syncCommands().join();
            }
        } finally {
            syncRunning.set(false);

            if (syncRequested.get() && syncRunning.compareAndSet(false, true)) {
                startSyncWorker();
            }
        }
    }

    private CompletableFuture<Void> syncCommands() {
        Map<String, SlashCommandMapper.SlashMapping> next = new LinkedHashMap<>();
        List<CommandData> data = new ArrayList<>();
        for (Command<S> cmd : getRegisteredCommands()) {
            SlashCommandMapper.SlashMapping mapping =
                    slashCommandMapper.mapCommand((Command<JdaCommandSource>) cmd);
            next.put(cmd.getName().toLowerCase(Locale.ROOT), mapping);
            data.add(mapping.commandData());
        }

        return slashMappings.publish(next, () -> jda.updateCommands().addCommands(data).submit());
    }

    /**
     * Synchronizes the registered commands to a guild.
     *
     * @param guild the guild whose commands should be replaced
     * @return a future completed when Discord has applied the command update
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public CompletableFuture<List<net.dv8tion.jda.api.interactions.commands.Command>> syncGuild(
            Guild guild
    ) {
        List<CommandData> data = new ArrayList<>();
        for (Object command : getRegisteredCommands()) {
            data.add(slashCommandMapper.mapCommand((Command) command).commandData());
        }

        return guild.updateCommands()
                       .addCommands(data)
                       .submit();
    }
}
