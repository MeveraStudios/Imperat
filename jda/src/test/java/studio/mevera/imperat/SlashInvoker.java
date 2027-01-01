package studio.mevera.imperat;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import org.mockito.Mockito;
import studio.mevera.imperat.command.Command;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Feeds mocked slash command events to the real listener of a real {@link JdaImperat}. */
final class SlashInvoker {

    private final JdaImperat<JdaCommandSource> imperat;

    SlashInvoker() {
        this(JdaImperat.builder(jda()));
    }

    SlashInvoker(JdaConfigBuilder<JdaCommandSource> builder) {
        this.imperat = builder.build();
    }

    static JDA jda() {
        JDA jda = Mockito.mock(JDA.class, Mockito.RETURNS_DEEP_STUBS);
        // The background command sync calls this while a test may stub or use the same mock, and a deep stub creates
        // its answer on the first call.
        Mockito.when(jda.updateCommands().addCommands(Mockito.anyCollection()).submit())
                .thenReturn(CompletableFuture.completedFuture(List.of()));
        return jda;
    }

    JdaImperat<JdaCommandSource> imperat() {
        return imperat;
    }

    SlashInvoker register(String name, Object command) {
        imperat.registerCommand(command);
        awaitMapping(name);
        return this;
    }

    SlashInvoker register(Command<JdaCommandSource> command) {
        imperat.registerSimpleCommand(command);
        awaitMapping(command.getName());
        return this;
    }

    /** Slash mappings are published by the background command sync. */
    void awaitMapping(String name) {
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (imperat.getSlashMapping(name) == null) {
            assertThat(System.nanoTime()).as("slash mapping of %s", name).isLessThan(deadline);
            Thread.onSpinWait();
        }
    }

    /**
     * @param path    the command as Discord shows it: {@code "ban"}, {@code "home set"} or {@code "admin home set"}
     * @param options the options the member filled in, by option name
     */
    void invoke(String path, Map<String, OptionMapping> options) {
        invoke(Mockito.mock(SlashCommandInteractionEvent.class, Mockito.RETURNS_DEEP_STUBS), path, options);
    }

    /** Runs the command with a given mocked event. */
    void invoke(SlashCommandInteractionEvent event, String path, Map<String, OptionMapping> options) {
        String[] names = path.split(" ");
        Mockito.when(event.getUser().getId()).thenReturn("1");
        Mockito.when(event.getName()).thenReturn(names[0]);
        Mockito.when(event.getSubcommandGroup()).thenReturn(names.length == 3 ? names[1] : null);
        Mockito.when(event.getSubcommandName()).thenReturn(names.length == 1 ? null : names[names.length - 1]);
        Mockito.when(event.getOption(Mockito.anyString()))
                .thenAnswer(invocation -> options.get((String) invocation.getArgument(0)));
        new JdaSlashCommandListener(imperat).onEvent(event);
    }

    static OptionMapping text(String value) {
        var option = option(OptionType.STRING);
        Mockito.when(option.getAsString()).thenReturn(value);
        return option;
    }

    static OptionMapping bool(boolean value) {
        var option = option(OptionType.BOOLEAN);
        Mockito.when(option.getAsBoolean()).thenReturn(value);
        return option;
    }

    static OptionMapping integer(long value) {
        var option = option(OptionType.INTEGER);
        Mockito.when(option.getAsLong()).thenReturn(value);
        return option;
    }

    static OptionMapping number(double value) {
        var option = option(OptionType.NUMBER);
        Mockito.when(option.getAsDouble()).thenReturn(value);
        return option;
    }

    private static OptionMapping option(OptionType type) {
        var option = Mockito.mock(OptionMapping.class);
        Mockito.when(option.getType()).thenReturn(type);
        return option;
    }
}
