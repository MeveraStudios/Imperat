package studio.mevera.imperat.command.tree.walk;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandExecution;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.command.tree.CommandTreeMatch;
import studio.mevera.imperat.command.tree.Node;
import studio.mevera.imperat.command.tree.ParseResult;
import studio.mevera.imperat.command.tree.ParsedNode;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.NamedArgumentInput;
import studio.mevera.imperat.context.internal.ParseAttempt;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.util.TypeUtility;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * The counterpart of {@link TreeParser} for input whose values carry the name of their argument
 * ({@link NamedArgumentInput}). It walks the same tree and returns the same kind of match, so everything
 * after the match (permissions, validators, defaults, processors, execution) is shared with typed input.
 *
 * <p>The names alone tell which pathways fit: those that take every supplied value. Only then are values
 * parsed, because parsing can have effects of its own (a {@code CompletableFuture} starts its work and
 * reports its error, a custom type may query a database). The pathway that scores best goes first, and
 * another one is tried only if a value was refused, so each value is parsed once per argument at most.
 * Scoring and the choice of the error to report are those of {@link TreeParser}.</p>
 *
 * @since 4.5.0
 */
@ApiStatus.Internal
public final class NamedTreeParser<S extends CommandSource> {

    private final Node<S> root;
    private final TreeParser<S> lineParser;

    public NamedTreeParser(@NotNull Node<S> root, @NotNull TreeParser<S> lineParser) {
        this.root = root;
        this.lineParser = lineParser;
    }

    /**
     * Whether every subcommand of the command that has this pathway inherits its arguments, so that their values may
     * come with the name of the subcommand. If not, only a subcommand attached behind them does, as it has them on
     * its way.
     *
     * <p>The arguments of a pathway with literals belong to those literals. A pathway without an execution cannot
     * run: it is only the way to a literal, such as {@code rank <rank>} for {@code rank <rank> permission list}.</p>
     */
    public static boolean isInheritedBySubcommands(@NotNull CommandPathway<?> pathway) {
        return pathway.getExecution() != CommandExecution.empty()
                       && pathway.getArguments().stream().noneMatch(Argument::isCommand);
    }

    public @NotNull CommandTreeMatch<S> execute(@NotNull ExecutionContext<S> context, @NotNull NamedArgumentInput input)
            throws CommandException {
        Walk walk = new Walk(input, false);
        walk.visit(root, 0);

        ValueReader reader = new ValueReader(context, input);
        walk.fits.sort(Comparator.<Fit<S>>comparingInt(fit -> bestPossibleScore(fit, input)).reversed());
        Candidate<S> best = null;
        int bestScore = Integer.MIN_VALUE;
        for (Fit<S> fit : walk.fits) {
            if (best != null && bestScore >= bestPossibleScore(fit, input)) {
                break; // Neither this one nor those after it can win, so their values stay unparsed.
            }
            Candidate<S> candidate = reader.read(fit);
            if (candidate != null && (best == null || score(candidate, input) > bestScore)) {
                best = candidate;
                bestScore = score(candidate, input);
            }
        }

        if (best != null) {
            return new CommandTreeMatch<>(
                    best.chain(), best.trailingFlagResults(), best.command(), best.pathway(), best.consumedIndex());
        }
        if (reader.failure != null) {
            throw reader.failure.error();
        }
        // Without a pathway this is an invalid syntax; the furthest nodes lead to the closest usage.
        List<ParsedNode<S>> furthest = walk.furthest.stream().map(node -> ParsedNode.of(node, Map.of())).toList();
        return new CommandTreeMatch<>(furthest, root.getMainArgument().asCommand(), null);
    }

    /**
     * Finds the argument whose value is {@linkplain NamedArgumentInput#argumentToComplete() still filled in}, in every
     * pathway that takes it beside all the other values there are. Those can come in any order, so required
     * arguments may still be missing. No value is parsed, so a wrong one does not rule out a pathway.
     */
    @NotNull List<Completion<S>> findCompletions(@NotNull NamedArgumentInput input) {
        Walk walk = new Walk(input, true);
        walk.visit(root, 0);
        return walk.fits.stream().flatMap(fit -> completionsIn(fit, input)).toList();
    }

