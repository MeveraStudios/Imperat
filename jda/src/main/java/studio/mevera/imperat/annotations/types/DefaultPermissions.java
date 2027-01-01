package studio.mevera.imperat.annotations.types;

import net.dv8tion.jda.api.Permission;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The Discord permissions a member needs to see and use a slash command, unless the server decides otherwise.
 *
 * <pre>{@code
 * @RootCommand("purge")
 * @DefaultPermissions(Permission.MESSAGE_MANAGE)
 * public final class PurgeCommand { ... }
 *
 * @RootCommand("setup")
 * @DefaultPermissions(Permission.ADMINISTRATOR) // administrators only
 * public final class SetupCommand { ... }
 * }</pre>
 *
 * <p>Discord knows this setting for whole commands only. So it belongs on a root command: on its {@code @RootCommand}
 * class or method, or on the method of a {@code @PathwayCommand} without further literals. On the class of a command it
 * is for that command alone, and not for other root commands that the class declares. A class that is no command itself
 * can have it for all root commands it declares, and the annotation nearest to the command decides. A
 * {@code @Shortcut} gets the permissions of the command it belongs to.</p>
 *
 * <p>On a subcommand or an {@code @Execute} method, the registration fails with an {@link IllegalStateException}, and
 * also if the parts of one command ask for different permissions.</p>
 *
 * <p>This only hides the command, and it is no replacement for {@code @Permission}, which Imperat checks itself: the
 * admins of a server can show the command to others, Discord does not apply the setting in direct messages, and text
 * commands do not have it.</p>
 *
 * @since 4.5.0
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface DefaultPermissions {

    /**
     * @return the permissions, of which the member needs all. None means the same as
     * {@link Permission#ADMINISTRATOR}: administrators only.
     */
    Permission[] value();
}
