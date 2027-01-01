package studio.mevera.imperat.annotations.base.parsers;

import static studio.mevera.imperat.annotations.base.AnnotationHelper.isAbnormalClass;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.Imperat;
import studio.mevera.imperat.ImperatConfig;
import studio.mevera.imperat.annotations.base.AnnotationParser;
import studio.mevera.imperat.annotations.base.ExecutorServiceProvider;
import studio.mevera.imperat.annotations.base.MethodCommandExecutor;
import studio.mevera.imperat.annotations.base.element.ClassElement;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.annotations.base.element.ParameterElement;
import studio.mevera.imperat.annotations.base.element.ParseElement;
import studio.mevera.imperat.annotations.base.element.selector.ElementSelector;
import studio.mevera.imperat.annotations.types.Async;
import studio.mevera.imperat.annotations.types.Confirm;
import studio.mevera.imperat.annotations.types.Cooldown;
import studio.mevera.imperat.annotations.types.Description;
import studio.mevera.imperat.annotations.types.ExceptionHandler;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.ExternalSubCommand;
import studio.mevera.imperat.annotations.types.InheritedArg;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.Permission;
import studio.mevera.imperat.annotations.types.Processor;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Secret;
import studio.mevera.imperat.annotations.types.Shortcut;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandCoordinator;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.processors.CommandPostProcessor;
import studio.mevera.imperat.command.processors.CommandPreProcessor;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.exception.CommandExceptionHandler;
import studio.mevera.imperat.exception.DuplicateCommandException;
import studio.mevera.imperat.exception.InvalidSourceException;
import studio.mevera.imperat.permissions.PermissionsData;
import studio.mevera.imperat.util.asm.MethodCaller;
import studio.mevera.imperat.util.asm.MethodCallerFactory;
import studio.mevera.imperat.util.priority.Priority;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

public class CommandElementParser<S extends CommandSource> extends CommandClassParser<S, Set<Command<S>>> {

    private final ImperatConfig<S> config;
    private final ElementSelector<MethodElement> methodSelector;
    private final ParameterParser<S> parameterParser;
    private final PathwaySyntaxParser<S> pathwaySyntaxParser;
    CommandElementParser(Imperat<S> imperat, AnnotationParser<S> parser, ElementSelector<MethodElement> methodSelector) {
        super(imperat, parser, methodSelector);
        this.config = imperat.config();
        this.methodSelector = methodSelector;
        this.parameterParser = new ParameterParser<>(config);
        this.pathwaySyntaxParser = PathwaySyntaxParser.of(imperat, this, parameterParser);
    }

    @Override
    public Set<Command<S>> visitCommandClass(@NotNull ClassElement clazz) {
        pathwaySyntaxParser.beginClass();
        Map<Command<S>, ParseElement<?>> roots = new LinkedHashMap<>();
        addRoot(roots, parseSpecificClass(null, clazz), clazz);
        parseEmbeddedRoots(clazz, roots, new HashSet<>());
        Set<Command<S>> commands = new LinkedHashSet<>(roots.keySet());
        commands.forEach(this::inheritShortcutPermissions);
        return commands;
    }

    @Override
    public void discardLastClass() {
        pathwaySyntaxParser.discardClass();
    }

    /**
     * Commands are equal when their names are, so a second root of one name would get lost without a word.
     *
     * @param roots the roots found so far, each with the class or method that declared it first
     */
    private void addRoot(Map<Command<S>, ParseElement<?>> roots, @Nullable Command<S> root, ParseElement<?> declaredBy) {
        if (root == null) {
            return;
        }
        ParseElement<?> first = roots.putIfAbsent(root, declaredBy);
        if (first == null || roots.keySet().stream().anyMatch(known -> known == root)) {
            return;
        }

        String name = root.getName();
        Command<S> owner = imperat.getCommand(name);
        if (owner != null) {
            // An earlier class has the name, so not even one of them could be registered.
            throw new DuplicateCommandException(name, name, owner.getName());
        }
        String declaration = first instanceof MethodElement method
                                     ? "method '" + method.getName() + "' of class '" + method.getParent().getName() + "'"
                                     : "class '" + first.getName() + "'";
        throw new IllegalStateException("The root command '" + name + "' is already declared by " + declaration + ".");
    }

