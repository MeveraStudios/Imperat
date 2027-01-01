package studio.mevera.imperat.backend.capability.impl;

import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.BukkitUtil;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.InternalBukkitCommand;
import studio.mevera.imperat.adventure.AdventureProvider;
import studio.mevera.imperat.backend.capability.BukkitCapability;
import studio.mevera.imperat.backend.capability.RegistrationCapability;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.providers.CommandSourceMapper;
import studio.mevera.imperat.selector.TargetSelector;
import studio.mevera.imperat.type.LocationArgument;
import studio.mevera.imperat.type.OfflinePlayerArgument;
import studio.mevera.imperat.type.PlayerArgument;
import studio.mevera.imperat.type.TargetSelectorArgument;
import studio.mevera.imperat.type.WorldArgument;
import studio.mevera.imperat.util.priority.Priority;

/**
 * {@link BukkitCapability#PLAIN_COMMAND_MAP} registration impl — universal
 * fallback. Registers commands on Bukkit's
 * {@link org.bukkit.command.CommandMap} via reflection. No Brigadier
 * integration: tab completion routes through
 * {@link InternalBukkitCommand#tabComplete} into Imperat's auto-completer,
 * or on Paper 1.13+ through {@link studio.mevera.imperat.AsyncTabListener}.
 *
 * <ul>
 *   <li><b>Range:</b> 1.8+</li>
 *   <li><b>Platform:</b> Spigot + Paper (always available)</li>
 * </ul>
 *
 * @since 4.0.0
 */
public final class PlainCommandMapRegistration<S extends BukkitCommandSource> implements RegistrationCapability<S> {

    private BukkitImperat<S> owner;
    private Plugin plugin;
    private AdventureProvider<CommandSender> adventureProvider;
    @SuppressWarnings("rawtypes")
    private CommandSourceMapper mapper;

    public PlainCommandMapRegistration() {
    }

    @Override
    public void initialize(@NotNull Plugin plugin,
            @NotNull BukkitImperat<S> imperat,
            @NotNull AdventureProvider<CommandSender> adventureProvider) {
        this.owner = imperat;
        this.plugin = plugin;
        this.adventureProvider = adventureProvider;
        this.mapper = imperat.config().sourceMapper();
    }

    @Override
    public void registerCommand(@NotNull Command<S> command) {
        InternalBukkitCommand<S> internalCmd = new InternalBukkitCommand<>(owner, command);
        BukkitUtil.COMMAND_MAP.register(plugin.getName(), internalCmd);
    }

    @Override
    @SuppressWarnings("unchecked")
    public @NotNull S wrapSender(@NotNull Object sender) {
        if (sender instanceof CommandSender plain) {
            BukkitCommandSource platform = SenderWrappers.plain(plain, adventureProvider);
            return (S) mapper.wrap(platform);
        }
        throw SenderWrappers.reject(sender, "CommandSender (plain command-map backend)");
    }

    @Override
    public void applyArgumentTypeDefaults(@NotNull ImperatConfig<S> config) {
        // The premade types are now generic over `<S extends BukkitCommandSource>`
        // so they parameterize cleanly against the user's canonical source type
        // — no raw casts needed for any of them.
        // Framework defaults register below user `registerArgType` (HIGH) so
        // user overrides always win regardless of registration order.
        registerDefault(config, Player.class, new PlayerArgument<>());
        registerDefault(config, OfflinePlayer.class, new OfflinePlayerArgument<>());
        registerDefault(config, Location.class, new LocationArgument<>());
        registerDefault(config, World.class, new WorldArgument<>());
        registerDefault(config, TargetSelector.class, new TargetSelectorArgument<>());
    }

    private <T> void registerDefault(
            @NotNull ImperatConfig<S> config,
            Class<T> type,
            ArgumentType<S, T> resolver
    ) {
        config.getArgumentTypeRegistry().registerResolver(type, () -> resolver, Priority.LOW.plus(1));
    }

    @Override
    public void shutdown() {
        if (adventureProvider != null) {
            adventureProvider.close();
        }
    }

    @Override
    public @NotNull AdventureProvider<CommandSender> adventureProvider() {
        return adventureProvider;
    }

    @Override
    public @NotNull BukkitCapability kind() {
        return BukkitCapability.PLAIN_COMMAND_MAP;
    }
}
