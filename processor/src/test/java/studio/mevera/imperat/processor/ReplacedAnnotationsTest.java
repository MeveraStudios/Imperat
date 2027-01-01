package studio.mevera.imperat.processor;

import static org.assertj.core.api.Assertions.assertThat;
import static studio.mevera.imperat.processor.CommandSources.file;
import static studio.mevera.imperat.processor.CommandSources.root;

import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.base.AnnotationFactory;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

import java.lang.annotation.Annotation;
import java.util.List;
import java.util.Locale;

/** An annotation of the plugin can stand for others, which only an annotation replacer knows at runtime. */
class ReplacedAnnotationsTest {

    private static final String REQUIRED_AFTER_OPTIONAL = root("""
            @Execute public void run(TestCommandSource source, @Optional String first, @Mark int second) {}
            @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.%s) public @interface Mark {}
            """);

    @Test
    void isOnlyAWarningIfAReplacerMayRepairIt() {
        String source = REQUIRED_AFTER_OPTIONAL.formatted("RUNTIME");
        Compilation checked = Compilation.of(source);
        assertThat(checked.errors()).isEmpty();
        assertThat(checked.warnings()).singleElement().satisfies(warning -> assertThat(warning.getMessage(Locale.ROOT))
                .contains("'second' cannot follow", "unless an annotation replacer changes that"));

        Object command = Compilation.withoutProcessor(source).create("Commands");
        TestImperat imperat = TestImperatConfig.builder().build();
        imperat.registerAnnotationReplacer(markOf(command), (element, mark) -> List.of(AnnotationFactory.create(Optional.class)));
        imperat.registerCommand(command);
        assertThat(imperat.getCommand("r")).isNotNull();
    }

    @SuppressWarnings("unchecked")
    private static Class<Annotation> markOf(Object command) {
        return (Class<Annotation>) command.getClass().getDeclaredClasses()[0];
    }

    @Test
    void isAnErrorIfTheAnnotationIsNotThereAtRuntime() {
        assertThat(Compilation.of(REQUIRED_AFTER_OPTIONAL.formatted("CLASS")).errors()).hasSize(1);
    }

    @Test
    void isAnErrorIfNoReplacerCanRepairIt() {
        assertThat(Compilation.of(root("""
                @Mark @Execute void run(@Mark TestCommandSource source) {}
                @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Mark {}
                """)).errors()).singleElement().satisfies(error -> assertThat(error.getMessage(Locale.ROOT)).contains("must be public"));
    }

    @Test
    void isAnErrorIfAnotherOptionalIsCertain() {
        assertThat(Compilation.of(root("""
                @Execute public void run(TestCommandSource source, @Mark @Optional String first, @Optional String second, int third) {}
                @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Mark {}
                """)).errors()).singleElement()
                .satisfies(error -> assertThat(error.getMessage(Locale.ROOT)).contains("'third' cannot follow the optional argument 'second'"));
    }

    @Test
    void doesNotCallMethodsIgnoredIfTheClassMayBeACommand() {
        assertThat(Compilation.of(file("""
                @Commands.Mark public class Commands {
                    @Execute public void run(TestCommandSource source) {}
                    @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Mark {}
                }
                """)).problems()).isEmpty();
    }
}
