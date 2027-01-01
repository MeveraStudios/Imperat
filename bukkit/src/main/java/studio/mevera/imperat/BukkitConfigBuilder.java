package studio.mevera.imperat;

import net.kyori.adventure.audience.Audience;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.adventure.AdventureProvider;
import studio.mevera.imperat.adventure.CastingAdventure;
import studio.mevera.imperat.adventure.EmptyAdventure;
import studio.mevera.imperat.command.tree.help.CommandHelp;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.exception.ResponseException;
import studio.mevera.imperat.providers.CommandSourceMapper;
import studio.mevera.imperat.providers.SourceProvider;
import studio.mevera.imperat.responses.BukkitResponseKey;
import studio.mevera.imperat.util.TypeWrap;
import studio.mevera.imperat.util.reflection.Reflections;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

/**
 * Configuration builder for BukkitImperat instances.
 * This builder provides a fluent API for configuring and customizing the behavior
 * of Imperat commands in a Bukkit/Spigot/Paper environment.
 *
 * <p>The builder automatically sets up backend-agnostic defaults:</p>
 * <ul>
 *   <li>Exception handlers for common Bukkit scenarios</li>
 *   <li>CommandSource resolvers for type-safe command source handling</li>
 *   <li>Adventure API integration with automatic detection</li>
 *   <li>Permission system integration</li>
 * </ul>
 *
 * <p>Backend-specific defaults (parameter types, Brigadier wiring) are applied
 * by the chosen {@link studio.mevera.imperat.backend.BukkitBackend} during
 * {@code BukkitImperat} construction — modern Paper installs Paper-native
 * argument types with client-side suggestions, legacy installs the existing
 * name-based bukkit types.</p>
 *
 * <p>Usage Example:</p>
 * <pre>{@code
 * BukkitImperat imperat = BukkitImperat.builder(plugin).build();
 * }</pre>
 *
 * @author Imperat Framework
 * @see BukkitImperat
 * @since 1.0
 */
