package studio.mevera.imperat;

import studio.mevera.imperat.command.arguments.StringMode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.annotations.base.AnnotationReplacer;
import studio.mevera.imperat.annotations.base.InstanceFactory;
import studio.mevera.imperat.command.CommandCoordinator;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.ContextArgumentProviderFactory;
import studio.mevera.imperat.command.suggestions.AutoCompleterFactory;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.ArgumentTypeHandler;
import studio.mevera.imperat.command.cooldown.CooldownHandler;
import studio.mevera.imperat.command.cooldown.CooldownStorage;
import studio.mevera.imperat.command.returns.ReturnResolver;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.internal.ContextFactory;
import studio.mevera.imperat.events.EventBus;
import studio.mevera.imperat.exception.CommandExceptionHandler;
import studio.mevera.imperat.permissions.PermissionChecker;
import studio.mevera.imperat.placeholders.Placeholder;
import studio.mevera.imperat.providers.ContextArgumentProvider;
import studio.mevera.imperat.providers.DependencySupplier;
import studio.mevera.imperat.providers.SourceProvider;
import studio.mevera.imperat.providers.SuggestionProvider;
import studio.mevera.imperat.responses.Response;
import studio.mevera.imperat.responses.ResponseContentResolver;
import studio.mevera.imperat.responses.ResponseKey;
import studio.mevera.imperat.responses.ResponseRegistry;

import java.lang.annotation.Annotation;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * A generic abstract builder class for configuring instances of ImperatConfig and creating
 * implementations of the Imperat interface. The builder pattern is utilized to allow
 * fine-grained configuration of various components needed within the command processing system.
 *
 * @param <S> the source type representing the entity or origin of the command (e.g., a user or a system)
 * @param <I> the implementation type that extends Imperat
 */
@SuppressWarnings("unchecked")
public abstract class ConfigBuilder<S extends CommandSource, I extends Imperat<S>, B extends ConfigBuilder<S, I, B>> {

    protected final ImperatConfig<S> config;

    /**
     * Default-deferred registrations populated during subclass-builder
     * construction and drained inside {@link #build()} <b>after</b> the
     * source-mapper has been set. This staging is required because some
     * default registrations key by parameterized type literals
     * ({@code ExecutionContext<S>}, {@code CommandHelp<S>}); building those
     * keys before {@code S} is fully resolved would silently miss lookups
     * for user-supplied custom source types. See
     * {@link #materializeDeferredDefaults()}.
     */
    protected final List<Consumer<ImperatConfig<S>>> deferredDefaults = new ArrayList<>();

    /**
     * The class token for the canonical source type {@code S}. Required
     * because Java erases generics — without it {@link Imperat#canBeSender(Type)}
     * cannot decide whether a method parameter is the user-declared
     * source class. Subclass builders pass this in.
     */
    protected final Class<S> sourceClass;

    protected ConfigBuilder(@NotNull Class<S> sourceClass) {
        this.sourceClass = sourceClass;
        this.config = new ImperatConfigImpl<>(sourceClass);
    }

    /**
     * Drains {@link #deferredDefaults} into the config. Subclass builders
     * MUST call this from their {@link #build()} implementation after
     * the mapper has been finalised but before constructing the
     * platform's {@code Imperat} instance — every consumer captures the
     * mapper / sourceClass via closure and runs once at that point.
     */
    protected final void materializeDeferredDefaults() {
        for (Consumer<ImperatConfig<S>> action : deferredDefaults) {
            action.accept(config);
        }
        deferredDefaults.clear();
    }

    /**
     * Sets the event bus to be used for handling events within the configuration.
     *
     * @param bus the {@link EventBus} instance to be set in the configuration
     * @return the current instance of {@code ConfigBuilder} for method chaining
     */
    public B eventBus(EventBus bus) {
        config.setEventBus(bus);
        return (B) this;
    }

    /**
     * Sets the command prefix for the command processing chain.
     *
     * @param cmdPrefix the prefix string to be used before <strong>root</strong> commands
     * @return the updated instance of the ConfigBuilder to allow for method chaining
     */
    public B commandPrefix(String cmdPrefix) {
        config.setCommandPrefix(cmdPrefix);
        return (B) this;
    }

