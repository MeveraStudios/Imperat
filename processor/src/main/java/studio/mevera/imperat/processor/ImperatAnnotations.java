package studio.mevera.imperat.processor;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;

/** Reads the annotations of Imperat by their name, so that the processor does not need its classes. */
final class ImperatAnnotations {

    static final String PACKAGE = "studio.mevera.imperat.annotations.types";

    static final String ROOT_COMMAND = "RootCommand";
    static final String SUB_COMMAND = "SubCommand";
    static final String PATHWAY_COMMAND = "PathwayCommand";
    static final String EXTERNAL_SUB_COMMAND = "ExternalSubCommand";
    static final String EXECUTE = "Execute";
    static final String PROCESSOR = "Processor";
    static final String EXCEPTION_HANDLER = "ExceptionHandler";
    static final String EXPLICIT_RETURN_RESOLVER = "ExplicitReturnResolver";
    static final String DEPENDENCY = "Dependency";
    static final String COOLDOWN = "Cooldown";
    static final String CONFIRM = "Confirm";
    static final String SHORTCUT = "Shortcut";
    static final String NAMED = "Named";
    static final String FLAG = "Flag";
    static final String SWITCH = "Switch";
    static final String GREEDY = "Greedy";
    static final String READ_AS = "ReadAs";
    static final String OPTIONAL = "Optional";
    static final String DEFAULT = "Default";
    static final String DEFAULT_PROVIDER = "DefaultProvider";
    static final String RANGE = "Range";
    static final String ARG_TYPE = "ArgType";
    static final String INHERITED_ARG = "InheritedArg";
    static final String CONTEXT = "Context";

    /** What javac makes of a constant that does not exist. It reports that itself. */
    private static final String UNRESOLVED = "<error>";

    private ImperatAnnotations() {
    }

    static boolean has(Element element, String annotation) {
        return find(element, annotation) != null;
    }

    static boolean hasAny(Element element, String... annotations) {
        return Stream.of(annotations).anyMatch(annotation -> has(element, annotation));
    }

    /** The annotation of that simple name, or {@code null}. */
    static AnnotationMirror find(Element element, String annotation) {
        return findQualified(element, PACKAGE + "." + annotation);
    }

    private static AnnotationMirror findQualified(Element element, String name) {
        for (AnnotationMirror mirror : element.getAnnotationMirrors()) {
            if (nameOf(mirror).equals(name)) {
                return mirror;
            }
        }
        return null;
    }

    /**
     * Whether an annotation replacer may add other annotations to the element. It is registered at runtime, for an
     * annotation of the plugin, which has to be available at runtime too.
     */
    static boolean mayBeReplaced(Element element) {
        return element.getAnnotationMirrors().stream().anyMatch(ImperatAnnotations::mayHaveReplacer);
    }

    private static boolean mayHaveReplacer(AnnotationMirror mirror) {
        Element type = mirror.getAnnotationType().asElement();
        if (mirror.getAnnotationType().getKind() == TypeKind.ERROR) {
            return true;
        }
        if (isOfLibrary(mirror)) {
            return false;
        }
        AnnotationMirror retention = findQualified(type, "java.lang.annotation.Retention");
        return retention != null
                       && value(retention, "value").map(AnnotationValue::getValue).orElse(null) instanceof VariableElement policy
                       && policy.getSimpleName().contentEquals("RUNTIME");
    }

    /** Whether the annotation belongs to Java, Kotlin or Imperat itself. */
    static boolean isOfLibrary(AnnotationMirror mirror) {
        String name = nameOf(mirror);
        return name.startsWith("java.") || name.startsWith("kotlin.")
                       || packageOf(mirror.getAnnotationType().asElement()).equals(PACKAGE);
    }

    private static String packageOf(Element element) {
        Element current = element;
        while (!(current instanceof PackageElement) && current.getEnclosingElement() != null) {
            current = current.getEnclosingElement();
        }
        return current instanceof PackageElement found ? found.getQualifiedName().toString() : "";
    }

    static String nameOf(AnnotationMirror mirror) {
        return mirror.getAnnotationType().toString();
    }

    /** What the annotation declares, empty if it relies on the default. */
    static Optional<AnnotationValue> value(AnnotationMirror mirror, String member) {
        for (var entry : mirror.getElementValues().entrySet()) {
            ExecutableElement key = entry.getKey();
            if (key.getSimpleName().contentEquals(member)) {
                return Optional.of(entry.getValue());
            }
        }
        return Optional.empty();
    }

    /** Whether {@code value()} is {@code {}}. */
    static boolean isEmptyArray(AnnotationMirror mirror) {
        return value(mirror, "value").map(AnnotationValue::getValue).orElse(null) instanceof List<?> values && values.isEmpty();
    }

    /** The name of the mode that {@code @ReadAs} of the element declares, or {@code null}. */
    static String stringMode(Element element) {
        AnnotationMirror annotation = find(element, READ_AS);
        if (annotation == null) {
            return null;
        }
        Object mode = value(annotation, "value").map(AnnotationValue::getValue).orElse(null);
        return mode instanceof VariableElement constant ? constant.getSimpleName().toString() : null;
    }

    /** The annotation that makes the element greedy, {@code @Greedy} or {@code @ReadAs(GREEDY)}, or {@code null}. */
    static AnnotationMirror greedy(Element element) {
        AnnotationMirror annotation = find(element, GREEDY);
        return annotation != null || !"GREEDY".equals(stringMode(element)) ? annotation : find(element, READ_AS);
    }

    /** The strings of {@code value()}, without those that the compiler cannot resolve. */
    static List<String> strings(AnnotationMirror mirror) {
        return elements(mirror, String.class).stream().filter(text -> !text.equals(UNRESOLVED)).toList();
    }

    /** The classes of {@code value()}, which is one class or an array of them. */
    static List<TypeMirror> classes(AnnotationMirror mirror) {
        return elements(mirror, TypeMirror.class);
    }

    private static <T> List<T> elements(AnnotationMirror mirror, Class<T> type) {
        Object value = value(mirror, "value").map(AnnotationValue::getValue).orElse(List.of());
        List<?> values = value instanceof List<?> array
                                 ? array.stream().map(element -> ((AnnotationValue) element).getValue()).toList()
                                 : List.of(value);
        return values.stream().filter(type::isInstance).map(type::cast).toList();
    }

    /** The number that a member of the annotation declares, or a default. */
    static <N extends Number> N number(AnnotationMirror mirror, String member, Class<N> type, N otherwise) {
        return value(mirror, member)
                       .map(AnnotationValue::getValue)
                       .filter(type::isInstance)
                       .map(type::cast)
                       .orElse(Objects.requireNonNull(otherwise));
    }

    /** Whether the text may contain a placeholder, which is only replaced at runtime. */
    static boolean hasPlaceholder(String text) {
        return text.indexOf('%') >= 0;
    }
}
