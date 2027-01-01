package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.BinaryTag;
import net.kyori.adventure.nbt.ByteBinaryTag;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.nbt.IntBinaryTag;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.minestom.server.MinecraftServer;
import net.minestom.server.color.Color;
import net.minestom.server.command.ArgumentParserType;
import net.minestom.server.command.ConsoleSender;
import net.minestom.server.coordinate.Point;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.GameMode;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;
import net.minestom.server.particle.Particle;
import net.minestom.server.utils.entity.EntityFinder;
import net.minestom.server.utils.location.RelativeVec;
import net.minestom.server.utils.time.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Greedy;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.CommandContext;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/**
 * Runs a command per parameter type through Minestom's own command manager, which does not need an open port.
 * The build runs this class on the Minestom version the module is compiled against and on the newest one.
 */
final class NativeArgumentTypesTest {

    private static final UUID ID = UUID.fromString("0a1b2c3d-0000-4000-8000-000000000001");

    private final ReadCommand command = new ReadCommand();
    private final Console console = new Console();
    private MinestomImperat<MinestomCommandSource> imperat;

    @BeforeAll
    static void initServer() {
        MinecraftServer.init();
    }

    @BeforeEach
    void startImperat() {
        imperat = MinestomImperat.builder(MinecraftServer.process()).build();
        imperat.registerCommand(command);
    }

    @AfterEach
    void unregisterCommands() {
        imperat.unregisterAllCommands();
    }

