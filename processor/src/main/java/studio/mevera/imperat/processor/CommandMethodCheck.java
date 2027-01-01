package studio.mevera.imperat.processor;

import static studio.mevera.imperat.processor.ImperatAnnotations.CONFIRM;
import static studio.mevera.imperat.processor.ImperatAnnotations.COOLDOWN;
import static studio.mevera.imperat.processor.ImperatAnnotations.EXCEPTION_HANDLER;
import static studio.mevera.imperat.processor.ImperatAnnotations.EXECUTE;
import static studio.mevera.imperat.processor.ImperatAnnotations.EXPLICIT_RETURN_RESOLVER;
import static studio.mevera.imperat.processor.ImperatAnnotations.FLAG;
import static studio.mevera.imperat.processor.ImperatAnnotations.NAMED;
import static studio.mevera.imperat.processor.ImperatAnnotations.PATHWAY_COMMAND;
import static studio.mevera.imperat.processor.ImperatAnnotations.PROCESSOR;
import static studio.mevera.imperat.processor.ImperatAnnotations.ROOT_COMMAND;
import static studio.mevera.imperat.processor.ImperatAnnotations.SHORTCUT;
import static studio.mevera.imperat.processor.ImperatAnnotations.SUB_COMMAND;
import static studio.mevera.imperat.processor.ImperatAnnotations.SWITCH;
import static studio.mevera.imperat.processor.ImperatAnnotations.find;
import static studio.mevera.imperat.processor.ImperatAnnotations.has;
import static studio.mevera.imperat.processor.ImperatAnnotations.hasAny;
import static studio.mevera.imperat.processor.ImperatAnnotations.hasPlaceholder;
import static studio.mevera.imperat.processor.ImperatAnnotations.strings;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;

/** Checks the methods of a command class the way {@code CommandElementParser} of core parses them. */
final class CommandMethodCheck {

    private static final String COMMAND_CONTEXT = "studio.mevera.imperat.context.CommandContext";
    /** A literal and its aliases in the syntax of a pathway, like {@code PathwaySyntaxParser#LITERAL_PATTERN}. */
    private static final Pattern LITERAL = Pattern.compile("[a-zA-Z0-9_][a-zA-Z0-9_-]*(\\|[a-zA-Z0-9_][a-zA-Z0-9_-]*)*");
    /** The name that a parameter has at runtime if the plugin is compiled without {@code -parameters}. */
    private static final Pattern UNKNOWN_NAME = Pattern.compile("arg\\d+");

    private final Types types;
    private final Elements elements;
    private final Problems problems;
    private final ValueTypes valueTypes;
    private final ParameterCheck parameterCheck;

    CommandMethodCheck(Types types, Elements elements, Problems problems) {
        this.types = types;
        this.elements = elements;
        this.problems = problems;
        this.valueTypes = new ValueTypes(types, elements);
        this.parameterCheck = new ParameterCheck(valueTypes, problems);
    }

    /** What is read from every method of a class, whether it is a command or not. */
    void checkDeclaration(ExecutableElement method) {
        AnnotationMirror resolver = find(method, EXPLICIT_RETURN_RESOLVER);
        if (resolver != null && method.getReturnType().getKind() == TypeKind.VOID) {
            problems.broken(method, resolver, "@ExplicitReturnResolver needs a method that returns something");
        }
        for (VariableElement parameter : method.getParameters()) {
            AnnotationMirror flag = has(parameter, FLAG) ? find(parameter, FLAG) : find(parameter, SWITCH);
            if (flag != null && ImperatAnnotations.isEmptyArray(flag) && !has(parameter, NAMED)) {
                problems.broken(parameter, flag, "A flag needs at least one name", parameter);
            }
        }
    }

    /** Checks the methods with {@code @Processor} or {@code @ExceptionHandler} of a command class. */
    void checkHandlers(TypeElement type, ExecutableElement method) {
        AnnotationMirror processor = find(method, PROCESSOR);
        AnnotationMirror handler = find(method, EXCEPTION_HANDLER);
        if ((processor != null || handler != null) && !hasAny(method, EXECUTE, SUB_COMMAND, ROOT_COMMAND, PATHWAY_COMMAND)) {
            checkAccess(method);
        }
        if (processor != null) {
            checkProcessor(type, method, processor);
        }
        if (handler != null) {
            checkExceptionHandler(method, handler);
        }
    }

    private void checkProcessor(TypeElement type, ExecutableElement method, AnnotationMirror processor) {
        if (!has(type, ROOT_COMMAND)) {
            problems.broken(method, processor, "Only the class of a @RootCommand can have a @Processor", type);
            return;
        }
        List<? extends VariableElement> parameters = method.getParameters();
        if (parameters.size() != 1 || !isUnresolved(parameters.getFirst())
                                              && !valueTypes.isSubclass(parameters.getFirst().asType(), COMMAND_CONTEXT)) {
            problems.broken(method, processor, "A @Processor method takes exactly one parameter, a CommandContext or an ExecutionContext");
        }
    }

