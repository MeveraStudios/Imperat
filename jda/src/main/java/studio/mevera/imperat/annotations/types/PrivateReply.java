package studio.mevera.imperat.annotations.types;

import studio.mevera.imperat.JdaCommandSource;
import studio.mevera.imperat.JdaConfigBuilder;
import studio.mevera.imperat.JdaPrivateReplier;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Shows the answers of a command only to the member who runs it: the "thinking…" response, every
 * {@link JdaCommandSource#reply(String) reply} and everything {@link JdaCommandSource#send sent}.
 *
 * <pre>{@code
 * @RootCommand("token")
 * @PrivateReply
 * public final class TokenCommand {
 *
 *     @Execute
 *     public void show(JdaCommandSource source) {
 *         source.reply("Your token: ...");
 *     }
 *
 *     @SubCommand("help")
 *     @PrivateReply(false)
 *     public void help(JdaCommandSource source) {
 *         source.reply("/token shows your token.");
 *     }
 * }
 * }</pre>
 *
 * <p>On the class of a command it holds for that command with all its subcommands, also those in nested and external
 * classes, but not for other commands that the class declares with {@code @RootCommand} or {@code @PathwayCommand}.
 * On a class that is no command itself it holds for every command the class declares. The annotation that is nearest to
 * the method decides. Without any, it is up to {@link JdaConfigBuilder#privateReplies(boolean)}.</p>
 *
 * <p><b>Slash commands.</b> Discord wants to know whether the answers are private before the options are read. So
 * overloads that are one and the same command to Discord, such as several {@code @Execute} methods of a class, all answer
 * privately as soon as one of them does. If a command runs another one with {@code imperat.execute(source, ...)},
 * its own setting stays in force: <b>a private command answers publicly when a public slash command runs it.</b></p>
 *
 * <p><b>Text commands</b> have no private messages. There the answers go through the {@link JdaPrivateReplier}, by
 * default one "Show" button for each, and every overload is on its own. Errors and warnings stay visible.</p>
 *
 * @since 4.5.0
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface PrivateReply {

    /**
     * @return {@code false} to answer publicly although the class or the config says otherwise
     */
    boolean value() default true;
}
