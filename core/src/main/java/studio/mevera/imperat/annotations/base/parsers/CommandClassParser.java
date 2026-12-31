package studio.mevera.imperat.annotations.base.parsers;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.CommandParsingMode;
import studio.mevera.imperat.Imperat;
import studio.mevera.imperat.annotations.base.AnnotationParser;
import studio.mevera.imperat.annotations.base.element.ClassElement;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.annotations.base.element.ParseElement;
import studio.mevera.imperat.annotations.base.element.selector.ElementSelector;
import studio.mevera.imperat.annotations.base.element.selector.MethodRules;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.DuplicateCommandException;
import studio.mevera.imperat.exception.InvalidCommandClassException;

import java.util.Set;
import java.util.function.Supplier;

/**
 * Visits each element in a {@link ClassElement}
 *
 * @param <S> the command source
 */
public abstract class CommandClassParser<S extends CommandSource, R> {

    public final static ElementSelector<MethodElement> ERROR_HANDLING_METHOD_SELECTOR =
            ElementSelector.<MethodElement>create()
                    .addRule(MethodRules.HAS_EXCEPTION_HANDLER_ANNOTATION)
                    .addRule(MethodRules.HAS_EXCEPTION_HANDLER_PARAMS_IN_ORDER);

    protected final Imperat<S> imperat;
    protected final AnnotationParser<S> parser;
    protected final ElementSelector<MethodElement> methodSelector;

    protected CommandClassParser(
            Imperat<S> imperat,
            AnnotationParser<S> parser,
            ElementSelector<MethodElement> methodSelector
    ) {
        this.imperat = imperat;
        this.parser = parser;
        this.methodSelector = methodSelector;
    }

    public static <S extends CommandSource> CommandClassParser<S, Set<Command<S>>> newCommandParsingVisitor(
        Imperat<S> imperat,
        AnnotationParser<S> parser
    ) {
        CommandParsingMode mode = imperat.config().getCommandParsingMode();

        return switch (mode) {
            case KOTLIN -> createKotlinVisitorReflectively(imperat, parser);
            case JAVA -> new CommandElementParser<>(
                imperat,
                parser,
                ElementSelector.<MethodElement>create()
                        .addRule(MethodRules.IS_PUBLIC)
                //.addRule(MethodRules.HAS_LEAST_ONLY_ONE_MAIN_ANNOTATION)
            );
        };
    }

    public static <S extends CommandSource> CommandClassParser<S, Set<MethodCommandExceptionHandler<?, S>>> newThrowableParsingVisitor(
            Imperat<S> imperat,
            AnnotationParser<S> parser
    ) {
        return new ErrorHandlerParsingVisitor<>(
                imperat,
                parser,
                ERROR_HANDLING_METHOD_SELECTOR
        );
    }

    @SuppressWarnings("unchecked")
    private static <S extends CommandSource> CommandClassParser<S, Set<Command<S>>> createKotlinVisitorReflectively(
        Imperat<S> imperat,
        AnnotationParser<S> parser
    ) {
        try {
            Class.forName("kotlin.coroutines.Continuation");
            Class.forName("kotlin.reflect.KFunction");
            Class<?> factory = Class.forName(
                    "studio.mevera.imperat.annotations.base.parsers.KotlinCommandParsingVisitorFactory"
            );
            return (CommandClassParser<S, Set<Command<S>>>)
                factory
                    .getMethod("create", Imperat.class, AnnotationParser.class)
                    .invoke(null, imperat, parser);
        } catch (ReflectiveOperationException | NoClassDefFoundError e) {
            throw new IllegalStateException(
                "Kotlin support requested but Kotlin runtime is unavailable, make sure you've also added kotlin-reflect.",
                e
            );
        }
    }

    /** Names the element a problem was found in, unless a part of that element has been named already. */
    static <T> T parsePart(ParseElement<?> element, Supplier<T> parsing) {
        try {
            return parsing.get();
        } catch (InvalidCommandClassException | DuplicateCommandException ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new InvalidCommandClassException(element, ex);
        }
    }

    public abstract R visitCommandClass(
            @NotNull ClassElement clazz
    ) throws Exception;

    /**
     * Takes back what the last visited class has added to commands that were registered before it.
     * Called when that class cannot be parsed, or a command it declares cannot be registered.
     *
     * @since 4.5.0
     */
    @ApiStatus.Internal
    public void discardLastClass() {
    }

}