    /**
     * Sets the {@link ThrowablePrinter} used to print unhandled exceptions.
     *
     * @param printer the printer to use
     * @return the current builder instance for chaining
     */
    public B throwablePrinter(ThrowablePrinter printer) {
        config.setThrowablePrinter(printer);
        return (B) this;
    }

    /**
     * Sets the generic message sent to the command source when no
     * exception handler claims a thrown throwable. A response that is registered for
     * {@link ResponseKey#UNHANDLED_EXCEPTION} replaces it.
     *
     * @param message the generic error message
     * @return the current builder instance for chaining
     */
    public B unhandledExceptionMessage(String message) {
        config.setUnhandledExceptionMessage(message);
        return (B) this;
    }

    public B response(Response response) {
        config.getResponseRegistry().registerResponse(response);
        return (B) this;
    }

    public B response(ResponseKey key, Supplier<String> contentSupplier, String... placeholders) {
        config.getResponseRegistry().registerResponse(key, contentSupplier, placeholders);
        return (B) this;
    }

    /**
     * Registers a text that depends on who receives it:
     * <pre>{@code
     * builder.contextualResponse(ResponseKey.INVALID_NUMBER_FORMAT,
     *         context -> translations.get(context.source(), "invalid.number"));
     * }</pre>
     *
     * <p>Without this setting for a key, its text is the same for everyone. To translate all responses in one place, use
     * {@link #responseContentResolver} instead. If a key has both, the resolver gets the text of this function and has
     * the last word.</p>
     *
     * @param key          the key of the response
     * @param content      computes the text from the context of the command. If it returns {@code null} or fails, the
     *                     source gets the last text that was registered for the key with a {@link Supplier}.
     * @param placeholders the placeholders that the text may use. Those of the response that is replaced are always
     *                     possible.
     * @return the current builder instance for chaining
     * @see ResponseRegistry#registerContextualResponse(ResponseKey, Function, String...)
     * @since 4.5.0
     */
    public B contextualResponse(
            @NotNull ResponseKey key,
            @NotNull Function<? super CommandContext<S>, @Nullable String> content,
            String... placeholders
    ) {
        config.getResponseRegistry().registerContextualResponse(key, content, placeholders);
        return (B) this;
    }

    /**
     * Sets what decides the text of every response, those of Imperat and your own:
     * <pre>{@code
     * builder.responseContentResolver((key, context, defaultText) ->
     *         translations.find(context.source(), key.getKey())); // null if there is no translation
     * }</pre>
     *
     * <p>It gets what is registered for the key as the default text, and has the last word.</p>
     *
     * @param resolver returns the text to use, or {@code null} for the default text
     * @return the current builder instance for chaining
     * @since 4.5.0
     */
    public B responseContentResolver(@NotNull ResponseContentResolver<S> resolver) {
        config.setResponseContentResolver(resolver);
        return (B) this;
    }

    public B responses(Consumer<ResponsesConfig<S>> consumer) {
        consumer.accept(new ResponsesConfig<>(config));
        return (B) this;
    }

    public B globalCoordinator(CommandCoordinator<S> commandCoordinator) {
        config.setGlobalCommandCoordinator(commandCoordinator);
        return (B) this;
    }

    /**
     * Sets the executor on which Imperat computes suggestions: where it looks up what can follow the typed text, and
     * asks the providers that do not override {@link SuggestionProvider#provideAsynchronously}. Without this setting,
     * that is the common pool of Java. Imperat never shuts the executor down.
     *
     * <p>With {@code Runnable::run}, suggestions are computed on the thread that asks for them. That saves the change
     * of threads, which takes longer than the completion of a small command. <strong>But a slow provider then holds up
     * that thread.</strong> On a game server it can be the main thread, and the whole server freezes until the provider
     * has answered. For a Discord bot it is the thread that receives all events. Only use it if every provider answers
     * from memory, or overrides {@link SuggestionProvider#provideAsynchronously} to do its work elsewhere:</p>
     * <pre>{@code
     * builder.suggestionExecutor(Runnable::run);
     * }</pre>
     *
     * <p>The executor has to run or reject each task without the help of the thread that asks. That thread may wait for
     * the suggestions, so one that queues tasks for the main thread of a server makes the server wait for itself. If
     * the executor rejects a task, for example because it was shut down together with a plugin, there is nothing to
     * suggest, and the exception is handled like one of a provider.</p>
     *
     * <p>Where Imperat uses Paper's own Brigadier API, which is on 1.20.6 and newer, some completions always run on the
     * thread that asks, whatever this setting says. Among them are those for flags, for the values of flags, and for a
     * required greedy argument. A slow provider for one of these has to override
     * {@link SuggestionProvider#provideAsynchronously}. Older Paper versions and all other platforms use the executor
     * for them as well.</p>
     *
     * @param suggestionExecutor the executor to use for every command, also for those that already exist
     * @return the current builder instance for chaining
     * @since 4.5.0
     */
    public B suggestionExecutor(@NotNull Executor suggestionExecutor) {
        config.setSuggestionExecutor(suggestionExecutor);
        return (B) this;
    }