    /**
     * A shortcut skips the commands above its pathway, so it has to require their permissions
     * itself. Done once the whole class is parsed, as parents are attached after their children.
     */
    private void inheritShortcutPermissions(Command<S> command) {
        if (!command.getShortcuts().isEmpty()) {
            PermissionsData required = PermissionsData.empty();
            for (Command<S> level = command; level != null; level = level.getParent()) {
                required.append(level.getPermissionsData());
            }
            command.getShortcuts().forEach(shortcut -> shortcut.setPermissionData(required.copy()));
        }
        command.getSubCommands().forEach(this::inheritShortcutPermissions);
    }

    private Command<S> parseMetaDataForCmd(Command<S> command, ParseElement<?> element) {
        Permission[] permAnnotations = element.getAnnotationsByType(Permission.class);
        PermissionsData permMeta = null;
        for (Permission permissionAnn : permAnnotations) {
            String permLine = config.replacePlaceholders(permissionAnn.value());
            if (permMeta == null) {
                permMeta = PermissionsData.fromText(permLine);
            } else {
                permMeta.append(PermissionsData.fromText(permLine));
            }
        }
        if (permMeta != null) {
            command.setPermissionData(permMeta);
        }

        Description descriptionAnn = element.getAnnotation(Description.class);
        if (descriptionAnn != null) {
            command.describe(descriptionAnn.value());
        }

        return command;
    }

    protected <E extends Throwable> Command<S> parseSpecificClass(@Nullable Command<S> parent, ClassElement clazz) {
        //core
        //two possibilities, either this class is a root command, or it's not. If it is, we parse it as a root command,
        // if it's not, we parse it as a regular class and look for methods and inner classes inside of it.
        Command<S> currentCommand;
        if (clazz.isAnnotationPresent(RootCommand.class)) {
            //umm
            RootCommand ann = clazz.getAnnotation(RootCommand.class);
            assert ann != null;

            if (parent != null) {
                throw new IllegalStateException(
                        "Class '" + clazz.getElement().getName() + "' is annotated with @RootCommand but has a parent command '"
                                + parent.getName() + "'. Root commands cannot have a parent."
                );
            }
            String[] values = config.replacePlaceholders(ann.value());

            currentCommand = Command.create(imperat, null, 0, values[0], clazz)
                                     .aliases(Arrays.asList(values).subList(1, values.length))
                                     .supressPermissionsForAutoCompletion(ann.skipSuggestionsChecks())
                                     .build();


        } else if (clazz.isAnnotationPresent(SubCommand.class)) {
            SubCommand ann = clazz.getAnnotation(SubCommand.class);
            assert ann != null;

            if (parent == null) {
                throw new IllegalStateException(
                        "Class '" + clazz.getElement().getName()
                                + "' is annotated with @SubCommand but does not have a parent command."
                                + " SubCommands must have a parent command."
                );
            }

            //verify that attachnode exists in parent command if it's not blank
            verifyAttachmentNodeExistsInParent(parent, ann.attachTo(), ann.value()[0]);

            String[] values = config.replacePlaceholders(ann.value());
            currentCommand = Command.create(imperat, parent, 0, values[0], clazz)
                                     .aliases(Arrays.asList(values).subList(1, values.length))
                                     .build();
        } else {
            return null;
        }

        parseMetaDataForCmd(currentCommand, clazz);

        if (clazz.isAnnotationPresent(Secret.class)) {
            currentCommand.setSecret(true);
        }

        //we process methods first, THEN we process classes inside of this class
        var methods = clazz.getChildren()
                              .stream()
                              .filter((e) -> e instanceof MethodElement)
                              .map((e) -> (MethodElement) e)
                              .sorted((m1, m2) -> {
                                  // Order: @Processor first, then @Execute, then @SubCommand, then the rest
                                  int rank1 = methodSortRank(m1);
                                  int rank2 = methodSortRank(m2);
                                  return Integer.compare(rank1, rank2);
                              })
                              .toList();

        for (MethodElement method : methods) {
            parsePart(method, () -> {
                parseMethod(parent, currentCommand, clazz, method);
                return null;
            });
        }

        //now we look for inner classes and process them as well, they might be annotated with @SubCommand
        var innerClasses = clazz.getChildren()
                                   .stream()
                                   .filter((e) -> e instanceof ClassElement)
                                   .filter((e) -> e.isAnnotationPresent(SubCommand.class))
                                   .map((e) -> (ClassElement) e)
                                   .filter((e) -> !isAbnormalClass(e))
                                   .toList();
        rejectUnusedExternalClasses(clazz, innerClasses);

        for (ClassElement inner : innerClasses) {
            parsePart(inner, () -> {
                Command<S> subCommand = parseSpecificClass(currentCommand, inner);
                if (subCommand != null) {
                    SubCommand ann = inner.getAnnotation(SubCommand.class);
                    assert ann != null;
                    String attachmentNodeFormat = ann.attachTo();
                    currentCommand.addSubCommand(subCommand, attachmentNodeFormat);
                }
                return null;
            });
        }

        return currentCommand;
    }

