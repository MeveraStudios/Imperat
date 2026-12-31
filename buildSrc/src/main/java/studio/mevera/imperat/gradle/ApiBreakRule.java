package studio.mevera.imperat.gradle;

import japicmp.model.AccessModifier;
import japicmp.model.JApiBehavior;
import japicmp.model.JApiChangeStatus;
import japicmp.model.JApiClass;
import japicmp.model.JApiCompatibility;
import japicmp.model.JApiCompatibilityChange;
import japicmp.model.JApiField;
import japicmp.model.JApiHasAccessModifier;
import japicmp.model.JApiMethod;
import japicmp.util.ModifierHelper;
import javassist.bytecode.AnnotationDefaultAttribute;
import me.champeau.gradle.japicmp.report.Violation;
import me.champeau.gradle.japicmp.report.ViolationRule;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Reports every change of a public or protected class, method, constructor or field that is not binary and source
 * compatible, unless it is one of the accepted breaks.
 *
 * <p>A break is written as the element and what happened to it, for example
 * {@code Method studio.mevera.imperat.Imperat.example(int): METHOD_REMOVED}. Accepting it accepts nothing else: a
 * different change of the same method is a different break.</p>
 */
public final class ApiBreakRule implements ViolationRule {

    private final Map<String, String> acceptedBreaks;

    /**
     * @param acceptedBreaks the reason for each accepted break
     */
    public ApiBreakRule(Map<String, String> acceptedBreaks) {
        this.acceptedBreaks = acceptedBreaks;
    }

    @Override
    public Violation maybeViolation(JApiCompatibility element) {
        String changes = incompatibleChanges(element);
        if (changes.isEmpty()) {
            return null;
        }
        String apiBreak = describe(element) + ": " + changes;
        String reason = acceptedBreaks.get(apiBreak);
        return reason == null
                       ? Violation.error(element, apiBreak)
                       : Violation.accept(element, apiBreak + " (" + reason + ")");
    }

    private static String incompatibleChanges(JApiCompatibility element) {
        return changesOf(element).stream()
                       .filter(change -> !change.isBinaryCompatible() || !change.isSourceCompatible())
                       .map(change -> change.getType().name())
                       .distinct()
                       .sorted()
                       .collect(Collectors.joining(", "));
    }

    /**
     * Collects the changes of the element and of the parts of its declaration. japicmp keeps the latter apart: a changed
     * superclass, for example, is not listed among the changes of the class.
     */
    private static List<JApiCompatibilityChange> changesOf(JApiCompatibility element) {
        if (element instanceof JApiMethod method && isNewOptionalAttribute(method)) {
            return List.of();
        }
        List<JApiCompatibilityChange> changes = new ArrayList<>();
        if (element instanceof JApiClass type) {
            changes.addAll(type.getCompatibilityChanges());
            if (type.getChangeStatus() != JApiChangeStatus.REMOVED) {
                changes.addAll(type.getSuperclass().getCompatibilityChanges());
                type.getInterfaces().forEach(implemented -> changes.addAll(implemented.getCompatibilityChanges()));
            }
        } else if (element instanceof JApiBehavior behavior && isReachable(behavior, behavior.getjApiClass())) {
            changes.addAll(behavior.getCompatibilityChanges());
            behavior.getParameters().forEach(parameter -> changes.addAll(parameter.getCompatibilityChanges()));
            if (behavior instanceof JApiMethod method) {
                changes.addAll(method.getReturnType().getCompatibilityChanges());
            }
        } else if (element instanceof JApiField field && isReachable(field, field.getjApiClass())) {
            changes.addAll(field.getCompatibilityChanges());
        }
        return changes;
    }

    /**
     * japicmp reports every new annotation attribute as a new abstract method, but one with a default breaks nothing.
     */
    private static boolean isNewOptionalAttribute(JApiMethod method) {
        return method.getChangeStatus() == JApiChangeStatus.NEW
                       && method.getNewMethod().get().getMethodInfo().getAttribute(AnnotationDefaultAttribute.tag) != null;
    }

    /**
     * The members of a removed class are left out, because the class itself is already reported.
     */
    private static boolean isReachable(JApiHasAccessModifier member, JApiClass owner) {
        return owner.getChangeStatus() != JApiChangeStatus.REMOVED
                       && ModifierHelper.matchesModifierLevel(member, AccessModifier.PROTECTED);
    }

    private static String describe(JApiCompatibility element) {
        if (element instanceof JApiField field) {
            return "Field " + field.getjApiClass().getFullyQualifiedName() + "." + field.getName();
        }
        return Violation.describe(element);
    }
}