    /**
     * Sets where the cooldowns of {@code @Cooldown} and
     * {@link CommandPathway.Builder#cooldown(long, java.util.concurrent.TimeUnit)} are kept, for example a
     * database, so that they survive a restart or count for several servers. Without this setting every
     * pathway keeps its own in memory.
     *
     * <p>A {@link CooldownHandler} that is set on a pathway keeps its cooldowns itself and does not use
     * the storage.</p>
     *
     * @param cooldownStorage the storage to use for every command, also for those that already exist
     * @return the current builder instance for chaining
     * @since 4.5.0
     */
    public B cooldownStorage(@NotNull CooldownStorage cooldownStorage) {
        config.setCooldownStorage(cooldownStorage);
        return (B) this;
    }

    /**
     * Sets a custom {@link PermissionChecker} to determine and resolve permissions
     * for the command sender/source within the platform's configuration.
     *
     * @param permissionChecker the {@link PermissionChecker} implementation used to handle permission checks for commands
     * @return the current {@link ConfigBuilder} instance for method chaining and further configuration
     */
    public B permissionChecker(PermissionChecker<S> permissionChecker) {
        config.setPermissionResolver(permissionChecker);
        return (B) this;
    }


    /**
     * Sets the context factory for creating contexts used in command execution.
     *
     * @param contextFactory the context factory to be used for generating contexts
     * @return the current instance of {@code ConfigBuilder} for method chaining
     */
    public B contextFactory(ContextFactory<S> contextFactory) {
        config.setContextFactory(contextFactory);
        return (B) this;
    }

    /**
     * Registers a {@link ReturnResolver}
     * @param type the type of value to return using the return resolver
     * @param returnResolver the return resolving instance.
     * @return the current {@link ConfigBuilder} instance for fluent chaining
     */
    public B returnResolver(Type type, ReturnResolver<S, ?> returnResolver) {
        if (!returnResolver.getType().equals(type)) {
            throw new IllegalArgumentException("The return resolver entered, has a to-return type that does not match the entered type.");
        }
        config.registerReturnResolver(type, returnResolver);
        return (B) this;
    }

    public B returnResolvers(Consumer<ReturnResolversConfig<S>> consumer) {
        consumer.accept(new ReturnResolversConfig<>(config));
        return (B) this;
    }

    /**
     * Registers a dependency resolver for a specific type and returns the current {@code ConfigBuilder} instance.
     *
     * @param type     the target type for which the dependency resolver is being registered
     * @param resolver the dependency resolver to associate with the specified type
     * @return the current instance of {@code ConfigBuilder} for method chaining
     */
    // Dependency Resolver
    public B dependencyResolver(Type type, DependencySupplier resolver) {
        config.registerDependencyResolver(type, resolver);
        return (B) this;
    }

    public B dependencies(Consumer<DependenciesConfig<S>> consumer) {
        consumer.accept(new DependenciesConfig<>(config));
        return (B) this;
    }

