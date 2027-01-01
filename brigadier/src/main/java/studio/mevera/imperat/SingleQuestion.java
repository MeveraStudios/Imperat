package studio.mevera.imperat;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * Makes one of the arguments at a position ask the server for the completions of all of them.
 *
 * <p>A client asks the server for every node with suggestions that may follow the cursor, but it only waits for one
 * answer at a time: the next question cancels the one before. With two such nodes it therefore shows nothing at all, no
 * matter what the server answers. The server completes the whole line, so one question is enough.</p>
 *
 * <p>Whether a node asks is the same for all players, but which nodes they see is not. The node that asks is therefore one
 * that everyone sees who sees any of them. If there is none, a node is there twice: one of them asks, for the players who
 * do not see the nodes before it, and the other one is for those who do. Nobody gets both.</p>
 *
 * <p>Two nodes are the same to the server, and are only sent once, if they have the same name, the same children and equal
 * types for the client. Whether they ask does not count. A node that does not ask thus gets another type, or else another
 * name. The same argument of another command could be one that asks. Nodes that never had suggestions are not changed here,
 * so whoever builds one gives it such a type.</p>
 */
final class SingleQuestion<BS> implements UnaryOperator<List<CommandNode<BS>>> {

    private final Function<ArgumentType<?>, @Nullable ArgumentType<?>> silentType;
    private final Predicate<ArgumentType<?>> asksAnyway;
    private final Predicate<ArgumentType<?>> takesText;

    /**
     * @param silentType see {@link BaseBrigadierManager#silentArgumentType}
     * @param asksAnyway see {@link BaseBrigadierManager#asksAnyway}
     * @param takesText  see {@link NodeLinker#takesText}
     */
    SingleQuestion(
            Function<ArgumentType<?>, @Nullable ArgumentType<?>> silentType,
            Predicate<ArgumentType<?>> asksAnyway,
            Predicate<ArgumentType<?>> takesText
    ) {
        this.silentType = silentType;
        this.asksAnyway = asksAnyway;
        this.takesText = takesText;
    }

    /** The {@code siblings} in the same order, but at most one of those that a player can see has suggestions. */
    @Override
    public List<CommandNode<BS>> apply(List<CommandNode<BS>> siblings) {
        List<ArgumentCommandNode<BS, ?>> asking = new ArrayList<>();
        for (CommandNode<BS> sibling : siblings) {
            if (sibling instanceof ArgumentCommandNode<BS, ?> argument && argument.getCustomSuggestions() != null) {
                asking.add(argument);
            }
        }
        if (asking.size() < 2) {
            return siblings;
        }

        // The nodes for flags with values of different lengths share their suggestions.
        Set<SuggestionProvider<BS>> known = new HashSet<>();
        SuggestionProvider<BS> everything = NodeLinker.suggestionsOf(
                asking.stream().filter(node -> known.add(node.getCustomSuggestions())).toList());
        Set<String> taken = new HashSet<>(NodeLinker.namesOf(siblings));
        Map<CommandNode<BS>, List<CommandNode<BS>>> replacements = new IdentityHashMap<>();
        List<Predicate<BS>> before = new ArrayList<>();
        for (ArgumentCommandNode<BS, ?> node : inOrderOfChoice(asking)) {
            replacements.put(node, replace(node, before, everything, taken));
            before.add(node.getRequirement());
        }
        return siblings.stream().flatMap(sibling -> replacements.getOrDefault(sibling, List.of(sibling)).stream()).toList();
    }

    /** Each of them asks the players who see none of those before it. */
    private List<ArgumentCommandNode<BS, ?>> inOrderOfChoice(List<ArgumentCommandNode<BS, ?>> nodes) {
        // A client may be unable to read a quoted value as a silent argument, and nothing that follows it is completed then.
        // Players only put text in quotes, so a text asks rather than a number or a flag. Of several, one that leads on.
        List<ArgumentCommandNode<BS, ?>> order = new ArrayList<>(nodes);
        order.sort(Comparator.<ArgumentCommandNode<BS, ?>>comparingInt(this::needToAsk).reversed()
                           .thenComparing(node -> !takesText.test(node.getType()))
                           .thenComparing(node -> node.getChildren().isEmpty()));

        int greatestNeed = needToAsk(order.get(0));
        order.stream()
                .filter(node -> needToAsk(node) == greatestNeed)
                .filter(node -> nodes.stream().allMatch(
                        other -> other == node || Visibility.implies(other.getRequirement(), List.of(node.getRequirement()))))
                .findFirst()
                .ifPresent(seenByAll -> {
                    order.remove(seenByAll);
                    order.add(0, seenByAll);
                });
        return order;
    }

