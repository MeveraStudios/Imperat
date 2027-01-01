package studio.mevera.imperat;

import studio.mevera.imperat.command.arguments.StringMode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.annotations.base.AnnotationReplacer;
import studio.mevera.imperat.annotations.base.InstanceFactory;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.annotations.base.element.ParameterElement;
import studio.mevera.imperat.command.CommandCoordinator;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.ContextArgumentProviderFactory;
import studio.mevera.imperat.command.ContextArgumentProviderRegistry;
import studio.mevera.imperat.command.ReturnResolverRegistry;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.ArgumentTypeHandler;
import studio.mevera.imperat.command.cooldown.CooldownStorage;
import studio.mevera.imperat.command.returns.ReturnResolver;
import studio.mevera.imperat.command.suggestions.AutoCompleterFactory;
import studio.mevera.imperat.command.suggestions.NativeAutoCompleterFactory;
import studio.mevera.imperat.config.BehavioralOptionRegistry;
import studio.mevera.imperat.config.BehaviouralOptionKey;
import studio.mevera.imperat.config.CommandErrorDispatcher;
import studio.mevera.imperat.config.CoroutineSupport;
import studio.mevera.imperat.config.registries.AnnotationReplacerRegistry;
import studio.mevera.imperat.config.registries.DependencyRegistry;
import studio.mevera.imperat.config.registries.ErrorHandlerRegistry;
import studio.mevera.imperat.context.ArgumentTypeRegistry;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.internal.ContextFactory;
import studio.mevera.imperat.events.EventBus;
import studio.mevera.imperat.exception.CommandExceptionHandler;
import studio.mevera.imperat.exception.InvalidSyntaxException;
import studio.mevera.imperat.permissions.PermissionChecker;
import studio.mevera.imperat.placeholders.Placeholder;
import studio.mevera.imperat.placeholders.PlaceholderRegistry;
import studio.mevera.imperat.providers.CommandSourceMapper;
import studio.mevera.imperat.providers.ContextArgumentProvider;
import studio.mevera.imperat.providers.DependencySupplier;
import studio.mevera.imperat.providers.SourceProvider;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.responses.ResponseContentResolver;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.responses.ResponseRegistry;
import studio.mevera.imperat.util.Preconditions;

import java.lang.annotation.Annotation;
import java.lang.reflect.Type;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Concrete {@link ImperatConfig} backed by per-concern registries plus a
 * {@link BehavioralOptionRegistry} bag for scalar flags. The class is intentionally
 * thin: each interface method delegates to either a registry or a strategy
 * field, so there is exactly one place to look when modifying behaviour for
 * a given concern.
 *
 * @param <S> the command-source type
 */
final class ImperatConfigImpl<S extends CommandSource> implements ImperatConfig<S> {

    // --- Registries (one per concern) ---------------------------------
    private final ArgumentTypeRegistry<S> argumentTypeRegistry;
    private final ContextArgumentProviderRegistry<S> contextArgumentProviderRegistry;
    private final ReturnResolverRegistry<S> returnResolverRegistry;
    private final ResponseRegistry responseRegistry;
    private final PlaceholderRegistry placeholderRegistry;
    private final ErrorHandlerRegistry<S> errorHandlerRegistry;
    private final AnnotationReplacerRegistry annotationReplacerRegistry;
    private final DependencyRegistry dependencyRegistry;

    // --- Settings + dispatcher ----------------------------------------
    private final BehavioralOptionRegistry<S> behavioralOptionRegistry = new BehavioralOptionRegistry<>();
    private final CommandErrorDispatcher<S> errorDispatcher;

