package studio.mevera.imperat.smoke;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandException;
import org.bukkit.command.CommandSender;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/** Everything that the sender of a line reads. This also works for the command of another plugin. */
final class Feedback {

    private Feedback() {
    }

    static @NotNull List<String> to(@NotNull String line) {
        List<String> messages = new ArrayList<>();
        CommandSender sender = Bukkit.createCommandSender(message -> messages.add(PlainTextComponentSerializer.plainText().serialize(message)));
        try {
            if (!Bukkit.dispatchCommand(sender, line)) {
                messages.add("unknown command");
            }
        } catch (CommandException e) {
            // Since 26.1 Paper throws what Brigadier says about the line.
            messages.add(String.valueOf(e.getCause() != null ? e.getCause() : e));
        }
        return messages;
    }
}
