package studio.mevera.imperat.command.tree.walk;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.command.tree.FlagValueDrain;
import studio.mevera.imperat.command.tree.FlagValueSpans;
import studio.mevera.imperat.command.tree.FlagValueSpans.NextToken;
import studio.mevera.imperat.command.tree.HandlerAccess;
import studio.mevera.imperat.command.tree.Node;
import studio.mevera.imperat.command.tree.ParseResult;
import studio.mevera.imperat.command.tree.ParsedNode;
import studio.mevera.imperat.command.tree.RawInputStream;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.NamedArgumentInput;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.util.Patterns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * Strategy producing tab-completion suggestions for a command tree, extracted
 * from the former {@code SuperCommandTree}. Walks the tree against the
 * already-typed prefix, picks the best surviving candidate, and emits the
 * appropriate next-token suggestions (argument provider output, flag names,
 * or flag-value suggestions).
 *
 * <p>The walk reuses the same {@link Candidate} + scoring machinery as
 * {@link TreeParser} to ensure suggestions track the exact branch a future
 * execution would resolve to.</p>
 */
public final class TreeSuggester<S extends CommandSource> {

    private final Node<S> root;
    private final ImperatConfig<S> imperatConfig;
    private final NamedTreeParser<S> namedParser;

    public TreeSuggester(@NotNull Node<S> root, @NotNull ImperatConfig<S> imperatConfig) {
        this.root = root;
        this.namedParser = new NamedTreeParser<>(root, new TreeParser<>(root));
        this.imperatConfig = imperatConfig;
    }

    /**
     * Completes and waits for every provider that answers asynchronously.
     *
     * @see #tabCompleteAsync
     */
    public @NotNull List<String> tabComplete(@NotNull SuggestionContext<S> context) {
        return tabCompleteAsync(context).join();
    }

    /**
     * Variant of {@link #tabComplete} that does not wait for providers. All of them are asked before this method
     * returns: those that override {@link SuggestionProvider#provideAsynchronously} or
     * {@link SuggestionProvider#provideSuggestionsAsynchronously} through that method, and every other one through
     * {@link SuggestionProvider#provideSuggestions} on the calling thread, which gets to see what that throws. The
     * future completes with the last answer, already so if there is nothing to wait for, and fails if one of the
     * answers does.
     *
     * @since 4.5.0
     */
    public @NotNull CompletableFuture<List<String>> tabCompleteAsync(@NotNull SuggestionContext<S> context) {
        return tabCompleteAsync(context, argument -> true);
    }

    /**
     * Variant of {@link #tabCompleteAsync(SuggestionContext)} that leaves out the arguments and subcommands that
     * {@code included} rejects, without asking their providers. Flags are not subject to it: their names and values
     * are always completed.
     *
     * @since 4.5.0
     */
    public @NotNull CompletableFuture<List<String>> tabCompleteAsync(
            @NotNull SuggestionContext<S> context,
            @NotNull Predicate<? super Argument<S>> included
    ) {
        return tabCompleteWithTooltips(context, included).thenApply(Suggestion::toValues);
    }

    /**
     * Variant of {@link #tabCompleteAsync(SuggestionContext, Predicate)} that keeps the tooltips of the suggestions.
     * They do not decide what is suggested: only the value has to match the typed text, and a value that several
     * arguments suggest appears once, with the first tooltip that one of them has for it.
     *
     * @since 4.5.0
     */
    public @NotNull CompletableFuture<List<Suggestion>> tabCompleteWithTooltips(
            @NotNull SuggestionContext<S> context,
            @NotNull Predicate<? super Argument<S>> included
    ) {
        return collectSuggestions(context, included, true);
    }

    /**
     * Variant of {@link #tabComplete} that walks the tree identically but returns
     * the full candidate list without applying the case-insensitive prefix filter
     * normally used to narrow native completion. Intended for custom
     * {@link studio.mevera.imperat.command.suggestions.AutoCompleter} implementations
     * (e.g. fuzzy/substring matchers) that own their own filtering strategy.
     */
    public @NotNull List<String> tabCompleteRaw(@NotNull SuggestionContext<S> context) {
        return tabCompleteRawAsync(context).join();
    }

    /**
     * Variant of {@link #tabCompleteRaw} that does not wait for providers, like {@link #tabCompleteAsync}.
     *
     * @since 4.5.0
     */
    public @NotNull CompletableFuture<List<String>> tabCompleteRawAsync(@NotNull SuggestionContext<S> context) {
        return tabCompleteRawWithTooltips(context).thenApply(Suggestion::toValues);
    }

    /**
     * Variant of {@link #tabCompleteRawAsync} that keeps the tooltips of the suggestions, like
     * {@link #tabCompleteWithTooltips}.
     *
     * @since 4.5.0
     */
    public @NotNull CompletableFuture<List<Suggestion>> tabCompleteRawWithTooltips(@NotNull SuggestionContext<S> context) {
        return collectSuggestions(context, argument -> true, false);
    }

