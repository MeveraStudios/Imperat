package studio.mevera.imperat.command.tree;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.suggestions.Suggestion;
import studio.mevera.imperat.command.tree.help.HelpEntry;
import studio.mevera.imperat.command.tree.help.HelpQuery;
import studio.mevera.imperat.command.tree.help.HelpResult;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.SuggestionContext;
import studio.mevera.imperat.exception.CommandException;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/**
 * Represents a tree structure for commands, providing methods for parsing, matching,
 * and tab-completion functionality within a command framework.
 *
 * @param <S> the type of source that commands and nodes operate on, must extend {@link CommandSource}
 */
public interface CommandTree<S extends CommandSource> {

    static <S extends CommandSource> CommandTree<S> create(ImperatConfig<S> imperatConfig, Command<S> command) {
        return new SuperCommandTree<>(imperatConfig, command);
    }


    /**
     * Gets the root node of this command tree.
     *
     * @return the root command node, never null
     */
    @NotNull Node<S> rootNode();

    /**
     * The number of nodes cached in this {@link CommandTree}.
     * @return the number of nodes representing the size
     * of this N-ary tree
     */
    int size();

    /**
     * Parses the given command usage and updates the command tree accordingly.
     *
     * @param usage the command usage to parse, must not be null
     */
    void parseUsage(@NotNull CommandPathway<S> usage);

    void parseSubTree(@NotNull CommandTree<S> subTree, String attachmentNode);

    default void parseSubCommand(@NotNull Command<S> subCommand, String attachmentNode) {
        parseSubTree(subCommand.tree(), attachmentNode);
    }

    /**
     * Directly traverses the tree and executes the matching pathway in one step.
     * This combines the old contextMatch + executeUsage into a single unified operation.
     *
     * @param context the context to execute against
     * @param input   the argument input to traverse the tree with
     * @return the result of the tree execution containing status and resolved context
     * @throws CommandException if an error occurs during argument resolution or execution
     */
    @NotNull CommandTreeMatch<S> execute(ExecutionContext<S> context, @NotNull ArgumentInput input) throws CommandException;

    /**
     * Generates tab-completion suggestions based on the current command context, and waits for providers that
     * answer asynchronously. Use {@link #tabCompleteAsync} on a thread that must not be blocked, or that one of
     * the providers may need to answer.
     *
     * @param context the suggestion context
     * @return a list of tab-completion suggestions, never null
     */
    @NotNull List<String> tabComplete(
            @NotNull SuggestionContext<S> context
    );

    /**
     * Generates the same suggestions as {@link #tabComplete} without waiting for providers that override
     * {@link studio.mevera.imperat.providers.SuggestionProvider#provideAsynchronously}. Everything else happens on
     * the calling thread, before this method returns.
     *
     * @param context the suggestion context
     * @return the tab-completion suggestions, never null. Fails if one of the asynchronous providers does; what a
     *         synchronous one throws is thrown by this method.
     * @since 4.5.0
     */
    default @NotNull CompletableFuture<List<String>> tabCompleteAsync(
            @NotNull SuggestionContext<S> context
    ) {
        return CompletableFuture.completedFuture(tabComplete(context));
    }

    /**
     * Generates the suggestions of {@link #tabCompleteAsync(SuggestionContext)} without those of some arguments, for
     * a caller that completes these itself. The providers of the arguments that are left out are not asked, so none of
     * them can delay the others or make them fail.
     *
     * <p>A tree that does not implement this method generates all suggestions.</p>
     *
     * @param context  the suggestion context
     * @param included tells which arguments and subcommands to suggest. It is not asked about flags, whose names and
     *                 values are always suggested.
     * @return the tab-completion suggestions, which fail like those of {@link #tabCompleteAsync(SuggestionContext)}
     * @since 4.5.0
     */
    default @NotNull CompletableFuture<List<String>> tabCompleteAsync(
            @NotNull SuggestionContext<S> context,
            @NotNull Predicate<? super Argument<S>> included
    ) {
        return tabCompleteAsync(context);
    }

    /**
     * Generates the suggestions of {@link #tabCompleteAsync(SuggestionContext, Predicate)} with their tooltips.
     *
     * <p>A tree that does not implement this method generates them without tooltips.</p>
     *
     * @param context  the suggestion context
     * @param included tells which arguments and subcommands to suggest, besides the flags
     * @return the tab-completion suggestions, which fail like those of {@link #tabCompleteAsync(SuggestionContext)}
     * @since 4.5.0
     */
    default @NotNull CompletableFuture<List<Suggestion>> tabCompleteWithTooltips(
            @NotNull SuggestionContext<S> context,
            @NotNull Predicate<? super Argument<S>> included
    ) {
        return tabCompleteAsync(context, included).thenApply(Suggestion::fromValues);
    }

    /**
     * Returns the full list of tab-completion candidates without applying any prefix filter.
     * Intended for use by custom {@link studio.mevera.imperat.command.suggestions.AutoCompleter}
     * implementations that apply their own filtering strategy (e.g. fuzzy matching).
     *
     * @param context the suggestion context
     * @return the unfiltered list of candidates, never null
     */
    @NotNull List<String> tabCompleteRaw(
            @NotNull SuggestionContext<S> context
    );

    /**
     * Returns the same candidates as {@link #tabCompleteRaw} without waiting for asynchronous providers, like
     * {@link #tabCompleteAsync}. An {@link studio.mevera.imperat.command.suggestions.AutoCompleter} should prefer it.
     *
     * @param context the suggestion context
     * @return the unfiltered list of candidates, never null
     * @since 4.5.0
     */
    default @NotNull CompletableFuture<List<String>> tabCompleteRawAsync(
            @NotNull SuggestionContext<S> context
    ) {
        return CompletableFuture.completedFuture(tabCompleteRaw(context));
    }

    /**
     * Returns the candidates of {@link #tabCompleteRawAsync} with their tooltips, for an
     * {@link studio.mevera.imperat.command.suggestions.AutoCompleter} that shows them.
     *
     * <p>A tree that does not implement this method returns them without tooltips.</p>
     *
     * @param context the suggestion context
     * @return the unfiltered list of candidates, never null
     * @since 4.5.0
     */
    default @NotNull CompletableFuture<List<Suggestion>> tabCompleteRawWithTooltips(
            @NotNull SuggestionContext<S> context
    ) {
        return tabCompleteRawAsync(context).thenApply(Suggestion::fromValues);
    }

    /**
     * Queries the help system to retrieve a set of help entries that match the specified criteria.
     *
     * <p>This method searches through available help entries and returns those that satisfy
     * the conditions defined in the provided {@link HelpQuery}. The query can include filters
     * such as search terms, categories, permissions, or other criteria depending on the
     * implementation.</p>
     *
     * @param query the help query containing search criteria and filters; must not be null
     * @return a set of {@link HelpEntry} objects that match the query criteria;
     * returns an empty set if no matches are found; never returns null
     * @see HelpQuery
     * @see HelpEntry
     * @since 2.0.0
     */
    HelpResult<S> queryHelp(
            @NotNull HelpQuery<S> query
    );

    @NotNull CommandPathway<S> getClosestPathwayToContext(CommandContext<S> context, CommandTreeMatch<S> treeMatch);
}
