package org.bukkit.craftbukkit.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandListenerWrapper;
import org.bukkit.command.Command;
import org.bukkit.craftbukkit.CraftServer;

import java.util.concurrent.CompletableFuture;

/** The generic {@code args} node that Spigot creates for every Bukkit command. */
public final class BukkitCommandWrapper implements SuggestionProvider<CommandListenerWrapper> {

    private final Command command;

    public BukkitCommandWrapper(CraftServer server, Command command) {
        this.command = command;
    }

    public void register(CommandDispatcher<CommandListenerWrapper> dispatcher, String label) {
        dispatcher.register(LiteralArgumentBuilder.<CommandListenerWrapper>literal(label)
                                    .requires(source -> command.testPermissionSilent(source.getBukkitSender()))
                                    .executes(context -> 1)
                                    .then(RequiredArgumentBuilder.<CommandListenerWrapper, String>argument("args", StringArgumentType.greedyString())
                                                  .suggests(this)
                                                  .executes(context -> 1)));
    }

    @Override
    public CompletableFuture<Suggestions> getSuggestions(CommandContext<CommandListenerWrapper> context, SuggestionsBuilder builder) {
        return builder.buildFuture();
    }
}
