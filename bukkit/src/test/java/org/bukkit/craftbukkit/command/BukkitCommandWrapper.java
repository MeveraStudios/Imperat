package org.bukkit.craftbukkit.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandListenerWrapper;
import org.bukkit.craftbukkit.CraftServer;

import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/** The generic {@code args} node that Spigot creates for every Bukkit command. It hands the whole line to Bukkit. */
public final class BukkitCommandWrapper
        implements Command<CommandListenerWrapper>, Predicate<CommandListenerWrapper>, SuggestionProvider<CommandListenerWrapper> {

    private final CraftServer server;
    private final org.bukkit.command.Command command;

    public BukkitCommandWrapper(CraftServer server, org.bukkit.command.Command command) {
        this.server = server;
        this.command = command;
    }

    public void register(CommandDispatcher<CommandListenerWrapper> dispatcher, String label) {
        dispatcher.register(LiteralArgumentBuilder.<CommandListenerWrapper>literal(label)
                                    .requires(this)
                                    .executes(this)
                                    .then(RequiredArgumentBuilder.<CommandListenerWrapper, String>argument("args", StringArgumentType.greedyString())
                                                  .suggests(this)
                                                  .executes(this)));
    }

    @Override
    public boolean test(CommandListenerWrapper source) {
        return command.testPermissionSilent(source.getBukkitSender());
    }

    @Override
    public int run(CommandContext<CommandListenerWrapper> context) {
        return server.spigotCommandMap().dispatch(context.getSource().getBukkitSender(), context.getInput()) ? 1 : 0;
    }

    @Override
    public CompletableFuture<Suggestions> getSuggestions(CommandContext<CommandListenerWrapper> context, SuggestionsBuilder builder) {
        String line = builder.getInput();
        var lastWord = builder.createOffset(line.lastIndexOf(' ') + 1);
        server.tabCompleter().apply(context.getSource().getBukkitSender(), line).forEach(lastWord::suggest);
        return lastWord.buildFuture();
    }
}
