package studio.mevera.imperat.smoke;

import org.bukkit.entity.Player;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Description;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;
import studio.mevera.imperat.annotations.types.Switch;

/** Only players can run the command itself, but everyone can run its subcommand. */
@RootCommand("smokefly")
@Description("Has an argument for players beside a subcommand for everyone")
public final class FlyCommand {

    private final Answers answers;

    FlyCommand(Answers answers) {
        this.answers = answers;
    }

    @Execute
    public void fly(Player player, @Optional @Named("speed") @Suggest("fast") String speed) {
        player.sendMessage("speed=" + speed);
    }

    @SubCommand("status")
    public void status(BukkitCommandSource source, @Switch("brief") boolean brief) {
        answers.answer(source, brief ? "fly status brief" : "fly status");
    }
}
