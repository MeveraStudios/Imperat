package studio.mevera.imperat;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.velocitypowered.api.command.CommandSource;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Copies trees into what one player gets to see of them.
 *
 * <ul>
 *   <li>Nodes that the player may not use are left out. Velocity does that for commands before it lets plugins change
 *   them, and sends everything that is there afterwards.</li>
 *   <li>Arguments have types of Minecraft. Velocity cannot send another one, and the player would get no commands at
 *   all.</li>
 *   <li>Only one argument asks the proxy for completions wherever several may follow. A client waits for one answer at a
 *   time and shows nothing if it asks twice. The proxy completes the whole line, so it does not matter which one asks.</li>
 * </ul>
 *
 * <p>Nodes that share what follows still do so in the copy. Otherwise a command with flags would become too large.</p>
 */
final class PlayerCommandTree {

    private final CommandSource player;
    private final Map<CommandNode<CommandSource>, Map<Boolean, CommandNode<CommandSource>>> copies = new IdentityHashMap<>();

    PlayerCommandTree(CommandSource player) {
        this.player = player;
    }

    /** @return the command under the name {@code label}, or nothing if it has nothing for the player */
    Optional<LiteralCommandNode<CommandSource>> copyOf(LiteralCommandNode<CommandSource> command, String label) {
        if (!command.canUse(player)) {
            return Optional.empty();
        }
        LiteralCommandNode<CommandSource> copy =
                LiteralArgumentBuilder.<CommandSource>literal(label).executes(command.getCommand()).build();
        addChildren(command, copy);
        return Optional.of(copy);
    }

    private void addChildren(CommandNode<CommandSource> original, CommandNode<CommandSource> copy) {
        boolean asked = false;
        for (CommandNode<CommandSource> child : original.getChildren()) {
            if (child.canUse(player)) {
                boolean asks = !asked && hasSuggestions(child);
                copy.addChild(copyOf(child, asks));
                asked |= asks;
            }
        }
    }

    private static boolean hasSuggestions(CommandNode<?> node) {
        return node instanceof ArgumentCommandNode<?, ?> argument && argument.getCustomSuggestions() != null;
    }

    private CommandNode<CommandSource> copyOf(CommandNode<CommandSource> original, boolean asks) {
        Map<Boolean, CommandNode<CommandSource>> known = copies.computeIfAbsent(original, ignored -> new HashMap<>());
        CommandNode<CommandSource> copy = known.get(asks);
        if (copy == null) {
            ArgumentBuilder<CommandSource, ?> builder = builderFor(original, asks).executes(original.getCommand());
            if (original.getRedirect() != null) {
                // Only what follows the target counts, not whether it asks.
                builder.redirect(copyOf(original.getRedirect(), false));
            }
            copy = builder.build();
            known.put(asks, copy);
            addChildren(original, copy);
        }
        return copy;
    }

    private static ArgumentBuilder<CommandSource, ?> builderFor(CommandNode<CommandSource> node, boolean asks) {
        if (node instanceof ArgumentCommandNode<CommandSource, ?> argument) {
            return RequiredArgumentBuilder.<CommandSource, String>argument(argument.getName(), typeForClient(argument.getType()))
                           .suggests(asks ? argument.getCustomSuggestions() : null);
        }
        return LiteralArgumentBuilder.literal(node.getName());
    }

    /** Like on Paper, a client marks a character such as {@code :} as an error unless it is part of greedy text. */
    private static StringArgumentType typeForClient(ArgumentType<?> type) {
        return type instanceof StringArgumentType text ? text : StringArgumentType.string();
    }
}
