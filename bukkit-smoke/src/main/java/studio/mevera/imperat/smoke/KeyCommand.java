package studio.mevera.imperat.smoke;

import org.bukkit.NamespacedKey;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.annotations.types.Description;
import studio.mevera.imperat.annotations.types.Execute;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.RootCommand;

/** Belongs to an Imperat that the self test creates after the startup. Only Paper has an argument type for the key. */
@RootCommand({"smokekey", "smkkey"})
@Description("Of an Imperat that was created while the server is running")
public final class KeyCommand {

    private final Answers answers;

    KeyCommand(Answers answers) {
        this.answers = answers;
    }

    @Execute
    public void run(BukkitCommandSource source, @Named("key") NamespacedKey key) {
        answers.answer(source, "key " + key);
    }
}
