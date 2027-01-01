package studio.mevera.imperat.annotations.base;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.Imperat;
import studio.mevera.imperat.annotations.base.element.ClassElement;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.annotations.base.element.RootCommandClass;
import studio.mevera.imperat.annotations.base.element.selector.ElementSelector;
import studio.mevera.imperat.annotations.base.parsers.CommandClassParser;
import studio.mevera.imperat.annotations.base.parsers.MethodCommandExceptionHandler;
import studio.mevera.imperat.annotations.types.ExceptionHandler;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.ExternalSubCommand;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.Processor;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.exception.AmbiguousCommandException;
import studio.mevera.imperat.exception.DuplicateCommandException;
import studio.mevera.imperat.util.ImperatDebugger;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

@ApiStatus.Internal
final class AnnotationReaderImpl<S extends CommandSource> implements AnnotationReader<S> {

    private static final Set<Class<? extends Annotation>> CLASS_ANNOTATIONS = Set.of(
            RootCommand.class, SubCommand.class, ExternalSubCommand.class
    );
    private static final Set<Class<? extends Annotation>> METHOD_ANNOTATIONS = Set.of(
            RootCommand.class, SubCommand.class, PathwayCommand.class, Execute.class, Processor.class, ExceptionHandler.class
    );

    //private final Comparator<Method> METHOD_COMPARATOR;

    private final Imperat<S> imperat;
    private final AnnotationParser<S> parser;
    private final ElementSelector<MethodElement> methodSelector;
    private final RootCommandClass<S> rootCommandClass;
    private final ClassElement classElement;

    AnnotationReaderImpl(
            Imperat<S> imperat,
            ElementSelector<MethodElement> methodSelector,
            AnnotationParser<S> parser,
            Object instance
    ) {
        if (AnnotationHelper.isAbnormalClass(instance.getClass())) {
            throw new IllegalArgumentException("Failed to parse the abnormal class '%s'".formatted(instance.getClass().getTypeName()));
        }
        this.imperat = imperat;
        this.parser = parser;
        this.rootCommandClass = new RootCommandClass<>(instance.getClass(), instance);
        this.methodSelector = methodSelector;
        //METHOD_COMPARATOR = Comparator.comparingInt(m -> AnnotationHelper.loadMethodPriority(m, imperat.config()));
        this.classElement = read(imperat);
    }

    private @NotNull ClassElement read(Imperat<S> imperat) {
        return readClass(imperat, parser, null, rootCommandClass.proxyClass());
    }

    private @NotNull ClassElement readClass(
            Imperat<S> imperat,
            AnnotationParser<S> parser,
            @Nullable ClassElement parent,
            @NotNull Class<?> clazz
    ) {
        if (clazz.isAnnotationPresent(RootCommand.class)) {
            String[] names = clazz.getDeclaredAnnotation(RootCommand.class).value();
            validateCmdNames(names, clazz, null);
        } else if (clazz.isAnnotationPresent(SubCommand.class)) {
            String[] names = clazz.getDeclaredAnnotation(SubCommand.class).value();
            validateCmdNames(names, clazz, null);
        }

        ClassElement root = parent == null ?
                                    new ClassElement(parser, null, clazz, rootCommandClass.proxyInstance())
                                    : new ClassElement(parser, parent, clazz);

        //Adding methods with their parameters
        List<Method> methods;
        try {
            methods = SourceOrderHelper.getMethodsInSourceOrder(clazz);
        } catch (Exception e) {
            ImperatDebugger.error(AnnotationReaderImpl.class, "readClass", e);
            throw new RuntimeException(e);
        }

        //Arrays.sort(methods, METHOD_COMPARATOR);
        for (Method method : methods) {
            MethodElement methodElement = new MethodElement(parser, root, method);
            if (method.isAnnotationPresent(SubCommand.class)) {
                String[] names = method.getDeclaredAnnotation(SubCommand.class).value();
                validateCmdNames(names, clazz, method);
            } else if (method.isAnnotationPresent(RootCommand.class)) {
                String[] names = method.getDeclaredAnnotation(RootCommand.class).value();
                validateCmdNames(names, clazz, method);
            }

            if (methodSelector.canBeSelected(imperat, parser, methodElement, false)) {
                root.addChild(methodElement);
            }
        }

        //We add external subcommand classes from @ExternalSubCommand as children
        if (root.isAnnotationPresent(ExternalSubCommand.class)) {
            ExternalSubCommand externalSubCommand = root.getAnnotation(ExternalSubCommand.class);
            assert externalSubCommand != null;
            for (Class<?> subClass : externalSubCommand.value()) {
                ImperatDebugger.debug("Found %s's external sub command class '%s'", root.getElement().getTypeName(), subClass.getTypeName());
                root.addChild(
                        readClass(imperat, parser, root, subClass)
                );
            }
        }

        //Adding inner classes
        List<Class<?>> innerClasses;
        try {
            innerClasses = SourceOrderHelper.getInnerClassesInSourceOrder(clazz);

        } catch (Exception e) {
            ImperatDebugger.error(AnnotationReaderImpl.class, "readClass", e);
            throw new RuntimeException(e);
        }

        for (Class<?> child : innerClasses) {
            if (AnnotationHelper.isAbnormalClass(child)) {
                ImperatDebugger.debug("Ignoring abnormal sub class '%s'", child.getTypeName());
                continue;
            }
            if (!belongsToCommand(child)) {
                ImperatDebugger.debug("Ignoring helper class '%s'", child.getTypeName());
                continue;
            }
            root.addChild(
                    readClass(imperat, parser, root, child)
            );
        }

        return root;
    }

