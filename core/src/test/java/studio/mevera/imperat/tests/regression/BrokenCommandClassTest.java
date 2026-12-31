package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import studio.mevera.imperat.CommandParsingMode;
import studio.mevera.imperat.annotations.base.element.MethodElement;
import studio.mevera.imperat.annotations.base.element.ParameterElement;
import studio.mevera.imperat.annotations.types.DefaultProvider;
import studio.mevera.imperat.annotations.types.Dependency;
import studio.mevera.imperat.annotations.types.ExceptionHandler;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.ExternalSubCommand;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.PathwayCommand;
import studio.mevera.imperat.annotations.types.Processor;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.DefaultValueProvider;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.context.CommandSource;
import studio.mevera.imperat.context.ExecutionContext;
import studio.mevera.imperat.exception.DuplicateCommandException;
import studio.mevera.imperat.exception.InvalidCommandClassException;
import studio.mevera.imperat.exception.UnknownDependencyException;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;
import studio.mevera.imperat.tests.commands.KotlinMissingSourceCommand;
import studio.mevera.imperat.tests.commands.KotlinProcessorCommand;
import studio.mevera.imperat.tests.commands.KotlinUnknownTypeCommand;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.stream.Stream;

/** A command class that cannot be parsed completely has to fail its registration, naming what is wrong. */
class BrokenCommandClassTest {

    private final TestImperat imperat = TestImperatConfig.builder().build();

    private static TestImperat kotlin() {
        return TestImperatConfig.builder()
                       .applyOnConfig(config -> config.setCommandParsingMode(CommandParsingMode.KOTLIN))
                       .build();
    }

    @Test
    void namesTheClassTheMethodTheParameterAndTheReason() {
        assertThatThrownBy(() -> imperat.registerCommand(UnknownType.class))
                .isInstanceOf(InvalidCommandClassException.class)
                .hasMessage("Cannot register command class '" + UnknownType.class.getName()
                                    + "', method 'give(TestCommandSource, Thread)', parameter 'item':"
                                    + " Unknown type: java.lang.Thread")
                .hasCauseInstanceOf(IllegalArgumentException.class)
                .asInstanceOf(InstanceOfAssertFactories.type(InvalidCommandClassException.class))
                .satisfies(ex -> assertThat(ex.getElement()).isInstanceOf(ParameterElement.class));

        assertThat(imperat.getRegisteredCommands()).isEmpty();
    }

    @Test
    void failsForAnInstanceToo() {
        assertThatThrownBy(() -> imperat.registerCommands(new UnknownType()))
                .isInstanceOf(InvalidCommandClassException.class);

        assertThat(imperat.getCommand("unknown-type")).isNull();
    }

    static Stream<Arguments> brokenClasses() {
        return Stream.of(
                Arguments.of(NestedUnknownType.class, NestedUnknownType.Give.class, "'run(TestCommandSource, Thread)'", "Unknown type"),
                Arguments.of(ExternalUnknownType.class, ExternalGive.class, "'run(TestCommandSource, Thread)'", "Unknown type"),
                Arguments.of(EmbeddedUnknownType.class, EmbeddedUnknownType.class, "'give(TestCommandSource, Thread)'", "Unknown type"),
                Arguments.of(UnknownPathwayToken.class, UnknownPathwayToken.class, "'give(TestCommandSource, String)'", "'<itm>'"),
                Arguments.of(UnknownAttachment.class, UnknownAttachment.Give.class, "", "'<item>'"),
                Arguments.of(MissingSource.class, MissingSource.class, "'run()'", "source"),
                Arguments.of(WrongSource.class, WrongSource.class, "'run(Thread)'", "java.lang.Thread"),
                Arguments.of(HiddenMethod.class, HiddenMethod.class, "'run(TestCommandSource)'", "must be public"),
                Arguments.of(HiddenRootMethod.class, HiddenRootMethod.class, "'run(TestCommandSource)'", "must be public"),
                Arguments.of(WrongProcessor.class, WrongProcessor.class, "'before(String)'", "@Processor"),
                Arguments.of(WrongExceptionHandler.class, WrongExceptionHandler.class,
                        "'handle(IllegalStateException, CommandContext)'", "@ExceptionHandler"),
                Arguments.of(WrongDefaultProvider.class, WrongDefaultProvider.class,
                        "'run(TestCommandSource, String)'", NoEmptyConstructor.class.getName()),
                Arguments.of(PlainExternalClass.class, PlainExternalClass.class, "", PlainHelper.class.getName())
        );
    }