    private int needToAsk(ArgumentCommandNode<BS, ?> node) {
        if (asksAnyway.test(node.getType())) {
            return 2;
        }
        return silentType.apply(node.getType()) == null ? 1 : 0;
    }

    /** @param before who sees the nodes that come before this one */
    private List<CommandNode<BS>> replace(
            ArgumentCommandNode<BS, ?> node,
            List<Predicate<BS>> before,
            SuggestionProvider<BS> everything,
            Set<String> taken
    ) {
        Predicate<BS> visible = node.getRequirement();
        List<Predicate<BS>> rivals = before.stream().filter(other -> !Visibility.excludeEachOther(visible, other)).toList();
        if (rivals.isEmpty()) {
            return List.of(asking(node, node.getName(), visible, everything));
        }
        ArgumentType<?> type = silentType.apply(node.getType());
        String silentName = type == null ? silentName(node.getName(), taken) : node.getName();
        ArgumentType<?> typeToSend = type == null ? node.getType() : type;
        taken.add(silentName);
        if (Visibility.implies(visible, rivals)) {
            return List.of(copy(node, silentName, typeToSend, visible, null));
        }
        String askingName = type == null ? node.getName() : anotherName(node.getName(), taken);
        taken.add(askingName);
        Predicate<BS> seesRival = rivals.stream().reduce(Predicate::or).orElseThrow();
        return List.of(
                copy(node, silentName, typeToSend, visible.and(seesRival), null),
                asking(node, askingName, visible.and(seesRival.negate()), everything)
        );
    }

    /** The next number, also for a name that has one already because of another argument. */
    private static String anotherName(String name, Set<String> taken) {
        String withoutNumber = withoutNumber(name);
        return NodeLinker.firstFree(taken.contains(withoutNumber) ? withoutNumber : name, taken::contains);
    }

    /** A name like {@code mode-2}. Unlike {@code mode_2}, no argument that asks gets it, in this command or another one. */
    private static String silentName(String name, Set<String> taken) {
        String start = withoutNumber(name) + "-";
        int number = 2;
        while (taken.contains(start + number)) {
            number++;
        }
        return start + number;
    }

    private static String withoutNumber(String name) {
        return name.replaceFirst("_\\d+$", "");
    }

    private static <BS> CommandNode<BS> asking(
            ArgumentCommandNode<BS, ?> node,
            String name,
            Predicate<BS> visible,
            SuggestionProvider<BS> everything
    ) {
        return copy(node, name, node.getType(), visible, onlyFor(visible, everything));
    }

    /** Brigadier itself asks every node for suggestions, also those that the source cannot use. */
    static <BS> SuggestionProvider<BS> onlyFor(Predicate<BS> sources, SuggestionProvider<BS> suggestions) {
        return (context, builder) -> sources.test(context.getSource())
                                             ? suggestions.getSuggestions(context, builder)
                                             : Suggestions.empty();
    }

    private static <BS> CommandNode<BS> copy(
            ArgumentCommandNode<BS, ?> node,
            String name,
            ArgumentType<?> type,
            Predicate<BS> visible,
            @Nullable SuggestionProvider<BS> suggestions
    ) {
        CommandNode<BS> copy = RequiredArgumentBuilder.<BS, Object>argument(name, anyValue(type))
                                       .requires(visible)
                                       .suggests(suggestions)
                                       .executes(node.getCommand())
                                       .forward(node.getRedirect(), node.getRedirectModifier(), node.isFork())
                                       .build();
        node.getChildren().forEach(copy::addChild);
        return copy;
    }

    @SuppressWarnings("unchecked")
    private static ArgumentType<Object> anyValue(ArgumentType<?> type) {
        return (ArgumentType<Object>) type;
    }
}
