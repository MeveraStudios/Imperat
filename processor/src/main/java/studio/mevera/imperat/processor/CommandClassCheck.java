package studio.mevera.imperat.processor;

import static studio.mevera.imperat.processor.ImperatAnnotations.DEPENDENCY;
import static studio.mevera.imperat.processor.ImperatAnnotations.EXCEPTION_HANDLER;
import static studio.mevera.imperat.processor.ImperatAnnotations.EXECUTE;
import static studio.mevera.imperat.processor.ImperatAnnotations.EXTERNAL_SUB_COMMAND;
import static studio.mevera.imperat.processor.ImperatAnnotations.PATHWAY_COMMAND;
import static studio.mevera.imperat.processor.ImperatAnnotations.PROCESSOR;
import static studio.mevera.imperat.processor.ImperatAnnotations.ROOT_COMMAND;
import static studio.mevera.imperat.processor.ImperatAnnotations.SUB_COMMAND;
import static studio.mevera.imperat.processor.ImperatAnnotations.find;
import static studio.mevera.imperat.processor.ImperatAnnotations.has;
import static studio.mevera.imperat.processor.ImperatAnnotations.hasAny;
import static studio.mevera.imperat.processor.ImperatAnnotations.hasPlaceholder;
import static studio.mevera.imperat.processor.ImperatAnnotations.mayBeReplaced;
import static studio.mevera.imperat.processor.ImperatAnnotations.strings;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;

/**
 * Checks one class the way {@code AnnotationReaderImpl} and {@code CommandElementParser} of core read it. A class is
 * checked on its own, as nothing tells whether the class around it is registered or only groups some commands.
 */
final class CommandClassCheck {

    private final Problems problems;
    private final CommandMethodCheck methodCheck;

    CommandClassCheck(Types types, Elements elements, Problems problems) {
        this.problems = problems;
        this.methodCheck = new CommandMethodCheck(types, elements, problems);
    }

    void check(TypeElement type) {
        if (isAbnormal(type)) {
            // Cannot be registered, and is skipped inside a class that is.
            return;
        }
        if (type.getNestingKind().isNested() && !belongsToCommand(type)) {
            // A helper of the plugin, which core skips too.
            return;
        }
        checkDependencies(type);

        List<ExecutableElement> methods = methodsOf(type);
        if (has(type, ROOT_COMMAND)) {
            checkNames(type, ROOT_COMMAND, true);
        } else if (has(type, SUB_COMMAND)) {
            checkNames(type, SUB_COMMAND, true);
        }
        for (ExecutableElement method : methods) {
            checkMethod(type, method);
        }
        if (isCommand(type)) {
            checkExternalClasses(type);
            checkNestedRoots(type);
        }
        if (has(type, ROOT_COMMAND) || methods.stream().anyMatch(method -> has(method, ROOT_COMMAND))) {
            checkRootNames(type, new HashMap<>());
        }
    }

    private void checkMethod(TypeElement type, ExecutableElement method) {
        methodCheck.checkDeclaration(method);

        boolean subCommand = has(method, SUB_COMMAND);
        if (subCommand) {
            checkNames(method, SUB_COMMAND, isCommand(type));
        } else if (has(method, ROOT_COMMAND)) {
            checkNames(method, ROOT_COMMAND, true);
        }
        if (subCommand && has(method, PATHWAY_COMMAND) && !has(method, ROOT_COMMAND)) {
            problems.broken(method, find(method, PATHWAY_COMMAND),
                    "@PathwayCommand cannot be combined with @SubCommand, its syntax starts with a root command", method);
        }

        if (isCommand(type)) {
            if (subCommand && has(method, ROOT_COMMAND)) {
                problems.broken(method, find(method, ROOT_COMMAND),
                        "@RootCommand cannot be combined with @SubCommand, a root command has no parent", type, method);
            }
            methodCheck.checkHandlers(type, method);
            if (hasAny(method, EXECUTE, SUB_COMMAND, ROOT_COMMAND, PATHWAY_COMMAND)) {
                methodCheck.checkCommand(type, method);
            }
        } else if (hasAny(method, ROOT_COMMAND, PATHWAY_COMMAND)) {
            methodCheck.checkCommand(type, method);
        } else if (!mayBeReplaced(type)) {
            warnAboutIgnored(type, method);
        }
    }

    private void warnAboutIgnored(TypeElement type, ExecutableElement method) {
        Stream.of(EXECUTE, SUB_COMMAND, PROCESSOR)
                .filter(annotation -> has(method, annotation))
                .findFirst()
                .ifPresent(annotation -> problems.suspicious(method, find(method, annotation),
                        "@" + annotation + " is ignored, because class '" + type.getSimpleName()
                                + "' is neither a @RootCommand nor a @SubCommand"));
    }

    /**
     * @param element a class or a method
     * @param parsed  whether the command is created, and not only read
     */
    private void checkNames(Element element, String annotation, boolean parsed) {
        AnnotationMirror mirror = find(element, annotation);
        for (String name : strings(mirror)) {
            if (name.contains(" ")) {
                problems.broken(element, mirror, "The command name '" + name + "' contains a space");
            } else if (parsed && name.isBlank()) {
                problems.suspicious(element, mirror, "A blank command name can never be typed");
            } else if (parsed && name.chars().anyMatch(Character::isWhitespace)) {
                problems.suspicious(element, mirror, "The command name '" + name + "' contains whitespace, so it can never be typed");
            }
        }
        if (parsed && ImperatAnnotations.isEmptyArray(mirror)) {
            problems.broken(element, mirror, "@" + annotation + " needs at least one name", element);
        }
    }

