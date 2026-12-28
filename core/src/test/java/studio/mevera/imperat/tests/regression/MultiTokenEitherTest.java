package studio.mevera.imperat.tests.regression;

import static org.assertj.core.api.Assertions.assertThat;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.Either;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.tests.TestCommandSource;
import studio.mevera.imperat.tests.TestImperat;
import studio.mevera.imperat.tests.TestImperatConfig;

/** Each side of an {@code Either} reads as many tokens as its own type needs (issue #23). */
class MultiTokenEitherTest {

    record User(String name) {

    }

    record Pos(String raw) {

    }

    private Object received;
    private String next;
    private TestImperat imperat;

    @RootCommand("tp")
    public final class UserOrPosition {

        @Execute
        public void run(TestCommandSource source, @Named("target") Either<User, Pos> target, @Named("world") String world) {
            received = target.getPrimary().<Object>map(user -> user).orElseGet(() -> target.getFallback().orElseThrow());
            next = world;
        }
    }

    @RootCommand("back")
    public final class PositionOrUser {

        @Execute
        public void run(TestCommandSource source, @Named("target") Either<Pos, User> target) {
            received = target.getPrimary().<Object>map(pos -> pos).orElseGet(() -> target.getFallback().orElseThrow());
        }
    }

    @BeforeEach
    void setUp() {
        imperat = TestImperatConfig.builder()
                          .argType(User.class, new SimpleArgumentType<TestCommandSource, User>() {
                              @Override
                              public User parse(@NotNull CommandContext<TestCommandSource> context,
                                      @NotNull Argument<TestCommandSource> argument, @NotNull String input) {
                                  if (Character.isDigit(input.charAt(0))) {
                                      throw new IllegalArgumentException("not a user: " + input);
                                  }
                                  return new User(input);
                              }
                          })
                          .argType(Pos.class, new SimpleArgumentType<TestCommandSource, Pos>(3) {
                              @Override
                              public Pos parse(@NotNull CommandContext<TestCommandSource> context,
                                      @NotNull Argument<TestCommandSource> argument, @NotNull String input) {
                                  return new Pos(input);
                              }
                          })
                          .build();
        imperat.registerCommand(new UserOrPosition());
        imperat.registerCommand(new PositionOrUser());
    }

    private void run(String line) {
        var result = imperat.execute(imperat.createDummySender(), line);
        assertThat(result.getError()).isNull();
    }

    @Test
    void singleTokenSideLeavesTheRestToTheNextArgument() {
        run("tp bob nether");

        assertThat(received).isEqualTo(new User("bob"));
        assertThat(next).isEqualTo("nether");
    }

    @Test
    void multiTokenFallbackReadsAllItsTokens() {
        run("tp 1 2 3 nether");

        assertThat(received).isEqualTo(new Pos("1 2 3"));
        assertThat(next).isEqualTo("nether");
    }

    @Test
    void multiTokenPrimaryGivesWayToAShorterFallback() {
        run("back bob");

        assertThat(received).isEqualTo(new User("bob"));
    }
}
