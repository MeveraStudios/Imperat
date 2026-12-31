package studio.mevera.imperat.command.tree.walk;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;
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
import studio.mevera.imperat.exception.CommandException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The counterpart of {@link TreeParser} for input whose values carry the name of their argument
 * ({@link NamedArgumentInput}). It walks the same tree and returns the same kind of match, so everything
 * after the match (permissions, validators, defaults, processors, execution) is shared with typed input.
 *
 * <p>A pathway matches only if it takes every supplied value; that is how the supplied names select an
 * overload. Among several matches the scoring and the failure rules of {@link TreeParser} decide.</p>
 *
 * @since 4.5.0
 */
public final class NamedTreeParser<S extends CommandSource> {

    private final Node<S> root;
    private final TreeParser<S> lineParser;

    public NamedTreeParser(@NotNull Node<S> root, @NotNull TreeParser<S> lineParser) {
        this.root = root;
        this.lineParser = lineParser;
    }

    public @NotNull CommandTreeMatch<S> execute(@NotNull ExecutionContext<S> context, @NotNull NamedArgumentInput input)
            throws CommandException {
        Walk walk = new Walk(context, input);
        walk.visit(root, null, 0);

        if (walk.candidates.isEmpty()) {
            if (walk.failure != null) {
                throw walk.failure.error();
            }
            // Without a pathway this is an invalid syntax; the furthest nodes lead to the closest usage.
            return new CommandTreeMatch<>(walk.furthest, root.getMainArgument().asCommand(), null);
        }

        Candidate<S> best = Collections.max(walk.candidates, Comparator.comparingInt(
                candidate -> WalkScoring.scoreCandidate(candidate, input.size())));
        return new CommandTreeMatch<>(
                best.chain(), best.trailingFlagResults(), best.command(), best.pathway(), best.consumedIndex());
    }

    /** One traversal: the nodes from the root to the current one, and what was found on the way. */
    private final class Walk {

        private final ExecutionContext<S> context;
        private final NamedArgumentInput input;
        private final List<ParsedNode<S>> chain = new ArrayList<>();
        private final List<Candidate<S>> candidates = new ArrayList<>();
        private List<ParsedNode<S>> furthest = List.of();
        private TreeParser.@Nullable Failed failure;

        Walk(ExecutionContext<S> context, NamedArgumentInput input) {
            this.context = context;
            this.input = input;
        }

        void visit(Node<S> node, @Nullable ParseResult<S> main, int literalsMatched) {
            Map<String, ParseResult<S>> results = new LinkedHashMap<>();
            if (main != null) {
                put(results, main);
            }
            chain.add(ParsedNode.of(node, results));
            if (chain.size() > furthest.size()) {
                furthest = List.copyOf(chain);
            }

            if (literalsMatched == input.path().size()) {
                for (CommandPathway<S> pathway : lineParser.candidatePathwaysForNode(node)) {
                    offer(node, pathway);
                }
            }
            int index = 0;
            for (Node<S> child : node.getChildren()) {
                enter(child, literalsMatched, index++);
            }
            chain.remove(chain.size() - 1);
        }

        private void enter(Node<S> node, int literalsMatched, int siblingIndex) {
            Argument<S> main = node.getMainArgument();
            if (main.isCommand()) {
                if (literalsMatched < input.path().size() && main.asCommand().hasName(input.path().get(literalsMatched))) {
                    String literal = input.path().get(literalsMatched);
                    visit(node, ParseResult.ofNamed(main, literal, main.asCommand(), null), literalsMatched + 1);
                }
                return;
            }

            String value = input.value(main.getName());
            ParseResult<S> result = value == null ? null : parse(main, main.type(), value);
            if (result == null) {
                return;
            }
            if (result.getError() != null) {
                var failed = new TreeParser.Failed(TreeParser.wrapAsCommandException(result.getError()),
                        chain.size(), main.type().getPriority(), siblingIndex);
                if (TreeParser.isBetterFailure(failed, failure)) {
                    failure = failed;
                }
                return;
            }
            visit(node, result, literalsMatched);
        }

        /** Adds the pathway as a candidate if it takes every value the nodes above have not taken. */
        private void offer(Node<S> node, CommandPathway<S> pathway) {
            Map<String, String> left = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            left.putAll(input.values());
            List<Map<String, ParseResult<S>>> results = new ArrayList<>();
            Command<S> terminal = root.getMainArgument().asCommand();
            for (ParsedNode<S> parsed : chain) {
                Argument<S> main = parsed.getMainArgument();
                if (main.isCommand()) {
                    terminal = main.asCommand();
                } else {
                    left.remove(main.getName());
                }
                results.add(new LinkedHashMap<>(parsed.getParseResults()));
            }

            if (!bind(pathway.getTailOptionalArguments(), pathway, left, results.get(results.size() - 1))
                        || !bindInherited(terminal, left, results)
                        || !left.isEmpty()) {
                return;
            }

            List<ParsedNode<S>> parsedNodes = new ArrayList<>();
            for (int i = 0; i < results.size(); i++) {
                parsedNodes.add(ParsedNode.of(chain.get(i).getDelegate(), results.get(i)));
            }
            candidates.add(new Candidate<>(
                    parsedNodes,
                    Collections.emptyMap(),
                    input.size() - 1,
                    lineParser.executionCommandForPathway(pathway, terminal),
                    pathway,
                    node.isRoot() || !node.getTerminalPathways().isEmpty()
            ));
        }