    /**
     * Reads the typed tokens and asks the providers on the calling thread. Whoever completes the last answer only
     * combines the answers: neither the context nor the tree is touched from there.
     */
    private @NotNull CompletableFuture<List<Suggestion>> collectSuggestions(
            @NotNull SuggestionContext<S> context,
            @NotNull Predicate<? super Argument<S>> included,
            boolean applyPrefixFilter
    ) {
        ArgumentInput fullInput = context.arguments();
        int completionIndex = Math.max(0, context.getArgToComplete().index());
        String prefix = normalizePrefix(context.getArgToComplete().value());
        UnaryOperator<List<Suggestion>> prefixFilter = found -> applyPrefixFilter ? filterByPrefix(found, prefix) : found;

        if (fullInput instanceof NamedArgumentInput named && named.argumentToComplete() != null && !named.isRewritten()) {
            return suggestByName(context, named, included).thenApply(prefixFilter);
        }
        if (hasBlankGap(fullInput, completionIndex)) {
            return ProviderQuery.nothing();
        }

        ArgumentInput consumedInput = ArgumentInput.empty();
        for (int i = 0; i < completionIndex && i < fullInput.size(); i++) {
            consumedInput.add(fullInput.get(i));
        }

        RawInputStream<S> stream = RawInputStream.newStream(context, consumedInput);
        List<Candidate<S>> readings = readTypedInput(context, stream);
        if (readings.isEmpty()) {
            return suggestUnfinishedFlagValue(context, consumedInput).thenApply(prefixFilter);
        }

        Candidate<S> best = readings.getFirst();
        if (isClosedForSuggestions(context, best)) {
            return ProviderQuery.nothing();
        }
        Node<S> currentNode = currentNode(best).getDelegate();

        // Inline assignment partial: user typed `-name=` or `-name=partial`
        // — suggest the flag's value-token completions formatted as
        // `-name=<value>` so the client renders one continuous token.
        // This is the SINGLE-NODE flag completion path: the inline form is
        // structurally one token, so it cannot be served by the two-step
        // walk that handles space-separated `-name <value>`.
        List<String> commandChain = commandChainFromParsedPath(best.chain());
        CompletableFuture<List<Suggestion>> inlineSuggestions = collectInlineFlagValueSuggestions(
                context, currentNode, commandChain, prefix, applyPrefixFilter
        );
        if (inlineSuggestions != null) {
            return inlineSuggestions;
        }

        FlagValueTarget<S> flagValueTarget = findFlagValueTarget(context, best.chain(), stream.flagValueSpans());
        CompletableFuture<List<Suggestion>> flagValues = flagValueTarget == null
                                                             ? ProviderQuery.nothing()
                                                             : collectFlagValueSuggestions(context, flagValueTarget.flag());
        if (flagValueTarget != null && !flagValueTarget.canEnd()) {
            return flagValues.thenApply(prefixFilter);
        }
        flagValues = flagValues.thenApply(TreeSuggester::withoutEmpty);

        CompletableFuture<List<Suggestion>> suggestions = suggestAfter(context, best, included);
        List<CompletableFuture<List<Suggestion>>> others = new ArrayList<>();
        for (Candidate<S> reading : readings.subList(1, readings.size())) {
            if (!isClosedForSuggestions(context, reading)) {
                others.add(suggestAfter(context, reading, included));
            }
        }
        others.add(flagValues);
        return suggestions.thenCombine(inOrder(others), TreeSuggester::withOthers).thenApply(prefixFilter);
    }

    /**
     * Completes one value of an input that has them by name, with what any of the pathways suggests that it fits.
     * Each provider gets a context with the line of its own pathway.
     */
    private CompletableFuture<List<Suggestion>> suggestByName(
            SuggestionContext<S> context,
            NamedArgumentInput input,
            Predicate<? super Argument<S>> included
    ) {
        List<NamedTreeParser.Completion<S>> asked = new ArrayList<>();
        List<CompletableFuture<List<Suggestion>>> answers = new ArrayList<>();
        for (NamedTreeParser.Completion<S> completion : namedParser.findCompletions(input)) {
            if (!isOpenToSource(context, completion) || asked.stream().anyMatch(completion::isSameQuestionAs)) {
                continue;
            }
            asked.add(completion);
            SuggestionContext<S> inLine = imperatConfig.getContextFactory().createSuggestionContext(
                    context.imperat(), context.source(), context.command(), context.getRootCommandLabelUsed(),
                    input.typedAfter(completion.typedBefore())
            );
            Argument<S> argument = completion.argument();
            if (argument.isFlag()) {
                answers.add(collectFlagValueSuggestions(inLine, argument.asFlagParameter()).thenApply(TreeSuggester::withoutEmpty));
            } else if (included.test(argument)) {
                answers.add(provideSuggestions(inLine, argument));
            }
        }
        return inOrder(answers).thenApply(TreeSuggester::withoutDuplicates);
    }

    private boolean isOpenToSource(SuggestionContext<S> context, NamedTreeParser.Completion<S> completion) {
        List<Command<S>> commands = completion.commands();
        if (commands.stream().skip(1).anyMatch(Command::isSecret)) {
            return false;
        }
        var checker = imperatConfig.getPermissionChecker();
        return (context.command().isIgnoringACPerms()
                        || commands.stream().allMatch(command -> checker.hasPermission(context.source(), command)))
                       && hasSuggestionPermission(context, completion.pathway())
                       && isSuggestionVisible(context, completion.argument(), completion.declaredBy())
                       && isOpenToSource(context, HandlerAccess.of(imperatConfig, List.of(completion.pathway())));
    }

    /** All answers behind each other, once the last one is there. It does not matter which one comes first. */
    private static CompletableFuture<List<Suggestion>> inOrder(List<CompletableFuture<List<Suggestion>>> answers) {
        return CompletableFuture.allOf(answers.toArray(CompletableFuture[]::new)).thenApply(ignored -> {
            List<Suggestion> suggestions = new ArrayList<>();
            answers.forEach(answer -> suggestions.addAll(answer.join()));
            return suggestions;
        });
    }

    /** Appends each of {@code others} once, unless its value is suggested already. That one may still get its tooltip. */
    private static List<Suggestion> withOthers(List<Suggestion> suggestions, List<Suggestion> others) {
        Map<String, Suggestion> additional = byValue(others);
        suggestions.replaceAll(suggestion -> {
            Suggestion same = additional.remove(suggestion.value());
            return same == null ? suggestion : firstWithTooltip(suggestion, same);
        });
        suggestions.addAll(additional.values());
        return suggestions;
    }

    /** A copy, because a provider may hand out a list that it goes on using. */
    private static List<Suggestion> withoutEmpty(List<Suggestion> provided) {
        List<Suggestion> suggestions = new ArrayList<>(provided.size());
        for (Suggestion suggestion : provided) {
            if (suggestion != null && !suggestion.value().isEmpty()) {
                suggestions.add(suggestion);
            }
        }
        return suggestions;
    }

    private static List<Suggestion> withoutDuplicates(List<Suggestion> suggestions) {
        return new ArrayList<>(byValue(suggestions).values());
    }

    /** One suggestion for each value, in the order in which the values first appear. */
    private static Map<String, Suggestion> byValue(List<Suggestion> suggestions) {
        Map<String, Suggestion> byValue = new LinkedHashMap<>();
        for (Suggestion suggestion : suggestions) {
            byValue.merge(suggestion.value(), suggestion, TreeSuggester::firstWithTooltip);
        }
        return byValue;
    }

    private static Suggestion firstWithTooltip(Suggestion first, Suggestion second) {
        return first.hasTooltip() ? first : second;
    }