    // --- Pluggable strategies (1:1 user-overridable singletons) -------
    private @NotNull PermissionChecker<S> permissionChecker = (source, permission) -> true;
    private @NotNull ContextFactory<S> contextFactory;
    private @NotNull SuggestionProvider<S> defaultSuggestionProvider =
            (context, input) -> Collections.emptyList();
    private InstanceFactory<S> instanceFactory = InstanceFactory.defaultFactory();
    private AutoCompleterFactory<S> autoCompleterFactory = new NativeAutoCompleterFactory<>(false);
    private CommandCoordinator<S> commandCoordinator = CommandCoordinator.sync();
    /** Can be replaced while other threads complete a command. */
    private volatile @NotNull Executor suggestionExecutor = new CompletableFuture<>().defaultExecutor();
    private ThrowablePrinter throwablePrinter = ThrowablePrinter.simple();
    private @NotNull String unhandledExceptionMessage =
            "An internal error occurred while executing this command.";
    private EventBus eventBus = EventBus.createDummy();
    private CommandPathway.Builder<S> globalDefaultUsage = CommandPathway.<S>builder()
                                                                 .execute((src, ctx) -> {
                                                                     StringBuilder invalidUsage =
                                                                             new StringBuilder("/" + ctx.getRootCommandLabelUsed());
                                                                     var args = ctx.arguments();
                                                                     if (!args.isEmpty()) {
                                                                         invalidUsage.append(" ")
                                                                                 .append(String.join(" ", ctx.arguments()));
                                                                     }
                                                                     var closestUsage = ctx.command().tree().getClosestPathwayToContext(ctx,
                                                                             ctx.getTreeMatch());

                                                                     throw new InvalidSyntaxException(
                                                                             invalidUsage.toString(),
                                                                             closestUsage
                                                                     );
                                                                 });

    // --- Optional ------------------------------------------------------
    private @Nullable Object coroutineScope;
    private @Nullable CooldownStorage cooldownStorage;
    /** Can be replaced while other threads run commands. */
    private volatile @Nullable ResponseContentResolver<S> responseContentResolver;

    /**
     * Class token for the canonical source type. Required so that
     * {@link Imperat#canBeSender(Type)} can compare method-parameter
     * types against the user-declared source class instead of the
     * erased {@code CommandSource} bound. Provided by
     * {@code ConfigBuilder} at construction time.
     */
    private final @NotNull Class<S> sourceClass;

    /**
     * Bidirectional mapper between the platform-native source and the
     * canonical {@code S}. Defaults to identity (suitable when {@code S}
     * is the platform source itself). Replaced by the user's mapper
     * via {@link #setSourceMapper}. Stored as a raw type because
     * {@link CommandSourceMapper}'s {@code S extends P} bound doesn't
     * compose with wildcard storage; callers cast at use site.
     */
    @SuppressWarnings({"rawtypes"})
    private @NotNull CommandSourceMapper sourceMapper = CommandSourceMapper.identity();

    /**
     * Per-type {@link studio.mevera.imperat.providers.SourceProvider}
     * registry. Plugin authors register a provider per derived type to
     * customize how that type is materialized from the canonical source
     * during {@code @Execute} dispatch. Consulted at step 2 of
     * {@code ExecutionContextImpl.provideSource(Type)} — between the
     * S-identity fast path and the {@code source.origin()}-based default.
     * If absent, resolution falls through to origin then to
     * {@code ContextArgumentProvider}. Type-keyed to match the
     * {@code ContextArgumentProvider} registry shape.
     */
    private final Map<Type, SourceProvider<S, ?>> sourceProviders = new HashMap<>();

    ImperatConfigImpl(@NotNull Class<S> sourceClass) {
        this.sourceClass = sourceClass;
        this.contextArgumentProviderRegistry = ContextArgumentProviderRegistry.createDefault();
        this.argumentTypeRegistry = ArgumentTypeRegistry.createDefault();
        this.returnResolverRegistry = ReturnResolverRegistry.createDefault();
        this.responseRegistry = ResponseRegistry.createDefault();
        this.responseRegistry.registerResponse(ResponseKey.UNHANDLED_EXCEPTION, this::getUnhandledExceptionMessage);
        this.responseRegistry.getResponse(ResponseKey.UNHANDLED_EXCEPTION).markAsError();
        this.placeholderRegistry = PlaceholderRegistry.createDefault();
        // ErrorHandlerRegistry needs ResponseRegistry to be constructed first
        // because the default ResponseException handler reads from it.
        this.errorHandlerRegistry = ErrorHandlerRegistry.createDefault(responseRegistry);
        this.annotationReplacerRegistry = new AnnotationReplacerRegistry();
        this.dependencyRegistry = new DependencyRegistry();
        this.contextFactory = ContextFactory.defaultFactory();
        this.errorDispatcher = new CommandErrorDispatcher<>(errorHandlerRegistry);
    }

    // ------------------------------------------------------------------
    // Behaviour scalars (delegated to BehavioralOptionRegistry)
    // ------------------------------------------------------------------

    @Override
    public @NotNull Class<S> sourceClass() {
        return sourceClass;
    }

    @SuppressWarnings("rawtypes")
    @Override
    public @NotNull CommandSourceMapper sourceMapper() {
        return sourceMapper;
    }