        /**
         * Binds what is left to the arguments of the commands above {@code terminal}. A subcommand need not be
         * attached to them, so they are not always on the way to it, but its handler can still ask for them.
         */
        private boolean bindInherited(Command<S> terminal, Map<String, String> left, List<Map<String, ParseResult<S>>> results) {
            for (int i = chain.size() - 1; i >= 0; i--) {
                Argument<S> main = chain.get(i).getMainArgument();
                if (!main.isCommand() || main.asCommand() == terminal) {
                    continue;
                }
                for (CommandPathway<S> pathway : main.asCommand().getDedicatedPathways()) {
                    if (!bind(pathway.getArguments(), pathway, left, results.get(i))) {
                        return false;
                    }
                }
            }
            return true;
        }

        /** @return {@code false} if a value cannot belong to the argument of its name, so the pathway does not match */
        private boolean bind(
                List<Argument<S>> arguments,
                CommandPathway<S> pathway,
                Map<String, String> left,
                Map<String, ParseResult<S>> results
        ) {
            for (Argument<S> argument : arguments) {
                String value = argument.isCommand() ? null : left.remove(argument.getName());
                if (value == null) {
                    continue;
                }
                ParseResult<S> result = parse(argument, argument.type(), value);
                if (result == null) {
                    return false;
                }
                put(results, result);
            }
            for (FlagArgument<S> flag : pathway.getFlagExtractor().getRegisteredFlags()) {
                String value = left.remove(flag.getName());
                if (value == null || flag.isSwitch() && !Boolean.parseBoolean(value)) {
                    continue; // A switch set to false is a switch left out.
                }
                ParseResult<S> result = flag.isSwitch()
                                                ? ParseResult.ofNamed(flag, value, true, null)
                                                : parse(flag, flag.flagData().inputType(), value);
                if (result == null) {
                    return false;
                }
                put(results, result);
            }
            return true;
        }

        /** Results are keyed by name, but a literal and an argument of the same name must both stay. */
        private void put(Map<String, ParseResult<S>> results, ParseResult<S> result) {
            String name = result.getArgument().getName();
            results.put(results.containsKey(name) ? name + "#" + results.size() : name, result);
        }

        /** @return the parsed value or its error, or {@code null} if the text has too few or too many tokens for the type */
        private @Nullable ParseResult<S> parse(Argument<S> argument, ArgumentType<S, ?> type, String value) {
            boolean greedy = argument.isGreedy() || type.isGreedy(argument);
            int tokenCount = type.getNumberOfParametersToConsume(argument);
            List<String> tokens = greedy ? greedyTokens(argument, type, value) : type.tokenizeValue(argument, value);
            if (!greedy && type instanceof SimpleArgumentType<?, ?> && tokens.size() != tokenCount) {
                return null;
            }

            Cursor<S> cursor = Cursor.of(context, tokens);
            try {
                Object parsed = type.parse(context, argument, cursor);
                if (greedy || !cursor.hasNext()) {
                    return ParseResult.ofNamed(argument, value, parsed, null);
                }
            } catch (Throwable error) {
                if (tokenCount != 1 || tokens.size() == 1) {
                    return ParseResult.ofNamed(argument, value, null, error);
                }
            }
            if (tokenCount != 1 || tokens.size() == 1) {
                return null;
            }

            // The type wanted a single token, such as the String of an Either<Integer, String>: the value is that token.
            cursor = Cursor.single(context, value);
            try {
                Object parsed = type.parse(context, argument, cursor);
                return cursor.hasNext() ? null : ParseResult.ofNamed(argument, value, parsed, null);
            } catch (Throwable error) {
                return ParseResult.ofNamed(argument, value, null, error);
            }
        }

        /** A greedy argument takes the text as it is, unless its limit cuts it short. */
        private List<String> greedyTokens(Argument<S> argument, ArgumentType<S, ?> type, String value) {
            int limit = argument.greedyLimit();
            if (limit > 0) {
                List<String> words = ArgumentInput.parse(value);
                if (words.size() > limit) {
                    return words.subList(0, limit);
                }
            }
            return type.tokenizeValue(argument, value);
        }
    }
}
