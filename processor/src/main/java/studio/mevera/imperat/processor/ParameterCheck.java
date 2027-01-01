package studio.mevera.imperat.processor;

import static studio.mevera.imperat.processor.ImperatAnnotations.ARG_TYPE;
import static studio.mevera.imperat.processor.ImperatAnnotations.DEFAULT;
import static studio.mevera.imperat.processor.ImperatAnnotations.DEFAULT_PROVIDER;
import static studio.mevera.imperat.processor.ImperatAnnotations.FLAG;
import static studio.mevera.imperat.processor.ImperatAnnotations.READ_AS;
import static studio.mevera.imperat.processor.ImperatAnnotations.GREEDY;
import static studio.mevera.imperat.processor.ImperatAnnotations.NAMED;
import static studio.mevera.imperat.processor.ImperatAnnotations.RANGE;
import static studio.mevera.imperat.processor.ImperatAnnotations.SWITCH;
import static studio.mevera.imperat.processor.ImperatAnnotations.find;
import static studio.mevera.imperat.processor.ImperatAnnotations.has;
import static studio.mevera.imperat.processor.ImperatAnnotations.hasPlaceholder;
import static studio.mevera.imperat.processor.ImperatAnnotations.strings;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.util.ElementFilter;

/** Checks the arguments and flags of a command method the way {@code ParameterParser} of core parses them. */
final class ParameterCheck {

    private final ValueTypes valueTypes;
    private final Problems problems;

    ParameterCheck(ValueTypes valueTypes, Problems problems) {
        this.valueTypes = valueTypes;
        this.problems = problems;
    }

    void check(CommandParameter parameter) {
        VariableElement element = parameter.element();
        if (has(element, FLAG) && has(element, SWITCH)) {
            problems.broken(element, find(element, SWITCH), "A parameter cannot have both @Flag and @Switch", element);
        } else if (parameter.isFlag() && has(element, ARG_TYPE)) {
            problems.broken(element, find(element, ARG_TYPE), "@ArgType cannot be used for a flag or a switch", element);
        }
        if (has(element, SWITCH) && !valueTypes.acceptsBoolean(parameter.type())) {
            problems.suspicious(element, find(element, SWITCH),
                    "The value of a switch is a boolean and cannot be passed as '" + parameter.type() + "'. Use @Flag for other values");
        }
        checkReadAs(parameter);
        checkDefault(parameter);
        checkDefaultProvider(element);
        checkRange(parameter);
    }

    private void checkReadAs(CommandParameter parameter) {
        VariableElement element = parameter.element();
        String mode = ImperatAnnotations.stringMode(element);
        if (mode == null) {
            return;
        }
        AnnotationMirror readAs = find(element, READ_AS);
        boolean noText = valueTypes.isPlainValue(parameter.valueType()) && !valueTypes.isText(parameter.valueType())
                                 || valueTypes.takesEverything(parameter.valueType());
        String onlyText = "@ReadAs works only on a String, not on '" + parameter.type() + "'";
        if (has(element, SWITCH)) {
            problems.broken(element, readAs, onlyText, element);
        } else if (noText && !has(element, ARG_TYPE)) {
            // An argument type that the plugin registers for it may read a String.
            problems.suspicious(element, readAs, onlyText + " unless another argument type is registered for it");
        } else if (has(element, GREEDY) && !mode.equals("GREEDY")) {
            problems.broken(element, readAs, "A @Greedy argument cannot be read as " + mode, element);
        } else if (has(element, FLAG) && mode.equals("GREEDY")) {
            problems.broken(element, readAs, "The value of a flag cannot be greedy", element);
        }
    }

