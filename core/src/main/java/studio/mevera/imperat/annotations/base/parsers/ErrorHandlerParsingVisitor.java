package studio.mevera.imperat.annotations.base.parsers;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.Imperat;
import studio.mevera.imperat.annotations.base.AnnotationParser;
import studio.mevera.imperat.annotations.base.element.ClassElement;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.annotations.base.element.selector.ElementSelector;
import studio.mevera.imperat.annotations.types.ExceptionHandler;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.util.ImperatDebugger;
import studio.mevera.imperat.util.asm.DefaultMethodCallerFactory;
import studio.mevera.imperat.util.asm.MethodCaller;

import java.util.HashSet;
import java.util.Set;

final class ErrorHandlerParsingVisitor<S extends CommandSource> extends CommandClassParser<S, Set<MethodCommandExceptionHandler<?, S>>> {

    ErrorHandlerParsingVisitor(
            Imperat<S> imperat,
            AnnotationParser<S> parser,
            ElementSelector<MethodElement> methodSelector
    ) {
        super(imperat, parser, methodSelector);
    }

    @SuppressWarnings("unchecked")
    public static <S extends CommandSource, E extends Throwable> @Nullable MethodCommandExceptionHandler<E, S> loadErrorHandler(
            ClassElement owner,
            MethodElement methodElement
    ) {
        var ann = methodElement.getAnnotation(ExceptionHandler.class);
        if (ann == null) {
            return null;
        }

        Class<E> exceptionType = (Class<E>) ann.value();
        try {
            MethodCaller.BoundMethodCaller caller = DefaultMethodCallerFactory.INSTANCE.createFor(methodElement.getElement())
                                                            .bindTo(owner.getObjectInstance());

            return new MethodCommandExceptionHandler<>(caller, exceptionType);
        } catch (Throwable e) {
            throw new IllegalStateException("Failed to create method caller for exception handler method '" + methodElement.getName() + "'", e);
        }
    }

    @Override
    public Set<MethodCommandExceptionHandler<?, S>> visitCommandClass(@NotNull ClassElement clazz) {
        Set<MethodCommandExceptionHandler<?, S>> throwableResolvers = new HashSet<>();
        for (var childElement : clazz.getChildren()) {
            if (!(childElement instanceof MethodElement methodElement)) {
                continue;
            }
            if (methodSelector.canBeSelected(imperat, parser, methodElement, false)) {
                try {
                    MethodCommandExceptionHandler<?, S> resolverLoaded = loadErrorHandler(clazz, methodElement);
                    if (resolverLoaded != null) {
                        throwableResolvers.add(resolverLoaded);
                    }
                } catch (IllegalStateException e) {
                    ImperatDebugger.warning(
                            "Failed to register throwable-method '" + methodElement.getName() + "' in class '" + clazz.getChildren() + "'");
                    imperat.config().getThrowablePrinter().print(e.getCause());
                }
            }
        }
        return throwableResolvers;
    }
}
