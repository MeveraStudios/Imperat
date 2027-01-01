package studio.mevera.imperat.smoke;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Description;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Suggest;

/**
 * Arguments whose Brigadier types are set on the builder of Imperat. The self test registers it while the server is
 * running, like {@link ToggleCommand}.
 */
@RootCommand(TypesCommand.NAME)
@Description("Has arguments with types of Minecraft")
public final class TypesCommand {

    static final String NAME = "smoketypes";

    private final Answers answers;

    TypesCommand(Answers answers) {
        this.answers = answers;
    }

    @SubCommand("percent")
    public void percent(BukkitCommandSource source, @Named("percent") Percent percent, @Named("label") @Suggest("home") String label) {
        answers.answer(source, "percent " + percent.value() + " label=" + label);
    }

    @SubCommand("spot")
    public void spot(BukkitCommandSource source, @Named("spot") Spot spot, @Named("label") @Suggest("home") String label) {
        answers.answer(source, "spot " + spot.text() + " label=" + label);
    }

    @SubCommand("send")
    public void sendThere(
            BukkitCommandSource source, @Named("amount") int amount, @Named("spot") Spot spot, @Named("label") @Suggest("home") String label
    ) {
        answers.answer(source, "send amount=" + amount + " spot=" + spot.text() + " label=" + label);
    }

    /** Has other arguments where the other usage has the words of its spot. */
    @SubCommand("send")
    public void sendMail(
            BukkitCommandSource source, @Named("receiver") String receiver, @Named("mail") @Suggest("letter") String mail,
            @Named("copies") @Suggest("7") int copies
    ) {
        answers.answer(source, "send receiver=" + receiver + " mail=" + mail + " copies=" + copies);
    }

    @SubCommand("targets")
    public void targets(BukkitCommandSource source, @Named("targets") Targets targets) {
        answers.answer(source, "targets " + targets.selector());
    }
}
