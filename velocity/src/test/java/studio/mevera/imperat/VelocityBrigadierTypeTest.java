package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.proxy.Player;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.CommandContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/** The Brigadier types that a plugin chooses with {@code brigadierType}, as the players of a proxy get them. */
final class VelocityBrigadierTypeTest {

    record Percent(int value) {
    }

    record Corner(String text) {
    }

    private static final class PercentType extends SimpleArgumentType<VelocityCommandSource, Percent> {

        PercentType() {
            addStaticSuggestions("25", "50");
        }

        @Override
        public Percent parse(
                @NotNull CommandContext<VelocityCommandSource> context, @NotNull Argument<VelocityCommandSource> argument, @NotNull String input
        ) {
            return new Percent(Integer.parseInt(input));
        }
    }

    private static final class CornerType extends SimpleArgumentType<VelocityCommandSource, Corner> {

        CornerType() {
            super(3);
        }

        @Override
        public Corner parse(
                @NotNull CommandContext<VelocityCommandSource> context, @NotNull Argument<VelocityCommandSource> argument, @NotNull String input
        ) {
            return new Corner(input);
        }
    }

    private static final class UnknownType implements ArgumentType<String> {

        @Override
        public String parse(StringReader reader) {
            return reader.readUnquotedString();
        }
    }

    private final List<Object> received = new ArrayList<>();

    @RootCommand("volume")
    public final class VolumeCommand {

        @SubCommand("set")
        public void set(
                VelocityCommandSource source, @Named("percent") Percent percent, @Named("where") @Suggest("lobby") String where,
                @Switch("silent") boolean silent, @Flag("fade") Percent fade
        ) {
            received.add(percent);
            received.add(where);
            received.add(silent);
        }

        @SubCommand("maybe")
        public void maybe(VelocityCommandSource source, @Named("percent") Optional<Percent> percent) {
            received.add(percent);
        }

        @SubCommand("at")
        public void at(VelocityCommandSource source, @Named("corner") Corner corner, @Named("percent") Percent percent) {
            received.add(corner);
            received.add(percent);
        }

        @SubCommand("say")
        public void say(VelocityCommandSource source, @Named("text") @Greedy String text) {
            received.add(text);
        }
    }

    @RootCommand("pick")
    public final class PickCommand {

        @Execute
        public void percent(VelocityCommandSource source, @Named("value") Percent value, @Named("where") @Suggest("lobby") String where) {
            received.add(value);
        }

        @Execute
        public void text(VelocityCommandSource source, @Named("value") String value) {
            received.add(value);
        }
    }

    /** The client cannot tell the first arguments apart, so both values may follow either of them. */
    @RootCommand("give")
    public final class GiveCommand {

        @Execute
        public void percent(
                VelocityCommandSource source, @Named("group") int group, @Named("value") Percent value, @Named("where") String where
        ) {
            received.add(value);
        }

        @Execute
        public void text(VelocityCommandSource source, @Named("player") String player, @Named("value") String value) {
            received.add(value);
        }
    }

    private final Object plugin = new Object();
    private FakeProxy proxy;
    private Player ann;

    @BeforeEach
    void startProxy() {
        proxy = new FakeProxy();
        proxy.load(plugin, mock(PluginContainer.class));
        ann = proxy.join("Ann");
    }

    private VelocityImperat<Object, VelocityCommandSource> imperat(
            UnaryOperator<VelocityConfigBuilder<Object, VelocityCommandSource>> settings
    ) {
        return settings.apply(VelocityImperat.builder(plugin, proxy.server)
                                      .argType(Percent.class, new PercentType())
                                      .argType(Corner.class, new CornerType())).build();
    }

    private FakeClient clientWith(Object command, UnaryOperator<VelocityConfigBuilder<Object, VelocityCommandSource>> settings) {
        imperat(settings).registerCommand(command);
        return proxy.commandsFor(ann);
    }

    private static ArgumentType<?> typeOf(FakeClient client, String command, String subcommand, String argument) {
        var node = client.commands().getChild(command).getChild(subcommand).getChild(argument);
        return ((ArgumentCommandNode<?, ?>) node).getType();
    }

    @Test
    void playersGetTheTypeOfThePlugin() {
        FakeClient client = clientWith(new VolumeCommand(),
                builder -> builder.brigadierType(Percent.class, argument -> IntegerArgumentType.integer(0, 100)));

        assertThat(typeOf(client, "volume", "set", "percent")).isEqualTo(IntegerArgumentType.integer(0, 100));
        assertThat(typeOf(client, "volume", "maybe", "percent")).isEqualTo(IntegerArgumentType.integer(0, 100));
        assertThat(client.colors("volume maybe 50")).containsExactly("volume", "maybe", "percent");
        assertThatThrownBy(() -> client.colors("volume maybe 500")).hasMessageContaining("red from '500'");
    }

