package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import io.papermc.paper.command.brigadier.argument.ContextualArgumentType;
import io.papermc.paper.command.brigadier.argument.ContextualArgumentType.Gem;
import io.papermc.paper.command.brigadier.argument.CustomArgumentType;
import net.minecraft.commands.CommandSourceStack;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.lifecycle.event.LifecycleEventRunnerMock;
import studio.mevera.imperat.BrigadierTypeFactory;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitConfigBuilder;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.backend.capability.BukkitCapability;
import studio.mevera.imperat.backend.modern.ModernPaperBrigadierManager;
import studio.mevera.imperat.backend.modern.argument.PaperArgumentType;
import studio.mevera.imperat.backend.modern.argument.PaperBukkitArgumentType;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;
import studio.mevera.imperat.exception.ArgumentParseException;
import studio.mevera.imperat.providers.SuggestionProvider;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.UnaryOperator;

/**
 * Arguments whose Brigadier types need what Minecraft 26.4 only provides while it parses a command itself. Its classes are
 * modelled in the test sources, by their names.
 */
class Minecraft264ArgumentTypesTest {

    record Label(String text) {
    }

    /** A type of a plugin. Paper calls it with the source that its API promises. */
    private static final class LabelType implements CustomArgumentType<String, String> {

        @Override
        public @NotNull String parse(@NotNull StringReader reader) throws CommandSyntaxException {
            return reader.readUnquotedString();
        }

        @Override
        public @NotNull ArgumentType<String> getNativeType() {
            return StringArgumentType.word();
        }

        @Override
        public <S> @NotNull CompletableFuture<Suggestions> listSuggestions(
                @NotNull CommandContext<S> context, @NotNull SuggestionsBuilder builder
        ) {
            return builder.suggest(assertInstanceOf(CommandSourceStack.class, context.getSource()).getSender().getName()).buildFuture();
        }
    }

    @RootCommand("gem")
    public static final class GemCommand {

        private Gem given;

        @SubCommand("give")
        public void give(BukkitCommandSource source, @Named("gem") Gem gem, @Named("amount") @Suggest("64") int amount) {
            given = gem;
        }

        @SubCommand("find")
        public void find(BukkitCommandSource source, @Named("gem") Gem gem) {
        }

        @SubCommand("find")
        public void findAll(BukkitCommandSource source, @Named("area") @Suggest("everywhere") String area, @Named("limit") int limit) {
        }

        @SubCommand("label")
        public void label(BukkitCommandSource source, @Named("label") Label label) {
        }
    }