    /** Adds what one method of a command class declares to the command of that class. */
    @SuppressWarnings("unchecked")
    private <E extends Throwable> void parseMethod(
            @Nullable Command<S> parent,
            Command<S> currentCommand,
            ClassElement clazz,
            MethodElement method
    ) {
        verifyMethod(method);

        //either its @Execute, or its @Subcommand method or BOTH (which is weird but why not)
        if (method.isAnnotationPresent(ExceptionHandler.class)) {
            //we load it as a throwable resolver instead of a processor, and we don't care about the parent command
            ExceptionHandler ann = method.getAnnotation(ExceptionHandler.class);
            assert ann != null;

            var firstParam = method.getParameterAt(0);
            if (firstParam == null) {
                throw new IllegalStateException("Method '" + method.getName()
                                                        + "' is annotated with @ExceptionHandler but has no parameters. Exception handler "
                                                        + "methods must have at"
                                                        + " least one parameter of type Throwable.");
            }

            if (!Throwable.class.isAssignableFrom(firstParam.getElement().getType())) {
                throw new IllegalStateException("Method '" + method.getName()
                                                        + "' is annotated with @ExceptionHandler but its first parameter is of type '"
                                                        + firstParam.getElement().getType().getTypeName()
                                                        + "'. Exception handler methods must have a first parameter of type Throwable.");
            }
            if (ann.value() != firstParam.getElement().getType()) {
                throw new IllegalStateException("Method '" + method.getName()
                                                        + "' is annotated with @ExceptionHandler for error type '" + ann.value().getName()
                                                        + "' but its first parameter is of type '" + firstParam.getElement().getType()
                                                                                                             .getTypeName()
                                                        + "'. The first parameter of an exception handler method must be of the same type as "
                                                        + "the error type specified in the annotation.");
            }
            if (method.size() != 2 || !acceptsContext(method.getParameterAt(1))) {
                throw new IllegalStateException("Method '" + method.getName()
                                                        + "' is annotated with @ExceptionHandler but does not have exactly two parameters,"
                                                        + " the error and a CommandContext.");
            }

            Class<E> errorType = (Class<E>) ann.value();
            CommandExceptionHandler<E, S> handler = ErrorHandlerParsingVisitor.loadErrorHandler(clazz, method);
            currentCommand.setErrorHandler(errorType, handler);
        }

        if (method.isAnnotationPresent(Processor.class)) {

            if (parent != null) {
                throw new IllegalStateException(
                        "Method '" + method.getName() + "' in class '" + clazz.getElement().getName()
                                + "' is annotated with @Processor but belongs to a subcommand."
                                + " Processors can only be defined on root commands."
                );
            }

            var firstParam = method.getParameterAt(0);
            if (firstParam == null) {
                throw new IllegalStateException("Method '" + method.getName()
                                                        + "' is annotated with @Processor but has no parameters. Processor methods must have at"
                                                        + " least one parameter of type CommandContext or ExecutionContext.");
            }
            var rawType = firstParam.getElement().getType();
            if (!CommandContext.class.isAssignableFrom(rawType)) {
                throw new IllegalStateException(
                        "Method '" + method.getName() + "' is annotated with @Processor but its first parameter is of type '"
                                + firstParam.getElement().getType().getTypeName()
                                + "'. Processor methods must have a first parameter of type CommandContext or ExecutionContext.");
            }
            if (method.size() != 1) {
                throw new IllegalStateException("Method '" + method.getName()
                                                        + "' is annotated with @Processor but has more than one parameter. Processor methods"
                                                        + " only get the CommandContext or ExecutionContext.");
            }
            Processor processorAnn = method.getAnnotation(Processor.class);
            assert processorAnn != null;

            if (ExecutionContext.class.isAssignableFrom(rawType)) {
                //post processor
                currentCommand.addPostProcessor(
                        this.loadPostProcessorMethod(method, processorAnn)
                );
            } else {
                //pre processor
                currentCommand.addPreProcessor(
                        this.loadPreProcessorMethod(method, processorAnn)
                );
            }
        }

        if (method.isAnnotationPresent(Execute.class)) {
            CommandPathway<S> pathway = finalizedPathway(
                    method,
                    currentCommand,
                    parsePathwayMethod(currentCommand, method)
            ).build(currentCommand);
            currentCommand.addPathway(pathway);
        }

        if (method.isAnnotationPresent(SubCommand.class)) {
            var sub = parseCommandMethod(currentCommand, method);

            SubCommand ann = method.isAnnotationPresent(SubCommand.class) ? method.getAnnotation(SubCommand.class) :
                                     method.getParent().getAnnotation(SubCommand.class);
            assert ann != null;

            String attachmentNodeFormat = ann.attachTo();
            verifyAttachmentNodeExistsInParent(currentCommand, attachmentNodeFormat, sub.getName());
            currentCommand.addSubCommand(sub, attachmentNodeFormat);
        }


        if (method.isAnnotationPresent(PathwayCommand.class)) {
            PathwayCommand ann = method.getAnnotation(PathwayCommand.class);
            assert ann != null;
            for (String syntax : ann.value()) {
                String rootName = PathwaySyntaxParser.rootNames(syntax).getFirst();
                Command<S> providedRoot = currentCommand.hasName(rootName) ? currentCommand : null;
                pathwaySyntaxParser.loadCommand(providedRoot, syntax, method);
            }
        }
    }

