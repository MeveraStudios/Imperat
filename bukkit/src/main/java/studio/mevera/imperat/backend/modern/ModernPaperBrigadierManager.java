package studio.mevera.imperat.backend.modern;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandRegistrationFlag;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.CustomArgumentType;
import io.papermc.paper.plugin.configuration.PluginMeta;
import org.bukkit.World;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jspecify.annotations.NonNull;
import studio.mevera.imperat.BaseBrigadierManager;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.FlagTokenArgumentType;
import studio.mevera.imperat.PermissiveStringArgumentType;
import studio.mevera.imperat.Version;
import studio.mevera.imperat.backend.modern.argument.NativeTypes;
import studio.mevera.imperat.backend.modern.argument.PaperNativeArgumentType;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.arguments.type.MappedArgument;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Modern-Paper Brigadier registrar. Extends the framework's
 * {@link BaseBrigadierManager} (projection-driven) to produce a
 * Brigadier {@code LiteralCommandNode<CommandSourceStack>} per Imperat
 * command, then hands it to Paper's {@link Commands} registrar through
 * the {@code COMMANDS} lifecycle event.
 *
 * <p>Argument-type lookup goes through the unified
 * {@link PaperNativeArgumentType} SPI — covers both the
 * {@code PaperBukkitArgumentType} wrappers ({@code World},
 * {@code GameMode}, {@code ItemStack}, etc.) and Imperat-side parsers
 * with native rendering ({@code PaperTargetSelectorArgument}). Imperat
 * types without a native counterpart fall back to plain string. What the
 * plugin has registered with {@code brigadierType} comes before all of these.</p>
 *
 * @since 4.0.0 (Paper module)
 */
@SuppressWarnings("UnstableApiUsage")
public final class ModernPaperBrigadierManager<S extends BukkitCommandSource> extends BaseBrigadierManager<S> {

    /** Where the types of Paper's {@code ArgumentTypes} are, also in the tests of a plugin. */
    private static final List<String> NATIVE_TYPE_PACKAGES = List.of("io.papermc.paper.", "org.mockbukkit.");

    private final BukkitImperat<S> bukkitImperat;
    private final @Nullable BootstrappedPlugin bootstrapped;

    public ModernPaperBrigadierManager(@NotNull BukkitImperat<S> imperat) {
        this(imperat, null);
    }

    /**
     * @param bootstrapped the plugin whose bootstrapper registers the commands, or {@code null} if the plugin is enabled
     * @since 4.5.0
     */
    public ModernPaperBrigadierManager(@NotNull BukkitImperat<S> imperat, @Nullable BootstrappedPlugin bootstrapped) {
        super(imperat, imperat.brigadierTypes());
        this.bukkitImperat = imperat;
        this.bootstrapped = bootstrapped;
    }

    @Override
    protected void checkAvailable(@NotNull Command<S> command) throws CommandSyntaxException {
        if (bootstrapped != null) {
            bootstrapped.requireEnabled(command);
        }
    }

    @Override
    public S wrapCommandSource(Object commandSource) {
        return bukkitImperat.wrapSender(commandSource);
    }

    @Override
    protected boolean isPlaceholder(@NotNull S source) {
        return DataPackSender.isBehind(source);
    }

    @Override
    public @NotNull ArgumentType<?> getArgumentType(
            @NotNull Argument<S> imperatArgument
    ) {
        ArgumentType<?> nativeType = paperNativeOf(imperatArgument.type());
        return nativeType != null ? nativeType : getStringArgType(imperatArgument);
    }

    @Override
    @SuppressWarnings("unchecked")
    protected @NotNull ArgumentType<String> getStringArgType(
            @NotNull Argument<S> parameter
    ) {
        ArgumentType<String> type = super.getStringArgType(parameter);
        if (type instanceof PermissiveStringArgumentType) {
            return (ArgumentType<String>) wrapForPaper(type);
        }
        return type;
    }

    /**
     * Wraps the platform-agnostic {@link FlagTokenArgumentType} in Paper's
     * {@link CustomArgumentType} (native {@code string()}) so the modern
     * registrar accepts it. Bare flag forms ({@code -sc}, {@code --scenario})
     * fit {@code string()}'s unquoted charset and stay green client-side;
     * inline {@code -name=value} still renders red on modern Paper because
     * the native charset excludes {@code =} (unchanged from before — the
     * old inline catch-all was skipped here entirely), while completions
     * and execution remain server-driven and correct.
     */
    @Override
    protected @NotNull ArgumentType<?> flagTokenArgumentType(@NotNull Predicate<String> accepted) {
        return wrapStringLike(new FlagTokenArgumentType(accepted), StringArgumentType.string());
    }

