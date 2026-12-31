package studio.mevera.imperat.gradle;

import japicmp.model.AccessModifier;
import japicmp.model.JApiBehavior;
import japicmp.model.JApiCanBeSynthetic;
import japicmp.model.JApiChangeStatus;
import japicmp.model.JApiClass;
import japicmp.model.JApiCompatibility;
import japicmp.model.JApiCompatibilityChangeType;
import japicmp.model.JApiField;
import japicmp.model.JApiHasAccessModifier;
import japicmp.model.JApiHasChangeStatus;
import japicmp.model.JApiMethod;
import japicmp.util.ModifierHelper;
import javassist.CtClass;
import javassist.CtField;
import javassist.CtMember;
import javassist.CtMethod;
import javassist.bytecode.AnnotationDefaultAttribute;
import me.champeau.gradle.japicmp.report.Violation;
import me.champeau.gradle.japicmp.report.ViolationRule;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Reports every change of a public or protected class, method, constructor or field that is not binary and source
 * compatible, unless it is one of the accepted breaks.
 *
 * <p>A break is written as the element and what happened to it, for example
 * {@code Method studio.mevera.imperat.Imperat.example(int): METHOD_REMOVED}. It names the interface, superclass, inherited
 * member or type that changed, so accepting it does not accept that another one changes later. Only a second change of the
 * same kind to the same access level, generic type or {@code throws} clause is accepted with the first.</p>
 */
public final class ApiBreakRule implements ViolationRule {

    /**
     * Types and members with this annotation are not part of the API.
     */
    public static final String INTERNAL = "org.jetbrains.annotations.ApiStatus$Internal";

    /**
     * Changes that japicmp reports whether they break anything or not. {@link Inheritance} finds those that do.
     */
    private static final Set<JApiCompatibilityChangeType> IMPRECISE_CHANGES = EnumSet.of(
            JApiCompatibilityChangeType.METHOD_ABSTRACT_ADDED_IN_SUPERCLASS,
            JApiCompatibilityChangeType.METHOD_ABSTRACT_ADDED_IN_IMPLEMENTED_INTERFACE,
            JApiCompatibilityChangeType.METHOD_ABSTRACT_NOW_DEFAULT
    );

    private final Map<String, String> acceptedBreaks;

    /**
     * @param acceptedBreaks the reason for each accepted break
     */
    public ApiBreakRule(Map<String, String> acceptedBreaks) {
        this.acceptedBreaks = acceptedBreaks;
    }

    @Override
    public Violation maybeViolation(JApiCompatibility element) {
        String breaks = breaksOf(element).stream().distinct().sorted().collect(Collectors.joining(", "));
        if (breaks.isEmpty()) {
            return null;
        }
        String apiBreak = describe(element) + ": " + breaks;
        String reason = acceptedBreaks.get(apiBreak);
        return reason == null
                       ? Violation.error(element, apiBreak)
                       : Violation.accept(element, apiBreak + " (" + reason + ")");
    }

    private static List<String> breaksOf(JApiCompatibility element) {
        if (element instanceof JApiClass type && wasVisible(type)) {
            return breaksOfType(type);
        }
        if (element instanceof JApiBehavior behavior && isRelevant(behavior, behavior.getjApiClass())) {
            return breaksOfBehavior(behavior);
        }
        if (element instanceof JApiField field && isRelevant(field, field.getjApiClass())) {
            if (isNowInherited(field, field.getOldFieldOptional(), field.getjApiClass())) {
                return List.of();
            }
            return incompatibleChanges(field)
                           .map(change -> change == JApiCompatibilityChangeType.FIELD_TYPE_CHANGED
                                                  ? change + " " + field.getType().getOldValue() + " -> " + field.getType().getNewValue()
                                                  : change.name())
                           .toList();
        }
        return List.of();
    }

    /**
     * japicmp finds what changed in the type itself, and {@link Inheritance} what changed in what it inherits.
     */
    private static List<String> breaksOfType(JApiClass type) {
        if (type.getChangeStatus() == JApiChangeStatus.REMOVED) {
            return incompatibleChanges(type).map(JApiCompatibilityChangeType::name).toList();
        }
        CtClass oldType = type.getOldClass().orElseThrow();
        CtClass newType = type.getNewClass().orElseThrow();
        List<String> breaks = new ArrayList<>();
        incompatibleChanges(type).forEach(change -> {
            switch (change) {
                case METHOD_REMOVED_IN_SUPERCLASS -> breaks.addAll(removedFromSuperclass(change, type, CtMethod.class));
                case FIELD_REMOVED_IN_SUPERCLASS -> breaks.addAll(removedFromSuperclass(change, type, CtField.class));
                case CLASS_NOW_ABSTRACT, CLASS_NOW_FINAL -> {
                    if (!oldType.isEnum()) { // the constants of an enum decide this, and plugins cannot create or extend one
                        breaks.add(change.name());
                    }
                }
                default -> breaks.add(change.name());
            }
        });
        Inheritance.addedAbstractMethods(oldType, newType)
                .forEach(method -> breaks.add("INHERITED_ABSTRACT_METHOD_ADDED " + method));
        if (Inheritance.isNoLongerFunctional(oldType, newType)) {
            breaks.add("INTERFACE_NO_LONGER_FUNCTIONAL");
        }
        if (Inheritance.isNowSealed(oldType, newType)) {
            breaks.add("CLASS_NOW_SEALED");
        }
        breaks.addAll(Inheritance.breaksInMembers(oldType, newType));
        breaks.addAll(Inheritance.removedSupertypes(oldType, newType));
        return breaks;
    }