    /** Fails for a method that is annotated as a part of a command but cannot be one, instead of skipping it. */
    private void verifyMethod(MethodElement method) {
        methodSelector.canBeSelected(imperat, parser, method, true);
        if (method.isAnnotationPresent(Execute.class) || method.isAnnotationPresent(SubCommand.class)
                    || method.isAnnotationPresent(RootCommand.class)) {
            verifySource(method, this::isSenderParameter);
        } else if (method.isAnnotationPresent(PathwayCommand.class)) {
            verifySource(method, first -> isSenderParameter(first) || mayBeProvidedBySource(method, first));
        }
    }

    private void verifySource(MethodElement method, Predicate<ParameterElement> isSource) {
        ParameterElement firstParam = method.getParameterAt(0);
        if (firstParam == null) {
            throw new IllegalStateException(
                    "Method '" + method.getElement().getName() + "', its first parameter is not a valid source type. The first parameter of a "
                            + "pathway-method must be a valid source type."
            );
        } else if (!isSource.test(firstParam)) {
            throw new InvalidSourceException(method, firstParam.getElement().getParameterizedType());
        }
    }

    /**
     * The first parameter of a {@link PathwayCommand} method may also be a type that only some senders have, such as
     * an OfflinePlayer on Bukkit. {@link ExecutionContext#provideSource(Type)} finds that out when the command runs,
     * so only what can never be the sender is told apart here: other types, and the arguments of the syntax.
     */
    private boolean mayBeProvidedBySource(MethodElement method, ParameterElement param) {
        PathwayCommand ann = method.getAnnotation(PathwayCommand.class);
        assert ann != null;
        if (!(param.getType() instanceof Class<?> type) || PathwaySyntaxParser.namesArgument(ann.value(), param.getName())) {
            return false;
        }
        try {
            Class<S> sourceClass = config.sourceClass();
            return isCastable(sourceClass, type) || isCastable(sourceClass.getMethod("origin").getReturnType(), type);
        } catch (NoSuchMethodException ex) {
            throw new IllegalStateException("Every CommandSource has an origin", ex);
        }
    }