    static Stream<Arguments> values() {
        return Stream.of(
                arguments("string", "hello", "hello"),
                arguments("integer", "5", 5),
                arguments("bool", "true", true),
                arguments("double", "1.5", 1.5D),
                arguments("float", "1.5", 1.5F),
                arguments("long", "5", 5L),
                arguments("boxed-long", "5", 5L),
                arguments("game-mode", "CREATIVE", GameMode.CREATIVE),
                arguments("uuid", ID.toString(), ID),
                arguments("duration", "1h30m", Duration.ofMinutes(90)),

                arguments("color", "red", new Color(NamedTextColor.RED)),
                arguments("color", "Dark_Blue", new Color(NamedTextColor.DARK_BLUE)),
                arguments("color", "ff5050", new Color(0xFF5050)),
                arguments("color", "#FF5050", new Color(0xFF5050)),
                arguments("color", "f05", new Color(0xFF0055)),
                arguments("text-color", "red", NamedTextColor.RED),
                arguments("text-color", "ff5050", TextColor.color(0xFF5050)),
                arguments("named-color", "red", NamedTextColor.RED),
                arguments("style", "red", Style.style(NamedTextColor.RED)),
                arguments("style", "reset", Style.empty()),

                arguments("key", "minecraft:stone", Key.key("minecraft", "stone")),
                arguments("key", "stone", Key.key("minecraft", "stone")),
                arguments("key", "imperat:a/b", Key.key("imperat", "a/b")),

                arguments("particle", "minecraft:flame", Particle.FLAME),
                arguments("block", "minecraft:stone", Block.STONE),
                arguments("item", "minecraft:stone", ItemStack.of(Material.STONE)),
                arguments("nbt", "5", IntBinaryTag.intBinaryTag(5)),
                arguments("nbt-compound", "{a:1b}", CompoundBinaryTag.builder().put("a", ByteBinaryTag.byteBinaryTag((byte) 1)).build()),

                arguments("relative", "~1 2 ~", new RelativeVec(new Vec(1, 2, 0), RelativeVec.CoordinateType.RELATIVE, true, false, true)),
                arguments("point", "1 2 3", new Vec(1, 2, 3)),
                arguments("point", "~1 ~ ~", new Vec(1, 0, 0))
        );
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("values")
    void deliversAValueOfTheDeclaredType(String type, String input, Object expected) {
        execute("read " + type + " " + input);

        assertThat(console.messages).isEmpty();
        assertThat(command.value).isEqualTo(expected);
    }

    static Stream<Arguments> severalValues() {
        return Stream.of(
                arguments("two-integers 1 2", List.of(1, 2)),
                arguments("color-and-integer red 5", List.of(new Color(NamedTextColor.RED), 5)),
                arguments("point-and-integer 1 2 3 5", List.of(new Vec(1, 2, 3), 5)),
                arguments("point-and-integer ~ ~1 ~ 5", List.of(new Vec(0, 1, 0), 5)),
                arguments("string-and-integer hello 5", List.of("hello", 5)),
                arguments("string-and-integer \"hello world\" 5", List.of("hello world", 5)),
                arguments("integer-and-text 5 hello big world", List.of(5, "hello big world")),
                arguments("integer-and-flags 5", List.of(5)),
                arguments("integer-and-flags 5 -c red", List.of(5, new Color(NamedTextColor.RED))),
                arguments("integer-and-flags -c red 5", List.of(5, new Color(NamedTextColor.RED))),
                arguments("integer-and-flags 5 -p 1 2 3", List.of(5, new Vec(1, 2, 3))),
                arguments("integer-and-flags -p 1 2 3 5 -c red", List.of(5, new Color(NamedTextColor.RED), new Vec(1, 2, 3)))
        );
    }

    /** An argument must leave the tokens behind it to the next one. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("severalValues")
    void readsSeveralValues(String input, List<Object> expected) {
        execute("read " + input);

        assertThat(console.messages).isEmpty();
        assertThat(command.value).isEqualTo(expected);
    }

    static Stream<Arguments> greedyTexts() {
        return Stream.of(
                arguments("integer-and-text 5  hello   \"big  world\"  it's  ", List.of(5, "hello   \"big  world\"  it's")),
                arguments("integer-and-text 5 \"hello world\"", List.of(5, "\"hello world\"")),
                arguments("integer-and-text 5 C:\\temp\\\\new  \\\"x\\\"", List.of(5, "C:\\temp\\\\new  \\\"x\\\"")),
                arguments("limited-text one  \"two  and\"  three  four", "one  \"two  and\"  three"),
                arguments("text-and-integer very  \"good  food\"  5", List.of("very  \"good  food\"", 5)),
                arguments("text-and-flag say  \"it  now\"  -c red", List.of("say  \"it  now\"", new Color(NamedTextColor.RED))),
                arguments("text-and-flag -c red  say  \"it  now\"", List.of("say  \"it  now\"", new Color(NamedTextColor.RED))),
                arguments("text-and-flag say  \"it  now\" -c red  loud", List.of("say it  now loud", new Color(NamedTextColor.RED))),
                arguments("optional-text a  \"b  c\"", "a  \"b  c\""),
                arguments("future-text a  \"b  c\"", "a  \"b  c\""),
                arguments("words a  \"b\"   'c'", List.of("a", "b", "c"))
        );
    }

    /** Minestom has a String type of its own, which has to treat greedy text like the one of the core. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("greedyTexts")
    void deliversGreedyTextAsItWasTyped(String input, Object expected) {
        execute("read " + input);

        assertThat(console.messages).isEmpty();
        assertThat(command.value).isEqualTo(expected);
    }

    @Test
    void theRawInputOfGreedyTextIsWhatWasTyped() {
        assertThat(rawInput("integer-and-text 5  a  \"b  c\" ", "second")).isEqualTo("a  \"b  c\"");
        assertThat(rawInput("optional-text a  \"b  c\"", "value")).isEqualTo("a  \"b  c\"");
        assertThat(rawInput("string-and-integer \"b  c\"  5", "first")).isEqualTo("b  c");
        assertThat(rawInput("point 1  2   3", "value")).isEqualTo("1 2 3");
    }

    private String rawInput(String input, String argument) {
        var result = imperat.execute(imperat.wrapSender(console), "read " + input);
        assertThat(result.getError()).isNull();
        return Objects.requireNonNull(result.getExecutionContext().getParsedArgument(argument)).getArgumentRawInput();
    }

    @Test
    void readsAComponent() {
        execute("read component {\"text\":\"hello\"}");

        assertThat(console.messages).isEmpty();
        assertThat(command.value).isInstanceOfSatisfying(TextComponent.class, text -> assertThat(text.content()).isEqualTo("hello"));
    }

    @Test
    void findsEntities() {
        var instance = MinecraftServer.getInstanceManager().createInstanceContainer();
        Entity zombie = new Entity(EntityType.ZOMBIE);
        zombie.setInstance(instance).join();
        try {
            execute("read entity @e[type=zombie]");
            assertThat(command.value).isSameAs(zombie);

            execute("read entities @e[type=zombie]");
            assertThat(command.value).isInstanceOfSatisfying(EntityFinder.class,
                    finder -> assertThat(finder.find(console)).containsExactly(zombie));
        } finally {
            zombie.remove();
        }
    }

    @ParameterizedTest
    @CsvSource({
            "entity @e, No entity was found",
            "entity @r, No entity was found",
            "entity Nobody, No entity was found",
            "entity 0a1b2c3d-0000-4000-8000-000000000001, No entity was found",
            "color nope, Undefined color",
            "color ff50, Undefined color",
            "color -ff505, Undefined color",
            "color reset, Undefined color",
            "text-color nope, Undefined color",
            "named-color ff5050, Undefined color",
            "style nope, Undefined color",
            "point 1 2, Invalid number of values",
            "key a:b:c, Invalid resource location",
            "item a:b:c, Invalid resource location",
            "particle a:b:c, Invalid resource location",
            "entities @e[type=a:b:c], Invalid resource location",
            "item stone[custom_data=, Unexpected end of input",
            "nbt [, Unexpected end of input",
            "nbt {a:, Unexpected end of input",
            "nbt-compound {a:, Unexpected end of input",
            "time 5s, Minestom's TimeUnit has no values; use java.time.Duration instead"
    })
    void explainsWhyAValueIsRefused(String input, String reason) {
        execute("read " + input);

        assertThat(command.value).isNull();
        assertThat(console.messages).singleElement().asString().endsWith(": " + reason);
    }

    @Test
    void announcesParsersThatTheClientOfThisVersionKnows() {
        assertThat(PortableArgument.color("value").parser().name()).isIn("COLOR", "TEAM_COLOR");
        assertThat(PortableArgument.style("value").parser().name()).isIn("COLOR", "TEAM_COLOR");
        assertThat(PortableArgument.key("value").parser()).isEqualTo(ArgumentParserType.RESOURCE_LOCATION);
    }

    @Test
    void keepsAnArgumentTypeTheUserRegisteredLater() {
        imperat.config().registerArgType(NamedTextColor.class, new AlwaysGold());
        imperat.unregisterAllCommands();
        imperat.registerCommand(command);

        execute("read named-color red");

        assertThat(command.value).isEqualTo(NamedTextColor.GOLD);
    }

    private void execute(String input) {
        command.value = null;
        MinecraftServer.getCommandManager().execute(console, input);
    }

    /** The console, but its messages can be read. */
    private static final class Console extends ConsoleSender {

        private final List<String> messages = new ArrayList<>();

        @Override
        public void sendMessage(@NotNull String message) {
            messages.add(message);
        }

        @Override
        public void sendMessage(@NotNull Component message) {
            messages.add(((TextComponent) message).content());
        }
    }

    private static final class AlwaysGold extends SimpleArgumentType<MinestomCommandSource, NamedTextColor> {

        @Override
        public NamedTextColor parse(
                @NotNull CommandContext<MinestomCommandSource> context, @NotNull Argument<MinestomCommandSource> argument, @NotNull String input
        ) {
            return NamedTextColor.GOLD;
        }
    }

    @RootCommand("read")
    public static final class ReadCommand {

        private Object value;

        @SubCommand("string")
        public void string(MinestomCommandSource source, @Named("value") String value) {
            this.value = value;
        }

        @SubCommand("integer")
        public void integer(MinestomCommandSource source, @Named("value") int value) {
            this.value = value;
        }

        @SubCommand("bool")
        public void bool(MinestomCommandSource source, @Named("value") boolean value) {
            this.value = value;
        }

        @SubCommand("double")
        public void doubleValue(MinestomCommandSource source, @Named("value") double value) {
            this.value = value;
        }

        @SubCommand("float")
        public void floatValue(MinestomCommandSource source, @Named("value") float value) {
            this.value = value;
        }

        @SubCommand("long")
        public void longValue(MinestomCommandSource source, @Named("value") long value) {
            this.value = value;
        }

        @SubCommand("boxed-long")
        public void boxedLong(MinestomCommandSource source, @Named("value") Long value) {
            this.value = value;
        }

        @SubCommand("game-mode")
        public void gameMode(MinestomCommandSource source, @Named("value") GameMode value) {
            this.value = value;
        }

        @SubCommand("uuid")
        public void uuid(MinestomCommandSource source, @Named("value") UUID value) {
            this.value = value;
        }

        @SubCommand("duration")
        public void duration(MinestomCommandSource source, @Named("value") Duration value) {
            this.value = value;
        }

        @SubCommand("time")
        public void time(MinestomCommandSource source, @Named("value") TimeUnit value) {
            this.value = value;
        }

        @SubCommand("color")
        public void color(MinestomCommandSource source, @Named("value") Color value) {
            this.value = value;
        }

        @SubCommand("text-color")
        public void textColor(MinestomCommandSource source, @Named("value") TextColor value) {
            this.value = value;
        }

        @SubCommand("named-color")
        public void namedColor(MinestomCommandSource source, @Named("value") NamedTextColor value) {
            this.value = value;
        }

        @SubCommand("style")
        public void style(MinestomCommandSource source, @Named("value") Style value) {
            this.value = value;
        }

        @SubCommand("key")
        public void key(MinestomCommandSource source, @Named("value") Key value) {
            this.value = value;
        }

        @SubCommand("particle")
        public void particle(MinestomCommandSource source, @Named("value") Particle value) {
            this.value = value;
        }

        @SubCommand("block")
        public void block(MinestomCommandSource source, @Named("value") Block value) {
            this.value = value;
        }

        @SubCommand("item")
        public void item(MinestomCommandSource source, @Named("value") ItemStack value) {
            this.value = value;
        }

        @SubCommand("component")
        public void component(MinestomCommandSource source, @Named("value") Component value) {
            this.value = value;
        }

        @SubCommand("two-integers")
        public void twoIntegers(MinestomCommandSource source, @Named("first") int first, @Named("second") int second) {
            this.value = List.of(first, second);
        }

        @SubCommand("color-and-integer")
        public void colorAndInteger(MinestomCommandSource source, @Named("first") Color first, @Named("second") int second) {
            this.value = List.of(first, second);
        }

        @SubCommand("point-and-integer")
        public void pointAndInteger(MinestomCommandSource source, @Named("first") Point first, @Named("second") int second) {
            this.value = List.of(first, second);
        }

        @SubCommand("string-and-integer")
        public void stringAndInteger(MinestomCommandSource source, @Named("first") String first, @Named("second") int second) {
            this.value = List.of(first, second);
        }

        @SubCommand("integer-and-text")
        public void integerAndText(MinestomCommandSource source, @Named("first") int first, @Named("second") @Greedy String second) {
            this.value = List.of(first, second);
        }

        @SubCommand("limited-text")
        public void limitedText(MinestomCommandSource source, @Named("value") @Greedy(limit = 3) String value) {
            this.value = value;
        }

        @SubCommand("text-and-integer")
        public void textAndInteger(
                MinestomCommandSource source, @Named("first") @Greedy(limit = 9) String first, @Named("second") int second
        ) {
            this.value = List.of(first, second);
        }

        @SubCommand("text-and-flag")
        public void textAndFlag(MinestomCommandSource source, @Named("text") @Greedy String text, @Flag({"color", "c"}) Color color) {
            this.value = List.of(text, color);
        }

        @SubCommand("optional-text")
        public void optionalText(MinestomCommandSource source, @Named("value") @Greedy Optional<String> value) {
            this.value = value.orElse(null);
        }

        @SubCommand("future-text")
        public void futureText(MinestomCommandSource source, @Named("value") @Greedy CompletableFuture<String> value) {
            this.value = value.join();
        }

        @SubCommand("words")
        public void words(MinestomCommandSource source, @Named("value") List<String> value) {
            this.value = value;
        }

        @SubCommand("integer-and-flags")
        public void integerAndFlags(MinestomCommandSource source, @Named("first") int first,
                @Flag({"color", "c"}) Color color, @Flag({"point", "p"}) Point point) {
            this.value = Stream.of(first, color, point).filter(Objects::nonNull).toList();
        }

        @SubCommand("nbt")
        public void nbt(MinestomCommandSource source, @Named("value") BinaryTag value) {
            this.value = value;
        }

        @SubCommand("nbt-compound")
        public void nbtCompound(MinestomCommandSource source, @Named("value") CompoundBinaryTag value) {
            this.value = value;
        }

        @SubCommand("relative")
        public void relative(MinestomCommandSource source, @Named("value") RelativeVec value) {
            this.value = value;
        }

        @SubCommand("point")
        public void point(MinestomCommandSource source, @Named("value") Point value) {
            this.value = value;
        }

        @SubCommand("entity")
        public void entity(MinestomCommandSource source, @Named("value") Entity value) {
            this.value = value;
        }

        @SubCommand("entities")
        public void entities(MinestomCommandSource source, @Named("value") EntityFinder value) {
            this.value = value;
        }
    }
}