    private static List<String> removedFromSuperclass(
            JApiCompatibilityChangeType change, JApiClass type, Class<? extends CtMember> kind
    ) {
        return type.getSuperclass().getOldSuperclass().stream()
                       .flatMap(superclass -> Inheritance.removedMembers(superclass, type.getNewClass().orElseThrow(), kind).stream())
                       .map(member -> change + " " + member)
                       .toList();
    }

    /**
     * japicmp keeps the changes of generic types apart from the changes of the method or constructor.
     */
    private static List<String> breaksOfBehavior(JApiBehavior behavior) {
        List<String> breaks = new ArrayList<>();
        behavior.getParameters().forEach(parameter -> incompatibleChanges(parameter).forEach(change -> breaks.add(change.name())));
        if (!(behavior instanceof JApiMethod method)) {
            incompatibleChanges(behavior).forEach(change -> breaks.add(change.name()));
            return breaks;
        }
        if (isNowInherited(method, method.getOldMethod(), method.getjApiClass()) || isBridgeInOneVersion(method)) {
            return List.of();
        }
        if (!isHarmlessAddition(method)) {
            incompatibleChanges(method).forEach(change -> breaks.add(
                    change == JApiCompatibilityChangeType.METHOD_RETURN_TYPE_CHANGED
                            ? change + " " + method.getReturnType().getOldReturnType() + " -> " + method.getReturnType().getNewReturnType()
                            : change.name()
            ));
        }
        incompatibleChanges(method.getReturnType()).forEach(change -> breaks.add(change.name()));
        if (hasLostDefault(method)) {
            breaks.add("ANNOTATION_DEFAULT_REMOVED");
        }
        return breaks;
    }

    /**
     * japicmp takes another return type for compatible when a protected method becomes public at the same time.
     */
    private static Stream<JApiCompatibilityChangeType> incompatibleChanges(JApiCompatibility part) {
        return part.getCompatibilityChanges().stream()
                       .filter(change -> !change.isBinaryCompatible() || !change.isSourceCompatible()
                                                 || change.getType() == JApiCompatibilityChangeType.METHOD_RETURN_TYPE_CHANGED)
                       .map(change -> change.getType())
                       .filter(change -> !IMPRECISE_CHANGES.contains(change));
    }

    /**
     * A type can stop declaring a member and inherit it instead. {@link Inheritance#breaksInMembers} compares the two.
     */
    private static boolean isNowInherited(JApiHasChangeStatus member, Optional<? extends CtMember> oldMember, JApiClass owner) {
        return member.getChangeStatus() == JApiChangeStatus.REMOVED
                       && Inheritance.inheritsInstead(owner.getNewClass().orElseThrow(), oldMember.orElseThrow());
    }

    /**
     * When a method moves to or from a package-private superclass, the compiler replaces it with a bridge or the other way round.
     * japicmp compares the method with the bridge, {@link Inheritance#breaksInMembers} with the inherited method.
     */
    private static boolean isBridgeInOneVersion(JApiMethod method) {
        return Stream.of(method.getOldMethod(), method.getNewMethod())
                       .flatMap(Optional::stream)
                       .anyMatch(Inheritance::isBridgeToInherited);
    }

    /**
     * japicmp reports every new abstract method. It breaks nothing if it is an annotation attribute with a default, or if
     * plugins cannot implement its type. If they had to implement the method before, {@link Inheritance#breaksInMembers}
     * compares the two.
     */
    private static boolean isHarmlessAddition(JApiMethod method) {
        if (method.getChangeStatus() != JApiChangeStatus.NEW) {
            return false;
        }
        CtClass oldType = method.getjApiClass().getOldClass().orElseThrow();
        CtMethod newMethod = method.getNewMethod().orElseThrow();
        return hasDefault(newMethod) || Inheritance.isClosed(oldType) || Inheritance.hasAbstractMethod(oldType, newMethod);
    }

    /**
     * japicmp does not compare the defaults of annotation attributes. Without its default, an attribute has to be written
     * wherever the annotation is used, and reading it from a class that was compiled before throws an exception.
     */
    private static boolean hasLostDefault(JApiMethod method) {
        return method.getOldMethod().filter(ApiBreakRule::hasDefault).isPresent()
                       && method.getNewMethod().filter(attribute -> !hasDefault(attribute)).isPresent();
    }

    private static boolean hasDefault(CtMethod attribute) {
        return attribute.getMethodInfo().getAttribute(AnnotationDefaultAttribute.tag) != null;
    }

    /**
     * Leaves out the members of a removed type, because the type itself is reported, and what the compiler generates.
     */
    private static <M extends JApiHasAccessModifier & JApiHasChangeStatus & JApiCanBeSynthetic> boolean isRelevant(
            M member, JApiClass owner
    ) {
        return wasVisible(owner) && owner.getChangeStatus() != JApiChangeStatus.REMOVED
                       && (member.getChangeStatus() == JApiChangeStatus.NEW || wasVisible(member))
                       && !ModifierHelper.isSynthetic(member);
    }

    /**
     * No change can break a plugin that could not use the element before, because it is new or was not public or protected.
     */
    private static boolean wasVisible(JApiHasAccessModifier element) {
        return element.getAccessModifier().getOldModifier()
                       .filter(access -> ModifierHelper.matchesModifierLevel(access, AccessModifier.PROTECTED))
                       .isPresent();
    }

    private static String describe(JApiCompatibility element) {
        if (element instanceof JApiField field) {
            return "Field " + field.getjApiClass().getFullyQualifiedName() + "." + field.getName();
        }
        return Violation.describe(element);
    }
}
