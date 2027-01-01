package studio.mevera.imperat.annotations.types;

import studio.mevera.imperat.command.arguments.type.Cursor;
import studio.mevera.imperat.context.ArgumentInput;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a parameter or type as greedy, consuming the remainder of the input
 * instead of a single token (e.g., capturing full sentences).
 *
 * <p>Since 4.5.0 a greedy {@code String}, also one inside an {@code Optional} or a {@code CompletableFuture},
 * is the text exactly as it was typed. {@code /say it's  "me" \o/} passes {@code it's  "me" \o/}, and
 * {@code /say "hello world"} passes {@code "hello world"} including the quotes, which earlier versions removed.
 * The text starts at its first word and ends at the last one, so the spaces around it are left out. It goes on
 * to the end of the line, unless its {@link #limit()}, the arguments after it or a flag end it earlier.</p>
 *
 * <p>The typed text is not available if a flag in the middle of it was taken out, or if a processor or an
 * event changed the {@link ArgumentInput}. The value then consists of the tokens that are left, without the quotes
 * around them and joined with single spaces.</p>
 *
 * <p>Greedy collections, arrays, maps and custom types still read these tokens. A custom type can read
 * the typed text with {@link Cursor#collectRemainingAsTyped()}.</p>
 *
 * <p>{@code @ReadAs(StringMode.GREEDY)} does the same for a {@code String}, without a limit of its own.</p>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.PARAMETER})
public @interface Greedy {

    int limit() default -1; // Optional limit on the number of tokens to consume, -1 for unlimited
}