    @SuppressWarnings("rawtypes")
    @Override
    public void setSourceMapper(@NotNull CommandSourceMapper mapper) {
        this.sourceMapper = mapper;
    }

    @Override
    public String commandPrefix() {
        return behavioralOptionRegistry.getOptionValue(BehaviouralOptionKey.COMMAND_PREFIX);
    }

    @Override
    public void setCommandPrefix(String cmdPrefix) {
        behavioralOptionRegistry.setOption(BehaviouralOptionKey.COMMAND_PREFIX, cmdPrefix);
    }

    @Override
    public boolean isOptionalParameterSuggestionOverlappingEnabled() {
        return behavioralOptionRegistry.getOptionValue(BehaviouralOptionKey.OVERLAP_OPTIONALS_ARGUMENTS_SUGGESTIONS);
    }

    @Override
    public void setOptionalParameterSuggestionOverlap(boolean enabled) {
        behavioralOptionRegistry.setOption(BehaviouralOptionKey.OVERLAP_OPTIONALS_ARGUMENTS_SUGGESTIONS, enabled);
    }

    @Override
    public ImperatConfig<S> setCommandParsingMode(CommandParsingMode mode) {
        behavioralOptionRegistry.setOption(BehaviouralOptionKey.PARSING_MODE, mode);
        return this;
    }

    @Override
    public CommandParsingMode getCommandParsingMode() {
        return behavioralOptionRegistry.getOptionValue(BehaviouralOptionKey.PARSING_MODE);
    }

    @Override
    public boolean isStrictAmbiguityResolutionEnabled() {
        return behavioralOptionRegistry.getOptionValue(BehaviouralOptionKey.STRICT_AMBIGUITY_RESOLUTION);
    }

    @Override
    public @NotNull StringMode getStringMode() {
        return behavioralOptionRegistry.getOptionValue(BehaviouralOptionKey.STRING_MODE);
    }

    @Override
    public ImperatConfig<S> setStringMode(@NotNull StringMode mode) {
        Preconditions.notNull(mode, "mode");
        if (mode == StringMode.GREEDY) {
            throw new IllegalArgumentException("GREEDY cannot be the mode of all String arguments, use @ReadAs or @Greedy");
        }
        behavioralOptionRegistry.setOption(BehaviouralOptionKey.STRING_MODE, mode);
        return this;
    }

    @Override
    public ImperatConfig<S> setStrictAmbiguityResolution(boolean enabled) {
        behavioralOptionRegistry.setOption(BehaviouralOptionKey.STRICT_AMBIGUITY_RESOLUTION, enabled);
        return this;
    }

    // ------------------------------------------------------------------
    // Strategy slots
    // ------------------------------------------------------------------

    @Override
    public @NotNull PermissionChecker<S> getPermissionChecker() {
        return permissionChecker;
    }

    @Override
    public void setPermissionResolver(@NotNull PermissionChecker<S> permissionChecker) {
        this.permissionChecker = permissionChecker;
    }

    @Override
    public @NotNull ContextFactory<S> getContextFactory() {
        return contextFactory;
    }

    @Override
    public void setContextFactory(@NotNull ContextFactory<S> contextFactory) {
        this.contextFactory = contextFactory;
    }

    @Override
    public @NotNull SuggestionProvider<S> getDefaultSuggestionResolver() {
        return defaultSuggestionProvider;
    }

    @Override
    public void setDefaultSuggestionProvider(@NotNull SuggestionProvider<S> defaultSuggestionProvider) {
        this.defaultSuggestionProvider = defaultSuggestionProvider;
    }

    @Override
    public InstanceFactory<S> getInstanceFactory() {
        return instanceFactory;
    }

    @Override
    public void setInstanceFactory(InstanceFactory<S> factory) {
        this.instanceFactory = factory;
    }

    @Override
    public AutoCompleterFactory<S> getAutoCompleterFactory() {
        return autoCompleterFactory;
    }

    @Override
    public void setAutoCompleterFactory(AutoCompleterFactory<S> factory) {
        this.autoCompleterFactory = factory;
    }

    @Override
    public CommandCoordinator<S> getGlobalCommandCoordinator() {
        return commandCoordinator;
    }

    @Override
    public void setGlobalCommandCoordinator(CommandCoordinator<S> commandCoordinator) {
        this.commandCoordinator = commandCoordinator;
    }

    @Override
    public @NotNull Executor getSuggestionExecutor() {
        return suggestionExecutor;
    }

