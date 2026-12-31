package net.minecraft.commands;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerCommandSendEvent;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/** Spigot's holder of a Brigadier dispatcher, which also builds the tree a player receives. */
public final class CommandDispatcher {

    private final com.mojang.brigadier.CommandDispatcher<CommandListenerWrapper> brigadier = new com.mojang.brigadier.CommandDispatcher<>();

    public com.mojang.brigadier.CommandDispatcher<CommandListenerWrapper> getBrigadier() {
        return brigadier;
    }

    /**
     * What {@code player} receives, built the way the server does it: a redirect to a node that comes later
     * is lost.
     *
     * @throws IllegalStateException when the client could not read the packet and would disconnect
     */
    public RootCommandNode<CommandListenerWrapper> treeFor(Player player) {
        var tree = new RootCommandNode<CommandListenerWrapper>();
        var sent = new IdentityHashMap<CommandNode<CommandListenerWrapper>, CommandNode<CommandListenerWrapper>>();
        sent.put(brigadier.getRoot(), tree);
        send(brigadier.getRoot(), tree, new CommandListenerWrapper(player), sent);

        var event = new PlayerCommandSendEvent(player, tree.getChildren().stream().map(CommandNode::getName).collect(Collectors.toSet()));
        player.getServer().getPluginManager().callEvent(event);
        var visible = new RootCommandNode<CommandListenerWrapper>();
        tree.getChildren().stream().filter(node -> event.getCommands().contains(node.getName())).forEach(visible::addChild);

        requireKnownTypes(visible);
        return visible;
    }

    private static void send(
            CommandNode<CommandListenerWrapper> from,
            CommandNode<CommandListenerWrapper> to,
            CommandListenerWrapper source,
            Map<CommandNode<CommandListenerWrapper>, CommandNode<CommandListenerWrapper>> sent
    ) {
        // Up to 1.17.1 Brigadier itself keeps the children sorted.
        for (var node : from.getChildren().stream().sorted().toList()) {
            if (!node.canUse(source)) {
                continue;
            }
            ArgumentBuilder<CommandListenerWrapper, ?> builder = node.createBuilder();
            if (node.getRedirect() != null) {
                builder.redirect(sent.get(node.getRedirect()));
            }
            var copy = builder.build();
            sent.put(node, copy);
            to.addChild(copy);
            send(node, copy, source, sent);
        }
    }

    /** The server finds the serializer of a type by its class, and Imperat cannot add one. */
    private static void requireKnownTypes(CommandNode<?> node) {
        if (node instanceof ArgumentCommandNode<?, ?> argument
                    && !argument.getType().getClass().getPackage().equals(ArgumentType.class.getPackage())) {
            throw new IllegalStateException("Could not serialize " + argument.getType() + " of <" + node.getName() + ">");
        }
        node.getChildren().forEach(CommandDispatcher::requireKnownTypes);
    }
}