    private final GemCommand command = new GemCommand();
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        player = MockBukkit.mock().addPlayer("Steve");
    }

    @AfterEach
    void tearDown() {
        LifecycleEventRunnerMock.INSTANCE.reset();
        MockBukkit.unmock();
    }

    /** Paper only lets a plugin use Brigadier if Imperat is built in {@code onEnable}. */
    public static class GemPlugin extends JavaPlugin {

        private static UnaryOperator<BukkitConfigBuilder<BukkitCommandSource>> settings;
        private BukkitImperat<BukkitCommandSource> imperat;

        @Override
        public void onEnable() {
            imperat = settings.apply(BukkitImperat.builder(this)
                                             .argType(Label.class, ArgumentTypes.<BukkitCommandSource>string().map(Label.class, Label::new)))
                              .build();
        }
    }

    private BukkitImperat<BukkitCommandSource> imperat(
            PaperBukkitArgumentType<?, Gem> gemType,
            UnaryOperator<BukkitConfigBuilder<BukkitCommandSource>> settings
    ) {
        GemPlugin.settings = builder -> settings.apply(builder.argType(Gem.class, gemType));
        var imperat = MockBukkit.load(GemPlugin.class).imperat;
        assertEquals(BukkitCapability.MODERN_NATIVE_BRIGADIER, imperat.capability());
        imperat.registerCommand(command);
        return imperat;
    }

    private BukkitImperat<BukkitCommandSource> imperat(UnaryOperator<BukkitConfigBuilder<BukkitCommandSource>> settings) {
        return imperat(new GemType(), settings);
    }

    private BukkitImperat<BukkitCommandSource> imperat() {
        return imperat(UnaryOperator.identity());
    }

    private static final class GemType extends PaperBukkitArgumentType<Gem, Gem> {

        private GemType() {
            super(Gem.class, PaperArgumentType.identity(new ContextualArgumentType()));
        }

        @Override
        public SuggestionProvider<BukkitCommandSource> getSuggestionProvider() {
            return bridgedSuggestionProvider();
        }
    }

    /** What the server suggests: Paper asks with the stack of the player. */
    private List<String> suggest(BukkitImperat<BukkitCommandSource> imperat, String line) {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        dispatcher.getRoot().addChild(new ModernPaperBrigadierManager<>(imperat).<CommandSourceStack>parseCommandIntoNode(
                Objects.requireNonNull(imperat.getCommand("gem"))));
        var stack = new CommandSourceStack(player);
        // The part before the last word fits, so none of the types that need a context has to parse.
        return dispatcher.getCompletionSuggestions(dispatcher.parse(line, stack)).join().getList().stream().map(Suggestion::getText).toList();
    }

    @Test
    void theArgumentIsParsedWithTheStackOfTheCommand() {
        var imperat = imperat();

        assertNull(imperat.execute(imperat.wrapSender(new CommandSourceStack(player)), "gem give emerald 3").getError());
        assertEquals(new Gem("emerald", player), command.given);
    }

    @Test
    void theArgumentIsParsedForASenderWithoutAStack() {
        var imperat = imperat();

        assertNull(imperat.execute(imperat.wrapSender(player), "gem give emerald 3").getError());
        assertEquals(new Gem("emerald", player), command.given);
    }

    @Test
    void anotherValueIsStillRefused() {
        var imperat = imperat();

        var error = imperat.execute(imperat.wrapSender(new CommandSourceStack(player)), "gem give ruby 3").getError();

        assertInstanceOf(ArgumentParseException.class, error);
        assertNull(command.given);
    }

    /** Types that need no context work for it as before. */
    @Test
    void aSenderThatMinecraftDoesNotKnowCanUseTheOtherTypes() {
        var imperat = imperat(
                new PaperBukkitArgumentType<>(Gem.class, PaperArgumentType.<String, Gem>of(StringArgumentType.word(), name -> new Gem(name, null))),
                UnaryOperator.identity());
        var stranger = (CommandSender) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{CommandSender.class},
                (proxy, method, arguments) -> switch (method.getReturnType().getName()) {
                    case "boolean" -> true;
                    case "java.lang.String" -> "Stranger";
                    default -> null;
                });

        assertNull(imperat.execute(imperat.wrapSender(stranger), "gem give ruby 3").getError());
        assertEquals(new Gem("ruby", null), command.given);
    }

    @Test
    void theTypeSuggestsItsValues() {
        assertEquals(List.of("emerald", "of-Steve"), suggest(imperat(), "gem give "));
    }

    @Test
    void theTypeSuggestsItsValuesBesideAnotherArgument() {
        assertEquals(List.of("emerald", "everywhere", "of-Steve"), suggest(imperat(), "gem find "));
    }

    @Test
    void aRegisteredTypeSuggestsItsValues() {
        var imperat = imperat(builder -> builder.brigadierType(
                Label.class, BrigadierTypeFactory.withNativeSuggestions(argument -> new ContextualArgumentType())));

        assertEquals(List.of("emerald", "of-Steve"), suggest(imperat, "gem label "));
    }

    @Test
    void aTypeOfThePluginGetsTheSourceOfPaper() {
        var imperat = imperat(builder -> builder.brigadierType(
                Label.class, BrigadierTypeFactory.withNativeSuggestions(argument -> new LabelType())));

        assertEquals(List.of("Steve"), suggest(imperat, "gem label "));
    }

    @Test
    void imperatItselfSuggestsTheValues() {
        var imperat = imperat();

        var suggestions = imperat.autoComplete(imperat.wrapSender(new CommandSourceStack(player)), "gem give ").join();

        assertTrue(suggestions.containsAll(List.of("emerald", "of-Steve")), suggestions.toString());
    }
}