    @Override
    public void setSuggestionExecutor(@NotNull Executor suggestionExecutor) {
        Preconditions.notNull(suggestionExecutor, "suggestionExecutor");
        this.suggestionExecutor = suggestionExecutor;
    }

    @Override
    public @Nullable CooldownStorage getCooldownStorage() {
        return cooldownStorage;
    }

    @Override
    public void setCooldownStorage(@NotNull CooldownStorage cooldownStorage) {
        Preconditions.notNull(cooldownStorage, "cooldownStorage");
        this.cooldownStorage = cooldownStorage;
    }

    @Override
    public @Nullable ResponseContentResolver<S> getResponseContentResolver() {
        return responseContentResolver;
    }

    @Override
    public void setResponseContentResolver(@NotNull ResponseContentResolver<S> resolver) {
        Preconditions.notNull(resolver, "resolver");
        this.responseContentResolver = resolver;
    }

    @Override
    public @NotNull ThrowablePrinter getThrowablePrinter() {
        return throwablePrinter;
    }

    @Override
    public void setThrowablePrinter(@NotNull ThrowablePrinter printer) {
        this.throwablePrinter = printer;
    }

    @Override
    public @NotNull String getUnhandledExceptionMessage() {
        return unhandledExceptionMessage;
    }

    @Override
    public void setUnhandledExceptionMessage(@NotNull String message) {
        this.unhandledExceptionMessage = message;
    }

    @Override
    public CommandPathway.@NotNull Builder<S> getGlobalDefaultPathway() {
        return globalDefaultUsage;
    }

    @Override
    public void setGlobalDefaultPathway(CommandPathway.@NotNull Builder<S> globalDefaultUsage) {
        this.globalDefaultUsage = globalDefaultUsage;
    }

    @Override
    public EventBus getEventBus() {
        return eventBus;
    }

    @Override
    public void setEventBus(EventBus eventBus) {
        this.eventBus = eventBus;
    }

    // ------------------------------------------------------------------
    // ArgumentType registry
    // ------------------------------------------------------------------

    @Override
    public <T> void registerArgType(Type type, @NotNull ArgumentType<S, T> resolver) {
        Preconditions.notNull(type, "type");
        Preconditions.notNull(resolver, "resolver");
        argumentTypeRegistry.registerResolver(type, () -> resolver);
    }

    @Override
    public void registerArgTypeHandler(@NotNull ArgumentTypeHandler<S> handler) {
        argumentTypeRegistry.registerHandler(handler);
    }

    @Override
    public ArgumentTypeRegistry<S> getArgumentTypeRegistry() {
        return argumentTypeRegistry;
    }

    @Override
    public @Nullable ArgumentType<S, ?> getArgumentType(Type resolvingValueType) {
        return argumentTypeRegistry.getResolver(resolvingValueType).orElse(null);
    }

    @Override
    public @Nullable SuggestionProvider<S> getSuggestionProviderForType(Type type) {
        return argumentTypeRegistry.getResolver(type)
                       .map(ArgumentType::getSuggestionProvider)
                       .orElse(null);
    }

    // ------------------------------------------------------------------
    // ContextArgumentProvider registry
    // ------------------------------------------------------------------

    @Override
    public boolean hasContextResolver(Type type) {
        return getContextArgumentProvider(type) != null;
    }