    /**
     * Registers a custom annotation replacer for the specified annotation type.
     * This allows for dynamic transformation or substitution of annotations during
     * command processing, enabling advanced annotation-based command customization.
     *
     * <p>Annotation replacers are particularly useful for:
     * <ul>
     *   <li>Converting legacy annotation formats to newer ones</li>
     *   <li>Applying conditional annotation logic based on runtime context</li>
     *   <li>Implementing annotation inheritance or composition patterns</li>
     *   <li>Providing backwards compatibility for deprecated annotations</li>
     * </ul>
     *
     * <p><strong>Example usage:</strong>
     * <pre>{@code
     * builder.annotationReplacer(LegacyCommand.class, (annotation, context) -> {
     *     return RootCommand.builder()
     *         .name(annotation.value())
     *         .permission(annotation.permission())
     *         .build();
     * });
     * }</pre>
     *
     * @param <A> the type of annotation to be replaced by the {@link AnnotationReplacer}
     * @param annotationType the class object representing the annotation type to register
     *                      a replacer for, must not be {@code null}
     * @param replacer the annotation replacer implementation that will handle
     *                transformations for the specified annotation type, must not be {@code null}
     * @return this builder instance for method chaining
     *
     * @throws IllegalArgumentException if annotationType or replacer is {@code null}
     * @see AnnotationReplacer
     */
    public <A extends Annotation> B annotationReplacer(Class<A> annotationType, AnnotationReplacer<A> replacer) {
        config.registerAnnotationReplacer(annotationType, replacer);
        return (B) this;
    }

    public B annotations(Consumer<AnnotationsConfig<S>> consumer) {
        consumer.accept(new AnnotationsConfig<>(config));
        return (B) this;
    }

    /**
     * Sets the mode of the {@code String} arguments that choose none of their own with
     * {@link studio.mevera.imperat.annotations.types.ReadAs @ReadAs}, {@link StringMode#ANY_QUOTED} by default.
     *
     * @throws IllegalArgumentException for {@link StringMode#GREEDY}, which only single arguments can have
     * @since 4.6.0
     */
    public B stringMode(@NotNull StringMode mode) {
        config.setStringMode(mode);
        return (B) this;
    }

    /**
     * Configures whether multiple optional parameters can be suggested simultaneously
     * during tab completion at the same command depth level. This is a builder method
     * that provides a fluent interface for the underlying configuration setting.
     *
     * <p>This setting affects the behavior of tab completion suggestions without
     * modifying the underlying command structure. The command tree and parameter
     * validation remain unchanged regardless of this setting.
     *
     * <p><strong>Examples:</strong>
     * <pre>{@code
     * // RootCommand structure: /command [count] [extra]
     * //                              \[extra]
     *
     * // When enabled (true):
     * /command <TAB> → shows: [count], [extra]
     *
     * // When disabled (false):
     * /command <TAB> → shows: [count] (first optional only)
     * }</pre>
     *
     * <p><strong>Default behavior:</strong> The default value depends on the framework
     * configuration, but typically defaults to {@code false} for simpler user experience.
     *
     * @param overlap {@code true} to allow multiple optional parameter suggestions,
     *               {@code false} to limit to one optional parameter suggestion at a time
     * @return this builder instance for method chaining
     *
     * @see ImperatConfig#isOptionalParameterSuggestionOverlappingEnabled()
     * @see SuggestionProvider
     */
    public B overlapOptionalParameterSuggestions(boolean overlap) {
        config.setOptionalParameterSuggestionOverlap(overlap);
        return (B) this;
    }


    /**
     * Registers a throwable resolver for a specific exception type.
     * This method allows customizing the handling behavior for specific
     * types of exceptions during application execution.
     *
     * @param <T>       The type of the throwable.
     * @param exception The class object representing the type of the throwable
     *                  for which the resolver will be configured.
     * @param handler   The {@link CommandExceptionHandler} implementation responsible
     *                  for handling the specified throwable type.
     * @return The current instance of {@code ConfigBuilder}, allowing method
     *         chaining for further configuration.
     */
    // Throwable Resolver
    public <T extends Throwable> B exceptionHandler(Class<T> exception, CommandExceptionHandler<T, S> handler) {
        config.setErrorHandler(exception, handler);
        return (B) this;
    }

    public B errorHandlers(Consumer<ErrorHandlersConfig<S>> consumer) {
        consumer.accept(new ErrorHandlersConfig<>(config));
        return (B) this;
    }


