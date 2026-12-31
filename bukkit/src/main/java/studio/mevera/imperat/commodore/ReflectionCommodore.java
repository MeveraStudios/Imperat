/*
 * This file is part of commodore, licensed under the MIT License.
 *
 *  Copyright (c) lucko (Luck) <luck@lucko.me>
 *  Copyright (c) contributors
 *
 *  Permission is hereby granted, free of charge, to any person obtaining a copy
 *  of this software and associated documentation files (the "Software"), to deal
 *  in the Software without restriction, including without limitation the rights
 *  to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 *  copies of the Software, and to permit persons to whom the Software is
 *  furnished to do so, subject to the following conditions:
 *
 *  The above copyright notice and this permission notice shall be included in all
 *  copies or substantial portions of the Software.
 *
 *  THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 *  IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 *  FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 *  AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 *  LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 *  OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 *  SOFTWARE.
 */

package studio.mevera.imperat.commodore;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.BukkitUtil;
import studio.mevera.imperat.Version;
import studio.mevera.imperat.util.ImperatDebugger;
import studio.mevera.imperat.util.reflection.Reflections;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

final class ReflectionCommodore extends AbstractCommodore {

    // obc.CraftServer#console field
    private static final Field CONSOLE_FIELD;

    // nms.MinecraftServer#getCommandDispatcher method
    private static final Method GET_COMMAND_DISPATCHER_METHOD;

    // nms.MinecraftServer#vanillaCommandDispatcher field, which CraftBukkit adds
    private static final @Nullable Field VANILLA_COMMAND_DISPATCHER_FIELD;

    // nms.CommandDispatcher#getDispatcher (obfuscated) method
    private static final Method GET_BRIGADIER_DISPATCHER_METHOD;

    // obc.command.BukkitCommandWrapper constructor
    private static final Constructor<?> COMMAND_WRAPPER_CONSTRUCTOR;

