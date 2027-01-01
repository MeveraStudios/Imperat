package studio.mevera.imperat.smoke;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

class BootstrapPluginTest {

    private final YamlConfiguration description = YamlConfiguration.loadConfiguration(new InputStreamReader(
            Objects.requireNonNull(getClass().getResourceAsStream("/paper-plugin.yml")), StandardCharsets.UTF_8));

    @Test
    void paperFindsTheClasses() throws ClassNotFoundException {
        Class<?> bootstrapper = Class.forName(description.getString("bootstrapper"));

        assertTrue(PluginBootstrap.class.isAssignableFrom(bootstrapper));
        assertDoesNotThrow(() -> bootstrapper.getConstructor().newInstance());
        assertTrue(JavaPlugin.class.isAssignableFrom(Class.forName(description.getString("main"))));
    }

    @Test
    void theMainPluginComesFirst() {
        assertEquals("ImperatSmokeBootstrap", description.getString("name"));
        assertEquals("BEFORE", description.getString("dependencies.server.ImperatSmoke.load"));
    }
}
