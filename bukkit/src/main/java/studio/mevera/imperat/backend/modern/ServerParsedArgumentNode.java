package studio.mevera.imperat.backend.modern;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedArgument;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * An argument that the server reads with one of our own types, while everyone who asks for its type gets a
 * {@code string()}.
 *
 * <p>Minecraft can only describe its own argument types to the client. A single other one in the tree spoils the
 * whole command list: newer versions fail to write it, older ones write something the client cannot read. The server
 * builds that list from {@link #createBuilder()}, and parses with {@link #parse}.</p>
 */
final class ServerParsedArgumentNode<BS> extends ArgumentCommandNode<BS, String> {

    private final ArgumentType<?> serverType;

    private ServerParsedArgumentNode(ArgumentCommandNode<BS, ?> original, CommandNode<BS> redirect) {
        super(original.getName(), StringArgumentType.string(), original.getCommand(), original.getRequirement(),
                redirect, original.getRedirectModifier(), original.isFork(), original.getCustomSuggestions());
        this.serverType = original.getType();
    }

    /** Copies a tree so that the client can read it. Shared nodes stay shared, and redirects stay inside the copy. */
    static <BS> LiteralCommandNode<BS> copyOf(LiteralCommandNode<BS> tree) {
        return (LiteralCommandNode<BS>) copyOf(tree, new IdentityHashMap<>());
    }

    private static <BS> CommandNode<BS> copyOf(CommandNode<BS> node, Map<CommandNode<BS>, CommandNode<BS>> copies) {
        CommandNode<BS> existing = copies.get(node);
        if (existing != null) {
            return existing;
        }
        // A redirect leads back to a node on the way here, which has been copied already.
        CommandNode<BS> redirect = node.getRedirect() == null ? null : copyOf(node.getRedirect(), copies);
        CommandNode<BS> copy;
        if (node instanceof ArgumentCommandNode<BS, ?> argument && !(argument.getType() instanceof StringArgumentType)) {
            copy = new ServerParsedArgumentNode<>(argument, redirect);
        } else {
            ArgumentBuilder<BS, ?> builder = node.createBuilder();
            copy = builder.forward(redirect, node.getRedirectModifier(), node.isFork()).build();
        }
        copies.put(node, copy);
        node.getChildren().forEach(child -> copy.addChild(copyOf(child, copies)));
        return copy;
    }

    @Override
    public void parse(StringReader reader, CommandContextBuilder<BS> context) throws CommandSyntaxException {
        int start = reader.getCursor();
        Object value = serverType.parse(reader);
        ParsedArgument<BS, ?> parsed = new ParsedArgument<>(start, reader.getCursor(), value);
        context.withArgument(getName(), parsed);
        context.withNode(this, parsed.getRange());
    }
}
