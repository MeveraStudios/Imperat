package studio.mevera.imperat;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.velocitypowered.api.command.CommandSource;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Copies trees into what one player gets to see of them.
 *
 * <ul>
 *   <li>Nodes that the player may not use are left out. Velocity does that for commands before it lets plugins change
 *   them, and sends everything that is there afterwards.</li>
 *   <li>Arguments have types of Brigadier. Velocity cannot send another one, and the player would get no commands at
 *   all.</li>
 *   <li>Only one argument asks the proxy for completions wherever several may follow. A client waits for one answer at a
 *   time and shows nothing if it asks twice. The proxy completes the whole line, so it does not matter which one asks.</li>
 *   <li>Arguments that take one word all lead to the same nodes: whatever may follow any of them. Any word fits each of
 *   these arguments, so a client only takes one of them, and that may be the last one of another overload. It would show no
 *   completions behind it then.</li>
 * </ul>
 *
 * <p>Nodes that share what follows still do so in the copy. Otherwise a command with flags would become too large.</p>
 */
final class PlayerCommandTree {

    /** What a copy was made of: its name, and the numbers of the nodes that it stands for. */
    private record Source(String name, List<Integer> originals) {
    }

    /** What a client can tell apart. */
    private record Word(String name, ArgumentType<?> type) {
    }

    private static final ArgumentType<String> ANY_WORD = StringArgumentType.string();

    private final CommandSource player;
    private final Map<CommandNode<CommandSource>, Integer> numbers = new IdentityHashMap<>();
    private final Map<Source, CommandNode<CommandSource>> copies = new HashMap<>();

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
        addChildren(List.of(command), copy);
        return Optional.of(copy);
    }

    /** Adds what may follow any of {@code originals}. */
    private void addChildren(List<CommandNode<CommandSource>> originals, CommandNode<CommandSource> copy) {
        Map<String, List<CommandNode<CommandSource>>> literals = new LinkedHashMap<>();
        Map<String, CommandNode<CommandSource>> texts = new LinkedHashMap<>();
        List<CommandNode<CommandSource>> words = new ArrayList<>();
        for (CommandNode<CommandSource> next : nodesAfter(originals)) {
            if (next instanceof LiteralCommandNode) {
                literals.computeIfAbsent(next.getName(), name -> new ArrayList<>()).add(next);
            } else if (takesRestOfLine(next)) {
                texts.putIfAbsent(next.getName(), next);
            } else {
                words.add(next);
            }
        }

        literals.forEach((name, meanings) -> copy.addChild(copyOf(name, meanings)));
        addWords(words, copy);
        boolean asked = suggestionsOf(words) != null;
        for (CommandNode<CommandSource> text : texts.values()) {
            SuggestionProvider<CommandSource> suggestions = suggestionsOf(List.of(text));
            copy.addChild(builderFor(text, freeName(text.getName(), copy), asked ? null : suggestions).build());
            asked |= suggestions != null;
        }
    }

    /**
     * Adds a node for each name among {@code words}. The first one stands for all of them, and the others lead to the same.
     * If one of a name has another type, it gets a number: the client must not refuse what fits it.
     */
    private void addWords(List<CommandNode<CommandSource>> words, CommandNode<CommandSource> parent) {
        Set<Word> known = new HashSet<>();
        CommandNode<CommandSource> first = null;
        for (CommandNode<CommandSource> word : words) {
            boolean isNew = known.add(new Word(word.getName(), typeOf(word)));
            CommandNode<CommandSource> sibling = parent.getChild(word.getName());
            if (first == null) {
                first = copyOf(freeName(word.getName(), parent), words);
                parent.addChild(first);
            } else if (sibling == null || isNew && sibling instanceof ArgumentCommandNode) {
                CommandNode<CommandSource> other = builderFor(word, freeName(word.getName(), parent), null).build();
                first.getChildren().forEach(other::addChild);
                parent.addChild(other);
            }
        }
    }

    /** What the player may type behind any of {@code originals}, each node once. */
    private List<CommandNode<CommandSource>> nodesAfter(List<CommandNode<CommandSource>> originals) {
        Map<CommandNode<CommandSource>, Boolean> known = new IdentityHashMap<>();
        List<CommandNode<CommandSource>> next = new ArrayList<>();
        for (CommandNode<CommandSource> original : originals) {
            CommandNode<CommandSource> parent = original.getRedirect() == null ? original : original.getRedirect();
            for (CommandNode<CommandSource> child : parent.getChildren()) {
                if (child.canUse(player) && known.put(child, true) == null) {
                    next.add(child);
                }
            }
        }
        return next;
    }

    /** @param originals the nodes that the copy stands for; what is known about the first one goes for all */
    private CommandNode<CommandSource> copyOf(String name, List<CommandNode<CommandSource>> originals) {
        Source source = new Source(name, originals.stream().map(this::numberOf).toList());
        CommandNode<CommandSource> copy = copies.get(source);
        if (copy == null) {
            copy = builderFor(originals.get(0), name, suggestionsOf(originals)).build();
            copies.put(source, copy);
            addChildren(originals, copy);
        }
        return copy;
    }

    /** Brigadier compares nodes by all that follows them, which takes too long here. */
    private int numberOf(CommandNode<CommandSource> node) {
        Integer number = numbers.get(node);
        if (number == null) {
            number = numbers.size();
            numbers.put(node, number);
        }
        return number;
    }

    private static ArgumentBuilder<CommandSource, ?> builderFor(
            CommandNode<CommandSource> original, String name, @Nullable SuggestionProvider<CommandSource> suggestions
    ) {
        ArgumentBuilder<CommandSource, ?> builder;
        if (original instanceof LiteralCommandNode) {
            builder = LiteralArgumentBuilder.literal(name);
        } else {
            builder = RequiredArgumentBuilder.<CommandSource, Object>argument(name, typeOf(original)).suggests(suggestions);
        }
        return builder.executes(original.getCommand());
    }

    /** Apart from the one for greedy text, a type that can be sent is one that the plugin has registered. */
    @SuppressWarnings("unchecked")
    private static ArgumentType<Object> typeOf(CommandNode<CommandSource> original) {
        ArgumentType<?> type = ((ArgumentCommandNode<CommandSource, ?>) original).getType();
        // Like on Paper, a client marks a character such as ':' as an error unless it is part of greedy text.
        boolean takesAnyWord = type instanceof PermissiveStringArgumentType || type instanceof FlagTokenArgumentType;
        return (ArgumentType<Object>) (takesAnyWord ? ANY_WORD : type);
    }

    /** Velocity only tells the client that there are some. It completes the whole line with the command that it knows. */
    private static @Nullable SuggestionProvider<CommandSource> suggestionsOf(List<CommandNode<CommandSource>> originals) {
        for (CommandNode<CommandSource> original : originals) {
            if (original instanceof ArgumentCommandNode<CommandSource, ?> argument && argument.getCustomSuggestions() != null) {
                return argument.getCustomSuggestions();
            }
        }
        return null;
    }

    private static boolean takesRestOfLine(CommandNode<CommandSource> node) {
        return node instanceof ArgumentCommandNode<CommandSource, ?> argument
                       && argument.getType() instanceof StringArgumentType text
                       && text.getType() == StringArgumentType.StringType.GREEDY_PHRASE;
    }

    /** Overloads may have the same name for different things, and a node has only one child of a name. */
    private static String freeName(String name, CommandNode<CommandSource> parent) {
        String free = name;
        for (int i = 2; parent.getChild(free) != null; i++) {
            free = name + "_" + i;
        }
        return free;
    }
}
