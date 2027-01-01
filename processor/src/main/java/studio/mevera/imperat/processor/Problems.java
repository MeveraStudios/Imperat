package studio.mevera.imperat.processor;

import javax.annotation.processing.Messager;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.tools.Diagnostic;

/** Passes what the checks find on to the compiler. */
final class Problems {

    private final Messager messager;
    private final boolean onlyWarnings;

    Problems(Messager messager, boolean onlyWarnings) {
        this.messager = messager;
        this.onlyWarnings = onlyWarnings;
    }

    /**
     * Reports that registering the command fails.
     *
     * @param at         the annotation that is wrong, or {@code null} for the element itself
     * @param replaceable the elements whose annotations decide about the problem. If one of them has an annotation that an
     *                   annotation replacer may turn into others at runtime, this is only a warning
     */
    void broken(Element element, AnnotationMirror at, String message, Element... replaceable) {
        for (Element decisive : replaceable) {
            if (ImperatAnnotations.mayBeReplaced(decisive)) {
                suspicious(element, at, message + " (unless an annotation replacer changes that)");
                return;
            }
        }
        messager.printMessage(onlyWarnings ? Diagnostic.Kind.WARNING : Diagnostic.Kind.ERROR, message, element, at);
    }

    /** Reports something that registering the command accepts, or may accept. */
    void suspicious(Element element, AnnotationMirror at, String message) {
        messager.printMessage(Diagnostic.Kind.WARNING, message, element, at);
    }
}
