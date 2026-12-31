package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.exception.UnimplementedOperationException;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.command.arguments.type.SimpleArgumentType;
import studio.mevera.imperat.context.CommandContext;
import studio.mevera.imperat.selector.TargetSelector;

import java.lang.reflect.Proxy;
import java.util.Set;

/**
 * {@code Bukkit.selectEntities} only exists since 1.13.2. MockBukkit does not implement it, so its
 * {@link UnimplementedOperationException} shows that the server was asked to select the entities.
 */
class TargetSelectorServerApiTest {

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.12.2-R0.1-SNAPSHOT", "1.13-R0.1-SNAPSHOT", "1.13.1-R0.1-SNAPSHOT"})
    void selectsEntitiesItselfBeforeTheServerCan(String bukkitVersion) throws Exception {
        var argument = selectorArgumentOn(bukkitVersion);
        PlayerMock player = MockBukkit.getMock().addPlayer();

        TargetSelector selected = assertDoesNotThrow(() -> argument.parse(contextOf(player), null, "@a"));

        assertTrue(selected.containsExactly(player));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.13.2-R0.1-SNAPSHOT", "1.21-R0.1-SNAPSHOT", "26.4.build.12-alpha"})
    void asksTheServerWhenItCanSelectEntities(String bukkitVersion) throws Exception {
        var argument = selectorArgumentOn(bukkitVersion);
        PlayerMock player = MockBukkit.getMock().addPlayer();

        assertThrows(UnimplementedOperationException.class, () -> argument.parse(contextOf(player), null, "@a"));
    }

    @SuppressWarnings("unchecked")
    private static SimpleArgumentType<BukkitCommandSource, TargetSelector> selectorArgumentOn(String bukkitVersion) throws Exception {
        return (SimpleArgumentType<BukkitCommandSource, TargetSelector>)
                       SimulatedServer.start(bukkitVersion, Set.of())
                               .loadClass("studio.mevera.imperat.type.TargetSelectorArgument")
                               .getConstructor()
                               .newInstance();
    }

    /** A context that only knows its source, the one thing selectors need. */
    @SuppressWarnings("unchecked")
    private static CommandContext<BukkitCommandSource> contextOf(PlayerMock player) {
        BukkitCommandSource source = new BukkitCommandSource(player, null);
        return (CommandContext<BukkitCommandSource>) Proxy.newProxyInstance(
                CommandContext.class.getClassLoader(), new Class<?>[]{CommandContext.class}, (proxy, method, args) -> {
                    if (method.getName().equals("source")) {
                        return source;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }
}
