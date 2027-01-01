package studio.mevera.imperat.smoke;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Description;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Flag;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;

/**
 * An argument named like the Brigadier node that Imperat builds for switches, and flags on the command itself instead of
 * a subcommand. The self test registers it while the server is running: if its tree cannot be built, only that check
 * fails. At the start, it would fail the whole run.
 */
@RootCommand({ToggleCommand.NAME, "smktoggle"})
@Description("Has an argument named 'switch'")
public final class ToggleCommand {

    static final String NAME = "smoketoggle";

    private final Answers answers;

    ToggleCommand(Answers answers) {
        this.answers = answers;
    }

    @Execute
    public void toggle(
            BukkitCommandSource source,
            @Named("switch") @Suggest({"lamp", "door"}) String name,
            @Flag("delay") Integer delay,
            @Switch("silent") boolean silent
    ) {
        answers.answer(source, "toggle switch=" + name + " delay=" + delay + " silent=" + silent);
    }
}
