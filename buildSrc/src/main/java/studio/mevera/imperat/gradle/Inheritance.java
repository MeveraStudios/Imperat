package studio.mevera.imperat.gradle;

import javassist.CtClass;
import javassist.CtMember;
import javassist.CtMethod;
import javassist.Modifier;
import javassist.bytecode.Descriptor;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Finds out what a new version of a type changes for those that inherit from it. japicmp does not name the inherited
 * members that changed, and it is often wrong about abstract methods: it reports a class that inherits their
 * implementation, and misses an interface that extends another one.
 */
final class Inheritance {

    /**
     * An interface may repeat these methods of {@link Object}, but no one has to implement them.
     */
    private static final Set<String> METHODS_OF_OBJECT = Set.of("equals(java.lang.Object)", "hashCode()", "toString()");

    private Inheritance() {
    }

    /**
     * @param members the members of a type including the inherited ones, like {@link CtClass#getMethods()}
     * @return the public and protected members of the old superclass that the new version of the type does not have
     */
    static List<String> removedMembers(CtClass oldSuperclass, CtClass newType, Function<CtClass, CtMember[]> members) {
        Set<String> remaining = Stream.of(members.apply(newType)).map(Inheritance::describe).collect(Collectors.toSet());
        return Stream.of(members.apply(oldSuperclass))
                       .filter(member -> Modifier.isPublic(member.getModifiers()) || Modifier.isProtected(member.getModifiers()))
                       .map(Inheritance::describe)
                       .filter(member -> !remaining.contains(member))
                       .toList();
    }

    /**
     * @return the inherited methods that subtypes have to implement since the new version, with the type that declares them
     */
    static List<String> addedAbstractMethods(CtClass oldType, CtClass newType) {
        if (isClosed(oldType)) {
            return List.of();
        }
        Set<String> known = abstractMethods(oldType).keySet();
        return abstractMethods(newType).entrySet().stream()
                       .filter(method -> !known.contains(method.getKey()))
                       .map(Map.Entry::getValue)
                       .filter(method -> !method.getDeclaringClass().equals(newType) && !method.hasAnnotation(ApiBreakRule.INTERNAL))
                       .map(CtMethod::getLongName)
                       .toList();
    }

    /**
     * @return whether plugins could write the old version as a lambda, and the new version leaves nothing to implement
     */
    static boolean isNoLongerFunctional(CtClass oldType, CtClass newType) {
        return oldType.isInterface() && abstractMethods(oldType).size() == 1 && abstractMethods(newType).isEmpty();
    }

    /**
     * @return whether plugins could extend the old version, and the new version permits only certain subtypes
     */
    static boolean isNowSealed(CtClass oldType, CtClass newType) {
        return !isClosed(oldType) && !Modifier.isFinal(oldType.getModifiers()) && isSealed(newType);
    }

    /**
     * @return whether plugins cannot extend the type, although it is not final
     */
    static boolean isClosed(CtClass type) {
        return type.isEnum() || isSealed(type);
    }

    private static boolean isSealed(CtClass type) {
        return type.getClassFile2().getAttribute("PermittedSubclasses") != null;
    }

    /**
     * @return the methods that a plugin has to implement when it extends the type
     */
    private static Map<String, CtMethod> abstractMethods(CtClass type) {
        if (!Modifier.isAbstract(type.getModifiers()) || isClosed(type)) {
            return Map.of();
        }
        return Stream.of(type.getMethods())
                       .filter(method -> Modifier.isAbstract(method.getModifiers()))
                       .filter(method -> !METHODS_OF_OBJECT.contains(describe(method)))
                       .collect(Collectors.toMap(Inheritance::describe, Function.identity()));
    }

    private static String describe(CtMember member) {
        return member instanceof CtMethod ? member.getName() + Descriptor.toString(member.getSignature()) : member.getName();
    }
}
