package studio.mevera.imperat;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.processors.CommandPostProcessor;
import studio.mevera.imperat.command.processors.impl.DefaultProcessors;
import studio.mevera.imperat.command.returns.ResolverHandledFailure;
import studio.mevera.imperat.command.tree.ParsedNode;
import studio.mevera.imperat.context.ArgumentInput;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.context.ExecutionResult;
import studio.mevera.imperat.context.internal.FutureFailures;
import studio.mevera.imperat.events.types.CommandPostProcessEvent;
import studio.mevera.imperat.events.types.CommandPreProcessEvent;
import studio.mevera.imperat.exception.InvalidSyntaxException;
import studio.mevera.imperat.exception.PermissionDeniedException;
import studio.mevera.imperat.exception.UnknownCommandException;
import studio.mevera.imperat.permissions.PermissionHolder;
import studio.mevera.imperat.util.ImperatDebugger;
import studio.mevera.imperat.util.Pair;
import studio.mevera.imperat.util.UsageFormatting;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

final class ImperatExecutor<S extends CommandSource> {

    private final Imperat<S> imperat;
    private final ImperatConfig<S> config;
    private final CommandPostProcessor<S> confirmationProcessor = DefaultProcessors.confirmationProcessor();
    private final CommandPostProcessor<S> cooldownProcessor = DefaultProcessors.cooldownProcessor();

    ImperatExecutor(Imperat<S> imperat, ImperatConfig<S> config) {
        this.imperat = imperat;
        this.config = config;
    }

    private static PermissionHolder deniedPermissionHolder(PermissionHolder denied, PermissionHolder fallback) {
        return denied == null ? fallback : denied;
    }

    @NotNull ExecutionResult<S> execute(@NotNull CommandContext<S> context) {
        Preparation<S> preparation;
        try {
            context.command().visualizeTree();
            preparation = prepare(context);
        } catch (Throwable ex) {
            return failed(ex, context);
        }
        return switch (preparation) {
            case Aborted<S> aborted -> aborted.result();
            case Ready<S> ready -> runHandler(ready, context);
        };
    }

    private ExecutionResult<S> runHandler(Ready<S> ready, CommandContext<S> context) {
        try {
            ready.pathway().execute(imperat, context.source(), ready.executionContext());
        } catch (Throwable ex) {
            return handlerFailed(ex, ready, context);
        }
        return ExecutionResult.of(ready.executionContext(), context);
    }

    @NotNull CompletionStage<ExecutionResult<S>> executeAsync(@NotNull CommandContext<S> context) {
        Preparation<S> preparation;
        try {
            context.command().visualizeTree();
            preparation = prepare(context);
        } catch (Throwable ex) {
            return CompletableFuture.completedFuture(failed(ex, context));
        }
        return switch (preparation) {
            case Aborted<S> aborted -> CompletableFuture.completedFuture(aborted.result());
            case Ready<S> ready -> runHandlerAsync(ready, context);
        };
    }

    private CompletionStage<ExecutionResult<S>> runHandlerAsync(Ready<S> ready, CommandContext<S> context) {
        try {
            return ready.pathway()
                           .executeAsync(imperat, context.source(), ready.executionContext())
                           .handle((ignored, error) -> resultOf(error, ready, context));
        } catch (Throwable ex) {
            return CompletableFuture.completedFuture(handlerFailed(ex, ready, context));
        }
    }

    private ExecutionResult<S> resultOf(@Nullable Throwable error, Ready<S> ready, CommandContext<S> context) {
        if (error == null) {
            return ExecutionResult.of(ready.executionContext(), context);
        }
        ResolverHandledFailure handledByResolver = ResolverHandledFailure.in(error);
        if (handledByResolver != null) {
            return ExecutionResult.failure(handledByResolver.getCause(), context);
        }
        return handlerFailed(unwrap(error), ready, context);
    }

    /** The handler may have let a failure escape that the source has already been told about. */
    private ExecutionResult<S> handlerFailed(Throwable error, Ready<S> ready, CommandContext<S> context) {
        return FutureFailures.handlingErrorOf(ready.executionContext(), () -> failed(error, context));
    }

    private ExecutionResult<S> failed(Throwable error, CommandContext<S> context) {
        config.handleExecutionError(error, context, BaseImperat.class, "execute(CommandContext<S> context)");
        return ExecutionResult.failure(error, context);
    }

    private static Throwable unwrap(Throwable error) {
        return error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
    }

    @NotNull CompletionStage<ExecutionResult<S>> executeAsync(
            @NotNull S source,
            @NotNull Command<S> command,
            @NotNull String commandName,
            String[] rawInput
    ) {
        return staged(() -> executeAsync(createContext(source, command, commandName, rawInput)));
    }

    @NotNull CompletionStage<ExecutionResult<S>> executeAsync(@NotNull S source, @NotNull String commandName, String[] rawInput) {
        return staged(() -> executeAsync(source, requireCommand(commandName), commandName, rawInput));
    }

    @NotNull CompletionStage<ExecutionResult<S>> executeAsync(
            @NotNull S sender, @NotNull String commandName, @NotNull String rawArgsOneLine
    ) {
        return executeAsync(sender, commandName, rawArgsOneLine.split(" "));
    }

    @NotNull CompletionStage<ExecutionResult<S>> executeAsync(@NotNull S sender, @NotNull String line) {
        return staged(() -> {
            CommandLine parsed = CommandLine.parse(line);
            return executeAsync(sender, parsed.commandName(), parsed.arguments());
        });
    }

