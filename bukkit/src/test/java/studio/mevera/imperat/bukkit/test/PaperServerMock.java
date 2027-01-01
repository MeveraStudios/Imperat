package studio.mevera.imperat.bukkit.test;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.configuration.PluginMeta;
import io.papermc.paper.plugin.lifecycle.event.registrar.ReloadableRegistrarEvent;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.brigadier.BrigadierUtils;
import org.mockbukkit.mockbukkit.command.brigadier.PaperCommandsMock;
import org.mockbukkit.mockbukkit.plugin.lifecycle.event.LifecycleEventRunnerMock;

import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Stream;

/**
 * Adds to MockBukkit what a running Paper server does with commands: a registrar that is closed between
 * two {@code COMMANDS} events, and tasks for the next tick.
 */
final class PaperServerMock extends ServerMock {

    /** Behaves like {@code io.papermc.paper.command.brigadier.PaperCommands}. */
    static class Registrar extends PaperCommandsMock {

        private @Nullable CommandDispatcher<CommandSourceStack> next;
        private boolean valid = true;

        @Override
        public void invalidate() {
            valid = false;
        }

        @Override
        public @NotNull CommandDispatcher<CommandSourceStack> getDispatcher() {
            if (!valid) {
                throw new IllegalStateException("cannot access the dispatcher in this context");
            }
            return next != null ? next : INSTANCE.getDispatcherInternal();
        }

        /** MockBukkit replaces every label, Paper keeps an alias that a plugin already has. */
        @Override
        public @NotNull Set<String> register(
                @NotNull PluginMeta plugin,
                @NotNull LiteralCommandNode<CommandSourceStack> node,
                @Nullable String description,
                @NotNull Collection<String> aliases
        ) {
            var dispatcher = getDispatcher();
            List<CommandNode<CommandSourceStack>> taken = aliases.stream()
                                                                  .flatMap(alias -> Stream.of(alias, plugin.namespace() + ":" + alias))
                                                                  .map(dispatcher.getRoot()::getChild)
                                                                  .filter(Objects::nonNull)
                                                                  .toList();
            Set<String> labels = super.register(plugin, node, description, aliases);
            for (var kept : taken) {
                BrigadierUtils.removeChildFromRoot(kept.getName(), dispatcher);
                dispatcher.getRoot().addChild(kept);
            }
            return labels;
        }
    }

    /** The method Paper itself calls before it fires the event. */
    public static final class ReopenableRegistrar extends Registrar {

        public void setValid() {
            super.valid = true;
        }
    }

    private final Queue<Runnable> nextTick = new ConcurrentLinkedQueue<>();
    private final Registrar registrar;
    private boolean stopping;
    private boolean rejectingTasks;

    PaperServerMock(Registrar registrar) {
        this.registrar = registrar;
    }

    Registrar registrar() {
        return registrar;
    }

    void fireCommandsEvent(ReloadableRegistrarEvent.Cause cause) {
        registrar.valid = true;
        LifecycleEventRunnerMock.INSTANCE.callReloadableRegistrarEvent(LifecycleEvents.COMMANDS, registrar, Plugin.class, cause);
    }

    /** The event for the handlers that bootstrappers registered. The first one comes before the server exists. */
    static void fireBootstrapCommandsEvent(Registrar registrar, ReloadableRegistrarEvent.Cause cause) {
        PaperCommandsMock.INSTANCE.newDispatcher();
        registrar.valid = true;
        LifecycleEventRunnerMock.INSTANCE.callReloadableRegistrarEvent(LifecycleEvents.COMMANDS, registrar, BootstrapContext.class, cause);
    }

    /** {@code /minecraft:reload}: a new tree, with the commands of the bootstrappers first. */
    @Override
    public void reloadData() {
        fireBootstrapCommandsEvent(registrar, ReloadableRegistrarEvent.Cause.RELOAD);
        fireCommandsEvent(ReloadableRegistrarEvent.Cause.RELOAD);
    }

    /** The background part of a data reload: the registrar already writes to the dispatcher that comes next. */
    CommandDispatcher<CommandSourceStack> prepareReload() {
        registrar.next = new CommandDispatcher<>();
        return registrar.next;
    }

    void finishReload() {
        PaperCommandsMock.INSTANCE.newDispatcher();
        registrar.next = null;
        fireCommandsEvent(ReloadableRegistrarEvent.Cause.RELOAD);
    }

    CommandNode<CommandSourceStack> node(String label) {
        return PaperCommandsMock.INSTANCE.getDispatcherInternal().getRoot().getChild(label);
    }

    void runNextTick() {
        for (Runnable task = nextTick.poll(); task != null; task = nextTick.poll()) {
            task.run();
        }
    }

    void stop() {
        stopping = true;
    }

    void rejectTasks() {
        rejectingTasks = true;
    }

    @Override
    public boolean isStopping() {
        return stopping;
    }

    @Override
    public boolean isOwnedByCurrentRegion(@NotNull Entity entity) {
        return isPrimaryThread();
    }

    @Override
    public @NotNull GlobalRegionScheduler getGlobalRegionScheduler() {
        return (GlobalRegionScheduler) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{GlobalRegionScheduler.class},
                (proxy, method, args) -> {
                    if (!method.getName().equals("execute")) {
                        throw new UnsupportedOperationException(method.getName());
                    }
                    if (rejectingTasks) {
                        throw new IllegalStateException("no tasks accepted");
                    }
                    nextTick.add((Runnable) args[1]);
                    return null;
                });
    }
}