    private void checkDependencies(TypeElement type) {
        for (Element field : ElementFilter.fieldsIn(type.getEnclosedElements())) {
            if (has(field, DEPENDENCY) && field.getModifiers().contains(Modifier.FINAL)) {
                problems.broken(field, find(field, DEPENDENCY), "A field with @Dependency cannot be final");
            }
        }
    }

    private void checkExternalClasses(TypeElement type) {
        AnnotationMirror mirror = find(type, EXTERNAL_SUB_COMMAND);
        if (mirror == null) {
            return;
        }
        for (TypeMirror listed : ImperatAnnotations.classes(mirror)) {
            if (!(listed instanceof DeclaredType declared && declared.asElement() instanceof TypeElement external)) {
                continue;
            }
            boolean usable = !isAbnormal(external) && has(external, SUB_COMMAND);
            if (!usable && !declaresRoot(external, new HashSet<>())) {
                problems.broken(type, mirror, "Class '" + external.getSimpleName()
                                                      + "' is listed in @ExternalSubCommand but is not a concrete class with @SubCommand",
                        Stream.concat(Stream.of(type), partsOf(external)).toArray(Element[]::new));
            }
        }
    }

    /** Whether a class has a root command of its own, for which an external class may be listed too. */
    private static boolean declaresRoot(TypeElement type, Set<TypeElement> visited) {
        if (!visited.add(type)) {
            return false;
        }
        Stream<TypeElement> external = !has(type, EXTERNAL_SUB_COMMAND) ? Stream.empty()
                                               : ImperatAnnotations.classes(find(type, EXTERNAL_SUB_COMMAND)).stream()
                                                         .filter(DeclaredType.class::isInstance)
                                                         .map(listed -> (TypeElement) ((DeclaredType) listed).asElement());
        return has(type, ROOT_COMMAND)
                       || methodsOf(type).stream().anyMatch(method -> hasAny(method, ROOT_COMMAND, PATHWAY_COMMAND))
                       || Stream.concat(external, nestedClassesOf(type)).anyMatch(child -> declaresRoot(child, visited));
    }

    /** A class, its methods and the same of its nested classes. */
    private static Stream<Element> partsOf(TypeElement type) {
        return Stream.of(Stream.of(type), methodsOf(type).stream(), nestedClassesOf(type).flatMap(CommandClassCheck::partsOf))
                       .flatMap(parts -> parts);
    }

    private void checkNestedRoots(TypeElement type) {
        nestedClassesOf(type)
                .filter(nested -> has(nested, SUB_COMMAND) && has(nested, ROOT_COMMAND))
                .forEach(nested -> problems.broken(nested, find(nested, ROOT_COMMAND),
                        "@RootCommand cannot be combined with @SubCommand, a root command has no parent", type, nested));
    }

    /**
     * Every root command in a class that declares one itself is registered together with it, so all of their names
     * have to be different.
     *
     * @param known the names found so far, each with the class or method that declares it
     */
    private void checkRootNames(TypeElement type, Map<String, Element> known) {
        Stream.concat(Stream.of(type), methodsOf(type).stream())
                .filter(element -> has(element, ROOT_COMMAND))
                .forEach(element -> checkRootName(element, known));
        nestedClassesOf(type).forEach(nested -> checkRootNames(nested, known));
    }

    private void checkRootName(Element element, Map<String, Element> known) {
        AnnotationMirror mirror = find(element, ROOT_COMMAND);
        for (String name : strings(mirror)) {
            Element first = hasPlaceholder(name) ? null : known.putIfAbsent(name.trim().toLowerCase(Locale.ROOT), element);
            if (first != null && first != element) {
                problems.broken(element, mirror, "The root command '" + name + "' is already declared by '" + first + "'", first, element);
                return;
            }
        }
    }

    /** Whether a nested class declares anything of a command, like {@code AnnotationReaderImpl#belongsToCommand}. */
    private static boolean belongsToCommand(TypeElement type) {
        return hasAny(type, ROOT_COMMAND, SUB_COMMAND, EXTERNAL_SUB_COMMAND)
                       || methodsOf(type).stream().anyMatch(method -> hasAny(method,
                               ROOT_COMMAND, SUB_COMMAND, PATHWAY_COMMAND, EXECUTE, PROCESSOR, EXCEPTION_HANDLER))
                       || nestedClassesOf(type).anyMatch(CommandClassCheck::belongsToCommand);
    }

    static boolean isCommand(TypeElement type) {
        return hasAny(type, ROOT_COMMAND, SUB_COMMAND);
    }

    /** The same as {@code AnnotationHelper#isAbnormalClass}. */
    private static boolean isAbnormal(TypeElement type) {
        return type.getKind().isInterface() || type.getKind() == ElementKind.ENUM || type.getModifiers().contains(Modifier.ABSTRACT);
    }

    static List<ExecutableElement> methodsOf(TypeElement type) {
        return ElementFilter.methodsIn(type.getEnclosedElements());
    }

    private static Stream<TypeElement> nestedClassesOf(TypeElement type) {
        return ElementFilter.typesIn(type.getEnclosedElements()).stream().filter(nested -> !isAbnormal(nested));
    }
}
