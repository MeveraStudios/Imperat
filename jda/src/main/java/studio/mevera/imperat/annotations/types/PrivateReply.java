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
 * <p>On a class it holds for every command the class declares, also in nested and external subcommand classes. In the
 * class of a command, that leaves out the other {@code @RootCommand}s inside it. The annotation that is nearest to the method decides. Without any,
 * it is up to {@link JdaConfigBuilder#privateReplies(boolean)}.</p>
 *
 * <p><b>Slash commands.</b> Discord wants to know whether the answers are private before the options are read. So
 * overloads that are one and the same command to Discord, such as several {@code @Execute} methods of a class, all answer
 * privately as soon as one of them does.</p>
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