    /** The client takes any word for a flag. */
    @Test
    void aWrongValueIsNotRedBesideFlags() {
        FakeClient client = clientWith(new VolumeCommand(),
                builder -> builder.brigadierType(Percent.class, argument -> IntegerArgumentType.integer(0, 100)));

        assertThat(client.colors("volume set 50 lobby")).startsWith("volume", "set", "percent");
        assertThat(client.colors("volume set 500 lobby")).startsWith("volume", "set").doesNotContain("percent");
    }

    @Test
    void theTypeCanBeRegisteredForTheClassOfTheArgumentType() {
        FakeClient client = clientWith(new VolumeCommand(), builder -> builder.brigadierType(PercentType.class, argument -> BoolArgumentType.bool()));

        assertThat(typeOf(client, "volume", "set", "percent")).isInstanceOf(BoolArgumentType.class);
    }

    @Test
    void imperatJudgesTheValue() {
        clientWith(new VolumeCommand(), builder -> builder.brigadierType(Percent.class, argument -> IntegerArgumentType.integer(0, 100)));

        assertThat(proxy.execute(ann, "volume set 500 lobby -silent")).isTrue();

        assertThat(received).containsExactly(new Percent(500), "lobby", true);
    }

    @Test
    void completionsStayThoseOfImperat() {
        FakeClient client = clientWith(new VolumeCommand(), builder -> builder.brigadierType(
                Percent.class, BrigadierTypeFactory.withNativeSuggestions(argument -> IntegerArgumentType.integer(0, 100))));

        assertThat(client.complete("volume set ")).contains("25", "50", "-silent", "-fade");
        assertThat(client.complete("volume set -silent ")).contains("25", "50");
        assertThat(client.complete("volume set 50 ")).contains("lobby");
        assertThat(client.complete("volume set 500 ")).contains("lobby");
        assertThat(client.allNodes()).allSatisfy(node -> assertThat(FakeClient.askingAfter(node)).hasSizeLessThan(2));
    }

    @Test
    void eachWordOfAValueHasTheType() {
        FakeClient client = clientWith(new VolumeCommand(),
                builder -> builder.brigadierType(Corner.class, argument -> IntegerArgumentType.integer()));

        assertThat(client.colors("volume at 1 2 3 50")).hasSize(6);
        assertThatThrownBy(() -> client.colors("volume at 1 b 3 50")).hasMessageContaining("red from");
        assertThat(proxy.execute(ann, "volume at 1 b 3 50")).isTrue();
        assertThat(received).containsExactly(new Corner("1 b 3"), new Percent(50));
    }

    @Test
    void greedyTextStaysGreedyText() {
        FakeClient client = clientWith(new VolumeCommand(), builder -> builder.brigadierType(String.class, argument -> StringArgumentType.word()));

        assertThat(client.colors("volume say what: a day!")).containsExactly("volume", "say", "text");
    }

    /** The client must not show an error for what the other usage takes. */
    @Test
    void aUsageWithTextIsNotHiddenByTheTypeOfAnother() {
        FakeClient client = clientWith(new PickCommand(),
                builder -> builder.brigadierType(Percent.class, argument -> IntegerArgumentType.integer(0, 100)));

        assertThat(client.colors("pick word")).hasSize(2);
        assertThat(client.colors("pick 50 lobby")).hasSize(3);

        FakeClient next = clientWith(new GiveCommand(),
                builder -> builder.brigadierType(Percent.class, argument -> IntegerArgumentType.integer(0, 100)));
        assertThat(next.colors("give Ann word")).hasSize(3);
        assertThat(next.colors("give 7 50 lobby")).hasSize(4);
        assertThat(next.after("give", "player")).containsExactly("value", "value_2");
    }

    @Test
    void aTypeThatVelocityCannotSendIsRefusedWhenTheCommandIsRegistered() {
        var imperat = imperat(builder -> builder.brigadierType(Percent.class, argument -> new UnknownType()));

        assertThatThrownBy(() -> imperat.registerCommand(new VolumeCommand()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(UnknownType.class.getName())
                .hasMessageContaining("'percent' of the command '/volume'")
                .hasMessageContaining("Only the types of Brigadier");

        assertThat(imperat.getCommand("volume")).isNull();
        assertThat(proxy.commandsFor(ann).names()).isEmpty();
    }

    @Test
    void greedyTextIsRefusedForASingleValue() {
        var imperat = imperat(builder -> builder.brigadierType(Percent.class, argument -> StringArgumentType.greedyString()));

        assertThatThrownBy(() -> imperat.registerCommand(new VolumeCommand()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("rest of the line");
    }
}
