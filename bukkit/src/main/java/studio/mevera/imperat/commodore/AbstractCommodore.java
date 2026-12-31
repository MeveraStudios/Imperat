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

import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import studio.mevera.imperat.BukkitUtil;
import studio.mevera.imperat.Version;
import studio.mevera.imperat.util.ImperatDebugger;
import studio.mevera.imperat.util.Preconditions;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

abstract class AbstractCommodore implements Commodore<Command> {

    // ArgumentCommandNode#customSuggestions field
    protected static final Field CUSTOM_SUGGESTIONS_FIELD;

    // CommandNode#command
    protected static final Field COMMAND_EXECUTE_FUNCTION_FIELD;

    // CommandNode#children, CommandNode#literals, CommandNode#arguments fields
    protected static final Field CHILDREN_FIELD;
    protected static final Field LITERALS_FIELD;
    protected static final Field ARGUMENTS_FIELD;
    // An array of the CommandNode fields above: [#children, #literals, #arguments]
    protected static final Field[] CHILDREN_FIELDS;
    // mock commands when they're encoded into data sent to the client
    protected static final com.mojang.brigadier.Command<?> DUMMY_COMMAND;
    protected static final SuggestionProvider<?> DUMMY_SUGGESTION_PROVIDER;
    private static final Method GET_COMMAND_SENDER_METHOD;

