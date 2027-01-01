package studio.mevera.imperat.annotations.parameters;

import studio.mevera.imperat.command.arguments.StringMode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import studio.mevera.imperat.annotations.base.element.ParameterElement;
import studio.mevera.imperat.annotations.base.element.ParseElement;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.FlagArgument;
import studio.mevera.imperat.command.arguments.InputArgument;
import studio.mevera.imperat.command.arguments.NumericArgument;
import studio.mevera.imperat.context.CommandSource;

import java.lang.annotation.Annotation;
import java.util.Collection;
import java.util.List;

public final class AnnotationArgumentDecorator<S extends CommandSource> extends InputArgument<S> implements AnnotatedArgument<S> {

    private final Argument<S> parameter;
    private final ParameterElement element;

    AnnotationArgumentDecorator(Argument<S> parameter, ParameterElement element) {
        super(
                parameter.getName(), parameter.type(), parameter.getPermissionsData(),
                parameter.getDescription(), parameter.isOptional(),
                parameter.isFlag(), parameter.isGreedy(),
                parameter.getDefaultValueSupplier(), parameter.getSuggestionResolver()
        );
        this.parameter = parameter;
        this.element = element;
        for (var validator : parameter.getValidators()) {
            this.addValidator(validator);
        }
    }

    public static <S extends CommandSource> AnnotationArgumentDecorator<S> decorate(
            Argument<S> parameter,
            ParameterElement element
    ) {
        return new AnnotationArgumentDecorator<>(parameter, element);
    }

    @Override
    public @Nullable StringMode stringMode() {
        return parameter.stringMode();
    }

    @Override
    public @NotNull ParseElement<?> getParsedElement() {
        return element;
    }

    /**
     * Get the instance of specific annotation
     *
     * @param clazz the valueType of annotation
     * @return the specific instance of an annotation of a certain valueType {@linkplain A}
     */
    @Override
    public <A extends Annotation> @Nullable A getAnnotation(Class<A> clazz) {
        return element.getAnnotation(clazz);
    }

    /**
     * @return the annotations associated with this parameter
     */
    @Override
    @Unmodifiable
    public Collection<? extends Annotation> getAnnotations() {
        return List.of(element.getAnnotations());
    }

    /**
     * Formats the usage parameter*
     *
     * @return the formatted parameter
     */
    @Override
    public String format() {
        return parameter.format();
    }

    /**
     * Casts the parameter to a flag parameter
     *
     * @return the parameter as a flag
     */
    @Override
    public FlagArgument<S> asFlagParameter() {
        return parameter.asFlagParameter();
    }

    /**
     * @return checks whether this parameter is a flag
     */
    @Override
    public boolean isFlag() {
        return parameter.isFlag();
    }

    @Override
    public NumericArgument<S> asNumeric() {
        return parameter.asNumeric();
    }
}
