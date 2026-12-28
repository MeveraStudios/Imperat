package studio.mevera.imperat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.api.plugin.PluginManager;
import net.md_5.bungee.api.scheduler.TaskScheduler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import studio.mevera.imperat.adventure.AdventureProvider;

class BungeeShutdownTest {

    private Plugin plugin;
    private PluginManager pluginManager;
    private TaskScheduler scheduler;
    private AdventureProvider<CommandSender> adventure;
    private BungeeImperat<BungeeCommandSource> imperat;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        plugin = mock(Plugin.class, Mockito.RETURNS_DEEP_STUBS);
        pluginManager = plugin.getProxy().getPluginManager();
        scheduler = plugin.getProxy().getScheduler();
        adventure = mock(AdventureProvider.class);
        imperat = new BungeeImperat<>(plugin, adventure, BungeeImperat.builder(plugin).config);
    }

    @Test
    void shutdownDisablesThePluginWithoutCallingOnDisable() {
        imperat.shutdownPlatform();

        verify(adventure).close();
        verify(pluginManager).unregisterListeners(plugin);
        verify(pluginManager).unregisterCommands(plugin);
        verify(scheduler).cancel(plugin);
        verify(plugin, never()).onDisable();
    }

    @Test
    void aFailingStepDoesNotStopTheOthers() {
        doThrow(new IllegalStateException("boom")).when(adventure).close();
        doThrow(new IllegalStateException("boom")).when(pluginManager).unregisterListeners(any());

        imperat.shutdownPlatform();

        verify(pluginManager).unregisterCommands(plugin);
        verify(scheduler).cancel(plugin);
    }
}
