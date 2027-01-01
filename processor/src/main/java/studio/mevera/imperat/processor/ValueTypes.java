package studio.mevera.imperat.processor;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;

/** What core does with the types that it can parse itself. A plugin may register types of its own for all of them. */
final class ValueTypes {

    /** The numbers that core limits with a range, like {@code TypeUtility#isNumericType}. */
    private static final Map<String, Function<String, ?>> LIMITED_NUMBERS = Map.of(
            "java.lang.Byte", Byte::parseByte,
            "java.lang.Short", Short::parseShort,
            "java.lang.Integer", Integer::parseInt,
            "java.lang.Long", Long::parseLong,
            "java.lang.Float", Float::parseFloat,
            "java.lang.Double", Double::parseDouble
    );
    private static final Map<String, Function<String, ?>> OTHER_NUMBERS = Map.of(
            "java.math.BigInteger", BigInteger::new,
            "java.math.BigDecimal", BigDecimal::new
    );
    private static final String BOOLEAN = "java.lang.Boolean";
    private static final String CHARACTER = "java.lang.Character";
    private static final String TEXT = "java.lang.String";

    /** Also those that {@code BooleanArgument} only accepts if it is told to. */
    private static final Set<String> BOOLEANS = Set.of(
            "true", "false", "t", "f", "yes", "no", "y", "n", "on", "off", "enabled", "disabled"
    );

    private final Types types;
    private final Elements elements;

    ValueTypes(Types types, Elements elements) {
        this.types = types;
        this.elements = elements;
    }

    boolean isLimitedNumber(TypeMirror type) {
        return LIMITED_NUMBERS.containsKey(boxedName(type));
    }

    /** Whether the type is a single value that somebody types, and never who runs a command. */
    boolean isPlainValue(TypeMirror type) {
        String name = boxedName(type);
        return LIMITED_NUMBERS.containsKey(name) || OTHER_NUMBERS.containsKey(name) || name.equals(BOOLEAN)
                       || name.equals(CHARACTER) || name.equals(TEXT) || isEnum(type);
    }

    boolean isText(TypeMirror type) {
        return boxedName(type).equals(TEXT);
    }

    /** Whether the type takes the rest of the input unless the plugin registers another one for it. */
    boolean takesEverything(TypeMirror type) {
        return type.getKind() == TypeKind.ARRAY || isSubclass(type, "java.util.Collection") || isSubclass(type, "java.util.Map");
    }

    boolean isSubclass(TypeMirror type, String superclass) {
        TypeElement found = elements.getTypeElement(superclass);
        return found != null && type.getKind() != TypeKind.ERROR
                       && types.isSubtype(types.erasure(type), types.erasure(found.asType()));
    }

    boolean acceptsBoolean(TypeMirror type) {
        return type.getKind() == TypeKind.ERROR || type.getKind() == TypeKind.BOOLEAN
                       || types.isAssignable(elements.getTypeElement(BOOLEAN).asType(), types.erasure(type));
    }

    /** Whether core can read the text, {@code true} for the types it does not know. */
    boolean canParse(TypeMirror type, String text) {
        String name = boxedName(type);
        Function<String, ?> number = LIMITED_NUMBERS.getOrDefault(name, OTHER_NUMBERS.get(name));
        if (number != null) {
            try {
                number.apply(text);
                return true;
            } catch (NumberFormatException ex) {
                return false;
            }
        }
        if (name.equals(BOOLEAN)) {
            return BOOLEANS.contains(text.toLowerCase(Locale.ROOT));
        }
        if (name.equals(CHARACTER)) {
            return text.length() == 1;
        }
        return !isEnum(type) || constantsOf(type).contains(text);
    }

    private static List<String> constantsOf(TypeMirror type) {
        return ((DeclaredType) type).asElement().getEnclosedElements().stream()
                       .filter(member -> member.getKind() == ElementKind.ENUM_CONSTANT)
                       .map(member -> member.getSimpleName().toString())
                       .toList();
    }

    private static boolean isEnum(TypeMirror type) {
        return type instanceof DeclaredType declared && declared.asElement().getKind() == ElementKind.ENUM;
    }

    private String boxedName(TypeMirror type) {
        Element element = type.getKind().isPrimitive() ? types.boxedClass(types.getPrimitiveType(type.getKind()))
                                  : type instanceof DeclaredType declared ? declared.asElement()
                                  : null;
        return element instanceof TypeElement found ? found.getQualifiedName().toString() : "";
    }
}
