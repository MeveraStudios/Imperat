package studio.mevera.imperat.gradle;

import japicmp.filter.AnnotationClassFilter;
import javassist.CtClass;
import javassist.CtMember;
import javassist.CtMethod;
import javassist.Modifier;
import javassist.NotFoundException;
import javassist.bytecode.AccessFlag;
import javassist.bytecode.Descriptor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Finds out what a new version of a type changes in what it inherits, and for those that inherit from it. japicmp compares
 * only what each type declares, does not name the inherited members that changed, and is often wrong about abstract methods: it
 * reports a class that inherits their implementation, and misses an interface that extends another one.
 *
 * <p>Plugins cannot use a hidden type, which is one that is not public or protected or that is marked
 * {@link ApiBreakRule#INTERNAL}. But they can use what a visible type inherits from it, for example the constants of a
 * package-private interface. That is part of the API of the visible type.</p>
 */
final class Inheritance {

    /**
     * An interface may repeat these methods of {@link Object}, but no one has to implement them.
     */
    private static final Set<String> METHODS_OF_OBJECT = Set.of("equals(java.lang.Object)", "hashCode()", "toString()");

    private static final AnnotationClassFilter INTERNAL_TYPES = new AnnotationClassFilter("@" + ApiBreakRule.INTERNAL);

    private Inheritance() {
    }

    /**
     * @return the breaks in the members that the type inherits from hidden types, in those that only one version declares while
     *         the other one inherits them, and in methods that a bridge hides from japicmp. japicmp finds the others, and
     *         declared members that are gone.
     */
    static List<String> breaksInMembers(CtClass oldType, CtClass newType) {
        Map<String, CtMember> newMembers = members(newType);
        List<String> breaks = new ArrayList<>();
        members(oldType).forEach((name, oldMember) -> {
            CtMember newMember = newMembers.get(name);
            boolean belongsToType = belongsTo(oldType, oldMember) || newMember != null && belongsTo(newType, newMember);
            if (isBridge(oldMember) || !isVisible(oldMember) || !belongsToType) {
                return;
            }
            CtClass oldOwner = oldMember.getDeclaringClass();
            boolean wasDeclared = oldOwner.equals(oldType);
            if (newMember == null || !isVisible(newMember)) {
                if (!wasDeclared) {
                    breaks.add(kindOf(oldMember) + "_REMOVED_IN_" + (oldOwner.isInterface() ? "INTERFACE " : "SUPERCLASS ") + name);
                }
            } else if (!wasDeclared || !newMember.getDeclaringClass().equals(newType) || declaresBridgeFor(newType, oldMember)) {
                breaks.addAll(MemberComparison.breaksBetween(oldType, newType, oldMember, newMember));
            }
        });
        return breaks;
    }

    /**
     * @param kind {@link CtMethod} or {@link javassist.CtField}
     * @return the members of the old superclass that plugins do not find in the new version of the type
     */
    static List<String> removedMembers(CtClass oldSuperclass, CtClass newType, Class<? extends CtMember> kind) {
        return members(oldSuperclass).values().stream()
                       .filter(member -> kind.isInstance(member) && !member.getDeclaringClass().isInterface() && isVisible(member))
                       .filter(member -> findVisible(newType, member).isEmpty())
                       .map(Inheritance::describe)
                       .toList();
    }

    /**
     * @return whether the type inherits a member that it no longer declares. An abstract method does not replace an
     *         implementation.
     */
    static boolean inheritsInstead(CtClass newType, CtMember oldMember) {
        return findVisible(newType, oldMember)
                       .filter(inherited -> !Modifier.isAbstract(inherited.getModifiers()) || Modifier.isAbstract(oldMember.getModifiers()))
                       .isPresent();
    }

    /**
     * @return the visible supertypes that the new version of the type no longer has, neither directly nor through another type
     */
    static List<String> removedSupertypes(CtClass oldType, CtClass newType) {
        String newSuperclass = load(newType::getSuperclass).getName();
        return findRemovedSupertypes(oldType, newType)
                       .map(supertype -> supertype.isInterface()
                                                 ? "INTERFACE_REMOVED " + supertype.getName()
                                                 : "SUPERCLASS_REMOVED " + supertype.getName() + " -> " + newSuperclass)
                       .toList();
    }

    private static Stream<CtClass> findRemovedSupertypes(CtClass type, CtClass newType) {
        return supertypes(type).stream().flatMap(supertype -> {
            if (isHidden(supertype)) {
                return findRemovedSupertypes(supertype, newType);
            }
            return isSubtype(newType, supertype.getName())
                           ? Stream.empty()
                           : Stream.concat(Stream.of(supertype), findRemovedSupertypes(supertype, newType));
        });
    }

    /**
     * @return the methods that subtypes have to implement since the new version, with the type that declares them. japicmp finds
     *         the public and protected ones that the type itself declares.
     */
    static List<String> addedAbstractMethods(CtClass oldType, CtClass newType) {
        if (isClosed(oldType)) {
            return List.of();
        }
        Set<String> known = abstractMethods(oldType).keySet();
        return abstractMethods(newType).entrySet().stream()
                       .filter(method -> !known.contains(method.getKey()))
                       .map(Map.Entry::getValue)
                       .filter(method -> !method.getDeclaringClass().equals(newType) || !isPublicOrProtected(method.getModifiers()))
                       .filter(method -> !method.hasAnnotation(ApiBreakRule.INTERNAL))
                       .map(CtMethod::getLongName)
                       .toList();
    }

    /**
     * @return whether subtypes of the type have to implement a method with this name and these parameter types
     */
    static boolean hasAbstractMethod(CtClass type, CtMethod method) {
        return abstractMethods(type).containsKey(describe(method));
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
        return isExtensible(oldType) && isSealed(newType);
    }

    static boolean isExtensible(CtClass type) {
        return !Modifier.isFinal(type.getModifiers()) && !isClosed(type);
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
        return members(type).entrySet().stream()
                       .filter(member -> Modifier.isAbstract(member.getValue().getModifiers()) && !METHODS_OF_OBJECT.contains(member.getKey()))
                       .collect(Collectors.toMap(Map.Entry::getKey, member -> (CtMethod) member.getValue()));
    }

    private static Optional<CtMember> findVisible(CtClass type, CtMember member) {
        return Optional.ofNullable(members(type).get(describe(member))).filter(Inheritance::isVisible);
    }

    /**
     * @return the declared and inherited members of the type by their name and parameter types, whether plugins can use them or not
     */
    private static Map<String, CtMember> members(CtClass type) {
        Map<String, CtMember> members = new HashMap<>();
        supertypes(type).forEach(supertype -> members(supertype).forEach((name, member) -> {
            if (!isStaticInterfaceMethod(member)) {
                members.merge(name, member, Inheritance::moreSpecific);
            }
        }));
        Stream.of(type.getDeclaredFields(), type.getDeclaredMethods())
                .flatMap(Stream::of)
                .forEach(member -> members.merge(describe(member), member, Inheritance::replace));
        return members;
    }

    /**
     * Chooses between members of two supertypes: a class goes before an interface, and a type before its supertypes. A field that
     * plugins cannot use does not hide another one from them.
     */
    private static CtMember moreSpecific(CtMember first, CtMember second) {
        if (isPublicOrProtected(first.getModifiers()) != isPublicOrProtected(second.getModifiers())) {
            return isPublicOrProtected(first.getModifiers()) ? first : second;
        }
        CtClass firstOwner = first.getDeclaringClass();
        CtClass secondOwner = second.getDeclaringClass();
        if (firstOwner.isInterface() != secondOwner.isInterface()) {
            return firstOwner.isInterface() ? second : first;
        }
        return isSubtype(firstOwner, secondOwner.getName()) ? first : second;
    }

    /**
     * A declared member replaces an inherited one. A bridge does so only if it implements an abstract method: the compiler also
     * adds one next to a method with a more specific return type, and for each public method of a package-private superclass.
     */
    private static CtMember replace(CtMember known, CtMember declared) {
        boolean isInherited = !known.getDeclaringClass().equals(declared.getDeclaringClass());
        return isBridge(declared) && !(isInherited && Modifier.isAbstract(known.getModifiers())) ? known : declared;
    }

    /**
     * @return whether the type declares a bridge with the name, parameter types and return type of the member
     */
    static boolean declaresBridgeFor(CtClass type, CtMember member) {
        return Stream.of(type.getDeclaredMethods())
                       .filter(Inheritance::isBridge)
                       .anyMatch(bridge -> bridge.getName().equals(member.getName()) && bridge.getSignature().equals(member.getSignature()));
    }

    static boolean isBridge(CtMember member) {
        return (member.getModifiers() & AccessFlag.SYNTHETIC) != 0;
    }

    private static boolean isStaticInterfaceMethod(CtMember member) {
        return member instanceof CtMethod && Modifier.isStatic(member.getModifiers()) && member.getDeclaringClass().isInterface();
    }

    /**
     * @return whether the type declares the member, or inherits it from a hidden type and not through a visible one
     */
    private static boolean belongsTo(CtClass type, CtMember member) {
        return type.equals(member.getDeclaringClass())
                       || supertypes(type).stream().anyMatch(supertype -> isHidden(supertype) && belongsTo(supertype, member));
    }

    private static boolean isHidden(CtClass type) {
        return !isPublicOrProtected(type.getModifiers()) || INTERNAL_TYPES.matches(type);
    }

    private static boolean isVisible(CtMember member) {
        return isPublicOrProtected(member.getModifiers()) && !member.hasAnnotation(ApiBreakRule.INTERNAL);
    }

    private static boolean isPublicOrProtected(int modifiers) {
        return Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers);
    }

    static boolean isSubtype(CtClass type, String supertypeName) {
        return type.getName().equals(supertypeName) || supertypes(type).stream().anyMatch(supertype -> isSubtype(supertype, supertypeName));
    }

    static List<CtClass> supertypes(CtClass type) {
        return Stream.concat(Stream.ofNullable(load(type::getSuperclass)), Stream.of(load(type::getInterfaces))).toList();
    }

    static String kindOf(CtMember member) {
        return member instanceof CtMethod ? "METHOD" : "FIELD";
    }

    static String describe(CtMember member) {
        return member instanceof CtMethod ? member.getName() + Descriptor.toString(member.getSignature()) : member.getName();
    }

    static <T> T load(ClassLookup<T> lookup) {
        try {
            return lookup.load();
        } catch (NotFoundException e) {
            throw new IllegalStateException("Cannot compare the API, because a class is missing on the class path: " + e.getMessage(), e);
        }
    }

    @FunctionalInterface
    interface ClassLookup<T> {

        T load() throws NotFoundException;
    }
}
