package studio.mevera.imperat.backend.modern.argument;

import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.backend.modern.type.PaperTargetSelectorArgument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.selector.TargetSelector;
import studio.mevera.imperat.type.LocationArgument;
import studio.mevera.imperat.type.OfflinePlayerArgument;
import studio.mevera.imperat.type.PlayerArgument;
import studio.mevera.imperat.util.priority.Priority;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;

/**
 * Default Java-type → Paper Brigadier {@code ArgumentType} mappings
 *
 * <p>Each mapping wraps a {@link PaperArgumentType} (native Paper
 * Brigadier {@code ArgumentType} + resolver) into a
 * {@link PaperBukkitArgumentType} so the Mojang client gets <b>native
 * client-side suggestions</b> for these types — no server-side
 * {@code customSuggestions} dance, no flaky tab completion. The resolver
 * receives the executing {@code CommandSourceStack} at parse time so
 * selectors (e.g. {@code @p}, {@code @a}) can resolve against the source.</p>
 *
 * @since 4.0.0 (Paper module)
 */
public final class PaperArgumentMappings {

    private PaperArgumentMappings() {
    }

    @SuppressWarnings("UnstableApiUsage")
    public static void applyDefaults(ImperatConfig<BukkitCommandSource> config) {
        applyDefaults(config, false);
    }

    /**
     * {@link #applyDefaults} for the bootstrapper of a plugin. Paper cannot create the native types that early, because
     * there are no registries yet. Here each one is created when the first command that uses it is registered on the server.
     *
     * @since 4.5.0
     */
    public static void applyBootstrapDefaults(ImperatConfig<BukkitCommandSource> config) {
        applyDefaults(config, true);
    }

    @SuppressWarnings("UnstableApiUsage")
    private static void applyDefaults(ImperatConfig<BukkitCommandSource> config, boolean bootstrapping) {
        // Player → name-based Imperat-side argument (mirror of legacy
        // bukkit module). Suggestion provider returns online player names
        // via Imperat's customSuggestions path.
        registerDefault(config, Player.class, new PlayerArgument<>());

        // OfflinePlayer kept on the legacy name-based path (Paper's
        // playerProfiles selector returns PlayerProfile, not OfflinePlayer,
        // and most plugin code wants the bukkit OfflinePlayer view).
        registerDefault(config, OfflinePlayer.class, new OfflinePlayerArgument<>());

        // Location → legacy multi-token name-based parser (kept for
        // callers using the bukkit-style "world;x;y;z" form). Plugin
        // authors who want selector-style positions can register the
        // FinePosition mapping themselves at use-site.
        registerDefault(config, Location.class, new LocationArgument<>());

        // TargetSelector → Paper-native-aware variant. Server-side parsing
        // stays in the legacy TargetSelectorArgument; client gets
        // ArgumentTypes.entities() for native @e[...] coloring +
        // autocomplete via the PaperNativeAware bridge.
        registerDefault(config, TargetSelector.class, new PaperTargetSelectorArgument());

        // Identity-resolved native types — eagerly call ArgumentTypes.X()
        // which can throw under test mocks (MockBukkit's
        // VanillaArgumentProviderMock raises a TestAbortedException-style
        // UnimplementedOperationException). Each registration is isolated
        // so a single mock-unsupported type does not skip the entire test
        // (TestAbortedException would otherwise propagate up through
        // `BukkitImperat`'s ctor and JUnit would mark the @BeforeEach as
        // aborted, silently skipping every test in the class).
        registerNative(config, World.class, ArgumentTypes::world, bootstrapping);
        registerNative(config, GameMode.class, ArgumentTypes::gameMode, bootstrapping);
        registerNative(config, ItemStack.class, ArgumentTypes::itemStack, bootstrapping);
        registerNative(config, NamespacedKey.class, ArgumentTypes::namespacedKey, bootstrapping);
        registerNative(config, UUID.class, ArgumentTypes::uuid, bootstrapping);
    }

    /**
     * Registers the types that Paper has and the command map backend lacks, for a plugin whose commands go to the
     * server's command map. They take the same input as in {@link #applyDefaults}, but neither the client nor Brigadier
     * completes them there, so they bring their own completions. Without any, Imperat would offer the online players.
     *
     * @since 4.5.0
     */
    @SuppressWarnings("UnstableApiUsage")
    public static void applyCommandMapDefaults(ImperatConfig<BukkitCommandSource> config) {
        List<String> gameModes = Arrays.stream(GameMode.values()).map(mode -> mode.name().toLowerCase(Locale.ROOT)).toList();
        registerCompletedNative(config, GameMode.class, ArgumentTypes::gameMode, gameModes);
        registerCompletedNative(config, ItemStack.class, ArgumentTypes::itemStack, List.of());
        registerCompletedNative(config, NamespacedKey.class, ArgumentTypes::namespacedKey, List.of());
    }

    /**
     * Registers a default framework-provided mapping <b>below</b> user
     * registrations. {@code ConfigBuilder#argType}/{@code registerArgType}
     * default to {@link Priority#HIGH}; registering our defaults at
     * {@code LOW.plus(1)} (the framework's documented default convention)
     * guarantees a user override always wins regardless of registration
     * order — including post-build registration, which would otherwise
     * lose to ctor-time defaults on the insertion-order tie-break.
     */
    private static <T> void registerDefault(
            ImperatConfig<BukkitCommandSource> config,
            Class<T> type,
            ArgumentType<BukkitCommandSource, T> resolver
    ) {
        config.getArgumentTypeRegistry().registerResolver(type, () -> resolver, Priority.LOW.plus(1));
    }

    private static <T> void registerNative(
            ImperatConfig<BukkitCommandSource> config,
            Class<T> type,
            java.util.function.Supplier<com.mojang.brigadier.arguments.ArgumentType<T>> factory,
            boolean bootstrapping
    ) {
        if (bootstrapping) {
            registerDefault(config, type, new PaperBukkitArgumentType<>(type, new DeferredPaperArgumentType<>(factory)));
            return;
        }
        registerNative(config, type, factory, paperType -> new PaperBukkitArgumentType<>(type, paperType));
    }

    private static <T> void registerCompletedNative(
            ImperatConfig<BukkitCommandSource> config,
            Class<T> type,
            java.util.function.Supplier<com.mojang.brigadier.arguments.ArgumentType<T>> factory,
            List<String> completions
    ) {
        SuggestionProvider<BukkitCommandSource> provider = SuggestionProvider.staticSuggestions(completions);
        registerNative(config, type, factory, paperType -> new PaperBukkitArgumentType<>(type, paperType) {
            @Override
            public SuggestionProvider<BukkitCommandSource> getSuggestionProvider() {
                return provider;
            }
        });
    }

    private static <T> void registerNative(
            ImperatConfig<BukkitCommandSource> config,
            Class<T> type,
            java.util.function.Supplier<com.mojang.brigadier.arguments.ArgumentType<T>> factory,
            Function<PaperArgumentType<T, T>, ArgumentType<BukkitCommandSource, T>> wrapper
    ) {
        com.mojang.brigadier.arguments.ArgumentType<T> nativeType;
        try {
            nativeType = factory.get();
        } catch (Throwable ex) {
            // Mock environments (MockBukkit) raise here for types they
            // haven't implemented. Skip the mapping rather than aborting
            // the surrounding test.
            return;
        }
        registerDefault(config, type, wrapper.apply(PaperArgumentType.identity(nativeType)));
    }
}