    /**
     * The ways to read the typed tokens, best one first. There is more than one only if a flag value
     * can span different numbers of tokens: {@code -at 1 2 } may continue after the position
     * {@code 1 2}, or after the place {@code 1} followed by the argument {@code 2}. The token under
     * the cursor decides between them, so completion has to offer what any of them allows. Like the
     * parser, it does not leave a subcommand to read the line with another number of tokens.
     */
    private List<Candidate<S>> readTypedInput(SuggestionContext<S> context, RawInputStream<S> stream) {
        FlagValueSpans<S> spans = stream.flagValueSpans();
        Candidate<S> declared = findBestCandidate(context, stream);
        if (!spans.hasAlternatives()) {
            return declared == null ? List.of() : List.of(declared);
        }

        Map<Object, Candidate<S>> readings = new LinkedHashMap<>();
        if (declared != null && isCleanReading(declared, stream.size())) {
            readings.put(positionOf(declared), declared);
        }
        spans.tryAlternatives();
        do {
            Candidate<S> alternative = findBestCandidate(context, stream.copyAndSetAtIndex(-1));
            if (alternative != null && isCleanReading(alternative, stream.size())
                        && (declared == null || WalkScoring.commandLiterals(alternative) >= WalkScoring.commandLiterals(declared))) {
                readings.putIfAbsent(positionOf(alternative), alternative);
            }
        } while (spans.next());

        if (readings.isEmpty() && declared != null) {
            return List.of(declared);
        }
        return List.copyOf(readings.values());
    }

    private @Nullable Candidate<S> findBestCandidate(SuggestionContext<S> context, RawInputStream<S> stream) {
        int totalTokens = stream.size();
        List<Candidate<S>> candidates = new ArrayList<>();
        try {
            traverseForCompletion(context, root, stream, new ArrayList<>(), candidates);
        } catch (CommandException ignored) {
            return null;
        }
        Comparator<Candidate<S>> byScore = Comparator.comparingInt(c -> WalkScoring.scoreCandidate(c, totalTokens));
        candidates.removeIf(c -> WalkScoring.hasUnacceptable(c.chain()));
        Candidate<S> best = candidates.stream().max(byScore).orElse(null);
        if (best == null || isOpenToSource(context, best)) {
            return best;
        }
        // Another overload of the same subcommand may take this kind of source, and read the same tokens. Or they are a
        // subcommand, with an argument that is not valid yet, and not the text beside it that only others can write.
        List<String> subcommands = commandChainFromParsedPath(best.chain());
        return candidates.stream()
                       .filter(c -> isSameOrDeeper(c, best, subcommands) && isOpenToSource(context, c))
                       .max(byScore)
                       .orElse(best);
    }

    private boolean isSameOrDeeper(Candidate<S> candidate, Candidate<S> best, List<String> subcommandsOfBest) {
        List<String> subcommands = commandChainFromParsedPath(candidate.chain());
        int depth = subcommandsOfBest.size();
        return subcommands.size() == depth
                       ? candidate.consumedIndex() >= best.consumedIndex() && subcommands.equals(subcommandsOfBest)
                       : subcommands.size() > depth && subcommands.subList(0, depth).equals(subcommandsOfBest);
    }

    private boolean isCleanReading(Candidate<S> candidate, int totalTokens) {
        return candidate.consumedIndex() + 1 >= totalTokens
                       && candidate.chain().stream()
                                  .flatMap(node -> node.getParseResults().values().stream())
                                  .noneMatch(ParseResult::isFailureScore);
    }

    /** Readings that are equal here offer the same suggestions. */
    private Object positionOf(Candidate<S> candidate) {
        ParsedNode<S> current = currentNode(candidate);
        return List.of(current.getDelegate(), Set.copyOf(current.getParseResults().keySet()), resolveUsedFlags(candidate.chain()));
    }

    private ParsedNode<S> currentNode(Candidate<S> candidate) {
        return candidate.chain().getLast();
    }

    private boolean isClosedForSuggestions(SuggestionContext<S> context, Candidate<S> candidate) {
        return isInsideSecretPath(candidate.chain()) || !isPathPermitted(context, candidate.chain());
    }

    /** Whether the source may use the command, and each subcommand and argument typed so far. */
    private boolean isPathPermitted(SuggestionContext<S> context, List<ParsedNode<S>> chain) {
        var checker = imperatConfig.getPermissionChecker();
        return context.command().isIgnoringACPerms()
                       || chain.stream().allMatch(node -> checker.hasPermission(context.source(), node.getMainArgument()));
    }

    private CompletableFuture<List<Suggestion>> suggestAfter(
            SuggestionContext<S> context,
            Candidate<S> candidate,
            Predicate<? super Argument<S>> included
    ) {
        ParsedNode<S> currentParsed = currentNode(candidate);
        Node<S> currentNode = currentParsed.getDelegate();
        List<CompletableFuture<List<Suggestion>>> answers = new ArrayList<>();
        addArgumentSuggestions(context, currentParsed, currentNode, included, answers);
        List<String> flagNames = new ArrayList<>();
        addFlagNameSuggestions(
                context, currentNode, commandChainFromParsedPath(candidate.chain()), resolveUsedFlags(candidate.chain()), flagNames
        );
        answers.add(CompletableFuture.completedFuture(Suggestion.fromValues(flagNames)));
        return inOrder(answers);
    }