    private <T> CompletionStage<T> staged(Supplier<CompletionStage<T>> invocation) {
        try {
            return invocation.get();
        } catch (RuntimeException ex) {
            return CompletableFuture.failedFuture(ex);
        }
    }

    private Command<S> requireCommand(String commandName) {
        Command<S> command = imperat.getCommand(commandName);
        if (command == null) {
            throw new UnknownCommandException(commandName);
        }
        return command;
    }

    private CommandContext<S> createContext(S source, Command<S> command, String commandName, String[] rawInput) {
        return config.getContextFactory()
                       .createContext(imperat, source, command, commandName, ArgumentInput.parse(rawInput));
    }

    @NotNull ExecutionResult<S> execute(
            @NotNull S source,
            @NotNull Command<S> command,
            @NotNull String commandName,
            String[] rawInput
    ) {
        return execute(createContext(source, command, commandName, rawInput));
    }

    @NotNull ExecutionResult<S> execute(@NotNull S source, @NotNull String commandName, String[] rawInput) {
        return execute(source, requireCommand(commandName), commandName, rawInput);
    }

    @NotNull ExecutionResult<S> execute(@NotNull S sender, @NotNull String commandName, @NotNull String rawArgsOneLine) {
        return execute(sender, commandName, rawArgsOneLine.split(" "));
    }

    @NotNull ExecutionResult<S> execute(@NotNull S sender, @NotNull String line) {
        CommandLine parsed = CommandLine.parse(line);
        return execute(sender, parsed.commandName(), parsed.arguments());
    }

    /** Runs every stage that precedes the handler. */
    private Preparation<S> prepare(CommandContext<S> context) throws Throwable {
        Command<S> command = context.command();
        S source = context.source();

        Pair<PermissionHolder, Boolean> commandPermissionResult = config.getPermissionChecker().checkPermission(source, command);
        if (!commandPermissionResult.right()) {
            throw new PermissionDeniedException(
                    command.getName(),
                    command.getDefaultPathway(),
                    deniedPermissionHolder(command, commandPermissionResult.left())
            );
        }
        // Processors are mandatory stages, so they run here rather than as event listeners:
        // the event bus isolates listener failures, which would let a rejected command continue.
        command.preProcess(context);

        var preProcessEvent = new CommandPreProcessEvent<>(command, context);
        imperat.publishEvent(preProcessEvent);
        if (preProcessEvent.isCancelled()) {
            ImperatDebugger.debug("Execution of command '%s' was cancelled by a CommandPreProcessEvent.", command.getName());
            return new Aborted<>(ExecutionResult.failure(context));
        }

        ExecutionContext<S> executionContext = config.getContextFactory().createExecutionContext(
                context,
                null,
                command
        );
        var treeMatch = command.execute(executionContext);
        var parsedNodes = treeMatch.parsedNodes();
        Command<S> terminalCommand = treeMatch.command();
        CommandPathway<S> detectedPathway = treeMatch.pathway();
        if (detectedPathway == null) {
            String invalidUsage = UsageFormatting.formatInput(
                    config.commandPrefix(),
                    context.getRootCommandLabelUsed(),
                    context.arguments().join(" ")
            );
            throw new InvalidSyntaxException(invalidUsage, command.tree().getClosestPathwayToContext(context, treeMatch));
        }

        executionContext.setDetectedPathway(detectedPathway);
        executionContext.setLastUsedCommand(terminalCommand);
        executionContext.setTreeMatch(treeMatch);

        final Optional<Pair<ParsedNode<S>, Argument<S>>> inAccessibleNode = parsedNodes.stream().map((n) -> {
            var argOpt = n.findInAccessibleArgument(config, source);
            return argOpt.map(argument -> new Pair<>(n, argument)).orElse(null);
        }).filter(Objects::nonNull).findFirst();

        if (inAccessibleNode.isPresent() || !config.getPermissionChecker().hasPermission(source, detectedPathway)) {
            var inAccessible = inAccessibleNode.orElse(null);
            PermissionHolder holder = inAccessible == null ? detectedPathway : inAccessible.right();
            throw new PermissionDeniedException(
                    command.getName(),
                    detectedPathway,
                    holder
            );
        }

        executionContext.parse(parsedNodes);

        command.postProcess(executionContext);

        var postProcessEvent = new CommandPostProcessEvent<>(command, executionContext);
        imperat.publishEvent(postProcessEvent);

        if (!postProcessEvent.isCancelled()) {
            // Last mandatory stages, so a cancelled invocation neither asks for a confirmation nor consumes the cooldown.
            // Only a confirmed invocation starts the cooldown.
            confirmationProcessor.process(executionContext);
            cooldownProcessor.process(executionContext);
            ImperatDebugger.debug("Executing command '%s' for source '%s'", command.getName(), source.name());
            return new Ready<>(detectedPathway, executionContext);
        }
        ImperatDebugger.debug("Execution of command '%s' was cancelled by a CommandPostProcessEvent.", command.getName());
        return new Aborted<>(ExecutionResult.failure(executionContext));
    }

    private sealed interface Preparation<S extends CommandSource> {
    }

    private record Ready<S extends CommandSource>(CommandPathway<S> pathway, ExecutionContext<S> executionContext)
            implements Preparation<S> {
    }

    private record Aborted<S extends CommandSource>(ExecutionResult<S> result) implements Preparation<S> {
    }

    private record CommandLine(String commandName, String[] arguments) {

        static CommandLine parse(String line) {
            if (line.isBlank()) {
                throw new UnknownCommandException(line);
            }
            String[] parts = line.split(" ");
            return new CommandLine(parts[0], Arrays.copyOfRange(parts, 1, parts.length));
        }
    }
}
