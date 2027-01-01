package studio.mevera.imperat;

import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.annotations.base.element.ClassElement;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.annotations.base.element.ParseElement;
import studio.mevera.imperat.annotations.types.DefaultPermissions;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.PrivateReply;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;

import java.lang.annotation.Annotation;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * What a command sets for Discord beyond its arguments: by annotation, or else by the functions of the config.
 *
 * @param defaultPermissions gives the default permissions for the name of a root command, {@code null} for everyone
 * @param privateReplies     tells for the full name of a command, such as {@code "ticket staff add"}, whether it
 *                           replies privately
 */
record JdaCommandSettings(
        Function<? super String, DefaultMemberPermissions> defaultPermissions,
        Predicate<? super String> privateReplies
) {

    static final JdaCommandSettings NONE = new JdaCommandSettings(name -> null, path -> false);

    // ---------------------------------------------------------------- default permissions

    /**
     * @param command a root command or a shortcut
     * @throws IllegalStateException if {@link DefaultPermissions} is where Discord has no such setting
     */
    DefaultMemberPermissions defaultPermissionsOf(Command<JdaCommandSource> command) {
        // A shortcut must not show what the command it belongs to hides.
        Command<JdaCommandSource> root = command;
        for (Command<JdaCommandSource> registered : command.imperat().getRegisteredCommands()) {
            if (ownerBelow(registered, command) != null) {
                root = registered;
            }
        }
        DefaultMemberPermissions declared = declaredPermissions(root, root, null);
        if (declared == null) {
            declared = defaultPermissions.apply(root.getName());
        }
        return declared == null ? DefaultMemberPermissions.ENABLED : declared;
    }

    /** @param known what the commands so far declare, {@code null} for nothing */
    private static @Nullable DefaultMemberPermissions declaredPermissions(
            Command<JdaCommandSource> root,
            Command<JdaCommandSource> command,
            @Nullable DefaultMemberPermissions known
    ) {
        for (CommandPathway<JdaCommandSource> pathway : command.getDedicatedPathways()) {
            ParseElement<?> declaring = annotatedSubcommandClass(pathway.getMethodElement());
            if (declaring == null) {
                declaring = nearest(pathway.getMethodElement(), commandOf(pathway), DefaultPermissions.class);
            }
            if (declaring == null) {
                continue;
            }
            if (!declaresRoot(declaring, pathway)) {
                throw new IllegalStateException(
                        "@DefaultPermissions on " + describe(declaring) + " has no effect: Discord only has default"
                                + " permissions for the whole command /" + root.getName() + ". Put it on the class or"
                                + " method that declares the root command, or use defaultPermissions(...) of the config.");
            }
            DefaultMemberPermissions declared = permissionsOf(declaring);
            if (known != null && !known.equals(declared)) {
                throw new IllegalStateException(
                        "@DefaultPermissions on " + describe(declaring) + " differs from that on another part of the"
                                + " command /" + root.getName() + ", but Discord has one setting for the whole command.");
            }
            known = declared;
        }
        for (Command<JdaCommandSource> subCommand : command.getSubCommands()) {
            known = declaredPermissions(root, subCommand, known);
        }
        return known;
    }

    /** A class where the annotation is wrong for whatever it declares, also if the pathway is of another command. */
    private static @Nullable ParseElement<?> annotatedSubcommandClass(@Nullable ParseElement<?> from) {
        for (ParseElement<?> element = from; element != null; element = element.getParent()) {
            if (element instanceof ClassElement && element.isAnnotationPresent(SubCommand.class)
                        && element.isAnnotationPresent(DefaultPermissions.class)) {
                return element;
            }
        }
        return null;
    }

    private static boolean declaresRoot(ParseElement<?> element, CommandPathway<JdaCommandSource> pathway) {
        if (element instanceof ClassElement) {
            return !element.isAnnotationPresent(SubCommand.class);
        }
        return element.isAnnotationPresent(RootCommand.class)
                       || element.isAnnotationPresent(PathwayCommand.class)
                                  && pathway.getArguments().stream().noneMatch(argument -> argument.isCommand());
    }

    private static DefaultMemberPermissions permissionsOf(ParseElement<?> element) {
        var permissions = element.getAnnotation(DefaultPermissions.class).value();
        // JDA takes an empty list for everyone.
        return permissions.length == 0 ? DefaultMemberPermissions.DISABLED : DefaultMemberPermissions.enabledFor(permissions);
    }

    private static String describe(ParseElement<?> element) {
        return element instanceof MethodElement method
                       ? "method '" + method.getName() + "' of class '" + method.getParent().getName() + "'"
                       : "class '" + element.getName() + "'";
    }

    // ---------------------------------------------------------------- private replies

    boolean repliesPrivately(CommandPathway<JdaCommandSource> pathway) {
        ParseElement<?> element = pathway.getMethodElement();
        Command<JdaCommandSource> command = commandOf(pathway);
        if (element == null) { // as in the pathway of a shortcut
            element = pathway.getOwningCommand().getAnnotatedElement();
            command = ownerOf(pathway.getOwningCommand());
        }
        ParseElement<?> declaring = nearest(element, command, PrivateReply.class);
        return declaring != null
                       ? declaring.getAnnotation(PrivateReply.class).value()
                       : privateReplies.test(SlashCommandMapper.fullNameOf(pathway));
    }

    // ---------------------------------------------------------------- where an annotation counts

    /**
     * The element that has the annotation: a method, or the next class around it. Left out are the classes of other
     * commands: a class may also declare root commands besides its own, and pathways of any command.
     *
     * @param command the command that the method runs
     */
    private static @Nullable ParseElement<?> nearest(
            @Nullable ParseElement<?> from,
            Command<JdaCommandSource> command,
            Class<? extends Annotation> annotation
    ) {
        for (ParseElement<?> element = from; element != null; element = element.getParent()) {
            if (element.isAnnotationPresent(annotation) && !isOfOtherCommand(element, command)) {
                return element;
            }
        }
        return null;
    }

    /** Whether the element is the class of a command that is neither the given one nor above it. */
    private static boolean isOfOtherCommand(ParseElement<?> element, Command<JdaCommandSource> command) {
        if (!(element instanceof ClassElement) || nameDeclaredBy(element) == null) {
            return false;
        }
        for (Command<JdaCommandSource> level = command; level != null; level = level.getParent()) {
            if (declares(element, level)) {
                return false;
            }
        }
        return true;
    }

    /** Whether the command is the one of this class. The same name below another command is another command. */
    private static boolean declares(@Nullable ParseElement<?> clazz, @Nullable Command<JdaCommandSource> command) {
        String name = clazz == null ? null : nameDeclaredBy(clazz);
        if (name == null || command == null || !command.hasName(command.imperat().config().replacePlaceholders(name))) {
            return false;
        }
        return clazz.isAnnotationPresent(RootCommand.class)
                       ? !command.hasParent()
                       : declares(clazz.getParent(), command.getParent());
    }

    private static @Nullable String nameDeclaredBy(ParseElement<?> clazz) {
        RootCommand root = clazz.getAnnotation(RootCommand.class);
        if (root != null) {
            return root.value()[0];
        }
        SubCommand sub = clazz.getAnnotation(SubCommand.class);
        return sub == null ? null : sub.value()[0];
    }

    /**
     * The command that the pathway runs, which is the last one it names: the pathways of {@link PathwayCommand} belong
     * to the root and hold their literals as arguments.
     */
    private static Command<JdaCommandSource> commandOf(CommandPathway<JdaCommandSource> pathway) {
        Command<JdaCommandSource> command = pathway.getOwningCommand();
        for (Argument<JdaCommandSource> argument : pathway.getArguments()) {
            if (argument.isCommand()) {
                command = argument.asCommand();
            }
        }
        return command;
    }

    /** The command that a shortcut belongs to, or else the command itself. */
    private static Command<JdaCommandSource> ownerOf(Command<JdaCommandSource> command) {
        for (Command<JdaCommandSource> registered : command.imperat().getRegisteredCommands()) {
            Command<JdaCommandSource> owner = ownerBelow(registered, command);
            if (owner != null) {
                return owner;
            }
        }
        return command;
    }

    private static @Nullable Command<JdaCommandSource> ownerBelow(
            Command<JdaCommandSource> command,
            Command<JdaCommandSource> shortcut
    ) {
        if (command.getShortcuts().stream().anyMatch(own -> own == shortcut)) {
            return command;
        }
        for (Command<JdaCommandSource> subCommand : command.getSubCommands()) {
            Command<JdaCommandSource> owner = ownerBelow(subCommand, shortcut);
            if (owner != null) {
                return owner;
            }
        }
        return null;
    }
}