    /**
     * Completes a flag value whose typed tokens match nothing yet, e.g. {@code -at 1 2 } for a
     * position of three tokens on a command that otherwise only has subcommands. The tokens
     * before the flag tell which flags are known there.
     */
    private CompletableFuture<List<Suggestion>> suggestUnfinishedFlagValue(SuggestionContext<S> context, ArgumentInput typedInput) {
        for (int flagIndex = typedInput.size() - 1; flagIndex >= 0; flagIndex--) {
            if (!Patterns.isInputFlag(typedInput.get(flagIndex))) {
                continue;
            }
            ArgumentInput beforeFlag = ArgumentInput.empty();
            beforeFlag.addAll(typedInput.subList(0, flagIndex));
            RawInputStream<S> stream = RawInputStream.newStream(context, beforeFlag);
            List<Candidate<S>> readings = readTypedInput(context, stream);
            if (readings.isEmpty()) {
                continue;
            }
            Candidate<S> reading = readings.getFirst();
            Node<S> currentNode = currentNode(reading).getDelegate();
            FlagArgument<S> flag = resolveFlagInScopes(
                    context,
                    currentNode,
                    effectivePathways(currentNode, commandChainFromParsedPath(reading.chain())),
                    typedInput.get(flagIndex)
            );
            if (flag == null) {
                // Not a flag but a value that looks like one, e.g. the coordinate -5.
                continue;
            }
            List<String> typedValue = typedInput.subList(flagIndex + 1, typedInput.size());
            boolean insideValue = !flag.isSwitch()
                                          && !isClosedForSuggestions(context, reading)
                                          && stream.flagValueSpans().nextToken(flag, typedValue, currentNode) != NextToken.AFTER_VALUE;
            return insideValue ? collectFlagValueSuggestions(context, flag) : ProviderQuery.nothing();
        }
        return ProviderQuery.nothing();
    }

    /**
     * Returns inline-flag-value suggestions if {@code prefix} is a partial
     * inline assignment ({@code -name=} or {@code -name=partial}); otherwise
     * {@code null} so the normal completion flow runs. Each emitted entry is
     * the full token the client should commit (e.g. {@code -force=true}), so
     * Brigadier-flavoured clients render the replace-range over the entire
     * partial token.
     */
    private @Nullable CompletableFuture<List<Suggestion>> collectInlineFlagValueSuggestions(
            SuggestionContext<S> context,
            Node<S> currentNode,
            List<String> commandChain,
            String prefix,
            boolean applyValueFilter
    ) {
        if (prefix.indexOf('=') < 0 || !Patterns.isInputFlag(prefix)) {
            return null;
        }
        int eq = prefix.indexOf('=');
        String head = prefix.substring(0, eq);   // `-name` or `--name`
        String valuePartial = prefix.substring(eq + 1);

        FlagArgument<S> flag = resolveFlagInScopes(
                context, currentNode, effectivePathways(currentNode, commandChain), head
        );
        if (flag == null || flag.isSwitch()) {
            return ProviderQuery.nothing();
        }

        return collectFlagValueSuggestions(context, flag).thenApply(values -> {
            List<Suggestion> formatted = new ArrayList<>(values.size());
            String tokenHead = head + "=";
            for (Suggestion suggestion : withoutEmpty(values)) {
                String value = suggestion.value();
                if (!applyValueFilter
                            || valuePartial.isEmpty()
                            || value.regionMatches(true, 0, valuePartial, 0, valuePartial.length())) {
                    formatted.add(suggestion.withValue(tokenHead + value));
                }
            }
            return formatted;
        });
    }

    private boolean hasBlankGap(ArgumentInput fullInput, int completionIndex) {
        for (int i = 0; i < completionIndex && i < fullInput.size(); i++) {
            String token = fullInput.get(i);
            if (token != null && token.isBlank()) {
                return true;
            }
        }
        if (!fullInput.isEmpty() && completionIndex == 0) {
            String current = fullInput.get(0);
            return current != null && !current.isEmpty() && current.isBlank();
        }
        return false;
    }

    private String normalizePrefix(@Nullable String value) {
        return value == null || value.isBlank() ? "" : value;
    }

    private void traverseForCompletion(
            SuggestionContext<S> context,
            Node<S> node,
            RawInputStream<S> stream,
            List<ParsedNode<S>> path,
            List<Candidate<S>> candidates
    ) throws CommandException {
        int saved = stream.getRawIndex();

        List<String> commandChain = commandChainForNode(path, node);
        List<Argument<S>> optionals = List.copyOf(node.getOptionalArguments());
        ParsedNode<S> parsed = parseNodeForCompletion(node, optionals, stream, commandChain, false);
        if (parsed == null) {
            stream.setRawIndex(saved);
            return;
        }

        int afterOptionals = stream.getRawIndex();
        if (node.readsSubcommandAsOptional(parsed)) {
            // The same word runs the subcommand, unless the rest of the line does not fit there.
            stream.setRawIndex(saved);
            List<Candidate<S>> ofSubcommand = new ArrayList<>();
            ParsedNode<S> upToSubcommand = parseNodeForCompletion(node, optionals, stream, commandChain, true);
            if (upToSubcommand != null) {
                continueForCompletion(context, upToSubcommand, stream, path, ofSubcommand);
            }
            ofSubcommand.stream().filter(candidate -> candidate.consumedIndex() + 1 >= stream.size()).forEach(candidates::add);
            stream.setRawIndex(afterOptionals);
        }

        Argument<S> closed = findClosedOptional(context, parsed);
        if (closed != null) {
            // The same words may belong to an argument of another overload that the source can use.
            stream.setRawIndex(saved);
            List<Argument<S>> usable = optionals.subList(0, optionals.indexOf(closed));
            ParsedNode<S> withoutClosed = parseNodeForCompletion(node, usable, stream, commandChain, false);
            if (withoutClosed != null) {
                continueForCompletion(context, withoutClosed, stream, path, candidates);
            }
            stream.setRawIndex(afterOptionals);
        }
        continueForCompletion(context, parsed, stream, path, candidates);
        stream.setRawIndex(saved);
    }

    /** The first optional argument that {@code parsed} read a word for, although it is not open to the source. */
    private @Nullable Argument<S> findClosedOptional(SuggestionContext<S> context, ParsedNode<S> parsed) {
        Node<S> node = parsed.getDelegate();
        for (Argument<S> optional : node.getOptionalArguments()) {
            if (parsed.getParseResults().containsKey(optional.getName()) && !isOptionalOpenToSource(context, node, optional)) {
                return optional;
            }
        }
        return null;
    }

    private void continueForCompletion(
            SuggestionContext<S> context,
            ParsedNode<S> parsed,
            RawInputStream<S> stream,
            List<ParsedNode<S>> path,
            List<Candidate<S>> candidates
    ) throws CommandException {
        Node<S> node = parsed.getDelegate();
        path.add(parsed);
        int afterParse = stream.getRawIndex();

        if (node.isLeaf() || !stream.hasNext()) {
            candidates.add(Candidate.completion(new ArrayList<>(path), afterParse));
        }
        if (stream.hasNext()) {
            for (Node<S> child : node.getChildren()) {
                int childSaved = stream.getRawIndex();
                traverseForCompletion(context, child, stream, path, candidates);
                stream.setRawIndex(childSaved);
            }
        }

        path.remove(path.size() - 1);
    }

