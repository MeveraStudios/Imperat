package net.minecraft.commands;

import java.util.NoSuchElementException;

/** Has the context of the command that the thread parses, like the one of Minecraft 26.4, which uses a {@code ScopedValue}. */
public class CommandBox {

    private static final ThreadLocal<ParseContext> CONTEXT = new ThreadLocal<>();

    protected static void runWithParseContext(Runnable parsing, ParseContext context) {
        ParseContext outer = CONTEXT.get();
        CONTEXT.set(context);
        try {
            parsing.run();
        } finally {
            CONTEXT.set(outer);
        }
    }

    public static ParseContext grabParseContext() {
        ParseContext context = CONTEXT.get();
        if (context == null) {
            throw new NoSuchElementException("ScopedValue not bound");
        }
        return context;
    }
}