    @ParameterizedTest
    @MethodSource("brokenClasses")
    void namesTheBrokenPart(Class<?> registered, Class<?> broken, String method, String reason) {
        assertThatThrownBy(() -> imperat.registerCommand(registered))
                .isInstanceOf(InvalidCommandClassException.class)
                .hasMessageContaining("'" + broken.getName() + "'")
                .hasMessageContaining(method)
                .hasMessageContaining(reason);

        assertThat(imperat.getRegisteredCommands()).isEmpty();
    }

    @Test
    void keepsTheErrorOfAFailingDefaultProvider() {
        assertThatThrownBy(() -> imperat.registerCommand(WrongDefaultProvider.class))
                .hasRootCauseInstanceOf(NoSuchMethodException.class);
    }

    @Test
    void keepsEarlierCommandsOfTheCallAndSkipsLaterOnes() {
        assertThatThrownBy(() -> imperat.registerCommands(Working.class, UnknownType.class, Other.class))
                .isInstanceOf(InvalidCommandClassException.class);

        assertThat(imperat.getCommand("working")).isNotNull();
        assertThat(imperat.getCommand("unknown-type")).isNull();
        assertThat(imperat.getCommand("other")).isNull();
    }

    @Test
    void aSecondRootWithTheSameNameIsADuplicate() {
        assertThatThrownBy(() -> imperat.registerCommand(new SameRootTwice()))
                .isInstanceOf(DuplicateCommandException.class);

        assertThat(imperat.getRegisteredCommands()).isEmpty();
    }

    @Test
    void registeringAClassAgainIsStillADuplicate() {
        imperat.registerCommand(new RootWithPathway());

        assertThatThrownBy(() -> imperat.registerCommand(new RootWithPathway()))
                .isInstanceOf(DuplicateCommandException.class);

        assertThat(imperat.getCommand("mixed")).isNotNull();
    }

    @Test
    void anUnresolvedDependencyNamesTheClassAndTheField() {
        assertThatThrownBy(() -> imperat.registerCommand(new UnresolvedDependency()))
                .isInstanceOf(UnknownDependencyException.class)
                .hasMessageContaining(UnresolvedDependency.class.getName())
                .hasMessageContaining("'runnable'")
                .hasCauseInstanceOf(UnknownDependencyException.class);

        assertThat(imperat.getRegisteredCommands()).isEmpty();
    }