    /** One for each declaration of the argument, without those as a switch, which has no text to complete. */
    private Stream<Completion<S>> completionsIn(Fit<S> fit, NamedArgumentInput input) {
        Argument<S> target = null;
        int targetNode = -1;
        List<Command<S>> commands = new ArrayList<>();
        List<String> typedBefore = new ArrayList<>();
        List<String> typedFlags = new ArrayList<>();
        Iterator<String> literals = input.path().iterator();
        for (int i = 0; i < fit.nodes().size(); i++) {
            Node<S> node = fit.nodes().get(i);
            if (node.getMainArgument().isCommand()) {
                commands.add(node.getMainArgument().asCommand());
                if (target == null && node != root) {
                    typedBefore.add(literals.next());
                }
            }
            for (Argument<S> argument : positionalsInLine(fit, i)) {
                if (target != null) {
                    break; // A line that is still typed ends with the text to complete.
                }
                if (argument.getName().equalsIgnoreCase(input.argumentToComplete())) {
                    target = argument;
                    targetNode = i;
                } else {
                    String value = input.value(argument.getName());
                    typedBefore.add(value == null ? "" : value);
                }
            }
        }
        for (Argument<S> argument : fit.arguments().stream().flatMap(List::stream).filter(Argument::isFlag).toList()) {
            if (target == null && argument.getName().equalsIgnoreCase(input.argumentToComplete())) {
                target = argument;
                continue;
            }
            typedFlags.add("-" + argument.getName());
            if (!argument.asFlagParameter().isSwitch()) {
                typedFlags.add(input.value(argument.getName()));
            }
        }
        if (target == null) {
            return Stream.empty();
        }
        typedBefore.addAll(typedFlags);
        if (target.isFlag()) {
            typedBefore.add("-" + target.getName());
        }
        return declarationsOf(target, targetNode, fit, commands)
                       .filter(declared -> !declared.argument().isFlag() || !declared.argument().asFlagParameter().isSwitch())
                       .map(declared -> new Completion<>(
                               declared.argument(), declared.pathway(), commands, fit.pathway(), typedBefore));
    }

    /**
     * The argument as the pathway itself declares it, or if that one only inherits it, as the pathways of the command
     * above do. Overloads share a node, but it only has the argument of one of them. Each can suggest something else,
     * and may be open to other sources.
     *
     * @param nodeIndex the node on the way whose line has the argument, or {@code -1} for a flag
     */
    private Stream<Declaration<S>> declarationsOf(Argument<S> argument, int nodeIndex, Fit<S> fit, List<Command<S>> commands) {
        CommandPathway<S> pathway = fit.pathway();
        List<Argument<S>> required = pathway.getRequiredArguments();
        int position = nodeIndex - (fit.nodes().size() - required.size()); // The required ones lead to the last node.
        if (position >= 0 && argument == fit.nodes().get(nodeIndex).getMainArgument()) {
            return Stream.of(new Declaration<>(required.get(position), pathway));
        }
        if (declares(pathway, argument)) {
            return Stream.of(new Declaration<>(argument, pathway));
        }
        return commands.stream()
                       .map(Command::getDedicatedPathways)
                       .filter(pathways -> pathways.stream().anyMatch(above -> declares(above, argument)))
                       .flatMap(Collection::stream)
                       .flatMap(above -> argumentsOf(above)
                               .filter(other -> other == argument
                                                        || isInheritedBySubcommands(above) && isSameOption(other, argument))
                               .map(other -> new Declaration<>(other, above)));
    }

    private static <S extends CommandSource> boolean declares(CommandPathway<S> pathway, Argument<S> argument) {
        return argumentsOf(pathway).anyMatch(declared -> declared == argument);
    }

    private static <S extends CommandSource> Stream<Argument<S>> argumentsOf(CommandPathway<S> pathway) {
        return Stream.concat(pathway.getArguments().stream(), pathway.getFlagExtractor().getRegisteredFlags().stream());
    }

    private static boolean isSameOption(Argument<?> first, Argument<?> second) {
        return first.getName().equalsIgnoreCase(second.getName())
                       && first.isFlag() == second.isFlag()
                       && TypeUtility.matches(first.valueType(), second.valueType());
    }

    /**
     * What a line has at the node besides literals and flags: the arguments that take one of the values, and those
     * before them, as their place cannot be skipped in a line.
     */
    private List<Argument<S>> positionalsInLine(Fit<S> fit, int nodeIndex) {
        Node<S> node = fit.nodes().get(nodeIndex);
        Collection<? extends Argument<S>> optionals = nodeIndex == fit.nodes().size() - 1
                                                              ? fit.pathway().getTailOptionalArguments()
                                                              : node.getOptionalArguments();
        Map<String, Argument<S>> taken = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, Argument<S>> line = new LinkedHashMap<>();
        for (Argument<S> argument : fit.arguments().get(nodeIndex)) {
            if (!argument.isFlag()) {
                taken.put(argument.getName(), argument);
                if (!optionals.contains(argument)) {
                    line.put(argument.getName(), argument);
                }
            }
        }
        List<Argument<S>> skipped = new ArrayList<>();
        for (Argument<S> optional : optionals) {
            skipped.add(taken.getOrDefault(optional.getName(), optional));
            if (taken.containsKey(optional.getName())) {
                skipped.forEach(argument -> line.putIfAbsent(argument.getName(), argument));
                skipped.clear();
            }
        }
        return List.copyOf(line.values());
    }