    /**
     * @param optionals      the optional arguments of {@code node} that may take a word
     * @param upToSubcommand whether none of them may take the name of a subcommand
     */
    private @Nullable ParsedNode<S> parseNodeForCompletion(
            Node<S> node,
            List<Argument<S>> optionals,
            RawInputStream<S> inputStream,
            List<String> commandChain,
            boolean upToSubcommand
    ) {
        Map<String, ParseResult<S>> parseResultMap = new HashMap<>();
        if (!node.isRoot()) {
            ParseResult<S> mainParse = parseArgument(node, node.getMainArgument(), inputStream);
            if (mainParse.isUnAcceptableScore()) {
                return null;
            }
            parseResultMap.put(node.getMainArgument().getName(), mainParse);
        }

        Iterator<Argument<S>> optionalsIterator = optionals.iterator();

        while (inputStream.hasNext()) {
            String peek = inputStream.next();
            Set<FlagArgument<S>> extracted = extractFlagsForNode(node, peek, commandChain);
            if (!extracted.isEmpty()) {
                // The typed part may be incomplete, so a flag among the values does not count as a missing value.
                List<String> valueTokens = studio.mevera.imperat.command.tree.FlagValueDrain.drain(
                        inputStream, extracted, node, token -> false);
                for (var extractedFlag : extracted) {
                    parseResultMap.put(
                            extractedFlag.getName(),
                            parseFlagArgument(extractedFlag, peek, valueTokens, inputStream)
                    );
                }
                continue;
            }
            inputStream.backward();

            if (!optionalsIterator.hasNext() || upToSubcommand && node.isSubcommandName(peek)) {
                break;
            }
            Argument<S> optional = optionalsIterator.next();
            ParseResult<S> optionalParseResult = parseArgument(node, optional, inputStream);
            parseResultMap.put(optional.getName(), optionalParseResult);
        }

        return ParsedNode.of(node, parseResultMap);
    }

    private Set<FlagArgument<S>> extractFlagsForNode(Node<S> node, String rawFlagInput, List<String> commandChain) {
        if (!Patterns.isInputFlag(rawFlagInput)) {
            return Collections.emptySet();
        }

        Set<FlagArgument<S>> extracted = new LinkedHashSet<>();
        boolean matched = false;

        for (CommandPathway<S> pathway : effectivePathways(node, commandChain)) {
            try {
                Set<FlagArgument<S>> pathwayExtracted = pathway.getFlagExtractor().extract(rawFlagInput);
                if (!pathwayExtracted.isEmpty()) {
                    matched = true;
                    extracted.addAll(pathwayExtracted);
                }
            } catch (CommandException ignored) {
                // Unknown for this pathway; try remaining pathway scopes.
            }
        }

        return matched ? extracted : Collections.emptySet();
    }

    private List<CommandPathway<S>> effectivePathways(Node<S> node, List<String> commandChain) {
        List<CommandPathway<S>> scopes = new ArrayList<>();
        addPathwayScope(scopes, node.getOriginalPathway());

        Argument<S> main = node.getMainArgument();
        if (main.isCommand()) {
            Command<S> commandScope = main.asCommand();
            for (CommandPathway<S> pathway : commandScope.getDedicatedPathways()) {
                addPathwayScope(scopes, pathway);
            }
            addPathwayScope(scopes, commandScope.getDefaultPathway());
        }
        for (CommandPathway<S> pathway : rootPathwaysForCommandScope(commandChain)) {
            addPathwayScope(scopes, pathway);
        }

        return scopes;
    }

    private void addPathwayScope(List<CommandPathway<S>> scopes, @Nullable CommandPathway<S> pathway) {
        if (pathway == null) {
            return;
        }
        for (CommandPathway<S> existing : scopes) {
            if (existing == pathway) {
                return;
            }
        }
        scopes.add(pathway);
    }

    private List<String> commandChainForNode(List<ParsedNode<S>> parsedPath, Node<S> node) {
        List<String> chain = commandChainFromParsedPath(parsedPath);
        if (!node.isRoot() && node.getMainArgument().isCommand()) {
            chain.add(node.getMainArgument().asCommand().getName());
        }
        return chain;
    }

    private List<String> commandChainFromParsedPath(List<ParsedNode<S>> parsedPath) {
        List<String> chain = new ArrayList<>();
        for (ParsedNode<S> parsedNode : parsedPath) {
            if (parsedNode.isRoot()) {
                continue;
            }
            Argument<S> main = parsedNode.getMainArgument();
            if (main.isCommand()) {
                chain.add(main.asCommand().getName());
            }
        }
        return chain;
    }

    private List<CommandPathway<S>> rootPathwaysForCommandScope(List<String> commandChain) {
        List<CommandPathway<S>> rootPathways = new ArrayList<>();
        Command<S> rootCommand = root.getMainArgument().asCommand();
        for (CommandPathway<S> pathway : rootCommand.getDedicatedPathways()) {
            addPathwayScope(rootPathways, pathway);
        }
        addPathwayScope(rootPathways, rootCommand.getDefaultPathway());

        List<CommandPathway<S>> scoped = new ArrayList<>();
        for (CommandPathway<S> pathway : rootPathways) {
            if (isExactCommandScope(pathway, commandChain)) {
                addPathwayScope(scoped, pathway);
            }
        }
        return scoped;
    }

    private boolean isExactCommandScope(CommandPathway<S> pathway, List<String> commandChain) {
        int commandPrefixLength = leadingCommandPrefixLength(pathway);
        if (commandPrefixLength != commandChain.size()) {
            return false;
        }

        List<Argument<S>> arguments = pathway.getArguments();
        for (int i = 0; i < commandChain.size(); i++) {
            Argument<S> argument = arguments.get(i);
            if (!argument.isCommand() || !argument.asCommand().hasName(commandChain.get(i))) {
                return false;
            }
        }
        return true;
    }

    private int leadingCommandPrefixLength(CommandPathway<S> pathway) {
        int count = 0;
        for (Argument<S> argument : pathway.getArguments()) {
            if (!argument.isCommand()) {
                break;
            }
            count++;
        }
        return count;
    }