    @Test
    void anInvalidNameNamesTheClassAndTheMethod() {
        assertThatThrownBy(() -> imperat.registerCommand(new NameWithSpace()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("'give item'")
                .hasMessageContaining(NameWithSpace.class.getName())
                .hasMessageContaining("'give'");
    }

    @Test
    void acceptsWhatIsNotACommand() {
        assertThatCode(() -> imperat.registerCommands(new WithHelpers(), new PlainHelper(), new SharedSubCommands()))
                .doesNotThrowAnyException();

        assertThat(imperat.getRegisteredCommands()).extracting("name")
                .containsExactlyInAnyOrder("helped", "first", "second");
        assertThat(imperat.getSubCommand("first", "give")).isNotNull();
        assertThat(imperat.getSubCommand("second", "give")).isNotNull();
    }

    @Test
    void acceptsAnExternalClassThatOnlyAddsPathways() {
        imperat.registerCommand(new WithExternalPathways());

        var source = new TestCommandSource(System.out);
        assertThat(imperat.execute(source, "mixed one x").hasFailed()).isFalse();
        assertThat(imperat.execute(source, "mixed two x").hasFailed()).isFalse();
    }

    @Test
    void failsForKotlinClasses() {
        assertThatThrownBy(() -> kotlin().registerCommand(KotlinUnknownTypeCommand.class))
                .isInstanceOf(InvalidCommandClassException.class)
                .hasMessageContaining(KotlinUnknownTypeCommand.class.getName())
                .hasMessageContaining("'give(TestCommandSource, Thread)'")
                .hasMessageContaining("'item'");

        assertThatThrownBy(() -> kotlin().registerCommand(KotlinMissingSourceCommand.class))
                .isInstanceOf(InvalidCommandClassException.class)
                .hasMessageContaining("'run(String)'")
                .asInstanceOf(InstanceOfAssertFactories.type(InvalidCommandClassException.class))
                .satisfies(ex -> assertThat(ex.getElement()).isInstanceOf(MethodElement.class));
    }

    @Test
    void keepsProcessorsOfKotlinClasses() {
        TestImperat imperat = kotlin();
        imperat.registerCommand(KotlinProcessorCommand.class);

        var out = new ByteArrayOutputStream();
        imperat.execute(new TestCommandSource(new PrintStream(out)), "kprocessed");

        assertThat(out.toString()).contains("processed", "ran");
    }

    // ---------------------------------------------------------------- broken

    @RootCommand("unknown-type")
    public static class UnknownType {

        @SubCommand("give")
        public void give(TestCommandSource source, @Named("item") Thread material) {
        }
    }

    @RootCommand("nested")
    public static class NestedUnknownType {

        @SubCommand("give")
        public static class Give {

            @Execute
            public void run(TestCommandSource source, Thread item) {
            }
        }
    }

    @RootCommand("external")
    @ExternalSubCommand(ExternalGive.class)
    public static class ExternalUnknownType {
    }

    @SubCommand("give")
    public static class ExternalGive {

        @Execute
        public void run(TestCommandSource source, Thread item) {
        }
    }

    public static class EmbeddedUnknownType {

        @RootCommand("fine")
        public void fine(TestCommandSource source) {
        }

        @RootCommand("give")
        public void give(TestCommandSource source, Thread item) {
        }
    }

    public static class UnknownPathwayToken {

        @PathwayCommand("give <itm>")
        public void give(TestCommandSource source, String item) {
        }
    }

    @RootCommand("attach")
    public static class UnknownAttachment {

        @SubCommand(value = "give", attachTo = "<item>")
        public static class Give {
        }
    }

    @RootCommand("missing-source")
    public static class MissingSource {

        @Execute
        public void run() {
        }
    }

    @RootCommand("wrong-source")
    public static class WrongSource {

        @Execute
        public void run(Thread source) {
        }
    }

    @RootCommand("hidden")
    public static class HiddenMethod {

        @Execute
        void run(TestCommandSource source) {
        }
    }

    public static class HiddenRootMethod {

        @RootCommand("hidden")
        void run(TestCommandSource source) {
        }
    }

    @RootCommand("wrong-processor")
    public static class WrongProcessor {

        @Processor
        public void before(String input) {
        }

        @Execute
        public void run(TestCommandSource source) {
        }
    }

    @RootCommand("wrong-handler")
    public static class WrongExceptionHandler {

        @ExceptionHandler(IllegalArgumentException.class)
        public void handle(IllegalStateException ex, CommandContext<TestCommandSource> context) {
        }
    }

    @RootCommand("wrong-default")
    public static class WrongDefaultProvider {

        @Execute
        public void run(TestCommandSource source, @DefaultProvider(NoEmptyConstructor.class) String value) {
        }
    }

    public static class NoEmptyConstructor implements DefaultValueProvider {

        public NoEmptyConstructor(String value) {
        }

        @Override
        public <S extends CommandSource> String provide(ExecutionContext<S> context, Argument<S> parameter) {
            return "";
        }
    }

    @RootCommand("plain-external")
    @ExternalSubCommand(PlainHelper.class)
    public static class PlainExternalClass {
    }

    public static class SameRootTwice {

        @RootCommand("twice")
        public void one(TestCommandSource source, int amount) {
        }

        @RootCommand("twice")
        public void two(TestCommandSource source, String name) {
        }
    }

    @RootCommand("dependent")
    public static class UnresolvedDependency {

        @Dependency
        private Runnable runnable;
    }

    @RootCommand("name")
    public static class NameWithSpace {

        @SubCommand("give item")
        public void give(TestCommandSource source) {
        }
    }

    // ---------------------------------------------------------------- fine

    @RootCommand("working")
    public static class Working {

        @Execute
        public void run(TestCommandSource source) {
        }
    }

    @RootCommand("other")
    public static class Other {

        @Execute
        public void run(TestCommandSource source) {
        }
    }

    @RootCommand("mixed")
    public static class RootWithPathway {

        @PathwayCommand("mixed one <value>")
        public void one(TestCommandSource source, String value) {
        }
    }

    @RootCommand("helped")
    public static class WithHelpers {

        @Execute
        public void run(TestCommandSource source, ExecutionContext<TestCommandSource> context) {
            help("");
        }

        private void help(String input) {
        }

        public void help(Thread thread) {
        }

        public interface Contract {
        }

        public enum Kind {
            ONE
        }

        @SubCommand("base")
        public abstract static class Base {
        }

        public static class Helper {
        }
    }

    public static class PlainHelper {

        void help() {
        }
    }

    public static class SharedSubCommands {

        @RootCommand("first")
        @ExternalSubCommand(Give.class)
        public static class First {
        }

        @RootCommand("second")
        @ExternalSubCommand(Give.class)
        public static class Second {
        }

        @SubCommand("give")
        public static class Give {

            @Execute
            public void run(TestCommandSource source) {
            }
        }
    }

    @RootCommand("mixed")
    @ExternalSubCommand(MorePathways.class)
    public static class WithExternalPathways {

        @PathwayCommand("mixed one <value>")
        public void one(TestCommandSource source, String value) {
        }
    }

    public static class MorePathways {

        @PathwayCommand("mixed two <value>")
        public void two(TestCommandSource source, String value) {
        }
    }
}