    private int score(Candidate<S> candidate, NamedArgumentInput input) {
        return WalkScoring.scoreCandidate(candidate, input.size());
    }

    /** The score of the pathway if none of its values is refused. */
    private int bestPossibleScore(Fit<S> fit, NamedArgumentInput input) {
        return score(candidate(fit, input, argument -> ParseResult.ofNamed(argument, "", null, null, null)), input);
    }

    /** The candidate that {@code fit} becomes, or {@code null} if {@code values} has no result for one of its arguments. */
    private @Nullable Candidate<S> candidate(
            Fit<S> fit,
            NamedArgumentInput input,
            Function<Argument<S>, @Nullable ParseResult<S>> values
    ) {
        Iterator<String> literals = input.path().iterator();
        List<ParsedNode<S>> chain = new ArrayList<>();
        for (int i = 0; i < fit.nodes().size(); i++) {
            Node<S> node = fit.nodes().get(i);
            Argument<S> main = node.getMainArgument();
            Map<String, ParseResult<S>> results = new LinkedHashMap<>();
            // Not isRoot(): if this command is a subcommand of another one too, even the root of its tree has a parent.
            if (main.isCommand() && node != root) {
                results.put(main.getName(), ParseResult.ofNamed(main, literals.next(), main.asCommand(), null, null));
            }
            for (Argument<S> argument : fit.arguments().get(i)) {
                ParseResult<S> result = values.apply(argument);
                if (result == null) {
                    return null;
                }
                // Results are keyed by name, but a literal and an argument of the same name must both stay.
                String name = argument.getName();
                results.put(results.containsKey(name) ? name + "#" + results.size() : name, result);
            }
            chain.add(ParsedNode.of(node, results));
        }

        Node<S> last = fit.nodes().get(fit.nodes().size() - 1);
        return new Candidate<>(
                chain,
                Collections.emptyMap(),
                input.size() - 1,
                lineParser.executionCommandForPathway(fit.pathway(), fit.terminal()),
                fit.pathway(),
                last == root || !last.getTerminalPathways().isEmpty()
        );
    }

    /**
     * A pathway that takes every supplied value, before any of them is parsed.
     *
     * @param nodes     the way to the pathway, from the root
     * @param arguments what each of the nodes binds: first its main argument, unless that is a command
     * @param order     the position among all fits of the tree, as registered
     */
    private record Fit<S extends CommandSource>(
            List<Node<S>> nodes,
            List<List<Argument<S>>> arguments,
            Command<S> terminal,
            CommandPathway<S> pathway,
            int order
    ) {

    }

    /** An argument and the pathway it was declared in. */
    private record Declaration<S extends CommandSource>(Argument<S> argument, CommandPathway<S> pathway) {

    }

    /**
     * A place of the argument whose value is to be completed.
     *
     * @param declaredBy  the pathway the argument and its suggestions belong to; another one if it is inherited
     * @param commands    the commands on the way to the pathway, beginning with the root command
     * @param pathway     the pathway that takes the values
     * @param typedBefore the other values, where a typed line has them
     */
    record Completion<S extends CommandSource>(
            Argument<S> argument,
            CommandPathway<S> declaredBy,
            List<Command<S>> commands,
            CommandPathway<S> pathway,
            List<String> typedBefore
    ) {

        /** Whether the provider of the argument would be asked the same again. */
        boolean isSameQuestionAs(Completion<S> other) {
            return argument == other.argument && typedBefore.equals(other.typedBefore);
        }
    }

    /** One traversal by name: the nodes from the root to the current one, and the pathways that fit. */
    private final class Walk {

        private final NamedArgumentInput input;
        private final boolean valuesMayBeMissing;
        private final List<Node<S>> nodes = new ArrayList<>();
        private final List<Fit<S>> fits = new ArrayList<>();
        private List<Node<S>> furthest = List.of();

        Walk(NamedArgumentInput input, boolean valuesMayBeMissing) {
            this.input = input;
            this.valuesMayBeMissing = valuesMayBeMissing;
        }