    /**
     * Registers a context resolver factory for the specified type.
     * This method allows configuring a factory responsible for creating
     * a context resolver for the given type during the command processing.
     *
     * @param <T> the type the resolver factory handles
     * @param type the specific type for which the resolver factory is being set
     * @param factory the context resolver factory to be registered
     * @return this ConfigBuilder instance for method chaining
     */
    // CommandContext Resolver Factory
    public <T> B contextArgumentProviderFactory(Type type, ContextArgumentProviderFactory<S, T> factory) {
        config.registerContextArgumentProviderFactory(type, factory);
        return (B) this;
    }

    /**
     * Registers a context resolver for a specified type, allowing you to resolve
     * a default value from the context for that type.
     *
     * @param <T>      the type of value being resolved from the context
     * @param type     the class type of the value to be resolved
     * @param resolver the context resolver responsible for providing the default value
     *                 when required
     * @return the updated instance of {@code ConfigBuilder}, enabling fluent configuration
     */
    // CommandContext Resolver
    public <T> B contextArgumentProvider(Type type, ContextArgumentProvider<S, T> resolver) {
        config.registerContextArgumentProvider(type, resolver);
        return (B) this;
    }

    public B contextArguments(Consumer<ContextArgumentsConfig<S>> consumer) {
        consumer.accept(new ContextArgumentsConfig<>(config));
        return (B) this;
    }

    /**
     * Registers a {@link SourceProvider} that materialises a derived view of
     * the canonical source on {@code @Execute} dispatch. Use this to override
     * how a specific parameter type is produced from the live source — for
     * example, mapping {@code Player} to an Adventure-aware audience, or
     * exposing a domain-specific projection of the source state.
     *
     * <p>Resolution precedence: an {@code S}-identity match wins, then the
     * registered {@code SourceProvider} runs, then the
     * {@code source.origin()}-based default fires, then the
     * {@link ContextArgumentProvider} registry. Returning {@code null} from
     * the provider falls through to the origin default — useful for
     * conditional overrides.</p>
     *
     * <p>If only some sources have the view, such as players, wrap the
     * provider with {@link SourceProvider#onlyFor}: the others are then not
     * offered commands that need it.</p>
     *
     * @param type     the derived view type
     * @param provider the provider that materialises the view from the
     *                 live source instance
     * @param <R>      the derived view type
     * @return this builder for chaining
     */
    public <R> B sourceProvider(Class<R> type, SourceProvider<S, R> provider) {
        config.registerSourceProvider(type, provider);
        return (B) this;
    }

    /**
     * Type-overload for {@link #sourceProvider(Class, SourceProvider)} that
     * accepts a {@link Type} (e.g. a parameterised type built via
     * {@code TypeWrap}). Same precedence rules apply.
     *
     * @param type     the derived view type
     * @param provider the provider that materialises the view from the
     *                 live source instance
     * @param <R>      the derived view type
     * @return this builder for chaining
     */
    public <R> B sourceProvider(Type type, SourceProvider<S, R> provider) {
        config.registerSourceProvider(type, provider);
        return (B) this;
    }

    /**
     * Registers a parameter type and its associated resolver for parsing command arguments.
     *
     * @param <T>      The type of the parameter being registered.
     * @param type     The class representing the type of the parameter being resolved.
     * @param resolver The resolver to handle parsing for the specified parameter type.
     * @return The current instance of {@code ConfigBuilder}, allowing method chaining.
     */
    public <T> B argType(Type type, ArgumentType<S, T> resolver) {
        config.registerArgType(type, resolver);
        return (B) this;
    }

    /**
     * Registers an {@link ArgumentTypeHandler} to the configuration, allowing for custom handling
     * of argument types during command processing. This method enables the addition of custom
     * logic for resolving and managing argument types based on the provided handler implementation.
     *
     * @param handler the {@link ArgumentTypeHandler} instance that defines custom handling logic for argument types
     * @return the current instance of {@code ConfigBuilder} for method chaining and further configuration
     */
    public B argTypeHandler(ArgumentTypeHandler<S> handler) {
        config.registerArgTypeHandler(handler);
        return (B) this;
    }

    public B argTypes(Consumer<ArgumentTypesConfig<S>> consumer) {
        consumer.accept(new ArgumentTypesConfig<>(config));
        return (B) this;
    }

