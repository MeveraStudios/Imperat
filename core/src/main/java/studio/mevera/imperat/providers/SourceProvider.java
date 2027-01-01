package studio.mevera.imperat.providers;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.CommandException;

import java.util.function.Predicate;

/**
 * Resolves a derived view of the canonical command source.
 *
 * <p>Used to customize how a method-parameter type is materialized from the
 * live {@code S} source instance during {@code @Execute} dispatch. Plugin
 * authors register a provider per derived type via
 * {@code ConfigBuilder.sourceProvider(Class, SourceProvider)}.</p>
 *
 * <p>Resolution precedence inside
 * {@code ExecutionContextImpl.provideSource(Type)}:</p>
 * <ol>
 *     <li>{@code clazz.isInstance(source)} — return the source itself
 *         (covers {@code S} and any of its supertypes up to
 *         {@code CommandSource})</li>
 *     <li>Registered {@code SourceProvider} — explicit user override</li>
 *     <li>{@code source.origin()} instance check — default platform-derived
 *         path (e.g. {@code Player}, {@code CommandSender})</li>
 *     <li>{@code ContextArgumentProvider} fallback — domain types</li>
 * </ol>
 *
 * <p>If a {@code SourceProvider} is registered and returns {@code null},
 * resolution falls through to the origin path.</p>
 *
 * @param <S> the canonical source type configured on the {@code Imperat}
 *            instance
 * @param <R> the derived view type this provider produces
 */
@FunctionalInterface
public interface SourceProvider<S extends CommandSource, R> {

    /**
     * Produces the derived view from the canonical source.
     *
     * @param source the live source instance for the current dispatch
     * @return the derived view, or {@code null} to fall through to the
     *         origin-based default path
     * @throws CommandException if resolution fails
     */
    @Nullable
    R provide(@NotNull S source) throws CommandException;

    /**
     * Whether {@link #provide} may succeed for {@code source}. A command is hidden from those who cannot use any of its
     * handlers, both in tab completion and in the command tree of the client. Executing it still asks
     * {@link #provide}, which tells the source what is wrong. That happens at once, without the question of
     * {@link studio.mevera.imperat.annotations.types.Confirm @Confirm}.
     *
     * <p>Answer {@code false} only if {@link #provide} is certain to throw for this source, now and later: nothing asks
     * again when something changes. This is asked often, for every player who joins and on any thread, so it has to be
     * quick and must not have side effects. The default is {@code true}, which never hides anything.</p>
     *
     * @param source the source that may get to see a command
     * @return false if this provider never has anything for the source
     * @see #onlyFor(Predicate, SourceProvider)
     * @since 4.5.0
     */
    default boolean canProvide(@NotNull S source) {
        return true;
    }

    /**
     * Creates a provider that only some sources can use, such as players, so that the others are not offered commands
     * for which they need it:
     * <pre>{@code
     * .sourceProvider(Account.class, SourceProvider.onlyFor(source -> !source.isConsole(), source -> {
     *     if (source.isConsole()) {
     *         throw new CommandException("Only players have an account");
     *     }
     *     return accounts.of(source.uuid());
     * }))
     * }</pre>
     *
     * @param sources  which sources can use it, see {@link #canProvide}. This does not refuse the others:
     *                 {@code provider} is asked for them too, and has to throw
     * @param provider produces the derived view
     * @param <S>      the canonical source type
     * @param <R>      the derived view type
     * @return a provider that answers like the given one
     * @since 4.5.0
     */
    static <S extends CommandSource, R> @NotNull SourceProvider<S, R> onlyFor(
            @NotNull Predicate<? super S> sources,
            @NotNull SourceProvider<S, R> provider
    ) {
        return new SourceProvider<>() {
            @Override
            public @Nullable R provide(@NotNull S source) throws CommandException {
                return provider.provide(source);
            }

            @Override
            public boolean canProvide(@NotNull S source) {
                return sources.test(source);
            }
        };
    }
}
