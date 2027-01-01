package studio.mevera.imperat;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.annotations.types.DefaultPermissions;
import studio.mevera.imperat.annotations.types.PrivateReply;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.tree.help.CommandHelp;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.exception.NoDMSException;
import studio.mevera.imperat.exception.UnsupportedInvocationException;
import studio.mevera.imperat.providers.CommandSourceMapper;
import studio.mevera.imperat.responses.JdaResponseKey;
import studio.mevera.imperat.responses.ResponseRegistry;
import studio.mevera.imperat.type.MemberArgument;
import studio.mevera.imperat.type.RoleArgument;
import studio.mevera.imperat.type.UserArgument;
import studio.mevera.imperat.util.TypeWrap;
import studio.mevera.imperat.util.priority.Priority;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

public class JdaConfigBuilder<S extends JdaCommandSource>
        extends ConfigBuilder<S, JdaImperat<S>, JdaConfigBuilder<S>> {

    private final JDA jda;
    private JdaTextCommands textCommands;
    private Function<? super String, DefaultMemberPermissions> defaultPermissions =
            JdaCommandSettings.NONE.defaultPermissions();
    private Predicate<? super String> privateReplies = JdaCommandSettings.NONE.privateReplies();

    JdaConfigBuilder(@NotNull JDA jda, Class<S> sourceClass, CommandSourceMapper<JdaCommandSource, S> mapper) {
        super(sourceClass);
        this.jda = jda;
        config.setSourceMapper(mapper);
        registerContextResolvers();
        registerSourceResolvers();
        registerArgumentTypes();
        registerThrowableResolvers();
        registerDefaultResponses();
        config.registerDependencyResolver(JDA.class, () -> jda);
    }

    private void registerContextResolvers() {
        deferredDefaults.add(cfg -> {
            cfg.registerContextArgumentProvider(
                    TypeWrap.ofParameterized(ExecutionContext.class, sourceClass).getType(),
                    (ctx, param) -> ctx
            );
            cfg.registerContextArgumentProvider(
                    TypeWrap.ofParameterized(CommandHelp.class, sourceClass).getType(),
                    (ctx, param) -> CommandHelp.create(ctx)
            );
        });
        config.registerContextArgumentProvider(SlashCommandInteractionEvent.class, (ctx, param) -> {
            SlashCommandInteractionEvent event = ctx.source().slashEvent();
            if (event == null) {
                throw new UnsupportedInvocationException(
                        JdaResponseKey.ONLY_SLASH_COMMAND, "This command only works as a slash command.");
            }
            return event;
        });
        config.registerContextArgumentProvider(MessageReceivedEvent.class, (ctx, param) -> {
            MessageReceivedEvent event = ctx.source().messageEvent();
            if (event == null) {
                throw new UnsupportedInvocationException(
                        JdaResponseKey.ONLY_TEXT_COMMAND, "This command only works as a text command.");
            }
            return event;
        });
        config.registerContextArgumentProvider(JDA.class, (ctx, param) -> jda);
        config.registerContextArgumentProvider(Guild.class, (ctx, param) -> ctx.source().guild());
        config.registerContextArgumentProvider(MessageChannel.class, (ctx, param) -> ctx.source().channel());
    }

    private void registerSourceResolvers() {
        // v4: SourceProviderRegistry deleted. Member / User come from
        // ContextArgumentProvider so DM-only / member-only gating still
        // works.
        config.registerContextArgumentProvider(Member.class, (ctx, p) -> {
            Member member = ctx.source().member();
            if (member == null) {
                throw new NoDMSException();
            }
            return member;
        });
        config.registerContextArgumentProvider(User.class, (ctx, p) -> ctx.source().user());
    }

    private void registerArgumentTypes() {
        registerDefaultArgType(Role.class, new RoleArgument());
        registerDefaultArgType(User.class, new UserArgument(jda));
        registerDefaultArgType(Member.class, new MemberArgument());
    }

    /** Below the priority of {@code argType}, so an argument type of the user always replaces it. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void registerDefaultArgType(Class<?> type, ArgumentType<?, ?> argumentType) {
        config.getArgumentTypeRegistry().registerResolver(type, () -> (ArgumentType) argumentType, Priority.LOW.plus(1));
    }

    private void registerThrowableResolvers() {
        config.setErrorHandler(NoDMSException.class, (ex, ctx) ->
                config.getResponseRegistry().sendResponse(JdaResponseKey.ONLY_GUILD, ctx, null)
        );
        config.setErrorHandler(UnsupportedInvocationException.class, (ex, ctx) -> {
            if (ex.getResponseKey() == null) {
                ctx.source().error(ex.getMessage());
            } else {
                config.getResponseRegistry().sendResponse(ex.getResponseKey(), ctx, null);
            }
        });
    }

    private void registerDefaultResponses() {
        this.visit(ImperatConfig::getResponseRegistry, registry -> {
            registry.registerResponse(JdaResponseKey.UNKNOWN_USER, () -> "Unknown user: %input%", "input");
            registry.registerResponse(JdaResponseKey.UNKNOWN_MEMBER, () -> "Unknown member: %input%", "input");
            registry.registerResponse(JdaResponseKey.UNKNOWN_ROLE, () -> "Unknown role: %input%", "input");
            registerError(registry, JdaResponseKey.NO_PERMISSION, "You don't have permission to use this command.");
            registerError(registry, JdaResponseKey.ONLY_GUILD, new NoDMSException().getMessage());
            registerError(registry, JdaResponseKey.ONLY_SLASH_COMMAND, "This command only works as a slash command.");
            registerError(registry, JdaResponseKey.ONLY_TEXT_COMMAND, "This command only works as a text command.");
        });
    }

    private static void registerError(ResponseRegistry registry, JdaResponseKey key, String text) {
        registry.registerResponse(key, () -> text);
        registry.getResponse(key).markAsError();
    }

    /**
     * Lets the commands also run from text messages ({@code !ban @user 1d}); off unless set.
     *
     * @see JdaTextCommands
     */
    public JdaConfigBuilder<S> textCommands(@NotNull JdaTextCommands textCommands) {
        this.textCommands = java.util.Objects.requireNonNull(textCommands, "textCommands");
        return this;
    }

    /**
     * The Discord permissions a member needs to see a slash command, for commands without
     * {@link DefaultPermissions @DefaultPermissions}, such as those built with {@link Command#create}:
     *
     * <pre>{@code
     * .defaultPermissions(name -> switch (name) {
     *     case "purge" -> DefaultMemberPermissions.enabledFor(Permission.MESSAGE_MANAGE);
     *     case "setup" -> DefaultMemberPermissions.DISABLED; // administrators only
     *     default -> null;
     * })
     * }</pre>
     *
     * <p>What {@link DefaultPermissions} says about the effect of this setting holds here as well.</p>
     *
     * @param defaultPermissions gives the permissions for the name of a root command, or {@code null} to show it to
     *                           everyone. It is asked again whenever the commands are sent to Discord, and must
     *                           not throw: Discord would get none of the commands then.
     * @return this builder
     * @since 4.5.0
     */
    public JdaConfigBuilder<S> defaultPermissions(
            @NotNull Function<? super String, DefaultMemberPermissions> defaultPermissions
    ) {
        this.defaultPermissions = Objects.requireNonNull(defaultPermissions, "defaultPermissions");
        return this;
    }

    /**
     * Whether commands without {@link PrivateReply @PrivateReply} show their answers only to the member who runs them.
     * Default {@code false}.
     *
     * @param privateReplies whether they reply privately
     * @return this builder
     * @see #privateReplies(Predicate)
     * @since 4.5.0
     */
    public JdaConfigBuilder<S> privateReplies(boolean privateReplies) {
        return privateReplies(path -> privateReplies);
    }

    /**
     * Which of the commands without {@link PrivateReply @PrivateReply}, such as those built with
     * {@link Command#create}, show their answers only to the member who runs them. Replaces
     * {@link #privateReplies(boolean)}.
     *
     * @param privateReplies tells it for the full name Discord has for the command, such as {@code "ban"} or
     *                       {@code "ticket staff add"}, also if it runs as a text command. A {@code @Shortcut} is
     *                       asked for by its own name, such as {@code "staffadd"}, and not by that of its command.
     *                       The answer for one name must stay the same. It must not throw: Discord would get none
     *                       of the commands then.
     * @return this builder
     * @since 4.5.0
     */
    public JdaConfigBuilder<S> privateReplies(@NotNull Predicate<? super String> privateReplies) {
        this.privateReplies = Objects.requireNonNull(privateReplies, "privateReplies");
        return this;
    }

    @Override
    public @NotNull JdaImperat<S> build() {
        materializeDeferredDefaults();
        return new JdaImperat<>(jda, config, textCommands, new JdaCommandSettings(defaultPermissions, privateReplies));
    }
}
