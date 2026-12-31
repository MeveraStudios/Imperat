package studio.mevera.imperat.backend.capability.impl;

import com.mojang.brigadier.tree.LiteralCommandNode;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
import studio.mevera.imperat.commodore.Commodore;
import studio.mevera.imperat.commodore.CommodoreProvider;
import studio.mevera.imperat.providers.CommandSourceMapper;
import studio.mevera.imperat.selector.TargetSelector;
import studio.mevera.imperat.type.LocationArgument;
import studio.mevera.imperat.type.OfflinePlayerArgument;
import studio.mevera.imperat.type.PlayerArgument;
import studio.mevera.imperat.type.TargetSelectorArgument;
import studio.mevera.imperat.type.WorldArgument;
import studio.mevera.imperat.util.priority.Priority;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link BukkitCapability#COMMODORE_BRIGADIER} registration impl —
 * Spigot / pre-Brigadier-event Paper (1.13 to 1.18.x). Registers the
 * command via {@code CommandMap} and pushes a Brigadier tree to clients
 * through Commodore's NMS reflection bridge.
 *
 * <ul>
 *   <li><b>Range:</b> Spigot/Paper 1.13 – 1.18.x</li>
 *   <li><b>Platform:</b> Spigot + Paper (when modern + legacy Paper paths
 *       are absent)</li>
 * </ul>
 *
 * <p>If Commodore's reflective hookup fails (NMS package moved, server
 * fork rearranged internals), {@link CommodoreProvider#getCommodore}
 * returns {@code null} and the registration falls through to plain
 * CommandMap behaviour — server still works, only client-side tab
 * completion drops to legacy mode for that command.</p>
 *
 * @since 4.0.0
 */
public final class CommodoreRegistration<S extends BukkitCommandSource> implements RegistrationCapability<S> {

    private final List<InternalBukkitCommand<S>> registeredCommands = new ArrayList<>();
    private BukkitImperat<S> owner;
    private Plugin plugin;
    private AdventureProvider<CommandSender> adventureProvider;
    private @Nullable Commodore<org.bukkit.command.Command> commodore;
    private CommodoreBrigadierManager<S> brigadierManager;
    @SuppressWarnings("rawtypes")
    private CommandSourceMapper mapper;

    public CommodoreRegistration() {
    }

    @Override
    public void initialize(@NotNull Plugin plugin,
            @NotNull BukkitImperat<S> imperat,
            @NotNull AdventureProvider<CommandSender> adventureProvider) {
        this.owner = imperat;
        this.plugin = plugin;
        this.adventureProvider = adventureProvider;
        this.commodore = CommodoreProvider.getCommodore(imperat);
        this.brigadierManager = new CommodoreBrigadierManager<>(imperat);
        this.mapper = imperat.config().sourceMapper();
    }

    @Override
    public void registerCommand(@NotNull Command<S> command) {
        InternalBukkitCommand<S> internalCmd = new InternalBukkitCommand<>(owner, command);
        BukkitUtil.COMMAND_MAP.register(plugin.getName(), internalCmd);

        if (commodore == null) {
            return; // Commodore unavailable — plain registration is sufficient.
        }
        LiteralCommandNode<Object> node = brigadierManager.parseCommandIntoNode(command);
        registeredCommands.add(internalCmd);
        commodore.register(internalCmd, node);
    }

    @Override
    public void unregisterCommand(@NotNull Command<S> command) {
        if (commodore == null) {
            return;
        }
        for (InternalBukkitCommand<S> registered : List.copyOf(registeredCommands)) {
            if (registered.imperatCommand.getName().equalsIgnoreCase(command.getName())) {
                registeredCommands.remove(registered);
                commodore.unregister(registered);
            }
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public @NotNull S wrapSender(@NotNull Object sender) {
        if (sender instanceof CommandSender plain) {
            return (S) mapper.wrap(SenderWrappers.plain(plain, adventureProvider));
        }
        // Commodore hands NMS sources to the Brigadier predicate — defer
        // to its wrapper to convert back to Bukkit's CommandSender.
        if (commodore != null) {
            CommandSender wrapped = commodore.wrapNMSCommandSource(sender);
            if (wrapped != null) {
                return (S) mapper.wrap(SenderWrappers.plain(wrapped, adventureProvider));
            }
        }
        throw SenderWrappers.reject(sender, "CommandSender or NMS source");
    }

    @Override
    public void applyArgumentTypeDefaults(@NotNull ImperatConfig<S> config) {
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
        return BukkitCapability.COMMODORE_BRIGADIER;
    }

}
