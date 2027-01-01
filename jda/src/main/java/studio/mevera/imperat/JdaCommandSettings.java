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
        Command<JdaCommandSource> root = ownerOf(command);
        DefaultMemberPermissions declared = declaredPermissions(root, root, null);
        if (declared == null) {
            declared = defaultPermissions.apply(root.getName());
        }
        return declared == null ? DefaultMemberPermissions.ENABLED : declared;
    }

    /** A shortcut must not show what the command it belongs to hides. */
    private static Command<JdaCommandSource> ownerOf(Command<JdaCommandSource> command) {
        for (Command<JdaCommandSource> registered : command.imperat().getRegisteredCommands()) {
            if (registered.getAllShortcuts().stream().anyMatch(shortcut -> shortcut == command)) {
                return registered;
            }
        }
        return command;
    }

    /** @param known what the commands so far declare, {@code null} for nothing */
    private static @Nullable DefaultMemberPermissions declaredPermissions(
            Command<JdaCommandSource> root,
            Command<JdaCommandSource> command,
            @Nullable DefaultMemberPermissions known
    ) {
        for (CommandPathway<JdaCommandSource> pathway : command.getDedicatedPathways()) {
            ParseElement<?> declaring = nearest(pathway.getMethodElement(), DefaultPermissions.class);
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
        if (element == null) {
            element = pathway.getOwningCommand().getAnnotatedElement(); // the pathway of a shortcut has no method
        }
        ParseElement<?> declaring = nearest(element, PrivateReply.class);
        return declaring != null
                       ? declaring.getAnnotation(PrivateReply.class).value()
                       : privateReplies.test(SlashCommandMapper.fullNameOf(pathway));
    }

    // ----------------------------------------------------------------

    /**
     * The element that has the annotation: a method, or the next class around it. Left out are the classes of other
     * commands, which are those around a root command of its own.
     */
    private static @Nullable ParseElement<?> nearest(@Nullable ParseElement<?> from, Class<? extends Annotation> annotation) {
        boolean passedRoot = false;
        for (ParseElement<?> element = from; element != null; element = element.getParent()) {
            boolean isRoot = element.isAnnotationPresent(RootCommand.class);
            boolean isOtherCommand = passedRoot && (isRoot || element.isAnnotationPresent(SubCommand.class));
            if (!isOtherCommand && element.isAnnotationPresent(annotation)) {
                return element;
            }
            passedRoot |= isRoot;
        }
        return null;
    }
}
