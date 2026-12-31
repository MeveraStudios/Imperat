package studio.mevera.imperat.command.returns;

import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;

import java.lang.reflect.Type;
import java.util.concurrent.CompletionStage;

/**
 * An interface that represents a way to handle a returned value from a method
 * that does is NOT void. (doesn't return void).
 * This is useful when you want your annotated command methods to return values and
 * those values should be handled in a certain way when returned (after the method's invocation).
 *
 * @param <S> the source type
 * @param <T> the type of value to return
 */
public interface ReturnResolver<S extends CommandSource, T> {

    /**
     * Handles the return value of a command.
     *
     * <p>A resolver that gets a {@link CompletionStage} is also responsible for its failure. Imperat does not
     * report it, because it cannot know whether the resolver does. To get the usual error handling, call
     * {@link ImperatConfig#handleExecutionError}. {@code Imperat.executeAsync} still waits for the stage, and
     * its result holds the failure.</p>
     *
     * @param context The execution context of the command.
     * @param method  The method element of the command.
     * @param value   The return value of the command.
     */
    void handle(ExecutionContext<S> context, MethodElement method, T value);

    /**
     * Returns the type of the return value.
     *
     * @return The type of the return value.
     */
    Type getType();

}
