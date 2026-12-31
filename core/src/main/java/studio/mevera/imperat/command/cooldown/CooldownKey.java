package studio.mevera.imperat.command.cooldown;

import org.jetbrains.annotations.NotNull;
import studio.mevera.imperat.ConfigBuilder;
import studio.mevera.imperat.annotations.types.Shortcut;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.context.CommandSource;

import java.util.Objects;
import java.util.UUID;

/**
 * Names the cooldown of one source on one pathway. The key stays the same after a restart, as long as
 * the command is declared the same way.
 *
 * <p>The pathway is written like the line that runs it, with every argument and flag by its name and type:</p>
 * <pre>{@code
 * bank <account:java.lang.String> pay <amount:java.lang.Integer> [note:java.lang.String] --day:java.lang.Integer --silent
 * }</pre>
 *
 * <p>So every command, subcommand and overload has its own key. A {@link Shortcut} has the key of the
 * pathway it leads to, and every command shares the key {@code *} for the pathway of
 * {@link ConfigBuilder#globalDefaultPathwayBuilder(CommandPathway.Builder)}.</p>
 *
 * <p>The key changes, and the cooldowns stored under the old one are no longer found, when</p>
 * <ul>
 *     <li>a command or subcommand on the way gets another first name, or is moved below another command
 *     or argument,</li>
 *     <li>an argument on the way or a flag of the pathway is added, removed, renamed or gets another
 *     type, or an argument is moved or becomes optional or required.</li>
 * </ul>
 * <p>Aliases, permissions, descriptions, the duration of the cooldown and the names of the class and the
 * method have no influence. Neither has the plugin: plugins that share a database have to keep their keys
 * apart themselves.</p>
 *
 * @param source  the {@link CommandSource#uuid()} of the source, which is the same for every console
 * @param pathway the pathway in the form above, of any length
 * @since 4.5.0
 */
public record CooldownKey(@NotNull UUID source, @NotNull String pathway) {

    public CooldownKey {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(pathway, "pathway");
    }
}
