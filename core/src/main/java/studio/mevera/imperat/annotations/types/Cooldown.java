package studio.mevera.imperat.annotations.types;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.concurrent.TimeUnit;

/**
 * Applies a per-invocation cooldown to a command method.
 * Prevents repeated execution until the specified duration elapses.
 *
 * <p>Cooldowns are kept in memory, or in the
 * {@linkplain studio.mevera.imperat.ConfigBuilder#cooldownStorage storage} of the config.</p>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Cooldown {

    long value();

    TimeUnit unit();

    String permission() default "";
}
