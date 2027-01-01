package studio.mevera.imperat;

import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.event.EventHandler;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.command.PlayerAvailableCommandsEvent;

import java.util.List;
import java.util.Optional;

/**
 * Gives players the tree of each command in place of the nodes that Velocity knows, see {@link InternalVelocityCommand}.
 *
 * <p>Velocity has no other way to read a command differently from what it sends. Registering the whole tree also fails for
 * other reasons: Velocity only sends argument types that Minecraft has, and version 3.5.0 copies a node once for every way
 * that leads to it, which are far too many for a command with a few flags.</p>
 */
final class CommandTreeSender implements EventHandler<PlayerAvailableCommandsEvent> {

    private enum State {
        WAITING, LISTENING, STOPPED
    }

    private final VelocityImperat<?, ?> imperat;
    private volatile State state = State.WAITING;

    CommandTreeSender(VelocityImperat<?, ?> imperat) {
        this.imperat = imperat;
    }

    /**
     * Listens for players, unless that is the case already. This does nothing as long as Velocity does not know the plugin,
     * which is so in its constructor, where it may well register its commands.
     */
    void start() {
        if (state == State.WAITING) {
            listen();
        }
    }

    // The order has been an enum for longer than a number, and Velocity still takes both.
    @SuppressWarnings("deprecation")
    private synchronized void listen() {
        if (state != State.WAITING || imperat.getPlatform().getPluginManager().fromInstance(imperat.getPlugin()).isEmpty()) {
            return;
        }
        // Plugins that change what a player gets to see have to find the tree already.
        imperat.getPlatform().getEventManager()
                .register(imperat.getPlugin(), PlayerAvailableCommandsEvent.class, PostOrder.FIRST, this);
        state = State.LISTENING;
    }

    /** For good. Velocity runs listeners with the executor of the plugin, and players get no commands without it. */
    synchronized void stop() {
        if (state == State.LISTENING) {
            imperat.getPlatform().getEventManager().unregister(imperat.getPlugin(), this);
        }
        state = State.STOPPED;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void execute(PlayerAvailableCommandsEvent event) {
        RootCommandNode<CommandSource> commands = (RootCommandNode<CommandSource>) event.getRootNode();
        PlayerCommandTree visible = new PlayerCommandTree(event.getPlayer());
        // The command of the server may have the same name, if the one of the proxy is not for this player.
        for (CommandNode<CommandSource> node : List.copyOf(commands.getChildren())) {
            if (node.getRequirement() instanceof InternalVelocityCommand<?, ?> command && command.belongsTo(imperat)) {
                // If this fails, the player keeps the node that Velocity knows.
                Optional<LiteralCommandNode<CommandSource>> tree = visible.copyOf(command.tree(), node.getName());
                commands.removeChildByName(node.getName());
                tree.ifPresent(commands::addChild);
            }
        }
    }
}