    private ParseResult<S> parseFlagArgument(
            FlagArgument<S> flag,
            String rawFlagInput,
            @NotNull List<String> valueTokens,
            RawInputStream<S> inputStream
    ) {
        if (flag.isSwitch()) {
            return ParseResult.of(flag, rawFlagInput, true, null);
        }

        String joined = studio.mevera.imperat.command.tree.FlagValueDrain.join(valueTokens);
        if (valueTokens.isEmpty()) {
            return ParseResult.failedParse(flag, joined, null);
        }

        var inputType = flag.flagData().inputType();
        if (inputType == null) {
            return ParseResult.failedParse(flag, joined, new IllegalStateException("Missing input type for value flag"));
        }
        try {
            var parsed = inputStream.flagValueSpans().parse(
                    inputType,
                    flag,
                    studio.mevera.imperat.command.tree.FlagValueDrain.cursor(inputStream.getContext(), valueTokens)
            );
            return ParseResult.of(flag, joined, parsed.value(), null);
        } catch (Throwable error) {
            return ParseResult.of(flag, joined, null, error);
        }
    }

    /**
     * Tab-completion variant: collect tokens up to the budget, hand the type a
     * Cursor over them, advance the stream by the type's actual consumption.
     * Mirrors the execution path's protocol in {@link Node} but keeps the
     * completion walk's relaxed "blank input → failure result rather than
     * throw" handling intact.
     */
    private ParseResult<S> parseArgument(Node<S> node, Argument<S> argument, RawInputStream<S> inputStream) {
        int beforeIndex = inputStream.getRawIndex();
        List<String> tokens = collectTokensForCompletion(argument, inputStream);

        if (tokens.isEmpty()) {
            inputStream.setRawIndex(beforeIndex);
            if (argument.isCommand()) {
                return ParseResult.unacceptableParse(argument, "", new IndexOutOfBoundsException());
            }
            return ParseResult.failedParse(argument, "", null);
        }

        Cursor<S> rootCursor = Cursor.of(inputStream.getContext(), tokens);
        Cursor<S> probe = rootCursor.snapshot();

        try {
            inputStream.flagValueSpans().rejectSubcommandName(inputStream, beforeIndex + 1, node, argument);
            var parsed = inputStream.flagValueSpans().parse(argument.type(), argument, probe);
            rootCursor.commitFrom(probe);
            int consumedTokenCount = probe.position();
            if (!isGreedyArgument(argument)) {
                inputStream.setRawIndex(beforeIndex + consumedTokenCount);
            }
            String consumedInput = rootCursor.slice(0, consumedTokenCount);
            return ParseResult.of(argument, consumedInput, parsed.value(), null);
        } catch (Throwable error) {
            inputStream.setRawIndex(beforeIndex);
            String attemptedInput = rootCursor.slice(0, tokens.size());
            if (argument.isCommand()) {
                return ParseResult.unacceptableParse(argument, attemptedInput, error);
            }
            return ParseResult.of(argument, attemptedInput, null, error);
        }
    }

    /**
     * Tab-completion budget collection. The completion walk doesn't apply
     * greedy-flag-aware extraction (that's an execution-only concern handled
     * in {@code Node#collectGreedyTokens}); here we treat greedy as "consume
     * up to limit" without flag awareness.
     */
    private List<String> collectTokensForCompletion(Argument<S> argument, RawInputStream<S> inputStream) {
        if (isGreedyArgument(argument)) {
            int limit = argument.greedyLimit();
            List<String> collected = new ArrayList<>();
            while (inputStream.hasNext()) {
                if (limit > 0 && collected.size() >= limit) {
                    break;
                }
                collected.add(inputStream.next());
            }
            return collected;
        }
        int toConsume = argument.type().getNumberOfParametersToConsume(argument);
        if (toConsume <= 0) {
            return List.of();
        }
        List<String> collected = new ArrayList<>(toConsume);
        while (inputStream.hasNext() && collected.size() < toConsume) {
            collected.add(inputStream.next());
        }
        return collected;
    }

    private boolean isInsideSecretPath(List<ParsedNode<S>> chain) {
        for (ParsedNode<S> parsedNode : chain) {
            if (parsedNode.isRoot()) {
                continue;
            }
            Argument<S> main = parsedNode.getMainArgument();
            if (main.isCommand() && main.asCommand().isSecret()) {
                return true;
            }
        }
        return false;
    }

    private boolean hasSuggestionPermission(SuggestionContext<S> context, CommandPathway<S> pathway) {
        if (context.command().isIgnoringACPerms()) {
            return true;
        }
        return imperatConfig.getPermissionChecker().hasPermission(context.source(), pathway);
    }

    private boolean isSuggestionVisible(
            SuggestionContext<S> context,
            Argument<S> argument,
            @Nullable CommandPathway<S> pathway
    ) {
        if (argument.isCommand() && argument.asCommand().isSecret()) {
            return false;
        }

        if (context.command().isIgnoringACPerms()) {
            return true;
        }

        var checker = imperatConfig.getPermissionChecker();
        if (pathway != null && !checker.hasPermission(context.source(), pathway)) {
            return false;
        }
        return checker.hasPermission(context.source(), argument);
    }

    private void addArgumentSuggestions(
            SuggestionContext<S> context,
            ParsedNode<S> currentParsed,
            Node<S> currentNode,
            Predicate<? super Argument<S>> included,
            List<CompletableFuture<List<Suggestion>>> target
    ) {
        Argument<S> currentMain = currentNode.getMainArgument();
        if (isGreedyArgument(currentMain)) {
            if (isOpenToSource(context, currentNode)) {
                addArgumentProviderSuggestions(context, currentMain, included, target, true);
            }
            return;
        }

        Map<String, ParseResult<S>> parseResults = currentParsed.getParseResults();
        Set<String> consumedNames = parseResults.keySet();

        List<Argument<S>> unresolvedOptionals = new ArrayList<>();
        for (Argument<S> optional : currentNode.getOptionalArguments()) {
            if (!consumedNames.contains(optional.getName())) {
                unresolvedOptionals.add(optional);
            }
        }

        boolean overlapEnabled = imperatConfig.isOptionalParameterSuggestionOverlappingEnabled();

        if (!unresolvedOptionals.isEmpty()) {
            if (overlapEnabled) {
                for (Argument<S> optional : unresolvedOptionals) {
                    addOptionalSuggestions(context, optional, currentNode, included, target);
                }
            } else {
                addOptionalSuggestions(context, unresolvedOptionals.getFirst(), currentNode, included, target);
            }
            addChildrenSuggestions(context, currentNode, included, target);
            return;
        }

        if (currentNode.getOptionalArguments().isEmpty()) {
            addChildrenSuggestions(context, currentNode, included, target);
        }
    }

