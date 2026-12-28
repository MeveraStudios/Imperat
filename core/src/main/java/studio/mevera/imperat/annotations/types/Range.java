package studio.mevera.imperat.annotations.types;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Constrains a numeric parameter or type to a minimum/maximum value.
 * Values outside the bounds should be rejected by the parser/validator.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.PARAMETER})
public @interface Range {

    /** Lower bound, inclusive. {@code -Double.MAX_VALUE} (the default) means no lower bound. */
    double min() default -Double.MAX_VALUE;

    double max() default Double.MAX_VALUE;

}
