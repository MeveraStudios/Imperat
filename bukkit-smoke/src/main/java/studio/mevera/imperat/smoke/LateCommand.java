package studio.mevera.imperat.smoke;

import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Description;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;

/** Only exists after {@code /smoke late on}. */
@RootCommand({"smokelate", "smklate"})
@Description("Registered while the server is running")
public final class LateCommand {

    private final Answers answers;

    LateCommand(Answers answers) {
        this.answers = answers;
    }

    @Execute
    public void run(BukkitCommandSource source, @Named("word") String word) {
        answers.answer(source, "late word=" + word);
    }
}
