package studio.mevera.imperat.backend.modern.argument;

import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.command.CommandSender;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mevera.imperat.BukkitCommandSource;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * What the argument types of Minecraft 26.4 need besides their input, and Paper's API does not offer:
 * <ul>
 *     <li>To parse, they look up a {@code ParseContext} that Minecraft binds to the thread while it reads a command.
 *     Imperat parses the arguments when the command is executed, which is after that.</li>
 *     <li>To suggest something, they need a {@code SuggestionContext} as the source, and refuse the
 *     {@code CommandSourceStack} that Paper gives to the suggestion providers of plugins.</li>
 * </ul>
 */
final class MinecraftContexts {

    private static final String COMMANDS = "net.minecraft.commands.";

    private final Class<?> stackType;
    private final Method parseContextOf;
    private final Method runWithParseContext;
    private final Method suggestionContextFrom;
    private final Method stackOfSender;

    private MinecraftContexts() throws ReflectiveOperationException {
        stackType = find(COMMANDS + "CommandSourceStack");
        Class<?> parseContext = find(COMMANDS + "ParseContext");
        parseContextOf = parseContext.getMethod("of", stackType);
        runWithParseContext = find(COMMANDS + "CommandBox").getDeclaredMethod("runWithParseContext", Runnable.class, parseContext);
        runWithParseContext.setAccessible(true);
        suggestionContextFrom = find("io.papermc.paper.command.brigadier.CommandSourceStackSuggestionContext")
                                        .getMethod("from", CommandSender.class, stackType);
        stackOfSender = find("org.bukkit.craftbukkit.command.VanillaCommandWrapper").getMethod("getListener", CommandSender.class);
    }

    /** {@code null} before Minecraft 26.4, where the argument types need no context. */
    static @Nullable MinecraftContexts ofThisServer() {
        return Holder.CONTEXTS;
    }

    /** Without initializing the class, which is up to the server. */
    private static Class<?> find(String className) throws ClassNotFoundException {
        return Class.forName(className, false, MinecraftContexts.class.getClassLoader());
    }

    boolean isStack(@Nullable Object source) {
        return stackType.isInstance(source);
    }

    /**
     * The stack of {@code source}. If a plugin has made the source from a sender, it is the one that Minecraft would use
     * for a command of this sender, or {@code null} if Minecraft does not know such a sender.
     */
    @Nullable Object stackOf(@NotNull BukkitCommandSource source) {
        if (source.stack() != null) {
            return isStack(source.stack()) ? source.stack() : null;
        }
        try {
            return call(stackOfSender, source.origin());
        } catch (IllegalArgumentException | ClassCastException e) {
            return null;
        }
    }

    void runWithParseContext(@NotNull Object stack, @NotNull Runnable parsing) {
        call(runWithParseContext, parsing, call(parseContextOf, stack));
    }

    @NotNull Object suggestionContext(@NotNull Object stack) {
        return call(suggestionContextFrom, ((CommandSourceStack) stack).getSender(), stack);
    }

    /** Calls a static method, and lets its exceptions through. */
    private static Object call(Method method, Object... arguments) {
        try {
            return method.invoke(null, arguments);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException exception) {
                throw exception;
            }
            if (e.getCause() instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException(method + " failed", e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot call " + method, e);
        }
    }

    private static final class Holder {

        private static final @Nullable MinecraftContexts CONTEXTS = create();

        private static @Nullable MinecraftContexts create() {
            try {
                return new MinecraftContexts();
            } catch (ReflectiveOperationException e) {
                return null;
            }
        }
    }
}
