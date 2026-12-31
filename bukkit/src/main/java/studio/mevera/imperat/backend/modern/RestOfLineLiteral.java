package studio.mevera.imperat.backend.modern;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import studio.mevera.imperat.FlagTokenArgumentType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/**
 * A command or subcommand whose arguments and flags are one {@code greedyString()} that takes the rest of the line.
 * Imperat reads and completes that line itself.
 *
 * <p>Minecraft can only describe its own argument types to the client. A single other one in the tree spoils the
 * command list of the whole server: since 1.19 it cannot be written, and before that the client cannot read it. Of the
 * types it knows, no other takes values such as {@code minecraft:stone} or {@code @p}.</p>
 */
final class RestOfLineLiteral<BS> extends LiteralCommandNode<BS> {

    private RestOfLineLiteral(String name, com.mojang.brigadier.Command<BS> command, Predicate<BS> requirement) {
        super(name, command, requirement, null, null, false);
    }

    /**
     * Copies a tree without its argument nodes.
     *
     * @param completer completes the rest of a line, wherever that starts
     */
    static <BS> LiteralCommandNode<BS> copyOf(LiteralCommandNode<BS> tree, SuggestionProvider<BS> completer) {
        return copyOf(tree, completer, false);
    }

    /** @param besideArguments whether Imperat may read the name of {@code original} as an argument, with others behind it */
    private static <BS> LiteralCommandNode<BS> copyOf(
            LiteralCommandNode<BS> original,
            SuggestionProvider<BS> completer,
            boolean besideArguments
    ) {
        RestOfLineLiteral<BS> copy =
                new RestOfLineLiteral<>(original.getName(), original.getCommand(), original.getRequirement());
        List<CommandNode<BS>> arguments = original.getChildren().stream().filter(RestOfLineLiteral::isPositional).toList();
        boolean hasArguments = besideArguments || !arguments.isEmpty();
        for (CommandNode<BS> child : original.getChildren()) {
            if (child instanceof LiteralCommandNode<BS> literal) {
                copy.addChild(copyOf(literal, completer, hasArguments));
            }
        }
        if (hasArguments || !original.getChildren().isEmpty()) {
            copy.addRestOfLine(arguments, completer);
        }
        return copy;
    }

    private static boolean isPositional(CommandNode<?> node) {
        return node instanceof ArgumentCommandNode<?, ?> argument && !(argument.getType() instanceof FlagTokenArgumentType);
    }

    /**
     * Adds a node for each of {@code arguments}, and one for players who may use none of them. Everyone can use exactly
     * one of these nodes: the client gets the name of an argument it may know, and is asked for completions once.
     *
     * <p>The last one is there without any arguments as well. Subcommands also have other spellings than their
     * literal, and some are not shown to the client.</p>
     */
    private void addRestOfLine(List<CommandNode<BS>> arguments, SuggestionProvider<BS> completer) {
        Predicate<BS> noneBefore = source -> true;
        for (CommandNode<BS> argument : arguments) {
            addRestOfLine(argument.getName(), noneBefore.and(argument.getRequirement()), completer);
            noneBefore = noneBefore.and(argument.getRequirement().negate());
        }
        String name = "arguments";
        for (int number = 2; getChild(name) != null; number++) {
            name = "arguments_" + number;
        }
        addRestOfLine(name, noneBefore, completer);
    }

    private void addRestOfLine(String name, Predicate<BS> requirement, SuggestionProvider<BS> completer) {
        addChild(RequiredArgumentBuilder.<BS, String>argument(name, StringArgumentType.greedyString())
                         .requires(requirement)
                         .executes(getCommand())
                         .suggests((context, builder) -> requirement.test(context.getSource())
                                                                 ? completer.getSuggestions(context, builder)
                                                                 : Suggestions.empty())
                         .build());
    }

    /**
     * The server also tries the rest of the line when it starts with a subcommand: the player may not be allowed to use
     * that one, or an overload has an argument with the same value.
     */
    @Override
    public Collection<? extends CommandNode<BS>> getRelevantNodes(StringReader input) {
        List<CommandNode<BS>> relevant = new ArrayList<>(super.getRelevantNodes(input));
        if (relevant.size() == 1 && relevant.get(0) instanceof LiteralCommandNode<BS>) {
            getChildren().stream().filter(ArgumentCommandNode.class::isInstance).forEach(relevant::add);
        }
        return relevant;
    }

    /** The client always asks for the rest of the line, and Brigadier would answer with subcommands the player may not use. */
    @Override
    public CompletableFuture<Suggestions> listSuggestions(CommandContext<BS> context, SuggestionsBuilder builder) {
        return canUse(context.getSource()) ? super.listSuggestions(context, builder) : Suggestions.empty();
    }

    /** Servers copy nodes to rename them. The copy has to behave like the original. */
    @Override
    public LiteralArgumentBuilder<BS> createBuilder() {
        return new LiteralArgumentBuilder<BS>(getLiteral()) {
            @Override
            public LiteralCommandNode<BS> build() {
                RestOfLineLiteral<BS> copy = new RestOfLineLiteral<>(getLiteral(), getCommand(), getRequirement());
                getArguments().forEach(copy::addChild);
                return copy;
            }
        }.requires(getRequirement()).executes(getCommand());
    }
}
