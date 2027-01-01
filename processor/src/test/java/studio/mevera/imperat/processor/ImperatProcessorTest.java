package studio.mevera.imperat.processor;

import static org.assertj.core.api.Assertions.assertThat;
import static studio.mevera.imperat.processor.CommandSources.root;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.ServiceLoader;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.Processor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.TypeElement;

class ImperatProcessorTest {

    private static final String BROKEN = root("@Execute void run() {}");

    @ParameterizedTest
    @CsvSource({"-Aimperat.warnings=true,true", "-Aimperat.warnings,true", "-Aimperat.warnings=false,false", "-Aother=true,false"})
    void theOptionTurnsErrorsIntoWarnings(String option, boolean onlyWarnings) {
        Compilation checked = Compilation.of(BROKEN, option);

        assertThat(checked.errors()).hasSize(onlyWarnings ? 0 : 2);
        if (onlyWarnings) {
            assertThat(checked.warnings()).filteredOn(warning -> warning.getCode().equals("compiler.warn.proc.messager")).hasSize(2);
            assertThat(checked.create("Commands")).isNotNull();
        }
    }

    @Test
    void isFoundByCompilersAndByGradle() throws IOException {
        assertThat(ServiceLoader.load(Processor.class)).hasAtLeastOneElementOfType(ImperatProcessor.class);

        try (InputStream file = ImperatProcessor.class.getResourceAsStream("/META-INF/gradle/incremental.annotation.processors")) {
            assertThat(new String(file.readAllBytes(), StandardCharsets.UTF_8).trim()).isEqualTo(ImperatProcessor.class.getName() + ",isolating");
        }
    }

    /** Constants like those of a build plugin do not exist before the second round. */
    @Test
    void waitsForGeneratedClasses() {
        String source = root("""
                @SubCommand(Generated.NAME) public void give(TestCommandSource source, @Default(Generated.AMOUNT) int amount) {}
                @SubCommand(Generated.BROKEN_NAME) public void broken(TestCommandSource source, GeneratedType type) {}
                """);
        Compilation checked = Compilation.compile(List.of(Compilation.file("Commands", source)),
                List.of(new ImperatProcessor(), new Generator()));

        assertThat(checked.problems()).singleElement().satisfies(error -> assertThat(error.getMessage(null)).contains("'give item' contains a space"));
    }

    @Test
    void leavesTheErrorsOfTheCompilerToTheCompiler() {
        Compilation checked = Compilation.of(root("""
                @Missing @SubCommand(Missing.NAME) @Cooldown @Confirm(Missing.TIME)
                public void give(Missing source, @Default(Missing.AMOUNT) int amount, @Switch("s") Missing silent, @DefaultProvider(Missing.class) int x) {}
                @ExceptionHandler(Missing.class) public void handle(Missing error, Missing context) {}
                @Processor public void before(Missing context) {}
                """));

        assertThat(checked.errors()).isNotEmpty().allSatisfy(error -> assertThat(error.getCode()).isNotEqualTo("compiler.err.proc.messager"));
        assertThat(checked.warnings()).isEmpty();
    }

    @SupportedAnnotationTypes("*")
    private static final class Generator extends AbstractProcessor {

        private boolean done;

        @Override
        public SourceVersion getSupportedSourceVersion() {
            return SourceVersion.latestSupported();
        }

        @Override
        public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment round) {
            if (!done) {
                done = true;
                write("Generated", "class Generated { static final String NAME = \"give\", AMOUNT = \"1\", BROKEN_NAME = \"give item\"; }");
                write("GeneratedType", "public class GeneratedType {}");
            }
            return false;
        }

        private void write(String name, String content) {
            try (Writer writer = processingEnv.getFiler().createSourceFile(name).openWriter()) {
                writer.write(content);
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }
    }
}
