package studio.mevera.imperat.smoke;

import org.bukkit.GameMode;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Description;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;

/** Belongs to the same Imperat as {@link KeyCommand}. On time, the client completes Paper's type for the game mode. */
@RootCommand("smokemode")
@Description("Of an Imperat that was created while the server is running")
public final class ModeCommand {

    private final Answers answers;

    ModeCommand(Answers answers) {
        this.answers = answers;
    }

    @Execute
    public void run(BukkitCommandSource source, @Named("mode") GameMode mode) {
        answers.answer(source, "mode " + mode);
    }
}
