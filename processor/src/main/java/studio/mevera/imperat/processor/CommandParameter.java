package studio.mevera.imperat.processor;

import static studio.mevera.imperat.processor.ImperatAnnotations.FLAG;
import static studio.mevera.imperat.processor.ImperatAnnotations.NAMED;
import static studio.mevera.imperat.processor.ImperatAnnotations.SWITCH;
import static studio.mevera.imperat.processor.ImperatAnnotations.find;
import static studio.mevera.imperat.processor.ImperatAnnotations.has;
import static studio.mevera.imperat.processor.ImperatAnnotations.hasAny;
import static studio.mevera.imperat.processor.ImperatAnnotations.strings;

import java.util.List;
import java.util.stream.Stream;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;

/** A parameter of a command method, as the {@code ParameterElement} of core sees it. */
record CommandParameter(VariableElement element) {

    TypeMirror type() {
        return element.asType();
    }

    /** Whether the value comes from the context instead of the input. */
    boolean isContextResolved() {
        return has(element, ImperatAnnotations.CONTEXT)
                       || type() instanceof DeclaredType declared && has(declared.asElement(), ImperatAnnotations.CONTEXT)
                       || element.getAnnotationMirrors().stream()
                                  .anyMatch(mirror -> has(mirror.getAnnotationType().asElement(), ImperatAnnotations.CONTEXT));
    }

    boolean isInherited() {
        return has(element, ImperatAnnotations.INHERITED_ARG);
    }

    boolean isFlag() {
        return hasAny(element, FLAG, SWITCH);
    }

    /** Whether the parameter takes the next word of the input: it is neither a flag nor provided by something else. */
    boolean isPositional() {
        return !isFlag() && !isInherited() && !isContextResolved();
    }

    boolean isOptional() {
        return hasAny(element, ImperatAnnotations.OPTIONAL, ImperatAnnotations.DEFAULT, ImperatAnnotations.DEFAULT_PROVIDER)
                       || isFlag();
    }

    /** The name from the annotations, or {@code null} if the one in the source is used. */
    String declaredName() {
        return Stream.of(NAMED, FLAG, SWITCH)
                       .filter(annotation -> has(element, annotation))
                       .findFirst()
                       .map(this::firstName)
                       .orElse(null);
    }

    private String firstName(String annotation) {
        List<String> names = strings(find(element, annotation));
        return names.isEmpty() ? "" : names.getFirst();
    }

    String name() {
        String declared = declaredName();
        return declared == null ? sourceName() : declared;
    }

    String sourceName() {
        return element.getSimpleName().toString();
    }

    /** The name of the flag or switch, followed by its other names, which are all of its own if it has {@code @Named}. */
    List<String> flagNames() {
        AnnotationMirror flag = has(element, FLAG) ? find(element, FLAG) : find(element, SWITCH);
        return Stream.concat(Stream.of(name()), strings(flag).stream()).distinct().toList();
    }

    /** What is inside a {@code java.util.Optional}, or the type itself. */
    TypeMirror valueType() {
        return type() instanceof DeclaredType declared
                       && declared.asElement() instanceof TypeElement type
                       && type.getQualifiedName().contentEquals("java.util.Optional")
                       && declared.getTypeArguments().size() == 1
                       ? declared.getTypeArguments().getFirst()
                       : type();
    }
}
