package studio.mevera.imperat.command.tree;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.annotations.base.MethodCommandExecutor;
import studio.mevera.imperat.annotations.base.element.ParameterElement;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.providers.SourceProvider;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Tells which senders can use some place of a command, going by the first parameter of the handlers behind it: a
 * {@code Player} there shuts out the console. Whatever offers commands to a sender shares this, so that all of it
 * hides the same ones.
 *
 * <p>A sender is only shut out if it is certain that {@link ExecutionContext#provideSource(Type)} fails for it. That is
 * so if the {@link SourceProvider} of the type {@linkplain SourceProvider#canProvide says so}, or if nothing provides the
 * type and the sender is not of it. Handlers that are not a method take everyone.</p>
 *
 * <p>An instance keeps what does not depend on the sender. It does not follow later changes of the command.</p>
 *
 * @param <S> the command-source type
 * @since 4.5.0
 */
@ApiStatus.Internal
public final class HandlerAccess<S extends CommandSource> {

    private final ImperatConfig<S> config;
    private final List<CommandPathway<S>> handlers;
    /** The source types that not everyone has. Most commands have none of them. */
    private final Set<Type> selectiveTypes = new LinkedHashSet<>();

    private HandlerAccess(ImperatConfig<S> config, List<CommandPathway<S>> handlers) {
        this.config = config;
        this.handlers = handlers;
        for (CommandPathway<S> handler : handlers) {
            Type type = selectiveTypeOf(handler, config);
            if (type != null) {
                selectiveTypes.add(type);
            }
        }
    }

    /**
     * For the handlers of the given pathways.
     */
    public static <S extends CommandSource> @NotNull HandlerAccess<S> of(
            @NotNull ImperatConfig<S> config,
            @NotNull Collection<CommandPathway<S>> pathways
    ) {
        return new HandlerAccess<>(config, pathways.stream().filter(CommandPathway::isExecutable).toList());
    }

    /**
     * For all handlers at or below {@code node}.
     *
     * @param optional an optional argument of {@code node}, to leave out the handlers that end before it. Another
     *                 handler may read the same word as an optional argument of its own, so the name does not decide.
     */
    public static <S extends CommandSource> @NotNull HandlerAccess<S> of(
            @NotNull ImperatConfig<S> config,
            @NotNull Node<S> node,
            @Nullable Argument<S> optional
    ) {
        int position = optional == null ? -1 : List.copyOf(node.getOptionalArguments()).indexOf(optional);
        List<CommandPathway<S>> pathways = new ArrayList<>();
        for (CommandPathway<S> pathway : node.getTerminalPathways()) {
            List<Argument<S>> optionals = pathway.getTailOptionalArguments();
            if (optional == null || optionals.size() > position || optionals.contains(optional)) {
                pathways.add(pathway);
            }
        }
        node.getChildren().forEach(child -> addPathways(child, pathways));
        return of(config, pathways);
    }

    private static <S extends CommandSource> void addPathways(Node<S> node, List<CommandPathway<S>> pathways) {
        pathways.addAll(node.getTerminalPathways());
        node.getChildren().forEach(child -> addPathways(child, pathways));
    }

    /**
     * Whether it is certain that every sender who can use one of the handlers of this can use one of {@code other}, and
     * the other way round: they all take the same source, or are the same.
     */
    public boolean hasSameSendersAs(@NotNull HandlerAccess<S> other) {
        long sources = Stream.concat(handlers.stream(), other.handlers.stream())
                               .map(handler -> Optional.ofNullable(selectiveTypeOf(handler, config)))
                               .distinct()
                               .count();
        return sources <= 1 || handlers.equals(other.handlers);
    }

    /**
     * Whether one of the handlers takes {@code source}, no matter what the source is permitted to do. Without any
     * handler there is nothing to go by, and so no reason to hide anything.
     */
    public boolean isOpenTo(@NotNull S source) {
        return isOpenTo(source, pathway -> true);
    }

    /**
     * Whether the kind of sender is no reason to hide the handlers from {@code source}. If some of them do not take it,
     * one of the others has to be permitted as well. Otherwise this does not look at permissions.
     *
     * @param permitted whether the source has the permission for a pathway
     */
    public boolean isOpenTo(@NotNull S source, @NotNull Predicate<? super CommandPathway<S>> permitted) {
        if (selectiveTypes.isEmpty()) {
            return true;
        }
        Set<Type> unavailable = new HashSet<>();
        for (Type type : selectiveTypes) {
            if (!isAvailable(type, source)) {
                unavailable.add(type);
            }
        }
        return unavailable.isEmpty() || handlers.stream().anyMatch(handler ->
                !unavailable.contains(selectiveTypeOf(handler, config)) && permitted.test(handler));
    }

    /** What a handler takes as its source, or {@code null} if everyone is that. */
    private static <S extends CommandSource> @Nullable Type selectiveTypeOf(CommandPathway<S> handler, ImperatConfig<S> config) {
        if (!(handler.getExecution() instanceof MethodCommandExecutor<S> executor)) {
            return null;
        }
        ParameterElement parameter = executor.getMethodElement().getParameterAt(0);
        if (parameter == null) {
            return null;
        }
        Type type = parameter.getType();
        return type instanceof Class<?> clazz && clazz.isAssignableFrom(config.sourceClass()) ? null : type;
    }

    /** Follows {@link ExecutionContext#provideSource(Type)}, without asking anything for the source itself. */
    private boolean isAvailable(Type type, S source) {
        try {
            if (type instanceof Class<?> clazz && clazz.isInstance(source)) {
                return true;
            }
            SourceProvider<S, ?> provider = config.getSourceProvider(type);
            if (provider != null) {
                return provider.canProvide(source);
            }
            return type instanceof Class<?> clazz && clazz.isInstance(source.origin())
                           || config.getContextArgumentProviderFactory(type) != null
                           || config.getContextArgumentProvider(type) != null;
        } catch (RuntimeException unknown) {
            // The command will show what is wrong when it runs.
            return true;
        }
    }
}