    @Override
    protected @NotNull ArgumentType<?> getArgumentType(
            @NotNull Argument<S> imperatArgument,
            @NotNull Predicate<String> reserved
    ) {
        ArgumentType<?> nativeType = paperNativeOf(imperatArgument.type());
        if (nativeType != null) {
            return nativeType;
        }
        return imperatArgument.isGreedy()
                       ? getStringArgType(imperatArgument)
                       : wrapStringLike(new PermissiveStringArgumentType(reserved), StringArgumentType.string());
    }

    @Override
    protected @NotNull ArgumentType<?> flagValueArgumentType() {
        return wrapStringLike(new PermissiveStringArgumentType(), StringArgumentType.string());
    }

    /**
     * Routes positional-arg tab completion to the Paper-native type's
     * {@code listSuggestions} when the Imperat-side type implements
     * {@link PaperNativeArgumentType}. Without this override, the base
     * class would emit Imperat-tree-derived completions; the native
     * parser already produces richer client-aware ones (selector char
     * menu, filter keys, dimension list, etc.). A type mapped from a native
     * one keeps them unless it was given suggestions of its own.
     */
    @Override
    protected @NotNull <BS> SuggestionProvider<BS> createSuggestionProvider(
            Command<S> command,
            Argument<S> parameter
    ) {
        boolean mappedWithOwnSuggestions = parameter.type() instanceof MappedArgument<S, ?, ?> mapped && mapped.hasOwnSuggestions();
        ArgumentType<?> nativeType = mappedWithOwnSuggestions ? null : paperNativeOf(parameter.type());
        if (nativeType != null) {
            return nativeSuggestionsOf(nativeType);
        }
        return super.createSuggestionProvider(command, parameter);
    }

    @Override
    protected @NotNull <BS> SuggestionProvider<BS> nativeSuggestionsOf(@NotNull ArgumentType<?> type) {
        return (context, builder) -> NativeTypes.suggest(type, context, builder);
    }

    /**
     * Builds the Brigadier node tree for {@code command} and registers it
     * with Paper's {@link Commands} registrar (captured during the
     * {@code COMMANDS} lifecycle event). The plugin is passed along, because
     * the registrar only knows it by itself while it fires the event.
     *
     * <p>Up to 1.21.3 Paper makes every label a redirect to {@code plugin:command}. A server that does not
     * send the labels with a namespace ({@code send-namespaced: false} in spigot.yml) replaces such a redirect
     * by the children of its target without asking for their permissions. The flag gives every label the
     * children themselves, which is what Paper does without it since 1.21.4.</p>
     */
    @SuppressWarnings("deprecation")
    public void register(@NotNull Commands registrar, @NotNull Command<S> command) {
        LiteralCommandNode<CommandSourceStack> node = this.parseCommandIntoNode(command);
        command.getDescription();
        String description = command.getDescription().getValueOrElse("");
        String shownDescription = description.isEmpty() ? null : description;
        List<String> aliases = new ArrayList<>(command.aliases());
        PluginMeta plugin = bootstrapped != null ? bootstrapped.meta() : bukkitImperat.getPlatform().getPluginMeta();
        if (Version.isBelow(1, 21, 4)) {
            registrar.registerWithFlags(plugin, node, shownDescription, aliases, Set.of(CommandRegistrationFlag.FLATTEN_ALIASES));
        } else {
            registrar.register(plugin, node, shownDescription, aliases);
        }
    }

    /**
     * Wraps a custom string-shaped {@link ArgumentType} in Paper's
     * {@link CustomArgumentType} so the {@code ApiMirrorRootNode}
     * accepts it. Paper's modern Brigadier registrar rejects raw
     * custom {@link ArgumentType} implementations — they must be
     * wrapped with a native type for client-side tree sync.
     * Non-permissive types pass through unchanged.
     */
    private static ArgumentType<?> wrapForPaper(ArgumentType<?> type) {
        if (type instanceof PermissiveStringArgumentType pst) {
            return wrapStringLike(pst, StringArgumentType.string());
        }
        return type;
    }

