package studio.mevera.imperat;

import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import studio.mevera.imperat.annotations.types.Confirm;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static studio.mevera.imperat.SlashInvoker.bool;
import static studio.mevera.imperat.SlashInvoker.integer;
import static studio.mevera.imperat.SlashInvoker.text;

/** A slash command with {@link Confirm} has to be sent twice. */
@DisplayName("Confirming slash commands")
final class SlashConfirmTest {

    private final SlashInvoker invoker = new SlashInvoker().register("arena", new Arena());

    @RootCommand("arena")
    public static final class Arena {

        @SubCommand("reset")
        @Confirm(value = 15, unit = TimeUnit.SECONDS)
        public void reset(JdaCommandSource source, @Named("arena") String arena, @Switch("force") boolean force) {
            source.reply("reset " + arena + (force ? " by force" : ""));
        }

        @SubCommand("kick")
        @Confirm
        public void kick(JdaCommandSource source, @Optional @Named("who") String who, @Optional @Named("team") Integer team) {
            source.reply("kicked " + who + " of team " + team);
        }
    }

    /** @return what the channel shows after the command */
    private List<String> send(String path, Map<String, OptionMapping> options) {
        var interaction = new FakeInteraction();
        invoker.invoke(interaction.event(), path, options);
        return interaction.channel();
    }

    @Test
    void onlyTheMemberSeesTheQuestionAndRepeatingTheCommandRunsIt() {
        var options = Map.of("arena", text("big one"), "force", bool(true));

        assertThat(send("arena reset", options)).containsExactly(
                "private ⚠️ Are you sure? Run '/arena reset -force big one' again within 15 second(s) to confirm.");
        assertThat(send("arena reset", options)).containsExactly("public reset big one by force");
        assertThat(send("arena reset", options)).singleElement().asString().startsWith("private ⚠️ Are you sure?");
    }

    @Test
    void anotherValueAsksAgain() {
        send("arena reset", Map.of("arena", text("one")));

        assertThat(send("arena reset", Map.of("arena", text("two")))).singleElement().asString().startsWith("private ⚠️ Are you sure?");
    }

    /** Typed as a line, both are {@code /arena kick 7}. */
    @Test
    void theSameValueForAnotherOptionAsksAgain() {
        send("arena kick", Map.of("who", text("7")));

        assertThat(send("arena kick", Map.of("team", integer(7)))).singleElement().asString().startsWith("private ⚠️ Are you sure?");
        assertThat(send("arena kick", Map.of("team", integer(7)))).containsExactly("public kicked null of team 7");
        assertThat(send("arena kick", Map.of("who", text("7")))).containsExactly("public kicked 7 of team null");
    }
}