    private void checkExceptionHandler(ExecutableElement method, AnnotationMirror handler) {
        List<? extends VariableElement> parameters = method.getParameters();
        List<TypeMirror> handled = ImperatAnnotations.classes(handler);
        if (handled.isEmpty() || parameters.stream().anyMatch(CommandMethodCheck::isUnresolved)) {
            return;
        }
        if (parameters.size() != 2 || !acceptsContext(parameters.getLast().asType())) {
            problems.broken(method, handler, "An @ExceptionHandler method takes exactly two parameters, the error and a CommandContext");
        } else if (!types.isSameType(types.erasure(handled.getFirst()), types.erasure(parameters.getFirst().asType()))) {
            problems.broken(method, handler, "The first parameter of an @ExceptionHandler method has to be of the type in the annotation, "
                                                     + handled.getFirst());
        }
    }

    private boolean acceptsContext(TypeMirror type) {
        TypeElement context = elements.getTypeElement(COMMAND_CONTEXT);
        return context == null || valueTypes.isSubclass(type, COMMAND_CONTEXT)
                       || types.isSubtype(types.erasure(context.asType()), types.erasure(type));
    }

    private static boolean isUnresolved(VariableElement parameter) {
        return parameter.asType().getKind() == TypeKind.ERROR;
    }

    /** Checks a method that runs a command. */
    void checkCommand(TypeElement type, ExecutableElement method) {
        checkAccess(method);
        checkCooldown(method);
        checkConfirm(method);
        checkShortcuts(method);
        List<CommandParameter> parameters = method.getParameters().stream().map(CommandParameter::new).toList();
        if (parameters.isEmpty()) {
            problems.broken(method, null, "A command method needs the command source as its first parameter");
            return;
        }
        checkSource(parameters.getFirst());

        List<CommandParameter> arguments = parameters.subList(1, parameters.size());
        arguments.stream().filter(argument -> !argument.isContextResolved()).forEach(parameterCheck::check);
        parameterCheck.checkNames(arguments);
        if (takesArgumentsInOrder(type, method) && !isKotlin(type)) {
            // In Kotlin an argument is optional too if it has a default value, which the stubs of kapt do not show.
            List<CommandParameter> positional = arguments.stream().filter(CommandParameter::isPositional).toList();
            checkOptionals(positional);
            checkGreedy(type, method, positional);
        }
        if (has(method, PATHWAY_COMMAND) && !has(method, ROOT_COMMAND)) {
            checkPathways(method, parameters);
        }
    }

    /**
     * Whether the input follows the order of the parameters. It follows the syntax instead if the method only has a
     * {@code @PathwayCommand}, and core ignores the other annotations in a class that is no command.
     */
    private static boolean takesArgumentsInOrder(TypeElement type, ExecutableElement method) {
        return has(method, ROOT_COMMAND) || CommandClassCheck.isCommand(type) && hasAny(method, EXECUTE, SUB_COMMAND);
    }

    private void checkAccess(ExecutableElement method) {
        if (!method.getModifiers().contains(Modifier.PUBLIC)) {
            problems.broken(method, null, "Method '" + method.getSimpleName() + "' must be public to be a part of a command");
        }
    }

    private void checkSource(CommandParameter first) {
        if (valueTypes.isPlainValue(first.type())) {
            problems.suspicious(first.element(), null, "The first parameter of a command method is the command source, and '" + first.type()
                                                               + "' is none unless a provider is registered for it");
        }
    }

    private void checkCooldown(ExecutableElement method) {
        AnnotationMirror cooldown = find(method, COOLDOWN);
        if (cooldown == null) {
            return;
        }
        long length = ImperatAnnotations.number(cooldown, "value", Long.class, 1L);
        if (length <= 0) {
            problems.suspicious(method, cooldown, "A cooldown of " + length + " has no effect");
        } else if (isTooLong(length, cooldown)) {
            problems.broken(method, cooldown, "The cooldown is too long", method);
        }
    }

    private void checkConfirm(ExecutableElement method) {
        AnnotationMirror confirm = find(method, CONFIRM);
        if (confirm == null) {
            return;
        }
        long length = ImperatAnnotations.number(confirm, "value", Long.class, 1L);
        if (length <= 0) {
            problems.broken(method, confirm, "Nobody can confirm a command within a time limit of " + length, method);
        } else if (isTooLong(length, confirm)) {
            problems.broken(method, confirm, "The time limit is too long", method);
        }
    }

    /** Whether the length is more than a {@link Duration} can be. It never is in seconds, the default unit of {@code @Confirm}. */
    private static boolean isTooLong(long length, AnnotationMirror annotation) {
        if (!(ImperatAnnotations.value(annotation, "unit").map(AnnotationValue::getValue).orElse(null) instanceof VariableElement unit)) {
            return false;
        }
        try {
            Duration.of(length, TimeUnit.valueOf(unit.getSimpleName().toString()).toChronoUnit());
            return false;
        } catch (ArithmeticException ex) {
            return true;
        }
    }