    /** Whether an object of one type can be of the other type too, by the compiler's rules for a cast. */
    private static boolean isCastable(Class<?> from, Class<?> to) {
        return from.isAssignableFrom(to) || to.isAssignableFrom(from)
                       || from.isInterface() && !Modifier.isFinal(to.getModifiers())
                       || to.isInterface() && !Modifier.isFinal(from.getModifiers());
    }

    private static boolean acceptsContext(ParameterElement parameter) {
        Class<?> type = parameter.getElement().getType();
        return type.isAssignableFrom(CommandContext.class) || CommandContext.class.isAssignableFrom(type);
    }

    private void rejectUnusedExternalClasses(ClassElement clazz, List<ClassElement> subCommandClasses) {
        ExternalSubCommand ann = clazz.getAnnotation(ExternalSubCommand.class);
        if (ann == null) {
            return;
        }
        Set<Class<?>> listed = Set.copyOf(Arrays.asList(ann.value()));
        for (ParseElement<?> child : clazz.getChildren()) {
            if (child instanceof ClassElement external && listed.contains(external.getElement())
                        && !subCommandClasses.contains(external) && !declaresRoot(external)) {
                throw new IllegalStateException(
                        "Class '" + external.getName() + "' is listed in @ExternalSubCommand"
                                + " but is not a concrete class annotated with @SubCommand."
                );
            }
        }
    }

    private static boolean declaresRoot(ParseElement<?> element) {
        return element.isAnnotationPresent(RootCommand.class)
                       || element.isAnnotationPresent(PathwayCommand.class)
                       || element instanceof ClassElement clazz
                                  && clazz.getChildren().stream().anyMatch(CommandElementParser::declaresRoot);
    }

    private @NotNull CommandPostProcessor<S> loadPostProcessorMethod(MethodElement method, Processor processorAnn) {
        return new MethodPostProcessor<>(method, processorAnn);
    }

    private @NotNull CommandPreProcessor<S> loadPreProcessorMethod(MethodElement method, Processor processorAnn) {
        return new MethodPreProcessor<>(method, processorAnn);
    }

    private int methodSortRank(MethodElement method) {
        if (method.isAnnotationPresent(Processor.class) || method.isAnnotationPresent(ExceptionHandler.class)) {
            return 0;
        }
        if (method.isAnnotationPresent(Execute.class)) {
            return 1;
        }
        if (method.isAnnotationPresent(SubCommand.class)) {
            return 2;
        }
        return 3;
    }

    static final class MethodPostProcessor<S extends CommandSource> implements CommandPostProcessor<S> {

        private final Priority priority;

        private final MethodCaller.BoundMethodCaller boundMethodCaller;

        MethodPostProcessor(MethodElement method, Processor annotation) {
            this.priority = Priority.of(annotation.priority());
            try {
                boolean isStaticMethod = Modifier.isStatic(method.getModifiers());
                this.boundMethodCaller = MethodCallerFactory.methodHandles()
                                                 .createFor(method.getElement())
                                                 .bindTo(isStaticMethod ? null : method.getParent().getObjectInstance());
            } catch (Throwable ex) {
                throw new RuntimeException("Failed to create method caller for processor method '" + method.getName() + "'", ex);
            }
        }

        @Override
        public void process(ExecutionContext<S> context) {
            boundMethodCaller.call(context);
        }

        @Override
        public @NotNull Priority getPriority() {
            return priority;
        }

    }

