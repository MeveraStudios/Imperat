package studio.mevera.imperat.annotations.base;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.Imperat;
import studio.mevera.imperat.annotations.base.element.ClassElement;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.command.CommandExecution;
import studio.mevera.imperat.command.returns.ResolverHandledFailure;
import studio.mevera.imperat.command.returns.ReturnResolver;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.util.TypeUtility;
import studio.mevera.imperat.util.asm.DefaultMethodCallerFactory;
import studio.mevera.imperat.util.asm.MethodCaller;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

@ApiStatus.Internal
public class MethodCommandExecutor<S extends CommandSource> implements CommandExecution<S> {

    private final Imperat<S> dispatcher;
    private final MethodElement method;
    private final MethodCaller.BoundMethodCaller boundMethodCaller;

    private MethodCommandExecutor(
            Imperat<S> dispatcher,
            MethodElement method
    ) {

        try {
            this.dispatcher = dispatcher;
            this.method = method;

            ClassElement methodOwner = method.getParent();
            boundMethodCaller = DefaultMethodCallerFactory.INSTANCE.createFor(method.getElement()).bindTo(methodOwner.getObjectInstance());
        } catch (Throwable e) {
            throw new RuntimeException(e);
        }
        //this.helpAnnotation = help;
    }

    public MethodCommandExecutor(
            MethodCommandExecutor<S> executor
    ) {
        this(executor.dispatcher, executor.method);
    }

    public static <S extends CommandSource> MethodCommandExecutor<S> of(
            Imperat<S> imperat,
            MethodElement method
    ) {
        return new MethodCommandExecutor<>(imperat, method);
    }


    /**
     * Executes the command's actions, without waiting for a stage that the method returns. A failure of
     * that stage goes to the error handling as soon as it happens.
     *
     * @param source  the source/sender of this command
     * @param context the context of the command
     */
    @Override
    public void execute(S source, ExecutionContext<S> context) throws CommandException {
        reportFailure(context, executeAsync(source, context));
    }

    @Override
    public CompletionStage<Void> executeAsync(S source, ExecutionContext<S> context) throws CommandException {
        var arguments = this.prepareArguments(context);

        Object returned = boundMethodCaller.call(arguments);
        if (method.getReturnType() == void.class) {
            return CompletableFuture.completedFuture(null);
        }

        ReturnResolver<S, Object> returnResolver = context.imperatConfig().getReturnResolver(method);
        if (returnResolver == null) {
            return completionOf(returned, false);
        }

        if (!TypeUtility.matches(returnResolver.getType(), method.getReturnType())) {
            throw new IllegalStateException(
                    "The return resolver '%s' for method '%s' is not compatible with the method's return type".formatted(
                            returnResolver.getClass().getTypeName(),
                            method.getElement().getName()
                    ));
        }

        returnResolver.handle(context, method, returned);
        return completionOf(returned, true);
    }

    /**
     * Follows what the method returned.
     *
     * @param returned what the method returned
     * @param resolved whether a {@link ReturnResolver} deals with it, and so with its failure
     * @return a stage of its own, so that nobody can complete or cancel the one of the method. It fails with the
     *         cause that a {@link CompletionException} wraps
     */
    protected static CompletionStage<Void> completionOf(@Nullable Object returned, boolean resolved) {
        if (!(returned instanceof CompletionStage<?> stage)) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> completion = new CompletableFuture<>();
        stage.whenComplete((ignored, error) -> {
            if (error == null) {
                completion.complete(null);
                return;
            }
            Throwable cause = unwrap(error);
            completion.completeExceptionally(resolved ? new ResolverHandledFailure(cause) : cause);
        });
        return completion;
    }

    /** Tells the error handling about a failure that nobody waits for, unless a {@link ReturnResolver} deals with it. */
    protected static <S extends CommandSource> void reportFailure(ExecutionContext<S> context, CompletionStage<Void> completion) {
        completion.whenComplete((ignored, error) -> {
            if (error == null || error instanceof ResolverHandledFailure) {
                return;
            }
            var config = context.imperatConfig();
            try {
                config.handleExecutionError(error, context, MethodCommandExecutor.class, "execute");
            } catch (Throwable brokenHandler) {
                // Nobody else would see it on the thread that completed the stage.
                config.getThrowablePrinter().print(brokenHandler);
            }
        });
    }

    private static Throwable unwrap(Throwable error) {
        Throwable cause = error;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    public Object[] prepareArguments(@NotNull ExecutionContext<@NotNull S> context) throws CommandException {
        return AnnotationHelper.loadParameterInstances(dispatcher, context.source(), context, method);
    }

    public MethodElement getMethodElement() {
        return method;
    }

    public MethodCaller.BoundMethodCaller getBoundMethodCaller() {
        return boundMethodCaller;
    }
}