    private void addOptionalSuggestions(
            SuggestionContext<S> context,
            Argument<S> optional,
            Node<S> node,
            Predicate<? super Argument<S>> included,
            List<CompletableFuture<List<Suggestion>>> target
    ) {
        if (isOptionalOpenToSource(context, node, optional)) {
            addArgumentProviderSuggestions(context, optional, included, target, false);
        }
    }

    private void addChildrenSuggestions(
            SuggestionContext<S> context,
            Node<S> currentNode,
            Predicate<? super Argument<S>> included,
            List<CompletableFuture<List<Suggestion>>> target
    ) {
        List<CompletableFuture<List<Suggestion>>> answers = new ArrayList<>();
        for (Node<S> child : currentNode.getChildren()) {
            if (included.test(child.getMainArgument()) && isChildSuggestionVisible(context, child)) {
                answers.add(provideSuggestions(context, child.getMainArgument()));
            }
        }
        target.add(inOrder(answers).thenApply(TreeSuggester::withoutDuplicates));
    }

    /** Whether the source may use a handler at or below {@code node}, which also has to take this kind of source. */
    private boolean isOpenToSource(SuggestionContext<S> context, Node<S> node) {
        return isOpenToSource(context, HandlerAccess.of(imperatConfig, node));
    }

    private boolean isOpenToSource(SuggestionContext<S> context, HandlerAccess<S> handlers) {
        Predicate<CommandPathway<S>> permitted = pathway -> hasSuggestionPermission(context, pathway);
        return handlers.isOpenTo(context.source(), permitted) && (handlers.isEmpty() || handlers.anyPathway(permitted));
    }

    private boolean isOpenToSource(SuggestionContext<S> context, Candidate<S> candidate) {
        ParsedNode<S> current = currentNode(candidate);
        return isOpenToSource(context, current.getDelegate()) && findClosedOptional(context, current) == null;
    }

    private boolean isOptionalOpenToSource(SuggestionContext<S> context, Node<S> node, Argument<S> optional) {
        return isOpenToSource(context, HandlerAccess.ofOptional(imperatConfig, node, optional));
    }

    private boolean isFlagOpenToSource(
            SuggestionContext<S> context, Node<S> node, CommandPathway<S> pathway, FlagArgument<S> flag
    ) {
        return isOpenToSource(context, HandlerAccess.ofFlag(imperatConfig, node, flag.getName(), List.of(pathway)));
    }

    private boolean isChildSuggestionVisible(SuggestionContext<S> context, Node<S> child) {
        return isChildSuggestionPermitted(context, child) && isOpenToSource(context, child);
    }

    private boolean isChildSuggestionPermitted(SuggestionContext<S> context, Node<S> child) {
        Argument<S> main = child.getMainArgument();
        if (!main.isCommand()) {
            return isSuggestionVisible(context, main, null);
        }

        if (main.asCommand().isSecret()) {
            return false;
        }

        if (context.command().isIgnoringACPerms()) {
            return true;
        }

        var checker = imperatConfig.getPermissionChecker();
        if (!checker.hasPermission(context.source(), main)) {
            return false;
        }

        return hasVisibleExecutablePathway(context, child);
    }

    private boolean hasVisibleExecutablePathway(SuggestionContext<S> context, Node<S> node) {
        var checker = imperatConfig.getPermissionChecker();
        boolean hasExecutableTerminal = false;
        for (CommandPathway<S> pathway : node.getTerminalPathways()) {
            if (!pathway.isExecutable()) {
                continue;
            }
            hasExecutableTerminal = true;
            if (checker.hasPermission(context.source(), pathway)) {
                return true;
            }
        }

        if (hasExecutableTerminal) {
            return false;
        }

        for (Node<S> child : node.getChildren()) {
            if (hasVisibleExecutablePathway(context, child)) {
                return true;
            }
        }

        return false;
    }

    private void addArgumentProviderSuggestions(
            SuggestionContext<S> context,
            Argument<S> argument,
            Predicate<? super Argument<S>> included,
            List<CompletableFuture<List<Suggestion>>> target,
            boolean deduplicate
    ) {
        if (!included.test(argument) || !isSuggestionVisible(context, argument, null)) {
            return;
        }

        CompletableFuture<List<Suggestion>> answer = provideSuggestions(context, argument);
        target.add(deduplicate ? answer.thenApply(TreeSuggester::withoutDuplicates) : answer);
    }

    private CompletableFuture<List<Suggestion>> provideSuggestions(SuggestionContext<S> context, Argument<S> argument) {
        SuggestionProvider<S> provider = argument.getSuggestionResolver();
        if (provider == null) {
            provider = argument.type().getSuggestionProvider();
        }
        if (provider == null) {
            provider = imperatConfig.getDefaultSuggestionResolver();
        }
        return ProviderQuery.ask(provider, context, argument).thenApply(TreeSuggester::withoutEmpty);
    }

    private void addFlagNameSuggestions(
            SuggestionContext<S> context,
            Node<S> currentNode,
            List<String> commandChain,
            Set<String> usedFlags,
            List<String> target
    ) {
        Set<String> seen = new LinkedHashSet<>();
        for (CommandPathway<S> pathway : effectivePathways(currentNode, commandChain)) {
            if (!hasSuggestionPermission(context, pathway)) {
                continue;
            }

            for (FlagArgument<S> flag : pathway.getFlagExtractor().getRegisteredFlags()) {
                if (usedFlags.contains(flag.getName().toLowerCase(Locale.ROOT))) {
                    continue;
                }
                if (!isSuggestionVisible(context, flag, pathway) || !isFlagOpenToSource(context, currentNode, pathway, flag)) {
                    continue;
                }

                String main = "-" + flag.getName();
                if (seen.add(main)) {
                    target.add(main);
                }
                for (String alias : flag.flagData().aliases()) {
                    String formattedAlias = "-" + alias;
                    if (seen.add(formattedAlias)) {
                        target.add(formattedAlias);
                    }
                }
            }
        }
    }