    private void verifyAttachmentNodeExistsInParent(@Nullable Command<S> parent, String attachmentNode, String commandName) {
        if (attachmentNode.isBlank()) {
            return;
        }

        if (parent == null) {
            throw new IllegalStateException(
                    "Command '" + commandName + "' specifies an attachment node format of '" + attachmentNode
                            + "' but does not have a parent command. Only subcommands can specify an attachment node."
            );
        }

        boolean found = parent.getDedicatedPathways().stream()
                                .flatMap((path) -> path.getArguments().stream())
                                .anyMatch((arg) -> arg.format().equals(attachmentNode));
        if (!found) {
            throw new IllegalStateException(
                    "Command '" + commandName + "' specifies an attachment node format of '" + attachmentNode
                            + "' but no argument with that format was found"
                            + " in the parent command '" + parent.getName() + "'."
            );
        }
    }

    protected Command<S> parseCommandMethod(@Nullable Command<S> parent, MethodElement method) {
        Command<S> command;
        if (method.isAnnotationPresent(RootCommand.class)) {
            RootCommand ann = method.getAnnotation(RootCommand.class);
            assert ann != null;
            if (parent != null) {
                throw new IllegalStateException(
                        "Method '" + method.getElement().getName() + "' is annotated with @RootCommand but has a parent command '"
                                + parent.getName() + "'. Root commands cannot have a parent."
                );
            }
            String[] values = config.replacePlaceholders(ann.value());
            command = Command.create(imperat, null, 0, values[0], method)
                           .aliases(Arrays.asList(values).subList(1, values.length))
                           .supressPermissionsForAutoCompletion(ann.skipSuggestionsChecks())
                           .build();
        } else if (method.isAnnotationPresent(SubCommand.class)) {
            SubCommand ann = method.getAnnotation(SubCommand.class);
            assert ann != null;
            if (parent == null) {
                throw new IllegalStateException(
                        "Method '" + method.getElement().getName()
                                + "' is annotated with @SubCommand but does not have a parent command."
                                + " SubCommands must have a parent command."
                );
            }
            String[] values = config.replacePlaceholders(ann.value());
            command = Command.create(imperat, parent, 0, values[0], method)
                              .aliases(Arrays.asList(values).subList(1, values.length))
                              .build();
        } else if (method.isAnnotationPresent(PathwayCommand.class)) {
            PathwayCommand ann = method.getAnnotation(PathwayCommand.class);
            assert ann != null;

            boolean secret = method.isAnnotationPresent(Secret.class);
            for (String syntax : ann.value()) {
                List<String> cmdNames = PathwaySyntaxParser.rootNames(syntax);

                Command<S> builtRoot = Command.create(imperat, cmdNames.get(0), method)
                                              .aliases(cmdNames.subList(1, cmdNames.size()))
                                              .supressPermissionsForAutoCompletion(ann.suppressPermissionCheckDuringAutoCompletion())
                                              .build();

                if (secret) {
                    builtRoot.setSecret(true);
                }
                pathwaySyntaxParser.loadCommand(builtRoot, syntax, method);
            }
            return null;
        } else {
            return null;
        }

        /*if (command == null) {
            throw new IllegalStateException("Pathway-method '" + method.getName()
                                                    + "' is neither annotated with @RootCommand nor @SubCommand nor @PathwayCommand. Pathway "
                                                    + "methods must be annotated "
                                                    + "with either of these annotations.");
        }*/

        if (!method.isAnnotationPresent(SubCommand.class)) {
            command = parseMetaDataForCmd(command, method);
        }

        if (method.isAnnotationPresent(Secret.class)) {
            command.setSecret(true);
        }

        var pathway = finalizedPathway(
                method,
                command,
                parsePathwayMethod(command, method)
        ).build(command);

        command.addPathway(pathway);

        return command;
    }

