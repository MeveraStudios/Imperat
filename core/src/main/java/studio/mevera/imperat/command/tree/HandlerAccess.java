package studio.mevera.imperat.command.tree;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.annotations.base.MethodCommandExecutor;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.annotations.base.element.ParameterElement;
import studio.mevera.imperat.annotations.types.InheritedArg;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.providers.SourceProvider;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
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
    private final List<Handler<S>> handlers;
    /** The source types that not everyone has. Most commands have none of them. */
    private final Set<Type> selectiveTypes = new LinkedHashSet<>();

    private HandlerAccess(ImperatConfig<S> config, List<Handler<S>> handlers) {
        this.config = config;
        this.handlers = handlers;
        for (Handler<S> handler : handlers) {
            if (handler.selectiveType() != null) {
                selectiveTypes.add(handler.selectiveType());
            }
        }
    }

    /** @param selectiveType what the handler takes as its source, or {@code null} if everyone is that */
    private record Handler<S extends CommandSource>(CommandPathway<S> pathway, @Nullable Type selectiveType) {

    }

    /**
     * For the handlers of the given pathways.
     */
    public static <S extends CommandSource> @NotNull HandlerAccess<S> of(
            @NotNull ImperatConfig<S> config,
            @NotNull Collection<CommandPathway<S>> pathways
    ) {
        return new HandlerAccess<>(config, pathways.stream()
                                                   .filter(CommandPathway::isExecutable)
                                                   .map(pathway -> new Handler<>(pathway, selectiveTypeOf(pathway, config)))
                                                   .toList());
    }

    /**
     * For all handlers at or below {@code node}.
     */
    public static <S extends CommandSource> @NotNull HandlerAccess<S> of(
            @NotNull ImperatConfig<S> config,
            @NotNull Node<S> node
    ) {
        List<CommandPathway<S>> pathways = new ArrayList<>();
        addPathways(node, pathways);
        return of(config, pathways);
    }

    /**
     * For the handlers that {@code optional}, an optional argument of {@code node}, has a use for: those of the node
     * itself that do not end before it, and those below that inherit it, or one of the optional arguments after it.
     * Any other subcommand can be typed without it.
     *
     * <p>Another handler of the node may read the same word as an optional argument of its own, so the name does not
     * decide there.</p>
     */
    public static <S extends CommandSource> @NotNull HandlerAccess<S> ofOptional(
            @NotNull ImperatConfig<S> config,
            @NotNull Node<S> node,
            @NotNull Argument<S> optional
    ) {
        List<Argument<S>> known = List.copyOf(node.getOptionalArguments());
        int position = known.indexOf(optional);
        List<CommandPathway<S>> pathways = new ArrayList<>();
        for (CommandPathway<S> pathway : node.getTerminalPathways()) {
            List<Argument<S>> optionals = pathway.getTailOptionalArguments();
            if (optionals.size() > position || optionals.contains(optional)) {
                pathways.add(pathway);
            }
        }

        Set<String> inheritable = known.stream().skip(position).map(Argument::getName).collect(Collectors.toSet());
        pathwaysBelow(node).filter(pathway -> mayInherit(pathway, inheritable)).forEach(pathways::add);
        return of(config, pathways);
    }

    /**
     * For the handlers that the flag called {@code name} has a use for at {@code node}: the given ones, which declare it
     * there, and those below that have such a flag too or inherit it. A flag is read in front of the name of its
     * subcommand as well.
     *
     * @param declaring the pathways whose flags are known at {@code node} and that have this one
     */
    public static <S extends CommandSource> @NotNull HandlerAccess<S> ofFlag(
            @NotNull ImperatConfig<S> config,
            @NotNull Node<S> node,
            @NotNull String name,
            @NotNull Collection<CommandPathway<S>> declaring
    ) {
        Set<CommandPathway<S>> pathways = Collections.newSetFromMap(new IdentityHashMap<>());
        pathways.addAll(declaring);
        Stream<CommandPathway<S>> others = pathwaysBelow(node)
                .filter(pathway -> hasFlag(pathway, name) || mayInherit(pathway, Set.of(name)))
                .filter(pathways::add);
        return of(config, Stream.concat(declaring.stream(), others).toList());
    }

    /**
     * For every handler that one of the given instances is for.
     */
    public static <S extends CommandSource> @NotNull HandlerAccess<S> ofAll(
            @NotNull ImperatConfig<S> config,
            @NotNull Collection<HandlerAccess<S>> parts
    ) {
        return new HandlerAccess<>(config, parts.stream().flatMap(part -> part.handlers.stream()).distinct().toList());
    }

    private static boolean hasFlag(CommandPathway<?> pathway, String name) {
        return pathway.getFlagExtractor().getRegisteredFlags().stream().anyMatch(flag -> flag.getName().equalsIgnoreCase(name));
    }

    /** What a handler without a method asks the context for is not known. */
    private static boolean mayInherit(CommandPathway<?> pathway, Set<String> names) {
        MethodElement method = pathway.getMethodElement();
        return method == null || method.getParameters().stream().anyMatch(parameter ->
                parameter.isAnnotationPresent(InheritedArg.class) && names.contains(parameter.getName()));
    }

    private static <S extends CommandSource> Stream<CommandPathway<S>> pathwaysBelow(Node<S> node) {
        List<CommandPathway<S>> below = new ArrayList<>();
        node.getChildren().forEach(child -> addPathways(child, below));
        return below.stream();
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
                               .map(handler -> Optional.ofNullable(handler.selectiveType()))
                               .distinct()
                               .count();
        return sources <= 1 || handlers.equals(other.handlers);
    }

    /**
     * Whether it is certain that this {@linkplain #isOpenTo(CommandSource, Predicate) is open to} every sender that
     * {@code other} is open to.
     */
    public boolean includesSendersOf(@NotNull HandlerAccess<?> other) {
        if (selectiveTypes.isEmpty() || handlers.equals(other.handlers)) {
            return true;
        }
        // If all the others take the same source, whoever uses one of them has that source.
        return selectiveTypes.equals(other.selectiveTypes)
                       && selectiveTypes.size() == 1
                       && other.handlers.stream().noneMatch(handler -> handler.selectiveType() == null);
    }

    /** The pathways of all handlers, and maybe of some of them more than once. */
    public @NotNull List<CommandPathway<S>> pathways() {
        return handlers.stream().map(Handler::pathway).toList();
    }

    /** Whether there is no handler, so that nothing is known about who can use the place. */
    public boolean isEmpty() {
        return handlers.isEmpty();
    }

    /** Whether one of the handlers belongs to a pathway that {@code condition} holds for. */
    public boolean anyPathway(@NotNull Predicate<? super CommandPathway<S>> condition) {
        return handlers.stream().map(Handler::pathway).anyMatch(condition);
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
                !unavailable.contains(handler.selectiveType()) && permitted.test(handler.pathway()));
    }

    private static <S extends CommandSource> @Nullable Type selectiveTypeOf(CommandPathway<S> pathway, ImperatConfig<S> config) {
        if (!(pathway.getExecution() instanceof MethodCommandExecutor<S> executor)) {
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