    private Set<String> resolveUsedFlags(List<ParsedNode<S>> chain) {
        Set<String> used = new LinkedHashSet<>();
        for (ParsedNode<S> parsedNode : chain) {
            for (ParseResult<S> parseResult : parsedNode.getParseResults().values()) {
                Argument<S> argument = parseResult.getArgument();
                if (argument.isFlag()) {
                    used.add(argument.getName().toLowerCase(Locale.ROOT));
                }
            }
        }
        return used;
    }

    /**
     * The flag whose value may contain the token under the cursor.
     *
     * @param canEnd whether that value may also have ended before the cursor
     */
    private record FlagValueTarget<S extends CommandSource>(FlagArgument<S> flag, boolean canEnd) {

    }

    /**
     * Finds the flag whose value-position the cursor is currently sitting in
     * (so its value-suggestion provider can fire). Walks BACKWARDS from the
     * current completion index to the most recent flag form, checking that
     * the tokens between them leave room for one more in the flag's value.
     * This generalises the legacy "previous token must be a flag"
     * check so that multi-token value flags (e.g. a 3-token coordinate
     * triple bound to {@code -coords}) light up at every value position
     * within the span, not just the first.
     */
    private @Nullable FlagValueTarget<S> findFlagValueTarget(
            SuggestionContext<S> context,
            List<ParsedNode<S>> chain,
            FlagValueSpans<S> spans
    ) {
        int completionIndex = context.getArgToComplete().index();
        if (completionIndex <= 0 || completionIndex >= context.arguments().size()) {
            return null;
        }

        Node<S> currentNode = chain.get(chain.size() - 1).getDelegate();
        List<String> commandChain = commandChainFromParsedPath(chain);
        List<CommandPathway<S>> pathways = effectivePathways(currentNode, commandChain);

        for (int candidateIndex = completionIndex - 1; candidateIndex >= 0; candidateIndex--) {
            String token = context.arguments().getOr(candidateIndex, null);
            if (token == null || !Patterns.isInputFlag(token)) {
                continue;
            }
            FlagArgument<S> flag = resolveFlagInScopes(context, currentNode, pathways, token);
            if (flag == null && extractFlagsForNode(currentNode, token, commandChain).isEmpty()) {
                // Not a flag but a value that looks like one, e.g. the coordinate -5.
                continue;
            }
            if (flag == null || flag.isSwitch()) {
                return null;
            }
            List<String> typedValue = context.arguments().subList(candidateIndex + 1, completionIndex);
            Node<S> reader = findReader(chain, flag);
            if (reader == null) {
                // The token was read as a value, so only the one right after it can still belong to the flag.
                boolean incomplete = typedValue.size() < FlagValueDrain.requiredTokenCount(List.of(flag));
                return incomplete ? new FlagValueTarget<>(flag, false) : null;
            }
            return switch (spans.nextToken(flag, typedValue, reader)) {
                case IN_VALUE -> new FlagValueTarget<>(flag, false);
                case IN_OR_AFTER_VALUE -> new FlagValueTarget<>(flag, true);
                // Found a flag, but completion has moved past its value span.
                case AFTER_VALUE -> null;
            };
        }
        return null;
    }

    /** The node of {@code chain} that read {@code flag}. */
    private @Nullable Node<S> findReader(List<ParsedNode<S>> chain, FlagArgument<S> flag) {
        for (int index = chain.size() - 1; index >= 0; index--) {
            ParseResult<S> result = chain.get(index).getParseResults().get(flag.getName());
            if (result != null && result.getArgument().isFlag()) {
                return chain.get(index).getDelegate();
            }
        }
        return null;
    }

    /**
     * The flag that {@code flagInput} stands for at {@code node}: that of a handler for the source, or else one that only
     * matters to a subcommand, see {@link HandlerAccess#ofFlag}.
     */
    private @Nullable FlagArgument<S> resolveFlagInScopes(
            SuggestionContext<S> context,
            Node<S> node,
            List<CommandPathway<S>> pathways,
            String flagInput
    ) {
        FlagArgument<S> ofSubcommand = null;
        for (CommandPathway<S> pathway : pathways) {
            if (!hasSuggestionPermission(context, pathway)) {
                continue;
            }
            for (FlagArgument<S> flag : pathway.getFlagExtractor().getRegisteredFlags()) {
                if (!flag.flagData().acceptsInput(flagInput)) {
                    continue;
                }
                if (isOpenToSource(context, HandlerAccess.of(imperatConfig, List.of(pathway)))) {
                    return flag;
                }
                if (ofSubcommand == null && isFlagOpenToSource(context, node, pathway, flag)) {
                    ofSubcommand = flag;
                }
            }
        }
        return ofSubcommand;
    }

    private CompletableFuture<List<Suggestion>> collectFlagValueSuggestions(
            SuggestionContext<S> context,
            FlagArgument<S> flag
    ) {
        // Gate before any provider runs: a provider may expose data or be expensive.
        if (!isSuggestionVisible(context, flag, null)) {
            return ProviderQuery.nothing();
        }
        SuggestionProvider<S> provider = flag.inputSuggestionResolver();
        if (provider == null) {
            var inputType = flag.flagData().inputType();
            provider = inputType == null ? null : inputType.getSuggestionProvider();
        }
        return ProviderQuery.ask(provider, context, flag)
                       .thenApply(suggestions -> suggestions.stream().filter(Objects::nonNull).toList());
    }

    private List<Suggestion> filterByPrefix(List<Suggestion> suggestions, String prefix) {
        if (prefix.isEmpty()) {
            return suggestions;
        }
        List<Suggestion> filtered = new ArrayList<>();
        for (Suggestion suggestion : suggestions) {
            if (suggestion == null || suggestion.value().isEmpty()) {
                continue;
            }
            if (startsWithIgnoreCase(suggestion.value(), prefix)) {
                filtered.add(suggestion);
            }
        }
        return filtered;
    }

    private boolean startsWithIgnoreCase(String value, String prefix) {
        return value.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    private boolean isGreedyArgument(Argument<S> argument) {
        return argument.isGreedy() || argument.type().isGreedy(argument);
    }
}