    protected CommandPathway.Builder<S> parsePathwayMethod(Command<S> owningCommand, MethodElement method) {
        List<Argument<S>> personalParams = new ArrayList<>();
        List<ParameterElement> parameters = method.getParameters();
        for (int i = 0; i < parameters.size(); i++) {
            ParameterElement param = parameters.get(i);
            if ((i == 0 && isSenderParameter(param)) || param.isAnnotationPresent(InheritedArg.class)) {
                continue;
            }

            Argument<S> argument = parseMethodParameter(method, param);
            if (argument != null) {
                personalParams.add(argument);
            }
        }

        return processedPathway(
                method,
                CommandPathway.<S>builder(method)
                        .arguments(personalParams)
                        .examples(
                                (method.isAnnotationPresent(Execute.class) ?
                                         config.replacePlaceholders(Objects.requireNonNull(method.getAnnotation(Execute.class)).examples()) :
                                         new String[0])
                        )
                        .execute(MethodCommandExecutor.of(imperat, method))
        );


    }

    CommandPathway.Builder<S> processedPathway(MethodElement method, CommandPathway.Builder<S> builder) {
        Permission[] permissionsAnnotations = method.getAnnotationsByType(Permission.class);

        PermissionsData data = null;
        for (Permission ann : permissionsAnnotations) {
            String permLine = config.replacePlaceholders(ann.value());
            if (data == null) {
                data = PermissionsData.fromText(permLine);
            } else {
                data.append(PermissionsData.fromText(permLine));
            }
        }

        if (data != null) {
            builder.permission(data);
        }

        if (method.isAnnotationPresent(Description.class)) {
            Description ann = method.getAnnotation(Description.class);
            assert ann != null;
            String description = config.replacePlaceholders(ann.value());
            builder.description(studio.mevera.imperat.command.Description.of(description));
        }

        if (method.isAnnotationPresent(Cooldown.class)) {
            Cooldown ann = method.getAnnotation(Cooldown.class);
            assert ann != null;
            String perm = ann.permission().isEmpty() ? null : ann.permission();
            builder.cooldown(ann.value(), ann.unit(), perm);
        }

        if (method.isAnnotationPresent(Confirm.class)) {
            Confirm ann = method.getAnnotation(Confirm.class);
            assert ann != null;
            String perm = ann.permission().isEmpty() ? null : config.replacePlaceholders(ann.permission());
            builder.confirm(ann.value(), ann.unit(), perm);
        }

        if (method.isAnnotationPresent(Async.class)) {
            var ann = method.getAnnotation(Async.class);
            assert ann != null;
            ExecutorServiceProvider serviceProvider = config.getInstanceFactory().createInstance(config, ann.value());
            builder.coordinator(CommandCoordinator.async(serviceProvider.provideExecutorService()));
        }

        return builder;
    }

    CommandPathway.Builder<S> finalizedPathway(MethodElement method, Command<S> owningCommand, CommandPathway.Builder<S> builder) {

        List<Argument<S>> parsedMethodArgs = new ArrayList<>();
        List<ParameterElement> parameters = method.getParameters();
        for (int i = 0; i < parameters.size(); i++) {
            ParameterElement parameter = parameters.get(i);
            if (i == 0 && isSenderParameter(parameter)) {
                continue;
            }

            Argument<S> argument = parseMethodParameter(method, parameter);
            if (argument != null) {
                parsedMethodArgs.add(argument);
            }
        }

        Shortcut shortcutAnn = method.getAnnotation(Shortcut.class);
        if (shortcutAnn != null) {
            for (String rawValue : shortcutAnn.value()) {
                String shortcutValue = config.replacePlaceholders(rawValue);
                if (shortcutValue.isEmpty()) {
                    throw new IllegalStateException("Shortcut value cannot be empty for method '" + method.getName() + "'");
                }

                if (shortcutValue.contains(" ")) {
                    throw new IllegalStateException("Shortcut value cannot contain spaces for method '" + method.getName() + "'");
                }

                var shortcut = loadPathwayShortcut(method, parsedMethodArgs, owningCommand, builder, shortcutValue);
                owningCommand.addShortcut(shortcut);
            }
        }
        return builder;
    }

    protected Argument<S> parseMethodParameter(MethodElement method, ParameterElement parameter) {
        return parameterParser.parseParameter(parameter);
    }

