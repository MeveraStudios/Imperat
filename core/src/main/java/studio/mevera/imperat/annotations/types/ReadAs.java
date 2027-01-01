package studio.mevera.imperat.annotations.types;

import studio.mevera.imperat.command.arguments.StringMode;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Chooses how a {@code String} parameter is read, instead of the mode of the configuration. It works on a
 * {@code String}, an {@code Optional<String>}, a {@code CompletableFuture<String>} and on the value of a flag.
 *
 * <pre>{@code
 * void tag(CommandSource source, @ReadAs(StringMode.SINGLE_QUOTED_ONLY) String name)
 * }</pre>
 *
 * @since 4.5.0
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.PARAMETER)
public @interface ReadAs {

    StringMode value();
}
