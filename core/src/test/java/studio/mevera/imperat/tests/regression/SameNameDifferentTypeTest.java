package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.Either;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.exception.AmbiguousCommandException;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;
import studio.mevera.imperat.util.priority.Priority;

/** Arguments that share a name but not a type must not share a parser (issue #23). */
class SameNameDifferentTypeTest {

    record User(String name) {

    }

    record Pos(String raw) {

    }

    private static final class UserType extends SimpleArgumentType<TestCommandSource, User> {

        private final Priority priority;

        private UserType(Priority priority) {
            this.priority = priority;
        }

        @Override
        public User parse(@NotNull CommandContext<TestCommandSource> context, @NotNull Argument<TestCommandSource> argument,
                @NotNull String input) {
            return new User(input);
        }

        @Override
        public Priority getPriority() {
            return priority;
        }
    }

    private Object received;

    @RootCommand("tp")
    public final class RequiredOverloads {

        @Execute
        public void single(TestCommandSource source, @Named("target") Either<User, Pos> target) {
            received = target;
        }

        @Execute
        public void pair(TestCommandSource source, @Named("target") User target, @Named("other") User other) {
            received = target;
        }
    }

    @RootCommand("opt")
    public final class OptionalOverloads {

        @Execute
        public void first(TestCommandSource source, @Named("id") String id, @Named("target") @Optional User target) {
            received = target;
        }

        @Execute
        public void second(TestCommandSource source, @Named("id") String id,
                @Named("target") @Optional Either<User, Pos> target) {
            received = target;
        }
    }

    private static TestImperat imperat(Priority userPriority) {
        return TestImperatConfig.builder()
                       .argType(User.class, new UserType(userPriority))
                       .argType(Pos.class, new SimpleArgumentType<TestCommandSource, Pos>() {
                           @Override
                           public Pos parse(@NotNull CommandContext<TestCommandSource> context,
                                   @NotNull Argument<TestCommandSource> argument, @NotNull String input) {
                               return new Pos(input);
                           }
                       })
                       .build();
    }

    private Object run(TestImperat imperat, String line) {
        received = null;
        var result = imperat.execute(imperat.createDummySender(), line);
        assertThat(result.getError()).isNull();
        return received;
    }

    @Test
    void eachOverloadReceivesItsOwnType() {
        TestImperat imperat = imperat(Priority.HIGH);
        imperat.registerCommand(new RequiredOverloads());

        assertThat(run(imperat, "tp bob")).isInstanceOf(Either.class);
        assertThat(run(imperat, "tp bob alice")).isEqualTo(new User("bob"));
    }

    @Test
    void equalPriorityOverloadsFailAtRegistration() {
        TestImperat imperat = imperat(Priority.NORMAL);

        assertThatThrownBy(() -> imperat.registerCommand(new RequiredOverloads()))
                .hasStackTraceContaining(AmbiguousCommandException.class.getName());
    }

    @Test
    void conflictingOptionalTypesFailAtRegistration() {
        TestImperat imperat = imperat(Priority.HIGH);

        assertThatThrownBy(() -> imperat.registerCommand(new OptionalOverloads()))
                .hasStackTraceContaining(AmbiguousCommandException.class.getName());
    }
}
