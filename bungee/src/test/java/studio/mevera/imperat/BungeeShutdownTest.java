package studio.mevera.imperat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import studio.mevera.imperat.adventure.AdventureProvider;

class BungeeShutdownTest {

    /** Plugins call {@code shutdownPlatform()} from {@code onDisable()}, so it must not call back into it. */
    @Test
    @SuppressWarnings("unchecked")
    void shutdownClosesAdventureWithoutDisablingThePluginAgain() {
        Plugin plugin = mock(Plugin.class, Mockito.RETURNS_DEEP_STUBS);
        AdventureProvider<CommandSender> adventure = mock(AdventureProvider.class);
        var builder = BungeeImperat.builder(plugin);
        var imperat = new BungeeImperat<>(plugin, adventure, builder.config);

        imperat.shutdownPlatform();

        verify(adventure).close();
        verify(plugin, never()).onDisable();
    }
}