    private void checkDefault(CommandParameter parameter) {
        VariableElement element = parameter.element();
        AnnotationMirror annotation = find(element, DEFAULT);
        if (annotation == null || has(element, SWITCH) || has(element, ARG_TYPE)) {
            return;
        }
        for (String text : strings(annotation)) {
            // A flag with a blank default has none.
            boolean read = !(has(element, FLAG) && text.isBlank());
            if (read && !valueTypes.canParse(parameter.valueType(), text)) {
                problems.suspicious(element, annotation, "The default '" + text + "' is no valid '" + parameter.valueType()
                                                                 + "' unless another argument type is registered for it");
            }
        }
    }

    private void checkDefaultProvider(VariableElement element) {
        AnnotationMirror annotation = find(element, DEFAULT_PROVIDER);
        if (annotation == null || has(element, DEFAULT)) {
            return;
        }
        for (var provider : ImperatAnnotations.classes(annotation)) {
            if (!(provider instanceof DeclaredType declared && declared.asElement() instanceof TypeElement type) || canBeCreated(type)) {
                continue;
            }
            String message = "'" + type.getSimpleName() + "' has to be a concrete class with a constructor without parameters";
            if (type.getAnnotationMirrors().stream().allMatch(ImperatAnnotations::isOfLibrary)) {
                problems.broken(element, annotation, message, element);
            } else {
                // Lombok may still add the constructor.
                problems.suspicious(element, annotation, message);
            }
        }
    }

    private static boolean canBeCreated(TypeElement type) {
        boolean inner = type.getNestingKind().isNested() && !type.getModifiers().contains(Modifier.STATIC);
        return !inner && type.getKind() != ElementKind.ENUM && !type.getModifiers().contains(Modifier.ABSTRACT)
                       && ElementFilter.constructorsIn(type.getEnclosedElements()).stream()
                                  .anyMatch(constructor -> constructor.getParameters().isEmpty());
    }

    private void checkRange(CommandParameter parameter) {
        VariableElement element = parameter.element();
        AnnotationMirror range = find(element, RANGE);
        if (range == null) {
            return;
        }
        if (valueTypes.isLimitedNumber(parameter.valueType())) {
            double min = ImperatAnnotations.number(range, "min", Double.class, -Double.MAX_VALUE);
            double max = ImperatAnnotations.number(range, "max", Double.class, Double.MAX_VALUE);
            if (parameter.isFlag()) {
                problems.suspicious(element, range, "@Range has no effect on a flag");
            } else if (min > max) {
                problems.suspicious(element, range, "No number is between " + min + " and " + max);
            }
        } else if (!has(element, ARG_TYPE)
                           && (valueTypes.isPlainValue(parameter.valueType()) || valueTypes.takesEverything(parameter.valueType()))) {
            problems.suspicious(element, range, "@Range has no effect on '" + parameter.type()
                                                        + "', only on byte, short, int, long, float and double");
        }
    }

    /** Arguments and flags are told apart by their names. */
    void checkNames(List<CommandParameter> parameters) {
        Map<String, CommandParameter> arguments = new HashMap<>();
        Map<String, CommandParameter> flags = new HashMap<>();
        for (CommandParameter parameter : parameters) {
            if (parameter.isContextResolved() || parameter.isInherited()) {
                continue;
            }
            if (parameter.isFlag()) {
                AnnotationMirror annotation = find(parameter.element(), has(parameter.element(), FLAG) ? FLAG : SWITCH);
                parameter.flagNames().forEach(name -> claim(flags, name, parameter, annotation));
            } else if (parameter.declaredName() != null) {
                claim(arguments, parameter.name(), parameter, find(parameter.element(), NAMED));
            }
        }
    }

    private void claim(Map<String, CommandParameter> known, String name, CommandParameter parameter, AnnotationMirror annotation) {
        CommandParameter first = hasPlaceholder(name) ? null : known.putIfAbsent(name, parameter);
        if (first != null) {
            problems.suspicious(parameter.element(), annotation, "The name '" + name + "' already belongs to parameter '"
                                                                         + first.sourceName() + "', so they cannot be told apart");
        }
    }
}