    /**
     * Whether a nested class declares anything of a command, itself or in a class inside it. Any other one is a helper of the
     * plugin, such as a record or an anonymous {@code Runnable}, that Imperat may not even be able to create.
     */
    private boolean belongsToCommand(Class<?> nested) {
        return isAnnotated(nested, CLASS_ANNOTATIONS)
                       || Stream.of(nested.getDeclaredMethods()).anyMatch(method -> isAnnotated(method, METHOD_ANNOTATIONS))
                       || SourceOrderHelper.getInnerClassesInSourceOrder(nested).stream()
                                  .anyMatch(child -> !AnnotationHelper.isAbnormalClass(child) && belongsToCommand(child));
    }

    /** An annotation with a replacer counts too, as it may stand for one of the {@code types}. */
    private boolean isAnnotated(AnnotatedElement element, Set<Class<? extends Annotation>> types) {
        return Stream.of(element.getDeclaredAnnotations())
                       .map(Annotation::annotationType)
                       .anyMatch(type -> types.contains(type) || parser.hasAnnotationReplacerFor(type));
    }

    private void validateCmdNames(String[] arr, Class<?> clazz, @Nullable Method method) {

        List<String> invalidNames = new ArrayList<>();
        for (String n : arr) {
            if (isCmdNameInvalid(n)) {
                invalidNames.add(n);
            }
        }

        if (!invalidNames.isEmpty()) {
            throw new IllegalArgumentException("Invalid command name(s): '" + String.join(",", invalidNames) + "' \n "
                                                       + "Command names shouldn't contain any spaces! Declared by class '" + clazz.getName() + "'"
                                                       + (method == null ? "" : ", method '" + method.getName() + "'"));
        }
    }

    private boolean isCmdNameInvalid(String name) {
        return name.contains(" ");
    }

    @Override
    public RootCommandClass<S> getRootClass() {
        return rootCommandClass;
    }

    @Override
    public ClassElement getParsedClass() {
        return classElement;
    }

    @Override
    public void acceptCommandsParsing(CommandClassParser<S, Set<Command<S>>> visitor) {
        List<Command<S>> added = new ArrayList<>();
        // The @PathwayCommand roots of earlier classes that this class adds pathways to.
        List<Command<S>> extended = new ArrayList<>();
        try {
            var collectedCommands = classElement.accept(visitor);
            if (collectedCommands == null) {
                return;
            }

            for (Command<S> loaded : collectedCommands) {
                List<Command<S>> registered = isRegistered(loaded) ? extended : added;
                registered.add(loaded);
                try {
                    imperat.registerSimpleCommand(loaded);
                } catch (AmbiguousCommandException | DuplicateCommandException rejected) {
                    // Thrown before anything is registered. Its labels may belong to other commands.
                    registered.removeLast();
                    throw rejected;
                }
            }
        } catch (Throwable failure) {
            takeBack(visitor, added, extended, failure);
            throw failure;
        }
    }

    private boolean isRegistered(Command<S> command) {
        return imperat.getCommand(command.getName()) == command;
    }

    /**
     * Leaves nothing behind of a class that failed. An extended root is unregistered while it still has
     * the shortcuts of the class, so that they are removed too, and registered again as it was before.
     */
    private void takeBack(CommandClassParser<S, ?> visitor, List<Command<S>> added, List<Command<S>> extended, Throwable failure) {
        for (Command<S> command : Stream.concat(added.stream(), extended.stream()).filter(this::isRegistered).toList()) {
            attempt(() -> imperat.unregisterCommand(command.getName()), failure);
        }
        attempt(visitor::discardLastClass, failure);
        for (Command<S> command : extended) {
            attempt(() -> imperat.registerSimpleCommand(command), failure);
        }
    }

    private static void attempt(Runnable step, Throwable failure) {
        try {
            step.run();
        } catch (Throwable ex) {
            failure.addSuppressed(ex);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <E extends Throwable> void acceptThrowableResolversParsing(CommandClassParser<S, Set<MethodCommandExceptionHandler<?, S>>> visitor) {
        Set<MethodCommandExceptionHandler<?, S>> collectedErrorHandlers = classElement.accept(visitor);
        if (collectedErrorHandlers == null) {
            return;
        }
        for (var errorHandler : collectedErrorHandlers) {
            Class<E> castedExceptionType = (Class<E>) errorHandler.getExceptionType();
            imperat.config().setErrorHandler(castedExceptionType, (MethodCommandExceptionHandler<E, S>) errorHandler);
        }
    }
}
