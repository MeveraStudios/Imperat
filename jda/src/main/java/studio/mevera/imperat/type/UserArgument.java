package studio.mevera.imperat.type;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.User;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.JdaCommandSource;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.exception.CommandException;
import studio.mevera.imperat.exception.JdaArgumentParseException;
import studio.mevera.imperat.responses.JdaResponseKey;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * A Discord user, given as a mention ({@code <@id>}) or an ID. Users the command already carries
 * (a slash option, a mention in the message) are found even when they are not cached; any other ID
 * (a text command's typed ID of someone the bot hasn't seen, who left, or never joined) is fetched from Discord.
 *
 * <p>For a received slash or text command, Imperat fetches these users before it runs the command, and no thread
 * waits for them. The command then runs on another thread than the one that received it. Only when the bot runs a
 * command itself, such as with {@code imperat.execute(...)}, does parsing hold the calling thread until Discord
 * answers, for 5 seconds at most. Do not do that on a thread that JDA delivers events or answers on.</p>
 *
 * <p>A received command still waits while it is parsed if nothing shows beforehand that it needs the user:</p>
 * <ul>
 *   <li>A command processor or a {@code CommandPreProcessEvent} listener puts the ID into the input.</li>
 *   <li>A type of your own gets the ID from elsewhere, neither from the input nor from a default value, and passes
 *   it to this type. An example is a type that reads {@code owner} as the ID in the bot's settings.</li>
 *   <li>A {@code DefaultValueProvider} names another user each time it is asked.</li>
 * </ul>
 * <p>A {@code CompletableFuture<User>} parameter waits as well, but on the worker thread that completes it.</p>
 */
public final class UserArgument extends SimpleArgumentType<JdaCommandSource, User> {

    /** How long a fetch from Discord may hold the command; it only happens for IDs not carried or cached. */
    private static final long LOOKUP_SECONDS = 5;

    private final JDA jda;

    public UserArgument(JDA jda) {
        this.jda = jda;
    }

    @Override
    public @NotNull User parse(@NotNull CommandContext<JdaCommandSource> context, @NotNull Argument<JdaCommandSource> argument, @NotNull String input)
            throws CommandException {
        long id = Snowflakes.parse(input);
        if (id == 0) {
            throw new JdaArgumentParseException(JdaResponseKey.UNKNOWN_USER, input);
        }
        JdaCommandSource source = context.source();
        User user = source.origin() == null ? jda.getUserById(id) : source.findUser(id);
        if (user == null && !source.hasLookedUpUser(id)) {
            user = retrieve(id);
        }
        if (user == null) {
            throw new JdaArgumentParseException(JdaResponseKey.UNKNOWN_USER, input);
        }
        return user;
    }

    /** Waits for the user from Discord; null when Discord has no such user or doesn't answer in time. */
    @Nullable User retrieve(long id) {
        try {
            return jda.retrieveUserById(id).submit().get(LOOKUP_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException | TimeoutException unknownOrSlow) {
            return null;
        }
    }
}