public class BukkitConfigBuilder<S extends BukkitCommandSource>
        extends ConfigBuilder<S, BukkitImperat<S>, BukkitConfigBuilder<S>> {

    private final static BukkitPermissionChecker<?> DEFAULT_PERMISSION_RESOLVER = new BukkitPermissionChecker<>();

    private final @Nullable Plugin plugin;
    private final BrigadierTypeRegistry<S> brigadierTypes = new BrigadierTypeRegistry<>();
    private AdventureProvider<CommandSender> adventureProvider;
    private boolean setOverrideBrigadierMessaging = true;

    /** @param plugin {@code null} when a bootstrapper runs, see {@link ImperatBootstrap} */
    @SuppressWarnings({"unchecked", "rawtypes"}) BukkitConfigBuilder(@Nullable Plugin plugin, Class<S> sourceClass,
            CommandSourceMapper<BukkitCommandSource, S> mapper) {
        super(sourceClass);
        this.plugin = plugin;
        config.setSourceMapper(mapper);
        config.setPermissionResolver((BukkitPermissionChecker) DEFAULT_PERMISSION_RESOLVER);
        registerBukkitResponses();
        registerDefaultSourceProviders();
        registerContextResolvers();
        config.setDefaultSuggestionProvider(
                (context, argument) -> {
                    BukkitCommandSource source = context.source();
                    List<String> onlinePlayers = new ArrayList<>();
                    final Player player = source.isConsole() ? null : source.asPlayer();
                    for (final Player online : source.origin().getServer().getOnlinePlayers()) {
                        final String name = online.getName();
                        if ((player == null || player.canSee(online)) && name.startsWith(context.getArgToComplete().value())) {
                            onlinePlayers.add(name);
                        }
                    }
                    return onlinePlayers;
                }
        );
    }

    private void registerContextResolvers() {
        // Type-literal-keyed registrations parameterized over S MUST be
        // deferred until build() — the mapper / sourceClass might still
        // change before the user calls build(). Building the type literal
        // eagerly here would freeze it to the wrong S.
        deferredDefaults.add(cfg -> {
            cfg.registerContextArgumentProvider(
                    TypeWrap.ofParameterized(ExecutionContext.class, sourceClass).getType(),
                    (ctx, paramElement) -> ctx
            );
            cfg.registerContextArgumentProvider(
                    TypeWrap.ofParameterized(CommandHelp.class, sourceClass).getType(),
                    (ctx, paramElement) -> CommandHelp.create(ctx)
            );
        });

        // Plugin / Server are raw-class-keyed — no S parametrization, eager is fine.
        // The plugin of a bootstrapper does not exist yet, so Imperat is asked for it.
        config.registerContextArgumentProvider(Plugin.class, (ctx, paramElement) -> (Plugin) ctx.imperat().getPlatform());
        config.registerContextArgumentProvider(Server.class, (ctx, paramElement) -> ((Plugin) ctx.imperat().getPlatform()).getServer());
    }

    private void registerDefaultSourceProviders() {
        config.registerSourceProvider(CommandSender.class, BukkitCommandSource::origin);
        config.registerSourceProvider(Player.class, SourceProvider.onlyFor(source -> !source.isConsole(), source -> {
            if (source.isConsole()) {
                throw ResponseException.of(BukkitResponseKey.ONLY_PLAYER);
            }
            return source.asPlayer();
        }));
        config.registerSourceProvider(ConsoleCommandSender.class, SourceProvider.onlyFor(BukkitCommandSource::isConsole, source -> {
            if (!source.isConsole()) {
                throw ResponseException.of(BukkitResponseKey.ONLY_CONSOLE);
            }
            return (ConsoleCommandSender) source.origin();
        }));
    }

    private void registerBukkitResponses() {
        this.visit(ImperatConfig::getResponseRegistry, registry -> {
            registry.registerResponse(BukkitResponseKey.ONLY_PLAYER, () -> "Only players can do this!");
            registry.registerResponse(BukkitResponseKey.ONLY_CONSOLE, () -> "Only console can do this!");

            registry.registerResponse(BukkitResponseKey.UNKNOWN_PLAYER, () -> "A player with the name '%input%' doesn't seem to be online", "input");
            registry.registerResponse(BukkitResponseKey.UNKNOWN_OFFLINE_PLAYER, () -> "A player with the name '%input%' doesn't seem to exist",
                    "input");
            registry.registerResponse(BukkitResponseKey.UNKNOWN_WORLD, () -> "A world with the name '%input%' doesn't seem to exist", "input");
            registry.registerResponse(BukkitResponseKey.INVALID_LOCATION, () -> "&4Failed to parse location '%input%' due to: &c%cause%", "input",
                    "inputX", "inputY", "inputZ", "inputYaw", "inputPitch", "cause", "reason");


            registry.registerResponse(BukkitResponseKey.INVALID_SELECTOR_FIELD, () -> "Invalid field-criteria format '%criteria_expression%'", "input",
                    "criteria_expression");
            registry.registerResponse(BukkitResponseKey.UNKNOWN_SELECTOR_FIELD, () -> "Unknown selection field '%field_entered%'", "input",
                    "field_entered");
            registry.registerResponse(BukkitResponseKey.UNKNOWN_SELECTION_TYPE, () -> "Unknown selection type '%type_entered%'", "input",
                    "type_entered");

            registry.registerResponse(BukkitResponseKey.SELECTOR_INVALID_NUMERIC_VALUE,
                    () -> "Invalid %numeric_type% value '%input%'", "input", "numeric_type");
            registry.registerResponse(BukkitResponseKey.SELECTOR_INVALID_RANGE_FORMAT,
                    () -> "Invalid range format '%input%'%reason%", "input", "reason");
            registry.registerResponse(BukkitResponseKey.SELECTOR_UNKNOWN_GAMEMODE,
                    () -> "Unknown gamemode '%input%'", "input");
            registry.registerResponse(BukkitResponseKey.SELECTOR_UNKNOWN_ENTITY_TYPE,
                    () -> "Unknown entity-type '%input%'", "input");
            registry.registerResponse(BukkitResponseKey.SELECTOR_DISTANCE_PLAYER_ONLY,
                    () -> "Only players can use the field=`distance`");
            registry.registerResponse(BukkitResponseKey.SELECTOR_UNKNOWN_SORT_OPTION,
                    () -> "Unknown sort option '%input%'", "input");

        });
    }

    public BukkitConfigBuilder<S> setAdventureProvider(AdventureProvider<CommandSender> adventureProvider) {
        this.adventureProvider = adventureProvider;
        return this;
    }

    /**
     * Whether the modern Paper backend should listen for {@code UnknownCommandEvent}
     * and reroute hidden-by-permissions cases through Imperat's exception pipeline.
     * No effect on the legacy backend. Default: {@code true}.
     */
    public BukkitConfigBuilder<S> setOverrideBrigadierMessaging(boolean enabled) {
        this.setOverrideBrigadierMessaging = enabled;
        return this;
    }

    /**
     * Sets the Brigadier type that describes arguments of {@code type} to the players on Paper 1.20.6 and newer. Their
     * clients color the value and mark a wrong one with it.
     *
     * <pre>{@code
     * BukkitImperat.builder(plugin)
     *         .argType(Percent.class, new PercentArgument())
     *         .brigadierType(Percent.class, argument -> IntegerArgumentType.integer(0, 100))
     *         .argType(Targets.class, new TargetsArgument())
     *         .brigadierType(Targets.class, BrigadierTypeFactory.withNativeSuggestions(argument -> ArgumentTypes.entities()))
     *         .build();
     * }</pre>
     *
     * <ul>
     *   <li><b>What it changes:</b> only what the clients show. Imperat still reads the value and accepts or refuses it, even
     *   if it is red for the player. The suggestions stay the same too, see
     *   {@link BrigadierTypeFactory#withNativeSuggestions} for those of the Brigadier type.</li>
     *   <li><b>Which arguments:</b> those with a value of {@code type}, also inside an {@code Optional} or a
     *   {@code CompletableFuture}, and those with a type derived from it with {@code map}. This comes before the types that
     *   Imperat has for Bukkit's classes. Greedy arguments, the values of flags and the alternatives of an
     *   {@code Either} stay text. {@code Location} is a greedy type of Imperat, so this does nothing for it.</li>
     *   <li><b>Values of several words:</b> a type of Brigadier itself describes each of the words, and one of Minecraft,
     *   such as {@code ArgumentTypes.blockPosition()}, all of them together. The latter needs a value that always has the
     *   same number of words, and no argument of another usage at the same place. Otherwise a value of several words
     *   stays text, as if there was no Brigadier type for it.</li>
     *   <li><b>How many words:</b> as many as {@code getNumberOfParametersToConsume} of the Imperat type says, which is one
     *   by default. A type that reads more should say so, for example with the constructor of {@code SimpleArgumentType}.
     *   If not, completions go on behind the first word of a value that the type of Minecraft refuses or that is
     *   incomplete.</li>
     *   <li><b>Flags beside the argument:</b> the server never takes them for its value. A client may, if the type fits,
     *   as with {@code word()}, and then colors the flag like a value. It also takes any word for a flag, so it does not
     *   mark a wrong value where a flag may be typed. Behind the first words of a value with a type of Minecraft, players
     *   may see the flags among the suggestions.</li>
     *   <li><b>Possible types:</b> those of Brigadier and of Paper's {@code ArgumentTypes}, and a
     *   {@code CustomArgumentType} whose native type is one of them. Registering a command with any other type, or with
     *   {@code greedyString()}, throws an {@link IllegalArgumentException}. {@code ArgumentTypes.signedMessage()} takes the
     *   rest of the line as well, so do not use it.</li>
     *   <li><b>Older servers and Spigot:</b> nothing changes, and {@code factory} is not called. Clients only get text
     *   arguments there. The same goes for newer servers if Imperat is not built in {@code onEnable()}, see
     *   {@link #build()}. Servers before Minecraft 1.13 do not have the classes of Brigadier, and Java needs them for the
     *   {@code factory} itself. A plugin that supports those servers must not call this method on them.</li>
     * </ul>
     *
     * @param type    the class of the value, its generic type, or the class of the Imperat argument type that reads it
     * @param factory creates the type for an argument
     * @return this builder
     * @since 4.5.0
     */
    public BukkitConfigBuilder<S> brigadierType(@NotNull Type type, @NotNull BrigadierTypeFactory<S> factory) {
        brigadierTypes.register(type, factory);
        return this;
    }

    /**
     * Creates the {@link BukkitImperat}. This belongs into {@code onEnable()}: Paper only offers its Brigadier
     * integration until that method has returned. Later on the commands are registered in the server's
     * command map, and a warning says so. That happens on the calling thread: after loading data
     * asynchronously, go back to the server's main thread first.
     *
     * <p>A Paper plugin can register commands in its bootstrapper with {@link ImperatBootstrap}.</p>
     *
     * @throws IllegalPluginAccessException if the plugin is not enabled, for example in a constructor, a
     *         bootstrapper, {@code onLoad()} or {@code onDisable()}
     */
    @Override
    public @NotNull BukkitImperat<S> build() {
        if (!plugin.isEnabled()) {
            throw new IllegalPluginAccessException("Cannot create Imperat for the plugin '" + plugin.getName() + "', because it is not enabled. "
                                                           + "Build BukkitImperat in onEnable().");
        }
        return new BukkitImperat<>(plugin, completeConfig(), this.config, brigadierTypes, setOverrideBrigadierMessaging);
    }

    final BrigadierTypeRegistry<S> brigadierTypes() {
        return brigadierTypes;
    }

    final boolean overridesBrigadierMessaging() {
        return setOverrideBrigadierMessaging;
    }

    /** Fills in what was left open. */
    final @NotNull AdventureProvider<CommandSender> completeConfig() {
        if (this.adventureProvider == null) {
            this.adventureProvider = this.loadAdventure();
        }
        // Drain deferred defaults AFTER mapper is set — the mapper might
        // have been swapped by the user's `.source(...)` call.
        materializeDeferredDefaults();
        return this.adventureProvider;
    }

    @SuppressWarnings("ConstantConditions")
    private @NotNull AdventureProvider<CommandSender> loadAdventure() {
        if (Reflections.findClass("net.kyori.adventure.audience.Audience")) {
            if (Audience.class.isAssignableFrom(CommandSender.class)) {
                return new CastingAdventure<>() {
                };
            } else if (Reflections.findClass("net.kyori.adventure.platform.bukkit.BukkitAudiences")) {
                return new BukkitAdventure(plugin);
            }
        }

        return new EmptyAdventure<>();
    }

}