    /**
     * Applies a consumer function to the current configuration, allowing modifications
     * to be performed directly on the {@code ImperatConfig} instance.
     *
     * @param configConsumer a {@link Consumer} that takes the {@code ImperatConfig<S>} to apply changes.
     *                       The provided consumer may modify the configuration as needed.
     * @return the current {@code B} instance for fluent method chaining.
     */
    public B applyOnConfig(@NotNull Consumer<ImperatConfig<S>> configConsumer) {
        configConsumer.accept(config);
        return (B) this;
    }

    /**
     * Sets the default suggestion resolver for providing autocomplete suggestions
     * for command arguments or parameters in the configuration.
     *
     * @param suggestionProvider the {@link SuggestionProvider} implementation to be
     *                           used as the default resolver for suggestions
     * @return the current {@link ConfigBuilder} instance for method chaining
     */
    public B defaultSuggestionProvider(@NotNull SuggestionProvider<S> suggestionProvider) {
        config.setDefaultSuggestionProvider(suggestionProvider);
        return (B) this;
    }

    /**
     * Registers a placeholder with the configuration.
     *
     * @param placeholder the placeholder to be registered, containing the unique identifier
     *                    and the dynamic resolver logic that defines how it behaves.
     * @return the current {@link ConfigBuilder} instance for chaining further configuration.
     */
    // Placeholder
    public B placeholder(Placeholder placeholder) {
        config.registerPlaceholder(placeholder);
        return (B) this;
    }

    public B placeholders(Consumer<PlaceholdersConfig<S>> consumer) {
        consumer.accept(new PlaceholdersConfig<>(config));
        return (B) this;
    }

    /**
     * Sets the global default usage builder that will be used for all commands
     * that do not have their own specific usage builder configured.
     *
     * <p>The usage builder is responsible for constructing the usage/syntax data
     * structure that defines how a command should be used, including its arguments,
     * parameters, and expected format. This global default will be applied to all
     * commands registered through this builder unless they explicitly override it
     * with their own usage configuration.
     *
     * <p>This method follows the builder pattern and returns the current builder
     * instance to allow for method chaining.
     *
     * @param usage the {@link studio.mevera.imperat.command.CommandPathway.Builder} to use as the global default
     *              for building command usage/syntax data. Must not be {@code null}.
     * @return this builder instance for method chaining
     * @throws NullPointerException if {@code usage} is {@code null}
     *
     * @see studio.mevera.imperat.command.CommandPathway.Builder
     *
     * @since 1.0.0
     */
    public B globalDefaultPathwayBuilder(CommandPathway.Builder<S> usage) {
        config.setGlobalDefaultPathway(usage);
        return (B) this;
    }

    /**
     * Sets the instance factory used for creating instances of classes
     * during command processing and dependency resolution.
     *
     * @param instanceFactory the {@link InstanceFactory} implementation to be used
     *                        for instantiating classes. Must not be {@code null}.
     * @return this builder instance for method chaining
     * @throws NullPointerException if {@code instanceFactory} is {@code null}
     * @see InstanceFactory
     */
    public B instanceFactory(InstanceFactory<S> instanceFactory) {
        config.setInstanceFactory(instanceFactory);
        return (B) this;
    }

    /**
     * Sets the factory used to create an {@link studio.mevera.imperat.command.suggestions.AutoCompleter}
     * for each registered command.
     *
     * @param factory the factory to use
     * @return this builder instance for chaining
     */
    public B autoCompleterFactory(AutoCompleterFactory<S> factory) {
        config.setAutoCompleterFactory(factory);
        return (B) this;
    }

    public B execution(Consumer<ExecutionConfig<S>> consumer) {
        consumer.accept(new ExecutionConfig<>(config));
        return (B) this;
    }

    public B runtime(Consumer<RuntimeConfig<S>> consumer) {
        consumer.accept(new RuntimeConfig<>(config));
        return (B) this;
    }

    public <T> B visit(Function<ImperatConfig<S>, T> function, Consumer<T> consumer) {
        T result = function.apply(config);
        consumer.accept(result);
        return (B) this;
    }

    /**
     * Builds and returns the final configuration object based on the provided settings and definitions
     * within the builder. This method finalizes the configuration and ensures all dependencies
     * are properly resolved before returning the result.
     *
     * @return the fully constructed and finalized instance of type {@code I}
     */
    public abstract @NotNull I build();

}
