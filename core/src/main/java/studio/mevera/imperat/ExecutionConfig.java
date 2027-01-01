package studio.mevera.imperat;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.command.CommandCoordinator;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.internal.ContextFactory;
import studio.mevera.imperat.providers.SuggestionProvider;

import java.util.concurrent.Executor;

public final class ExecutionConfig<S extends CommandSource> {

    private final ImperatConfig<S> config;

    ExecutionConfig(ImperatConfig<S> config) {
        this.config = config;
    }

    public ExecutionConfig<S> commandPrefix(String commandPrefix) {
        config.setCommandPrefix(commandPrefix);
        return this;
    }

    public ExecutionConfig<S> globalCoordinator(CommandCoordinator<S> commandCoordinator) {
        config.setGlobalCommandCoordinator(commandCoordinator);
        return this;
    }

    /**
     * Sets the executor on which Imperat computes suggestions.
     *
     * @param suggestionExecutor the executor to use. With {@code Runnable::run}, a slow provider holds up the thread
     *                           that asks, which can be the main thread of a game server.
     * @return this config for chaining
     * @see ConfigBuilder#suggestionExecutor(Executor)
     * @since 4.5.0
     */
    public ExecutionConfig<S> suggestionExecutor(@NotNull Executor suggestionExecutor) {
        config.setSuggestionExecutor(suggestionExecutor);
        return this;
    }

    public ExecutionConfig<S> contextFactory(ContextFactory<S> contextFactory) {
        config.setContextFactory(contextFactory);
        return this;
    }

    public ExecutionConfig<S> defaultSuggestionProvider(@NotNull SuggestionProvider<S> suggestionProvider) {
        config.setDefaultSuggestionProvider(suggestionProvider);
        return this;
    }

    public ExecutionConfig<S> globalDefaultPathwayBuilder(CommandPathway.Builder<S> usage) {
        config.setGlobalDefaultPathway(usage);
        return this;
    }

    public ExecutionConfig<S> overlapOptionalParameterSuggestions(boolean overlap) {
        config.setOptionalParameterSuggestionOverlap(overlap);
        return this;
    }

    public ExecutionConfig<S> parsingMode(CommandParsingMode mode) {
        config.setCommandParsingMode(mode);
        return this;
    }
}
