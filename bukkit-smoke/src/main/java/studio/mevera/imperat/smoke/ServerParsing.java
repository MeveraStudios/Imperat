package studio.mevera.imperat.smoke;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Parses a line the way the server does. Since Minecraft 26.4 it binds a context to the thread for that, without which
 * many of its argument types refuse to parse. The context is gone when the command runs.
 */
final class ServerParsing {

    private ServerParsing() {
    }

    static @NotNull ParseResults<CommandSourceStack> parse(
            @NotNull CommandDispatcher<CommandSourceStack> dispatcher,
            @NotNull String line,
            @NotNull CommandSourceStack source
    ) {
        Class<?> commandBox;
        try {
            commandBox = Class.forName("net.minecraft.commands.CommandBox");
        } catch (ClassNotFoundException e) {
            return dispatcher.parse(line, source);
        }
        var parsed = new AtomicReference<ParseResults<CommandSourceStack>>();
        try {
            Class<?> context = Class.forName("net.minecraft.commands.ParseContext");
            Method contextOf = context.getMethod("of", Class.forName("net.minecraft.commands.CommandSourceStack"));
            Method runWithContext = commandBox.getDeclaredMethod("runWithParseContext", Runnable.class, context);
            runWithContext.setAccessible(true);
            runWithContext.invoke(null, (Runnable) () -> parsed.set(dispatcher.parse(line, source)), contextOf.invoke(null, source));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot parse like this server", e);
        }
        return parsed.get();
    }
}
