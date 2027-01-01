package studio.mevera.imperat.processor;

import java.util.LinkedHashSet;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.annotation.processing.SupportedOptions;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;

/**
 * Reports broken annotated commands while they are compiled, at the class, method or parameter that is broken.
 *
 * <p>An error means that registering the class always fails. A warning means that the command does not do what its
 * annotations say, or that registering fails unless something that only exists at runtime prevents it, such as an
 * annotation replacer or an argument type of the plugin. Commands without a message may still be broken: whether a
 * type is registered, for example, is only known at runtime.</p>
 *
 * <p>The option {@value #WARNINGS_OPTION} ({@code -Aimperat.warnings=true}) turns the errors into warnings.</p>
 *
 * @since 4.5.0
 */
@SupportedAnnotationTypes(ImperatAnnotations.PACKAGE + ".*")
@SupportedOptions(ImperatProcessor.WARNINGS_OPTION)
public final class ImperatProcessor extends AbstractProcessor {

    static final String WARNINGS_OPTION = "imperat.warnings";

    /** By name, as the elements of an earlier round do not know about the classes generated since. */
    private final Set<String> classes = new LinkedHashSet<>();

    /** Called by the compiler. */
    public ImperatProcessor() {
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment round) {
        for (TypeElement annotation : annotations) {
            for (Element annotated : round.getElementsAnnotatedWith(annotation)) {
                TypeElement owner = classOf(annotated);
                if (owner != null) {
                    classes.add(owner.getQualifiedName().toString());
                }
            }
        }
        if (round.processingOver()) {
            checkClasses();
        }
        return false;
    }

    private void checkClasses() {
        String option = processingEnv.getOptions().getOrDefault(WARNINGS_OPTION, "false");
        boolean onlyWarnings = processingEnv.getOptions().containsKey(WARNINGS_OPTION) && !"false".equalsIgnoreCase(option);
        CommandClassCheck check = new CommandClassCheck(
                processingEnv.getTypeUtils(),
                processingEnv.getElementUtils(),
                new Problems(processingEnv.getMessager(), onlyWarnings)
        );
        for (String name : classes) {
            try {
                TypeElement type = processingEnv.getElementUtils().getTypeElement(name);
                if (type != null) {
                    check.check(type);
                }
            } catch (RuntimeException ex) {
                // The compiler throws one for a library class that is missing. That must not keep anyone from compiling.
                processingEnv.getMessager().printWarning("Imperat could not check the class '" + name + "': " + ex);
            }
        }
    }

    private static TypeElement classOf(Element element) {
        Element current = element;
        while (current != null && !(current instanceof TypeElement)) {
            current = current.getEnclosingElement();
        }
        return (TypeElement) current;
    }
}