    /**
     * @param parsed the classes and methods parsed so far, as an external class is read once for each
     *               class that lists it
     */
    private void parseEmbeddedRoots(ClassElement root, Map<Command<S>, ParseElement<?>> roots, Set<AnnotatedElement> parsed) {
        for (ParseElement<?> child : root.getChildren()) {
            parsePart(child, () -> {
                if (child instanceof ClassElement classChild) {
                    if (classChild.getElement().isAnnotationPresent(RootCommand.class) && parsed.add(classChild.getElement())) {
                        addRoot(roots, parseSpecificClass(null, classChild), classChild);
                    }
                    parseEmbeddedRoots(classChild, roots, parsed);
                } else if (child instanceof MethodElement methodChild) {

                    if ((methodChild.isAnnotationPresent(RootCommand.class) || methodChild.isAnnotationPresent(PathwayCommand.class))
                                && parsed.add(methodChild.getElement())) {
                        verifyMethod(methodChild);
                        addRoot(roots, parseCommandMethod(null, methodChild), methodChild);
                        addPathwayRoots(roots, methodChild);
                    }

                }
                return null;
            });
        }
    }

    private void addPathwayRoots(Map<Command<S>, ParseElement<?>> roots, MethodElement method) {
        PathwayCommand ann = method.getAnnotation(PathwayCommand.class);
        if (ann != null) {
            for (String syntax : ann.value()) {
                addRoot(roots, pathwaySyntaxParser.loadedRoot(syntax), method);
            }
        }
    }

    private boolean isSenderParameter(ParameterElement param) {
        Type type = param.getElement().getParameterizedType();
        // v4: a parameter qualifies as sender if the framework can either
        // (a) treat it as the canonical source S / its CommandSource
        // supertypes, (b) derive it from the source via a registered
        // SourceProvider (explicit per-type override), or (c) resolve it
        // through a ContextArgumentProvider (domain types). Both (b) and
        // (c) materialise at param-injection time via
        // ExecutionContextImpl.provideSource.
        return imperat.canBeSender(type)
                       || config.getSourceProvider(type) != null
                       || config.getContextArgumentProvider(type) != null;
    }

    private Command<S> loadPathwayShortcut(
            @NotNull MethodElement method,
            @NotNull List<Argument<S>> parseMethodParameters,
            @NotNull Command<S> originalCommand,
            @NotNull CommandPathway.Builder<S> originalPathway,
            @NotNull String shortcutValue
    ) {
        Command<S> shortcut = originalCommand.getShortcut(shortcutValue);
        if (shortcut == null) {
            shortcut = Command.create(imperat, shortcutValue, method)
                               .setMetaPropertiesFromOtherCommand(originalCommand)
                               .build();
        }

        CommandPathway<S> fabricated = CommandPathway.<S>builder()
                                               .arguments(parseMethodParameters)
                                               .execute(originalPathway.getExecution())
                                               .permission(originalPathway.getPermission())
                                               .description(originalPathway.getDescription())
                                               .examples(originalPathway.getExamples())
                                               .withFlags(originalPathway.getFlagArguments())
                                               .cooldownHandler(originalPathway.getCooldownHandler())
                                               .confirmation(originalPathway.getConfirmation())
                                               .coordinator(originalPathway.getCommandCoordinator())
                                               .build(shortcut);

        shortcut.addPathway(fabricated);
        return shortcut;
    }

    static final class MethodPreProcessor<S extends CommandSource> implements CommandPreProcessor<S> {

        private final Priority priority;
        private final MethodCaller.BoundMethodCaller boundMethodCaller;

        MethodPreProcessor(MethodElement method, Processor annotation) {
            this.priority = Priority.of(annotation.priority());
            try {
                boolean isStaticMethod = Modifier.isStatic(method.getModifiers());
                this.boundMethodCaller = MethodCallerFactory.methodHandles()
                                                 .createFor(method.getElement())
                                                 .bindTo(isStaticMethod ? null : method.getParent().getObjectInstance());
            } catch (Throwable ex) {
                throw new RuntimeException("Failed to create method caller for processor method '" + method.getName() + "'", ex);
            }
        }

        @Override
        public void process(CommandContext<S> context) {
            boundMethodCaller.call(context);
        }

        @Override
        public @NotNull Priority getPriority() {
            return priority;
        }

    }

}