    @Override
    public <T> void registerContextArgumentProviderFactory(Type type, ContextArgumentProviderFactory<S, T> factory) {
        contextArgumentProviderRegistry.registerFactory(type, factory);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> @Nullable ContextArgumentProviderFactory<S, T> getContextArgumentProviderFactory(Type type) {
        return (ContextArgumentProviderFactory<S, T>) contextArgumentProviderRegistry.getFactoryFor(type).orElse(null);
    }

    @Override
    public <T> @Nullable ContextArgumentProvider<S, T> getContextArgumentProvider(Type resolvingContextType) {
        return contextArgumentProviderRegistry.getContextArgumentWithoutParameterElement(resolvingContextType);
    }

    @Override
    public <T> @Nullable ContextArgumentProvider<S, T> getContextArgumentProviderFor(@NotNull ParameterElement element) {
        Preconditions.notNull(element, "element");
        return contextArgumentProviderRegistry.getContextArgumentProvider(element.getType(), element);
    }

    @Override
    public <T> void registerContextArgumentProvider(Type type, @NotNull ContextArgumentProvider<S, T> resolver) {
        contextArgumentProviderRegistry.registerProvider(type, resolver);
    }

    // ------------------------------------------------------------------
    // SourceProvider registry
    // ------------------------------------------------------------------

    @Override
    @SuppressWarnings("unchecked")
    public <R> @Nullable SourceProvider<S, R> getSourceProvider(@NotNull Type type) {
        return (SourceProvider<S, R>) sourceProviders.get(type);
    }

    @Override
    public <R> void registerSourceProvider(@NotNull Type type, @NotNull SourceProvider<S, R> provider) {
        Preconditions.notNull(type, "type");
        Preconditions.notNull(provider, "provider");
        sourceProviders.put(type, provider);
    }

    // ------------------------------------------------------------------
    // ReturnResolver registry
    // ------------------------------------------------------------------

    @Override
    @SuppressWarnings("unchecked")
    public @Nullable <T> ReturnResolver<S, T> getReturnResolver(MethodElement method) {
        if (method.getSpecificReturnResolver() != null) {
            return (ReturnResolver<S, T>) method.getSpecificReturnResolver();
        }
        return returnResolverRegistry.getReturnResolver(method.getReturnType());
    }

    @Override
    public <T> void registerReturnResolver(Type type, ReturnResolver<S, T> returnResolver) {
        returnResolverRegistry.setData(type, returnResolver);
    }

    // ------------------------------------------------------------------
    // Response + placeholder registries
    // ------------------------------------------------------------------

    @Override
    public @NotNull ResponseRegistry getResponseRegistry() {
        return responseRegistry;
    }

    @Override
    public void registerPlaceholder(Placeholder placeholder) {
        placeholderRegistry.setData(placeholder.id(), placeholder);
    }

    @Override
    public Optional<Placeholder> getPlaceHolder(String id) {
        return placeholderRegistry.getData(id);
    }

    @Override
    public @NotNull String replacePlaceholders(String input) {
        return placeholderRegistry.applyPlaceholders(input);
    }

    @Override
    public @NotNull String[] replacePlaceholders(String[] array) {
        return placeholderRegistry.resolvedArray(array);
    }

    // ------------------------------------------------------------------
    // Dependency registry
    // ------------------------------------------------------------------

    @Override
    public void registerDependencyResolver(Type type, DependencySupplier resolver) {
        dependencyRegistry.register(type, resolver);
    }

    @Override
    public <T> @Nullable T resolveDependency(Type type) {
        return dependencyRegistry.resolve(type);
    }

    // ------------------------------------------------------------------
    // Error-handler registry + dispatcher
    // ------------------------------------------------------------------

    @Override
    public @Nullable <T extends Throwable> CommandExceptionHandler<T, S> getErrorHandlerFor(Class<T> type) {
        return errorHandlerRegistry.getFor(type);
    }

    @Override
    public <T extends Throwable> void setErrorHandler(Class<T> exception, CommandExceptionHandler<T, S> handler) {
        errorHandlerRegistry.register(exception, handler);
    }

    @Override
    public <E extends Throwable> boolean handleExecutionError(@NotNull E throwable, CommandContext<S> context, Class<?> owning,
            String methodName) {
        return errorDispatcher.dispatch(throwable, context, owning, methodName, throwablePrinter);
    }

    // ------------------------------------------------------------------
    // Annotation replacers (staged before the parser exists)
    // ------------------------------------------------------------------

    @Override
    public <A extends Annotation> void registerAnnotationReplacer(Class<A> type, AnnotationReplacer<A> replacer) {
        annotationReplacerRegistry.register(type, replacer);
    }

    /**
     * Package-private bridge: invoked once by {@code BaseImperat}'s constructor
     * to replay every staged {@link AnnotationReplacer} onto the freshly-built
     * annotation parser. Hidden from the public {@link ImperatConfig} surface
     * because users have no reason to call it.
     */
    void installAnnotationReplacersInto(@NotNull AnnotationInjector<S> injector) {
        annotationReplacerRegistry.installInto(injector);
    }

    // ------------------------------------------------------------------
    // Coroutines
    // ------------------------------------------------------------------

    @Override
    public void setCoroutineScope(@NotNull Object scope) {
        this.coroutineScope = CoroutineSupport.requireScope(scope);
    }

    @Override
    public @Nullable Object getCoroutineScope() {
        return coroutineScope;
    }

    @Override
    public boolean hasCoroutineScope() {
        return coroutineScope != null;
    }
}