        void visit(Node<S> node, int literalsMatched) {
            nodes.add(node);
            if (nodes.size() > furthest.size()) {
                furthest = List.copyOf(nodes);
            }

            boolean pathEnds = literalsMatched == input.path().size();
            if (pathEnds) {
                for (CommandPathway<S> pathway : pathwaysAt(node)) {
                    addIfItFits(pathway);
                }
            }
            for (Node<S> child : node.getChildren()) {
                Argument<S> main = child.getMainArgument();
                if (!main.isCommand()) {
                    if (valuesMayBeMissing || input.value(main.getName()) != null) {
                        visit(child, literalsMatched);
                    }
                } else if (!pathEnds && main.asCommand().hasName(input.path().get(literalsMatched))) {
                    visit(child, literalsMatched + 1);
                }
            }
            nodes.remove(nodes.size() - 1);
        }

        /**
         * A node in the middle of a pathway stands in for its end if values are missing in a command to run. While they
         * can still be filled in, the walk gets to that end itself, and has a place for each of them there.
         */
        private List<CommandPathway<S>> pathwaysAt(Node<S> node) {
            List<CommandPathway<S>> candidates = lineParser.candidatePathwaysForNode(node);
            if (!valuesMayBeMissing) {
                return candidates;
            }
            return node.getTerminalPathways().isEmpty()
                           ? List.of()
                           : candidates.stream().filter(pathway -> !pathway.isSyntheticFallback()).toList();
        }

        private void addIfItFits(CommandPathway<S> pathway) {
            Set<String> left = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            left.addAll(input.values().keySet());
            List<List<Argument<S>>> taken = new ArrayList<>();
            Command<S> terminal = root.getMainArgument().asCommand();
            for (Node<S> node : nodes) {
                Argument<S> main = node.getMainArgument();
                List<Argument<S>> takenHere = new ArrayList<>();
                if (main.isCommand()) {
                    terminal = main.asCommand();
                } else {
                    left.remove(main.getName());
                    takenHere.add(main);
                }
                taken.add(takenHere);
            }

            take(pathway.getTailOptionalArguments(), left, taken.get(taken.size() - 1));
            takeFlags(pathway, left, taken.get(taken.size() - 1));
            takeInherited(pathway, left, taken);
            if (left.isEmpty()) {
                fits.add(new Fit<>(List.copyOf(nodes), taken, terminal, pathway, fits.size()));
            }
        }

        /**
         * Gives what is left to the arguments of the commands above the one that has the pathway. A subcommand need
         * not be attached to them, so they are not always on the way to it, but its handler can still ask for them.
         * Whatever else is left makes the pathway unfit: the value was meant for another one.
         */
        private void takeInherited(CommandPathway<S> pathway, Set<String> left, List<List<Argument<S>>> taken) {
            for (int i = indexOfOwner(pathway) - 1; i >= 0; i--) {
                Node<S> node = nodes.get(i);
                if (node.getMainArgument().isCommand()) {
                    for (CommandPathway<S> above : node.getMainArgument().asCommand().getDedicatedPathways()) {
                        if (isInheritedBySubcommands(above)) {
                            take(above.getArguments(), left, taken.get(i));
                            takeFlags(above, left, taken.get(i));
                        }
                    }
                }
                take(node.getOptionalArguments(), left, taken.get(i));
            }
        }

        /** The position on the way of the command that has the pathway, which a literal of the pathway may follow. */
        private int indexOfOwner(CommandPathway<S> pathway) {
            int lastCommand = 0;
            for (int i = 0; i < nodes.size(); i++) {
                Argument<S> main = nodes.get(i).getMainArgument();
                if (main == pathway.getOwningCommand()) {
                    return i;
                }
                if (main.isCommand()) {
                    lastCommand = i;
                }
            }
            return lastCommand;
        }

        /** Moves the names of the arguments from {@code left} to {@code taken}. */
        private void take(Collection<? extends Argument<S>> arguments, Set<String> left, List<Argument<S>> taken) {
            for (Argument<S> argument : arguments) {
                if (left.remove(argument.getName())) {
                    taken.add(argument);
                }
            }
        }

        private void takeFlags(CommandPathway<S> pathway, Set<String> left, List<Argument<S>> taken) {
            for (FlagArgument<S> flag : pathway.getFlagExtractor().getRegisteredFlags()) {
                boolean switchedOff = flag.isSwitch() && !Boolean.parseBoolean(input.value(flag.getName()));
                if (left.remove(flag.getName()) && !switchedOff) { // A switch set to false is a switch left out.
                    taken.add(flag);
                }
            }
        }
    }

