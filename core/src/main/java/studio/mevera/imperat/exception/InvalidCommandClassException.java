package studio.mevera.imperat.exception;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.annotations.base.element.ClassElement;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.annotations.base.element.ParameterElement;
import studio.mevera.imperat.annotations.base.element.ParseElement;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Thrown when an annotated command class is registered and a part of it cannot be turned into a
 * command. The message names the class, the method and the parameter as far as they are known,
 * followed by the reason. The {@linkplain #getCause() cause} is the original problem.
 *
 * @since 4.5.0
 */
public final class InvalidCommandClassException extends RuntimeException {

    private final transient ParseElement<?> element;

    /**
     * @param element the class, method or parameter that is broken
     * @param cause   what is wrong with it
     */
    public InvalidCommandClassException(@NotNull ParseElement<?> element, @NotNull Throwable cause) {
        super("Cannot register command " + describe(element) + ": " + reasonOf(cause), cause);
        this.element = element;
    }

    /**
     * @return the class, method or parameter that is broken
     */
    public ParseElement<?> getElement() {
        return element;
    }

    private static String describe(ParseElement<?> element) {
        return switch (element) {
            case ClassElement clazz -> "class '" + clazz.getName() + "'";
            case MethodElement method -> describe(method.getParent()) + ", method '" + signatureOf(method) + "'";
            case ParameterElement parameter -> {
                ParseElement<?> method = parameter.getParent();
                yield (method == null ? "" : describe(method) + ", ") + "parameter '" + parameter.getName() + "'";
            }
        };
    }

    /** With the parameter types, as several methods of a class may share a name. */
    private static String signatureOf(MethodElement method) {
        return Arrays.stream(method.getElement().getParameterTypes())
                       .map(Class::getSimpleName)
                       .collect(Collectors.joining(", ", method.getName() + "(", ")"));
    }

    private static String reasonOf(Throwable cause) {
        return cause.getMessage() == null ? cause.toString() : cause.getMessage();
    }
}