    private static ArgumentType<String> wrapStringLike(ArgumentType<String> delegate, ArgumentType<String> nativeType) {
        return new StringLike(delegate, nativeType);
    }

    /**
     * Paper only sends its own types and those of Brigadier. It also refuses a {@link CustomArgumentType} that has another
     * one behind it, so the one at the end of the chain is used.
     */
    @Override
    protected @NotNull ArgumentType<?> clientTypeOf(@NotNull ArgumentType<?> type) {
        if (type instanceof CustomArgumentType<?, ?> custom) {
            return clientTypeOf(custom.getNativeType());
        }
        if (NATIVE_TYPE_PACKAGES.stream().anyMatch(type.getClass().getName()::startsWith)) {
            return type;
        }
        try {
            return super.clientTypeOf(type);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Minecraft does not know " + type.getClass().getName() + ", so it cannot be sent to the players. "
                                                       + "Use a type of Brigadier or of Paper's ArgumentTypes, "
                                                       + "or a CustomArgumentType with one of them as its native type.", e);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    protected @NotNull ArgumentType<?> describedAs(@NotNull ArgumentType<?> clientType, @NotNull ArgumentType<String> reader) {
        return new Described((ArgumentType<Object>) clientType, reader);
    }

    /** Like {@link #parseCommandIntoNode(Command)}, but only to find out whether the types from the plugin can be sent. */
    public void check(@NotNull Command<S> command) {
        checkRegisteredTypes(command);
    }

    /** Paper sends {@code clientType} and reads with {@code reader}. Nodes of overloads are joined if their types are equal. */
    private record Described(ArgumentType<Object> clientType, ArgumentType<String> reader) implements CustomArgumentType<String, Object> {

        @Override
        public @NonNull String parse(@NonNull StringReader input) throws CommandSyntaxException {
            return reader.parse(input);
        }

        @Override
        public @NonNull ArgumentType<Object> getNativeType() {
            return clientType;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Described type
                           && clientType.equals(type.clientType)
                           && (reader.equals(type.reader)
                                       || (reader instanceof PermissiveStringArgumentType && type.reader instanceof PermissiveStringArgumentType));
        }

        @Override
        public int hashCode() {
            return clientType.hashCode();
        }
    }

    private static final class StringLike implements CustomArgumentType<String, String> {

        private final ArgumentType<String> delegate;
        private final ArgumentType<String> nativeType;

        private StringLike(ArgumentType<String> delegate, ArgumentType<String> nativeType) {
            this.delegate = delegate;
            this.nativeType = nativeType;
        }

        @Override
        public @NonNull String parse(@NonNull StringReader reader) throws CommandSyntaxException {
            return delegate.parse(reader);
        }

        @Override
        public @NonNull ArgumentType<String> getNativeType() {
            return nativeType;
        }
    }

    /**
     * Another {@code string()}, with which the client still reads values in quotes. Up to Minecraft 26.3 it differs from the
     * first one. Since 26.4 all of them are equal, but there the server sends each node, even one that equals another.
     */
    @Override
    protected @Nullable ArgumentType<?> silentArgumentType(@NotNull ArgumentType<?> type) {
        return type instanceof StringLike word
                       ? wrapStringLike(word.delegate, StringArgumentType.string())
                       : null;
    }

    /** With {@code server-side-dimension-suggestions}, the default since 26.3, Paper gives every world the suggestions of the server. */
    @Override
    protected boolean asksAnyway(@NotNull ArgumentType<?> type) {
        var world = bukkitImperat.config().getArgumentType(World.class);
        return world != null && type == paperNativeOf(world);
    }

    /**
     * Returns the Paper Brigadier-native type backing {@code imperatType},
     * or {@code null} if the type doesn't expose one. Single source of
     * truth used by every native-aware override on this class:
     * {@link #getArgumentType(Argument)}, {@link #getFlagValueArgumentType(FlagArgument)},
     * {@link #createSuggestionProvider(Command, Argument)}, and
     * {@link #createNativeFlagValueSuggester(FlagArgument)}.
     */
    private @Nullable ArgumentType<?> paperNativeOf(
            studio.mevera.imperat.command.arguments.type.ArgumentType<S, ?> imperatType
    ) {
        return imperatType.unmapped() instanceof PaperNativeArgumentType paperNative
                       ? paperNative.nativeType()
                       : null;
    }
}