    private void checkShortcuts(ExecutableElement method) {
        AnnotationMirror shortcut = find(method, SHORTCUT);
        if (shortcut == null) {
            return;
        }
        for (String name : strings(shortcut)) {
            if (name.isEmpty()) {
                problems.broken(method, shortcut, "A shortcut cannot be empty", method);
            } else if (name.contains(" ") && !hasPlaceholder(name)) {
                problems.broken(method, shortcut, "The shortcut '" + name + "' contains a space", method);
            }
        }
    }

    private void checkOptionals(List<CommandParameter> positional) {
        for (int i = 1; i < positional.size(); i++) {
            CommandParameter required = positional.get(i);
            List<CommandParameter> optionals = positional.subList(0, i).stream().filter(CommandParameter::isOptional).toList();
            if (!required.isOptional() && !optionals.isEmpty()) {
                CommandParameter optional = mostCertain(optionals);
                problems.broken(required.element(), null,
                        "Required argument '" + required.name() + "' cannot follow the optional argument '" + optional.name()
                                + "'. Move the optional ones to the end, or turn them into flags",
                        required.element(), optional.element());
            }
        }
    }

    private void checkGreedy(TypeElement type, ExecutableElement method, List<CommandParameter> positional) {
        for (int i = 0; i < positional.size() - 1; i++) {
            CommandParameter greedy = positional.get(i);
            if (greedy.isOptional()) {
                // What follows is optional too, which core allows.
                return;
            }
            CommandParameter next = mostCertain(positional.subList(i + 1, positional.size()));
            String message = "Argument '" + greedy.name() + "' takes the rest of the input, so no argument like '" + next.name()
                                     + "' can follow it";
            AnnotationMirror annotation = find(greedy.element(), ImperatAnnotations.GREEDY);
            if (annotation != null) {
                boolean unlimited = ImperatAnnotations.number(annotation, "limit", Integer.class, -1) == -1;
                if (!unlimited || valueTypes.isLimitedNumber(greedy.valueType())) {
                    continue;
                }
                if (mayShareNode(type, method, greedy)) {
                    problems.suspicious(greedy.element(), annotation, message);
                } else {
                    problems.broken(greedy.element(), annotation, message, greedy.element(), next.element());
                }
            } else if (!has(greedy.element(), ImperatAnnotations.ARG_TYPE) && valueTypes.takesEverything(greedy.valueType())) {
                problems.suspicious(greedy.element(), null, message + ", unless another argument type is registered for it");
            }
        }
    }

    /**
     * Whether another method of the same command may declare the argument first and without {@code @Greedy}. Methods
     * share the arguments that have the same name and type, and the first one decides what they are like.
     */
    private boolean mayShareNode(TypeElement type, ExecutableElement method, CommandParameter greedy) {
        if (!has(method, EXECUTE)) {
            return false;
        }
        int index = method.getParameters().indexOf(greedy.element());
        for (ExecutableElement other : CommandClassCheck.methodsOf(type)) {
            if (other.equals(method) || !hasAny(other, EXECUTE, PATHWAY_COMMAND)) {
                continue;
            }
            for (int i = 1; i < other.getParameters().size(); i++) {
                CommandParameter parameter = new CommandParameter(other.getParameters().get(i));
                // Without -parameters the name only depends on the position.
                boolean sameName = parameter.name().equals(greedy.name())
                                           || i == index && parameter.declaredName() == null && greedy.declaredName() == null;
                if (sameName && types.isSameType(parameter.type(), greedy.type())
                            && !has(parameter.element(), ImperatAnnotations.GREEDY)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The first parameter that no annotation replacer can change, or else the first one. */
    private static CommandParameter mostCertain(List<CommandParameter> parameters) {
        return parameters.stream()
                       .filter(parameter -> !ImperatAnnotations.mayBeReplaced(parameter.element()))
                       .findFirst()
                       .orElseGet(parameters::getFirst);
    }

    /** Every argument in the syntax of a pathway has to be a parameter of the method. */
    private void checkPathways(ExecutableElement method, List<CommandParameter> parameters) {
        AnnotationMirror pathway = find(method, PATHWAY_COMMAND);
        if (parameters.stream().anyMatch(parameter -> hasPlaceholder(parameter.name()))) {
            return;
        }
        for (String syntax : strings(pathway)) {
            Stream.of(syntax.trim().split("\\s+"))
                    .skip(1)
                    .filter(token -> !LITERAL.matcher(token).matches() && !hasPlaceholder(token))
                    .filter(token -> !UNKNOWN_NAME.matcher(argumentNameOf(token)).matches())
                    .filter(token -> parameters.stream().noneMatch(parameter -> parameter.name().equals(argumentNameOf(token))))
                    .forEach(token -> problems.broken(method, pathway,
                            "'" + token + "' in the syntax '" + syntax + "' belongs to no parameter of the method",
                            parameters.stream().map(CommandParameter::element).toArray(Element[]::new)));
        }
    }

    private static String argumentNameOf(String token) {
        return token.replaceAll("[\\[\\]<>-]", "");
    }

    private static boolean isKotlin(TypeElement type) {
        return type.getAnnotationMirrors().stream().anyMatch(mirror -> ImperatAnnotations.nameOf(mirror).equals("kotlin.Metadata"));
    }
}
