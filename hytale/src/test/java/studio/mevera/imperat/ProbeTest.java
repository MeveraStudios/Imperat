package studio.mevera.imperat;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import studio.mevera.imperat.annotations.types.Named;
import studio.mevera.imperat.annotations.types.Optional;
import studio.mevera.imperat.annotations.types.RootCommand;
import studio.mevera.imperat.annotations.types.SubCommand;
import studio.mevera.imperat.annotations.types.Switch;

import java.util.Arrays;

final class ProbeTest {

    private static final String S = "com.hypixel.hytale.server.core.";

    @Test
    void classes() {
        for (String name : new String[]{S + "command.system.CommandSender", S + "command.system.CommandContext", S + "command.system.CommandRegistry",
                S + "command.system.AbstractCommand", S + "command.system.basecommands.CommandBase", S + "command.system.CommandManager",
                S + "command.system.ParserContext", S + "command.system.ParseResult", S + "command.system.CommandRegistration",
                S + "command.system.arguments.types.ArgumentType", S + "command.system.arguments.types.SingleArgumentType",
                S + "command.system.arguments.types.MultiArgumentType", S + "command.system.arguments.types.EnumArgumentType",
                S + "command.system.suggestion.SuggestionResult",
                S + "plugin.JavaPlugin", S + "plugin.PluginBase", S + "Message", S + "HytaleServer", S + "universe.Universe",
                S + "universe.PlayerRef", S + "universe.world.World", S + "console.ConsoleSender", S + "NameMatching", S + "plugin.PluginManager"}) {
            try {
                Class<?> type = Class.forName(name, false, getClass().getClassLoader());
                System.out.println("PROBE == " + type.toGenericString() + " extends " + type.getSuperclass() + " " + Arrays.toString(type.getInterfaces()));
                for (var c : type.getDeclaredConstructors()) {
                    System.out.println("PROBE   " + c.toGenericString());
                }
                for (var m : type.getDeclaredMethods()) {
                    if (!m.isSynthetic()) {
                        System.out.println("PROBE   " + m.toGenericString().replace("com.hypixel.hytale.server.core.", "~").replace("java.lang.", ""));
                    }
                }
            } catch (Throwable t) {
                System.out.println("PROBE == missing " + name + " " + t);
            }
        }
        System.out.println("PROBE modes " + Arrays.toString(GameMode.values()));
    }

    @Test
    void run() {
        step("ArgTypes", () -> Class.forName(S + "command.system.arguments.types.ArgTypes"));
        step("Message", () -> System.out.println("PROBE " + com.hypixel.hytale.server.core.Message.raw("x")));
        step("GAME_MODE", () -> {
            var type = com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes.GAME_MODE;
            for (String[] in : new String[][]{{"set", "creative"}, {"creative"}, {"creative", "5"}, {"Creative"}, {}}) {
                try {
                    var result = new com.hypixel.hytale.server.core.command.system.ParseResult();
                    System.out.println("PROBE parse " + Arrays.toString(in) + " " + type.parse(in, result) + " failed=" + result.failed() + " n=" + type.getNumberOfParameters());
                } catch (Throwable t) {
                    System.out.println("PROBE parse " + Arrays.toString(in) + " " + t);
                }
            }
            var vector = com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes.VECTOR3I;
            for (String[] in : new String[][]{{"set", "1", "2", "3"}, {"1", "2", "3"}, {"1", "2", "3", "4"}, {"1", "2"}}) {
                try {
                    var result = new com.hypixel.hytale.server.core.command.system.ParseResult();
                    System.out.println("PROBE parse " + Arrays.toString(in) + " " + vector.parse(in, result) + " failed=" + result.failed() + " n=" + vector.getNumberOfParameters());
                } catch (Throwable t) {
                    System.out.println("PROBE parse " + Arrays.toString(in) + " " + t);
                }
            }
        });
        CommandSender sender = Mockito.mock(CommandSender.class, call -> {
            if (!call.getMethod().getName().equals("toString")) {
                System.out.println("PROBE sender." + call);
            }
            return Mockito.RETURNS_DEFAULTS.answer(call);
        });
        step("mock plugin", () -> {
            JavaPlugin plugin = Mockito.mock(JavaPlugin.class, Mockito.RETURNS_DEEP_STUBS);
            System.out.println("PROBE registry " + plugin.getCommandRegistry());
            var imperat = HytaleImperat.builder(plugin).build();
            imperat.registerCommand(new Arena());
            var context = Mockito.mock(CommandContext.class);
            Mockito.when(context.sender()).thenReturn(sender);
            var command = new InternalHytaleCommand<>(imperat, imperat.getCommand("arena"));
            for (String line : new String[]{"arena mode creative", "arena mode creative 5 -silent", "arena mode nope", "arena mode"}) {
                Mockito.when(context.getInputString()).thenReturn(line);
                System.out.println("PROBE run " + line);
                command.executeSync(context);
            }
            System.out.println("PROBE command " + ((AbstractCommand) command).getName());
            imperat.unregisterCommand("arena");
        });
    }

    private interface Step {
        void run() throws Throwable;
    }

    private static void step(String name, Step step) {
        try {
            step.run();
            System.out.println("PROBE ok " + name);
        } catch (Throwable t) {
            for (Throwable c = t; c != null; c = c.getCause()) {
                System.out.println("PROBE FAIL " + name + " " + c);
                Arrays.stream(c.getStackTrace()).limit(12).forEach(e -> System.out.println("PROBE      " + e));
            }
        }
    }

    @RootCommand("arena")
    public static final class Arena {

        @SubCommand("mode")
        public void mode(HytaleCommandSource source, @Named("mode") GameMode mode, @Named("rounds") @Optional Integer rounds, @Switch({"silent", "s"}) boolean silent) {
            System.out.println("PROBE called " + mode + " " + rounds + " " + silent);
        }
    }
}