    static {
        try {
            final Class<?> commandListenerWrapper;
            if (Version.isOver(1, 16, 5)) {
                commandListenerWrapper = BukkitUtil.ClassesRefUtil.mcClass("commands.CommandListenerWrapper");
            } else {
                commandListenerWrapper = BukkitUtil.ClassesRefUtil.nmsClass("CommandListenerWrapper");
            }

            CUSTOM_SUGGESTIONS_FIELD = ArgumentCommandNode.class.getDeclaredField("customSuggestions");
            CUSTOM_SUGGESTIONS_FIELD.setAccessible(true);

            COMMAND_EXECUTE_FUNCTION_FIELD = CommandNode.class.getDeclaredField("command");
            COMMAND_EXECUTE_FUNCTION_FIELD.setAccessible(true);

            CHILDREN_FIELD = CommandNode.class.getDeclaredField("children");
            LITERALS_FIELD = CommandNode.class.getDeclaredField("literals");
            ARGUMENTS_FIELD = CommandNode.class.getDeclaredField("arguments");
            CHILDREN_FIELDS = new Field[]{CHILDREN_FIELD, LITERALS_FIELD, ARGUMENTS_FIELD};
            for (Field field : CHILDREN_FIELDS) {
                field.setAccessible(true);
            }

            GET_COMMAND_SENDER_METHOD = commandListenerWrapper.getDeclaredMethod("getBukkitSender");
            GET_COMMAND_SENDER_METHOD.setAccessible(true);

            // should never be called
            // if ReflectionCommodore: bukkit handling should override
            // if LegacyPaperCommodore: this is only sent to the client, not used for actual command handling
            DUMMY_COMMAND = (ctx) -> {
                throw new UnsupportedOperationException();
            };
            // should never be called - only used in clientbound root node, and the server impl will pass anything through
            // SuggestionProviders#safelySwap (swap it for the ASK_SERVER provider) before sending
            DUMMY_SUGGESTION_PROVIDER = (context, builder) -> {
                throw new UnsupportedOperationException();
            };

        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    protected static void removeChild(RootCommandNode root, String name) {
        try {
            for (Field field : CHILDREN_FIELDS) {
                Map<String, ?> children = (Map<String, ?>) field.get(root);
                children.remove(name);
            }
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    protected static void setRequiredHackyFieldsRecursively(CommandNode<?> node, SuggestionProvider<?> suggestionProvider) {
        // set command execution function so the server sets the executable flag on the command
        try {
            COMMAND_EXECUTE_FUNCTION_FIELD.set(node, DUMMY_COMMAND);
        } catch (IllegalAccessException e) {
            ImperatDebugger.error(AbstractCommodore.class, "static<init>", e);
        }

        if (suggestionProvider != null && node instanceof ArgumentCommandNode<?, ?> argumentNode) {

            // set the custom suggestion provider field so tab completions work
            try {
                CUSTOM_SUGGESTIONS_FIELD.set(argumentNode, suggestionProvider);
            } catch (IllegalAccessException e) {
                ImperatDebugger.error(AbstractCommodore.class, "static<init>", e);
            }
        }

        for (CommandNode<?> child : node.getChildren()) {
            setRequiredHackyFieldsRecursively(child, suggestionProvider);
        }
    }

    /**
     * Copies the whole tree of {@code node} under another name. A redirect to a node of the tree leads to the copy
     * of that node, and below the alias of a subcommand it leads to the alias.
     *
     * <p>That way a redirect always leads to a node above it, which the server has already sent to the client. The
     * server drops a redirect to a node that comes later.</p>
     */
    protected static <S> LiteralCommandNode<S> renameLiteralNode(LiteralCommandNode<S> node, String newLiteral) {
        LiteralCommandNode<S> clone =
                new LiteralCommandNode<>(newLiteral, node.getCommand(), node.getRequirement(), node.getRedirect(), node.getRedirectModifier(),
                        node.isFork());
        Map<CommandNode<S>, CommandNode<S>> copies = new IdentityHashMap<>();
        copies.put(node, clone);
        copyChildren(node, clone, copies);
        return clone;
    }

    private static <S> void copyChildren(CommandNode<S> from, CommandNode<S> to, Map<CommandNode<S>, CommandNode<S>> copies) {
        for (CommandNode<S> child : from.getChildren()) {
            CommandNode<S> copy = copies.get(child);
            if (copy == null) {
                copy = copyWithoutChildren(child, copies);
                copies.put(child, copy);
                copyChildren(child, copy, copiesBelow(child, copy, from, copies));
            }
            to.addChild(copy);
        }
    }

    private static <S> CommandNode<S> copyWithoutChildren(CommandNode<S> node, Map<CommandNode<S>, CommandNode<S>> copies) {
        ArgumentBuilder<S, ?> builder = node.createBuilder();
        if (node.getRedirect() != null) {
            builder.forward(copies.getOrDefault(node.getRedirect(), node.getRedirect()), node.getRedirectModifier(), node.isFork());
        }
        return builder.build();
    }

    /**
     * The aliases of a subcommand are siblings that share their children. Each of them needs its own copies of those,
     * in which it takes the place of the others.
     */
    private static <S> Map<CommandNode<S>, CommandNode<S>> copiesBelow(
            CommandNode<S> node,
            CommandNode<S> copy,
            CommandNode<S> parent,
            Map<CommandNode<S>, CommandNode<S>> copies
    ) {
        List<CommandNode<S>> aliases = parent.getChildren().stream().filter(sibling -> isAlias(node, sibling)).toList();
        if (aliases.isEmpty()) {
            return copies;
        }
        Map<CommandNode<S>, CommandNode<S>> below = new IdentityHashMap<>(copies);
        aliases.forEach(alias -> below.put(alias, copy));
        return below;
    }

    private static boolean isAlias(CommandNode<?> node, CommandNode<?> sibling) {
        return node != sibling
                       && node instanceof LiteralCommandNode
                       && sibling instanceof LiteralCommandNode
                       && node.getChildren().stream().anyMatch(child -> sibling.getChild(child.getName()) == child);
    }

    /**
     * Gets the aliases known for the given command.
     *
     * <p>This will include the main label, as well as defined aliases, and
     * aliases including the fallback prefix added by Bukkit.</p>
     *
     * @param command the command
     * @return the aliases
     */
    protected static Collection<String> getAliases(Command command) {
        if (command == null) {
            return Collections.emptyList();
        }

        Stream<String> aliasesStream = Stream.concat(
                Stream.of(command.getLabel()),
                command.getAliases().stream()
        );

        if (command instanceof PluginCommand) {
            String fallbackPrefix = ((PluginCommand) command).getPlugin().getName().toLowerCase().trim();
            aliasesStream = aliasesStream.flatMap(alias -> Stream.of(
                    alias,
                    fallbackPrefix + ":" + alias
            ));
        }

        return aliasesStream.distinct().collect(Collectors.toList());
    }

    @Override
    public CommandSender wrapNMSCommandSource(Object nmsCmdSource) {
        Preconditions.notNull(nmsCmdSource, "CommandSource from NMS ");
        try {
            return (CommandSender) GET_COMMAND_SENDER_METHOD.invoke(nmsCmdSource);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

}
