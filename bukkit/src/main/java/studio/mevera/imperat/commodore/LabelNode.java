package studio.mevera.imperat.commodore;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * One label of a Bukkit command in the server's dispatcher. Its children describe the command to the players.
 *
 * <p>The server also uses its dispatcher itself: it runs the command of a clicked sign with it, and answers clients
 * that ask for completions. It must not read those lines with the description, which has no place for a value that its
 * type rejects or for a subcommand the player may not use. This node therefore only reads a line like the node that
 * the server creates for any other Bukkit command, which takes whatever follows the label as one argument.</p>
 */
final class LabelNode<S> extends LiteralCommandNode<S> {

    private final LiteralCommandNode<S> bukkitNode;

    private LabelNode(LiteralCommandNode<S> bukkitNode, LiteralCommandNode<S> description) {
        super(bukkitNode.getName(), bukkitNode.getCommand(), bukkitNode.getRequirement(),
                description.getRedirect(), description.getRedirectModifier(), description.isFork());
        this.bukkitNode = bukkitNode;
    }

    /**
     * @param label       the name, an alias or one of them with a namespace
     * @param description the tree of the command, which is copied
     * @param executor    runs a line for the server
     * @param completer   completes a line for the server
     */
    static <S> LabelNode<S> of(String label, LiteralCommandNode<S> description, Command<S> executor, SuggestionProvider<S> completer) {
        LiteralCommandNode<S> bukkitNode =
                LiteralArgumentBuilder.<S>literal(label)
                        .requires(description.getRequirement())
                        .executes(executor)
                        .then(RequiredArgumentBuilder.<S, String>argument("args", StringArgumentType.greedyString())
                                      .executes(executor)
                                      .suggests(completer))
                        .build();
        LabelNode<S> node = new LabelNode<>(bukkitNode, description);

        Map<CommandNode<S>, CommandNode<S>> copies = new IdentityHashMap<>();
        copies.put(description, node);
        copyChildren(description, node, executor, completer, copies);
        return node;
    }

    /** Completions come from the children of the node that has read the text before the cursor. */
    @Override
    public void parse(StringReader reader, CommandContextBuilder<S> contextBuilder) throws CommandSyntaxException {
        bukkitNode.parse(reader, contextBuilder);
    }

    @Override
    public Collection<? extends CommandNode<S>> getRelevantNodes(StringReader input) {
        return bukkitNode.getRelevantNodes(input);
    }

    /** Shared nodes stay shared, and a redirect leads to the copy if its target is above it in the tree. */
    private static <S> void copyChildren(
            CommandNode<S> from,
            CommandNode<S> to,
            Command<S> executor,
            SuggestionProvider<S> completer,
            Map<CommandNode<S>, CommandNode<S>> copies
    ) {
        for (CommandNode<S> child : from.getChildren()) {
            CommandNode<S> copy = copies.get(child);
            if (copy == null) {
                copy = copyWithoutChildren(child, executor, completer, copies);
                copies.put(child, copy);
                copyChildren(child, copy, executor, completer, copies);
            }
            to.addChild(copy);
        }
    }

    private static <S> CommandNode<S> copyWithoutChildren(
            CommandNode<S> node,
            Command<S> executor,
            SuggestionProvider<S> completer,
            Map<CommandNode<S>, CommandNode<S>> copies
    ) {
        // The client shows whatever follows an executable node as optional.
        ArgumentBuilder<S, ?> builder = node instanceof ArgumentCommandNode<S, ?> argument
                                                ? argument.createBuilder().suggests(completer)
                                                : node.createBuilder();
        return builder.executes(executor)
                       .forward(copies.getOrDefault(node.getRedirect(), node.getRedirect()), node.getRedirectModifier(), node.isFork())
                       .build();
    }
}