    /** Parses the values of the pathways that fit, and keeps the results for pathways that share an argument. */
    private final class ValueReader {

        private final ExecutionContext<S> context;
        private final NamedArgumentInput input;
        private final Map<Argument<S>, ParseResult<S>> results = new IdentityHashMap<>();
        private TreeParser.@Nullable Failed failure;

        ValueReader(ExecutionContext<S> context, NamedArgumentInput input) {
            this.context = context;
            this.input = input;
        }

        /** @return the parsed pathway, or {@code null} if one of the values cannot belong to it */
        @Nullable Candidate<S> read(Fit<S> fit) {
            // The main arguments decide whether this pathway is reached at all, so they come before any other value.
            for (int depth = 0; depth < fit.nodes().size(); depth++) {
                Argument<S> main = fit.nodes().get(depth).getMainArgument();
                if (main.isCommand()) {
                    continue;
                }
                ParseResult<S> result = result(main);
                if (result == null) {
                    return null;
                }
                if (result.getError() != null) {
                    var failed = new TreeParser.Failed(TreeParser.wrapAsCommandException(result.getError()),
                            depth, main.type().getPriority(), fit.order());
                    if (TreeParser.isBetterFailure(failed, failure)) {
                        failure = failed;
                    }
                    return null;
                }
            }
            return candidate(fit, input, this::result);
        }

        private @Nullable ParseResult<S> result(Argument<S> argument) {
            if (!results.containsKey(argument)) {
                results.put(argument, parse(argument));
            }
            return results.get(argument);
        }

        /** @return the parsed value or its error, or {@code null} if the text has too few or too many tokens for the type */
        private @Nullable ParseResult<S> parse(Argument<S> argument) {
            if (argument.isFlag() && argument.asFlagParameter().isSwitch()) {
                return ParseResult.ofNamed(argument, "-" + argument.getName(), true, null, null);
            }

            ArgumentType<S, ?> type = argument.isFlag() ? argument.asFlagParameter().flagData().inputType() : argument.type();
            String value = input.value(argument.getName());
            boolean greedy = argument.isGreedy() || type.isGreedy(argument);
            int tokenCount = type.getNumberOfParametersToConsume(argument);
            Cursor<S> cursor = tokensOf(value, argument, type, greedy);
            if (!greedy && type.unmapped() instanceof SimpleArgumentType<?, ?> && cursor.size() != tokenCount) {
                return null;
            }

            ParseResult<S> result = parse(argument, type, cursor, greedy);
            if (isAccepted(result) || greedy || tokenCount != 1 || cursor.size() == 1 || cursor.position() > 1) {
                return result;
            }
            // The type read one token at most, so the whole text may be that token, such as the String of an
            // Either<Integer, String>. If it is not, the reason is the one a typed line would give.
            ParseResult<S> whole = parse(argument, type, Cursor.single(context, value), false);
            return isAccepted(whole) ? whole : result;
        }

        private boolean isAccepted(@Nullable ParseResult<S> result) {
            return result != null && result.getError() == null;
        }

        /** @return the parsed value or its error, or {@code null} if the type leaves tokens behind */
        private @Nullable ParseResult<S> parse(Argument<S> argument, ArgumentType<S, ?> type, Cursor<S> cursor, boolean greedy) {
            String text = type.readsTextAsTyped(argument)
                                  ? cursor.textAsTyped(0, cursor.size())
                                  : cursor.slice(0, cursor.size());
            var attempt = new ParseAttempt(context);
            try (var ignored = ParseAttempt.enter(attempt)) {
                Object parsed = type.parse(context, argument, cursor);
                return greedy || !cursor.hasNext() ? ParseResult.ofNamed(argument, text, parsed, null, attempt) : null;
            } catch (Throwable error) {
                return ParseResult.ofNamed(argument, text, null, error, null);
            }
        }

        /**
         * The tokens of the text, which a greedy argument only gets up to its limit. Those that were split like a
         * typed line also know how they were typed.
         */
        private Cursor<S> tokensOf(String value, Argument<S> argument, ArgumentType<S, ?> type, boolean greedy) {
            int limit = greedy ? argument.greedyLimit() : -1;
            if (limit > 0) {
                ArgumentInput words = ArgumentInput.parse(value);
                if (words.size() > limit) {
                    return Cursor.of(context, words, 0, limit);
                }
            }
            List<String> tokens = type.tokenizeValue(argument, value);
            return tokens instanceof ArgumentInput words
                           ? Cursor.of(context, words, 0, words.size())
                           : Cursor.of(context, tokens);
        }
    }
}
