package studio.mevera.imperat;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Switch;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Slash command flag invocation")
final class SlashCommandFlagInvocationTest {

    private final List<String> calls = new ArrayList<>();
    private JdaImperat imperat;

    @BeforeEach
    void setup() {
        imperat = JdaImperat.builder(Mockito.mock(JDA.class, Mockito.RETURNS_DEEP_STUBS)).build();
        imperat.registerCommand(new Ban(calls));
        awaitSlashMapping("ban");
    }

    @Test
    void passesOnlyThePositionalWhenNoFlagIsSet() {
        invoke(Map.of("target", text("bob")));

        assertThat(calls).containsExactly("bob silent=false reason=null");
    }

    @Test
    void turnsOnASwitchSetToTrue() {
        invoke(Map.of("target", text("bob"), "silent", bool(true)));

        assertThat(calls).containsExactly("bob silent=true reason=null");
    }

    @Test
    void leavesASwitchSetToFalseOff() {
        invoke(Map.of("target", text("bob"), "silent", bool(false)));

        assertThat(calls).containsExactly("bob silent=false reason=null");
    }

    @Test
    void passesAValueFlagTogetherWithItsName() {
        invoke(Map.of("target", text("bob"), "reason", text("spam")));

        assertThat(calls).containsExactly("bob silent=false reason=spam");
    }

    @Test
    void keepsAValueContainingSpacesAndQuotesWhole() {
        invoke(Map.of("target", text("bob"), "reason", text("said \"hi\" twice"), "silent", bool(true)));

        assertThat(calls).containsExactly("bob silent=true reason=said \"hi\" twice");
    }

    /** Slash mappings are published by the background command sync. */
    private void awaitSlashMapping(String name) {
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (imperat.getSlashMapping(name) == null) {
            assertThat(System.nanoTime()).as("slash mapping of %s", name).isLessThan(deadline);
            Thread.onSpinWait();
        }
    }

    private void invoke(Map<String, OptionMapping> options) {
        var event = Mockito.mock(SlashCommandInteractionEvent.class, Mockito.RETURNS_DEEP_STUBS);
        Mockito.when(event.getName()).thenReturn("ban");
        Mockito.when(event.getSubcommandGroup()).thenReturn(null);
        Mockito.when(event.getSubcommandName()).thenReturn(null);
        Mockito.when(event.getOption(Mockito.anyString()))
                .thenAnswer(invocation -> options.get((String) invocation.getArgument(0)));
        new JdaSlashCommandListener(imperat).onEvent(event);
    }

    private static OptionMapping text(String value) {
        var option = Mockito.mock(OptionMapping.class);
        Mockito.when(option.getType()).thenReturn(OptionType.STRING);
        Mockito.when(option.getAsString()).thenReturn(value);
        return option;
    }

    private static OptionMapping bool(boolean value) {
        var option = Mockito.mock(OptionMapping.class);
        Mockito.when(option.getType()).thenReturn(OptionType.BOOLEAN);
        Mockito.when(option.getAsBoolean()).thenReturn(value);
        return option;
    }

    @RootCommand("ban")
    public static final class Ban {

        private final List<String> calls;

        public Ban(List<String> calls) {
            this.calls = calls;
        }

        @Execute
        public void ban(
                JdaCommandSource source,
                @Named("target") String target,
                @Switch("silent") boolean silent,
                @Flag("reason") String reason
        ) {
            calls.add(target + " silent=" + silent + " reason=" + reason);
        }
    }
}