    static {
        try {
            /*if (ClassesRefUtil.minecraftVersion() >= 19) {
                throw new UnsupportedOperationException("ReflectionCommodore is not supported on MC 1.19 or above. Switch to Paper :)");
            }*/

            final Class<?> minecraftServer;
            final Class<?> commandDispatcher;

            if (Version.isOver(1, 16, 5)) {
                minecraftServer = BukkitUtil.ClassesRefUtil.mcClass("server.MinecraftServer");
                commandDispatcher = BukkitUtil.ClassesRefUtil.mcClass("commands.CommandDispatcher");
            } else {
                minecraftServer = BukkitUtil.ClassesRefUtil.nmsClass("MinecraftServer");
                commandDispatcher = BukkitUtil.ClassesRefUtil.nmsClass("CommandDispatcher");
            }

            Class<?> craftServer = BukkitUtil.ClassesRefUtil.obcClass("CraftServer");
            CONSOLE_FIELD = craftServer.getDeclaredField("console");
            CONSOLE_FIELD.setAccessible(true);

            GET_COMMAND_DISPATCHER_METHOD = Arrays.stream(minecraftServer.getDeclaredMethods())
                                                    .filter(method -> method.getParameterCount() == 0)
                                                    .filter(method -> commandDispatcher.isAssignableFrom(method.getReturnType()))
                                                    .findFirst().orElseThrow(NoSuchMethodException::new);
            GET_COMMAND_DISPATCHER_METHOD.setAccessible(true);

            VANILLA_COMMAND_DISPATCHER_FIELD = findVanillaDispatcherField(minecraftServer);

            GET_BRIGADIER_DISPATCHER_METHOD = Arrays.stream(commandDispatcher.getDeclaredMethods())
                                                      .filter(method -> method.getParameterCount() == 0)
                                                      .filter(method -> CommandDispatcher.class.isAssignableFrom(method.getReturnType()))
                                                      .findFirst().orElseThrow(NoSuchMethodException::new);
            GET_BRIGADIER_DISPATCHER_METHOD.setAccessible(true);

            Class<?> commandWrapperClass = BukkitUtil.ClassesRefUtil.obcClass("command.BukkitCommandWrapper");
            COMMAND_WRAPPER_CONSTRUCTOR = commandWrapperClass.getConstructor(craftServer, Command.class);

        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private final Plugin plugin;
    private final List<Registration> registrations = new ArrayList<>();
    private final AtomicBoolean playersOutdated = new AtomicBoolean();

    ReflectionCommodore(Plugin plugin) {
        this.plugin = plugin;
        // The event was added in 1.13.1: on 1.13.0 Bukkit would log an error for this listener.
        if (Reflections.findClass("org.bukkit.event.server.ServerLoadEvent")) {
            this.plugin.getServer().getPluginManager().registerEvents(new ServerLoadListener(this), this.plugin);
        } else {
            // The first tick after a (re)load comes when all plugins are enabled.
            this.plugin.getServer().getScheduler().runTask(this.plugin, this::restoreNodes);
        }
    }

    static void ensureSetup() {
        // do nothing - this is only called to trigger the static initializer
    }

    private static @Nullable Field findVanillaDispatcherField(Class<?> minecraftServer) {
        try {
            Field field = minecraftServer.getDeclaredField("vanillaCommandDispatcher");
            field.setAccessible(true);
            return field;
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    /**
     * True until the server has enabled all plugins. Its dispatcher is still the one of the vanilla commands then:
     * CraftBukkit takes every node in there for a vanilla command, and replaces the dispatcher afterwards.
     */
    private boolean isServerStarting() {
        if (VANILLA_COMMAND_DISPATCHER_FIELD == null) {
            return false;
        }
        try {
            Object mcServerObject = CONSOLE_FIELD.get(Bukkit.getServer());
            return VANILLA_COMMAND_DISPATCHER_FIELD.get(mcServerObject) == GET_COMMAND_DISPATCHER_METHOD.invoke(mcServerObject);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private CommandDispatcher<?> getDispatcher() {
        try {
            Object mcServerObject = CONSOLE_FIELD.get(Bukkit.getServer());
            Object commandDispatcherObject = GET_COMMAND_DISPATCHER_METHOD.invoke(mcServerObject);
            return (CommandDispatcher<?>) GET_BRIGADIER_DISPATCHER_METHOD.invoke(commandDispatcherObject);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public void register(LiteralCommandNode<?> node) {
        Objects.requireNonNull(node, "node");

        register(new Registration(null, List.of(node), null));
    }

    @Override
    public void register(Command command, LiteralCommandNode<?> node, Predicate<? super Player> permissionTest) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(permissionTest, "permissionTest");

        List<LiteralCommandNode<?>> nodes;
        try {
            nodes = nodesOf(command, node, COMMAND_WRAPPER_CONSTRUCTOR.newInstance(this.plugin.getServer(), command));
        } catch (Throwable ex) {
            ImperatDebugger.error(ReflectionCommodore.class, "register(RootCommand, LiteralCommandNode<?>, Predicate<? super Player>", ex);
            return; // The server keeps its own node, which runs and completes the command.
        }

        Listener listener = new CommandDataSendListener(command, permissionTest);
        this.plugin.getServer().getPluginManager().registerEvents(listener, this.plugin);
        register(new Registration(command, nodes, listener));
    }

    /**
     * Every label gets a tree of its own. The server sends the labels in alphabetical order up to 1.17.1, and a
     * redirect to a label that comes later, or that the player may not use, does not reach the client.
     *
     * @param wrapper what the server itself puts behind the command: it hands lines and completions to Bukkit
     */
    @SuppressWarnings("unchecked")
    private static <S> List<LiteralCommandNode<?>> nodesOf(Command command, LiteralCommandNode<S> node, Object wrapper) {
        var executor = (com.mojang.brigadier.Command<S>) wrapper;
        var completer = (SuggestionProvider<S>) wrapper;
        List<LiteralCommandNode<?>> nodes = new ArrayList<>();
        for (String label : getAliases(command)) {
            nodes.add(LabelNode.of(label, node, executor, completer));
        }
        return nodes;
    }

    private void register(Registration registration) {
        this.registrations.add(registration);
        if (!isServerStarting()) {
            RootCommandNode<?> root = getDispatcher().getRoot();
            registration.nodes().forEach(node -> replaceChild(root, node));
            updatePlayersSoon();
        }
    }

    @Override
    public void unregister(Command command) {
        Objects.requireNonNull(command, "command");

        for (Registration registration : List.copyOf(this.registrations)) {
            if (registration.command() != command) {
                continue;
            }
            this.registrations.remove(registration);
            HandlerList.unregisterAll(registration.listener());
            if (!isServerStarting()) {
                RootCommandNode<?> root = getDispatcher().getRoot();
                for (CommandNode<?> child : List.copyOf(root.getChildren())) {
                    if (registration.isBehind(child)) {
                        removeChild(root, child.getName());
                    }
                }
                updatePlayersSoon();
            }
        }
    }

    /**
     * Sends the changed tree to everyone who is online already, once for all changes of this tick. A plugin that is
     * being disabled has no next tick: the server then stops, or sends its own tree at the end of the reload.
     */
    private void updatePlayersSoon() {
        if (!this.plugin.isEnabled() || !this.playersOutdated.compareAndSet(false, true)) {
            return;
        }
        this.plugin.getServer().getScheduler().runTask(this.plugin, () -> {
            this.playersOutdated.set(false);
            updatePlayers();
        });
    }

    private void updatePlayers() {
        this.plugin.getServer().getOnlinePlayers().forEach(Player::updateCommands);
    }

    /**
     * Puts the registered nodes into the dispatcher the server has just built out of its command map. A label that
     * the command map gives to another command by now, or to none, stays as it is.
     */
    private void restoreNodes() {
        if (this.registrations.isEmpty()) {
            return;
        }
        RootCommandNode<?> root = getDispatcher().getRoot();
        for (Registration registration : this.registrations) {
            for (LiteralCommandNode<?> node : registration.nodes()) {
                if (registration.command() == null || registration.owns(node.getName())) {
                    replaceChild(root, node);
                }
            }
        }
        // The server has already sent its own tree to everyone who stayed online during a reload.
        updatePlayers();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void replaceChild(RootCommandNode root, LiteralCommandNode node) {
        removeChild(root, node.getName());
        root.addChild(node);
    }

    /**
     * What one call of {@code register} added.
     *
     * @param command  the command of the nodes, or {@code null} for a node without one
     * @param nodes    one node for every label
     * @param listener filters what players receive of the command, {@code null} without a command
     */
    private record Registration(@Nullable Command command, List<LiteralCommandNode<?>> nodes, @Nullable Listener listener) {

        boolean owns(String label) {
            return BukkitUtil.COMMAND_MAP.getCommand(label) == command;
        }

        /** Also true for the node that Bukkit created for the command, for example with the plugin's prefix. */
        boolean isBehind(CommandNode<?> child) {
            return owns(child.getName()) || nodes.stream().anyMatch(node -> node == child);
        }
    }

    /**
     * Listens for server (re)loads. They all end with a new dispatcher that has lost the registered nodes.
     */
    private record ServerLoadListener(ReflectionCommodore commodore) implements Listener {

        @EventHandler
        public void onLoad(ServerLoadEvent e) {
            this.commodore.restoreNodes();
        }
    }

    /**
     * Removes data for players without permission to view the corresponding commands.
     */
    private static final class CommandDataSendListener implements Listener {

        private final Set<String> aliases;
        private final Predicate<? super Player> permissionTest;

        CommandDataSendListener(Command pluginCommand, Predicate<? super Player> permissionTest) {
            this.aliases = new HashSet<>(getAliases(pluginCommand));
            this.permissionTest = permissionTest;
        }

        @EventHandler
        public void onCommandSend(PlayerCommandSendEvent e) {
            // remove the actual aliases if the player doesn't pass the permission test
            if (!this.permissionTest.test(e.getPlayer())) {
                e.getCommands().removeAll(this.aliases);
            }
        }
    }

}
