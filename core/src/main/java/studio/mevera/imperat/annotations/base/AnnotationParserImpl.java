package studio.mevera.imperat.annotations.base;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.Imperat;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.annotations.base.element.selector.ElementSelector;
import studio.mevera.imperat.annotations.base.element.selector.MethodRules;
import studio.mevera.imperat.annotations.base.element.selector.Rule;
import studio.mevera.imperat.annotations.base.parsers.CommandClassParser;
import studio.mevera.imperat.annotations.base.parsers.MethodCommandExceptionHandler;
import studio.mevera.imperat.annotations.types.Processor;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.context.CommandSource;

import java.lang.annotation.Annotation;
import java.util.Set;

@ApiStatus.Internal
final class AnnotationParserImpl<S extends CommandSource> extends AnnotationParser<S> {

    final AnnotationRegistry annotationRegistry;
    private final ElementSelector<MethodElement> methodSelector;
    private final CommandClassParser<S, Set<Command<S>>> commandParsingVisitor;
    private final CommandClassParser<S, Set<MethodCommandExceptionHandler<?, S>>> throwableHandlerVisitor;

    AnnotationParserImpl(Imperat<S> dispatcher) {
        super(dispatcher);
        this.annotationRegistry = new AnnotationRegistry();

        // Selects every method that declares a part of a command. Whether it can be one is up to the
        // command parser, which rejects the class if not.
        this.methodSelector = ElementSelector.create();
        methodSelector.addRule(
                Rule.buildForMethod()
                        .condition((imperat, registry, method) ->
                                           MethodRules.HAS_A_MAIN_ANNOTATION.test(imperat, registry, method)
                                                   || method.isAnnotationPresent(Processor.class)
                                                   || MethodRules.HAS_EXCEPTION_HANDLER_ANNOTATION.test(imperat, registry, method)
                        )
                        .build()
        );

        this.commandParsingVisitor = CommandClassParser.newCommandParsingVisitor(dispatcher, this);
        this.throwableHandlerVisitor = CommandClassParser.newThrowableParsingVisitor(dispatcher, this);
    }


    @Override
    public <T> void parseCommandClass(T instance) {
        //loading dependency
        AnnotationReader<S> reader = AnnotationReader.read(imperat, methodSelector, this, instance);
        reader.acceptCommandsParsing(commandParsingVisitor);
    }

    @Override
    public <T> void parseGlobalErrorHandlersFrom(T instance) {
        AnnotationReader<S> reader = AnnotationReader.read(imperat, CommandClassParser.ERROR_HANDLING_METHOD_SELECTOR, this, instance);
        reader.acceptThrowableResolversParsing(throwableHandlerVisitor);
    }


    /**
     * Registers a valueType of annotations so that it can be
     * detected by {@link AnnotationReader} , it's useful as it allows that valueType of annotation
     * to be recognized as a true Imperat-related annotation to be used in something like checking if a
     * {@link Argument} is annotated and checks for the annotations it has.
     *
     * @param type the valueType of annotation
     */
    @SafeVarargs
    @Override
    public final void registerAnnotations(Class<? extends Annotation>... type) {
        annotationRegistry.registerAnnotationTypes(type);
    }


    /**
     * Registers {@link AnnotationReplacer}
     *
     * @param type     the valueType to replace the annotation by
     * @param replacer the replacer
     */
    @Override
    public <A extends Annotation> void registerAnnotationReplacer(Class<A> type, AnnotationReplacer<A> replacer) {
        annotationRegistry.registerAnnotationReplacer(type, replacer);
    }

    /**
     * Checks the internal registry whether the valueType of annotation entered is known/registered or not.
     *
     * @param annotationType the valueType of annotation to enter
     * @return whether the valueType of annotation entered is known/registered or not.
     */
    @Override
    public boolean isKnownAnnotation(Class<? extends Annotation> annotationType) {
        return annotationRegistry.isRegisteredAnnotation(annotationType);
    }

    /**
     * Checks if the specific valueType of annotation entered has a {@link AnnotationReplacer}
     * for it in the internal registry for replacers
     *
     * @param type the valueType of annotation entered
     * @return Whether there's an annotation replacer for the valueType entered.
     */
    @Override
    public boolean hasAnnotationReplacerFor(Class<? extends Annotation> type) {
        return annotationRegistry.hasReplacerFor(type);
    }

    /**
     * Fetches the {@link AnnotationReplacer} mapped to the entered annotation valueType.
     *
     * @param type the valueType of annotation
     * @return the {@link AnnotationReplacer} mapped to the entered annotation valueType.
     */
    @Override
    public <A extends Annotation> @Nullable AnnotationReplacer<A> getAnnotationReplacer(Class<A> type) {
        return annotationRegistry.getAnnotationReplacer(type);
    }

    @Override AnnotationRegistry getAnnotationRegistry() {
        return annotationRegistry;
    }

}
