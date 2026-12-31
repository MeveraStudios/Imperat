package studio.mevera.imperat.gradle;

import javassist.CtClass;
import javassist.CtField;
import javassist.CtMember;
import javassist.CtMethod;
import javassist.Modifier;
import javassist.bytecode.BadBytecode;
import javassist.bytecode.Descriptor;
import javassist.bytecode.SignatureAttribute;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Compares a method or field that plugins find in the old version of a type with what they find in the new version. It looks
 * for the same breaks as japicmp, which compares only members that the same type declares in both versions, and which confuses
 * methods with the bridges that the compiler adds.
 */
final class MemberComparison {

    private final CtClass oldType;
    private final CtClass newType;
    private final CtMember oldMember;
    private final CtMember newMember;
    private final boolean wasOverridable; // unless it was final
    private final List<String> breaks = new ArrayList<>();

    private MemberComparison(CtClass oldType, CtClass newType, CtMember oldMember, CtMember newMember) {
        this.oldType = oldType;
        this.newType = newType;
        this.oldMember = oldMember;
        this.newMember = newMember;
        this.wasOverridable = oldMember instanceof CtMethod && !Modifier.isStatic(oldMember.getModifiers())
                                      && Inheritance.isExtensible(oldType);
    }

    /**
     * @param newMember has the same name and parameter types as the old member
     */
    static List<String> breaksBetween(CtClass oldType, CtClass newType, CtMember oldMember, CtMember newMember) {
        MemberComparison comparison = new MemberComparison(oldType, newType, oldMember, newMember);
        comparison.compareModifiers(oldMember.getModifiers(), newMember.getModifiers());
        comparison.compareTypes(typeOf(oldMember), typeOf(newMember));
        if (oldMember instanceof CtMethod oldMethod && newMember instanceof CtMethod newMethod) {
            comparison.compareExceptions(checkedExceptions(oldMethod), checkedExceptions(newMethod));
        }
        return comparison.breaks;
    }

    private void compareModifiers(int before, int now) {
        if (Modifier.isPublic(before) && !Modifier.isPublic(now)) {
            report("LESS_ACCESSIBLE");
        }
        if (Modifier.isStatic(before) != Modifier.isStatic(now)) {
            report(Modifier.isStatic(now) ? "NOW_STATIC" : "NO_LONGER_STATIC");
        }
        if (!Modifier.isFinal(before) && Modifier.isFinal(now) && (wasOverridable || oldMember instanceof CtField)) {
            report("NOW_FINAL");
        }
        if (oldMember instanceof CtMethod && Modifier.isVarArgs(before) && !Modifier.isVarArgs(now)) {
            report("NO_LONGER_VARARGS");
        }
    }

    /**
     * A more specific return type breaks only plugins that override the method. Generic types are compared only inside one type,
     * because another one can have other names for its type parameters.
     */
    private void compareTypes(String before, String now) {
        if (!before.equals(now) && !(hasBridge(newType) && (!wasOverridable || returnedTypeArgument()))) {
            report(oldMember instanceof CtMethod ? "RETURN_TYPE_CHANGED" : "TYPE_CHANGED", before + " -> " + now);
        } else if (oldMember.getDeclaringClass().getName().equals(newMember.getDeclaringClass().getName())
                           && !Objects.equals(oldMember.getGenericSignature(), newMember.getGenericSignature())) {
            report("GENERICS_CHANGED");
        }
    }

    /**
     * Whether the old method returns a type parameter of a supertype, like {@code ConfigBuilder<S, I, B>#commandPrefix}. Plugins
     * already saw the type argument there, so an override that returns it changes nothing for them. The new type is not compared
     * with that argument.
     */
    private boolean returnedTypeArgument() {
        if (oldMember.getGenericSignature() == null || oldMember.getDeclaringClass().getName().equals(oldType.getName())) {
            return false;
        }
        try {
            return SignatureAttribute.toMethodSignature(oldMember.getGenericSignature()).getReturnType()
                           instanceof SignatureAttribute.TypeVariable;
        } catch (BadBytecode e) {
            throw new IllegalStateException("Cannot read the signature of " + oldMember.getName(), e);
        }
    }

    private void compareExceptions(List<String> before, List<String> now) {
        now.stream().filter(exception -> !before.contains(exception))
                .forEach(exception -> report("NOW_THROWS_CHECKED_EXCEPTION", exception));
        before.stream().filter(exception -> !now.contains(exception))
                .forEach(exception -> report("NO_LONGER_THROWS_CHECKED_EXCEPTION", exception));
    }

    private void report(String change, String... details) {
        String apiBreak = Inheritance.kindOf(oldMember) + "_" + change + " " + Inheritance.describe(oldMember);
        breaks.add(Stream.concat(Stream.of(apiBreak), Stream.of(details)).collect(Collectors.joining(" ")));
    }

    /**
     * An override with a more specific return type keeps the old method as a bridge, so that old plugins can still call it.
     */
    private boolean hasBridge(CtClass type) {
        return Inheritance.declaresBridgeFor(type, oldMember) || Inheritance.supertypes(type).stream().anyMatch(this::hasBridge);
    }

    private static List<String> checkedExceptions(CtMethod method) {
        return Stream.of(Inheritance.load(method::getExceptionTypes))
                       .filter(exception -> !Inheritance.isSubtype(exception, "java.lang.RuntimeException"))
                       .filter(exception -> !Inheritance.isSubtype(exception, "java.lang.Error"))
                       .map(CtClass::getName)
                       .toList();
    }

    private static String typeOf(CtMember member) {
        String signature = member.getSignature();
        return Descriptor.toClassName(signature.substring(signature.indexOf(')') + 1));
    }
}
