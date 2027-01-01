package io.papermc.paper.command.brigadier;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ParseContext;
import org.bukkit.command.CommandSender;

/** The source that the argument types of Minecraft 26.4 need to suggest something. */
public record CommandSourceStackSuggestionContext(CommandSender sender, CommandSourceStack legacyCommandSourceStack)
        implements ParseContext {

    public static ParseContext from(CommandSender sender, CommandSourceStack stack) {
        return new CommandSourceStackSuggestionContext(sender, stack);
    }
}
