package studio.mevera.imperat;

import static org.assertj.core.api.Assertions.assertThat;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import studio.mevera.imperat.command.Command;
import studio.mevera.imperat.command.CommandPathway;
import studio.mevera.imperat.command.arguments.Argument;
import studio.mevera.imperat.command.arguments.FlagArgumentBuilder;
import studio.mevera.imperat.command.arguments.type.ArgumentType;
import studio.mevera.imperat.command.arguments.type.ArgumentTypes;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.type.UserArgument;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** A member fills in what the original type reads, so that type decides about the option and not the resulting value. */
@DisplayName("Options of types derived with ArgumentType.map")
final class MappedArgumentOptionTest {

    private record Warning(int id) {

    }

    private static final class VoiceChannelType extends SimpleArgumentType<JdaCommandSource, VoiceChannel> {

        @Override
        public VoiceChannel parse(
                @NotNull CommandContext<JdaCommandSource> context,
                @NotNull Argument<JdaCommandSource> argument,
                @NotNull String input
        ) {
            return Mockito.mock(VoiceChannel.class);
        }
    }

    private final JdaImperat<JdaCommandSource> imperat = JdaImperat.builder(SlashInvoker.jda()).build();

    private static Stream<Arguments> mappedTypes() {
        return Stream.of(
                Arguments.of(ArgumentTypes.<JdaCommandSource>string().map(Integer.class, String::length), OptionType.STRING),
                Arguments.of(warnings(), OptionType.INTEGER),
                Arguments.of(
                        ArgumentTypes.<JdaCommandSource, Double>numeric(Double.class).map(Integer.class, Double::intValue),
                        OptionType.NUMBER
                ),
                Arguments.of(ArgumentTypes.<JdaCommandSource>bool().map(String.class, String::valueOf), OptionType.BOOLEAN),
                Arguments.of(users().map(String.class, User::getName), OptionType.USER),
                Arguments.of(users().map(String.class, User::getName).map(Integer.class, String::length), OptionType.USER)
        );
    }

    private static ArgumentType<JdaCommandSource, Warning> warnings() {
        return ArgumentTypes.<JdaCommandSource, Integer>numeric(Integer.class).map(Warning.class, Warning::new);
    }

    private static ArgumentType<JdaCommandSource, User> users() {
        return new UserArgument(Mockito.mock(JDA.class));
    }

    /** The type of the bot wins against the one Imperat brings along, in whatever way it is registered. */
    @Test
    void aTypeOfTheBotReplacesTheBuiltInOne() {
        ArgumentType<JdaCommandSource, User> own = new UserArgument(Mockito.mock(JDA.class));
        var changed = JdaImperat.builder(SlashInvoker.jda()).argType(User.class, own).build();

        assertThat(changed.config().getArgumentType(User.class)).isSameAs(own);
        assertThat(imperat.config().getArgumentType(User.class)).isInstanceOf(UserArgument.class);
    }

    @ParameterizedTest
    @MethodSource("mappedTypes")
    void anArgumentKeepsTheOptionOfItsInput(ArgumentType<JdaCommandSource, ?> type, OptionType expected) {
        assertThat(optionOf(pathway().arguments(Argument.required("value", type))).getType()).isEqualTo(expected);
    }

    @ParameterizedTest
    @MethodSource("mappedTypes")
    void aFlagKeepsTheOptionOfItsInput(ArgumentType<JdaCommandSource, ?> type, OptionType expected) {
        assertThat(optionOf(pathway().withFlags(FlagArgumentBuilder.ofFlag("value", type))).getType()).isEqualTo(expected);
    }

    @Test
    void aChannelKeepsItsChannelType() {
        var names = new VoiceChannelType().map(String.class, VoiceChannel::getName);

        for (var pathway : List.of(
                pathway().arguments(Argument.required("value", names)),
                pathway().withFlags(FlagArgumentBuilder.ofFlag("value", names))
        )) {
            OptionData option = optionOf(pathway);
            assertThat(option.getType()).isEqualTo(OptionType.CHANNEL);
            assertThat(option.getChannelTypes()).containsExactly(ChannelType.VOICE);
        }
    }

    @Test
    void anOptionArrivesAsTheMappedValue() {
        var received = new ArrayList<>();
        var invoker = new SlashInvoker();
        invoker.register(Command.create(invoker.imperat(), "warning")
                .pathway(CommandPathway.<JdaCommandSource>builder()
                        .arguments(Argument.required("id", warnings()))
                        .withFlags(FlagArgumentBuilder.ofFlag("other", warnings()))
                        .execute((source, context) -> {
                            received.add(context.getArgument("id"));
                            received.add(context.getFlagValue("other"));
                        }))
                .build());

        invoker.invoke("warning", Map.of("id", SlashInvoker.integer(7), "other", SlashInvoker.integer(8)));

        assertThat(received).containsExactly(new Warning(7), new Warning(8));
    }

    @Test
    void aReplyFillsAnArgumentMappedFromAUser() {
        var names = users().map(String.class, User::getName);
        var command = commandOf(pathway().arguments(Argument.required("target", names), Argument.requiredText("duration")));

        assertThat(replyTo(command, "1d")).isEqualTo("<@77> 1d");
        assertThat(replyTo(command, "<@5> 1d")).isEqualTo("<@5> 1d");
    }

    @Test
    void aReplyDoesNotFillAUserMappedFromText() {
        var byName = ArgumentTypes.<JdaCommandSource>string().map(User.class, name -> Mockito.mock(User.class));
        var command = commandOf(pathway().arguments(Argument.required("target", byName)));

        assertThat(replyTo(command, "steve")).isEqualTo("steve");
    }

    private static String replyTo(Command<JdaCommandSource> command, String input) {
        var invocation = JdaTextInvocation.resolve(command, List.of(command.getName()), input);
        return JdaTextInvocation.withReplyTarget(invocation, 77).input();
    }

    private static CommandPathway.Builder<JdaCommandSource> pathway() {
        return CommandPathway.<JdaCommandSource>builder().execute((source, context) -> {
        });
    }

    private Command<JdaCommandSource> commandOf(CommandPathway.Builder<JdaCommandSource> pathway) {
        return Command.create(imperat, "command").pathway(pathway).build();
    }

    private OptionData optionOf(CommandPathway.Builder<JdaCommandSource> pathway) {
        return new SlashCommandMapper().mapCommand(commandOf(pathway)).commandData().getOptions().get(0);
    }
}
