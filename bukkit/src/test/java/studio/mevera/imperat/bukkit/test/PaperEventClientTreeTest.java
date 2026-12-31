package studio.mevera.imperat.bukkit.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.RootCommandNode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;

import java.util.List;
import java.util.Set;

/** The backend for Paper 1.13 to 1.20.4, which builds its trees when the server asks for them in an event. */
class PaperEventClientTreeTest extends LegacyClientTreeTest {

    private LegacyPaperServer paper;

    @Override
    protected BukkitImperat<BukkitCommandSource> start(ServerMock server) {
        paper = new LegacyPaperServer(server);
        return paper.imperat("Shop");
    }

    @Override
    protected void stop() {
        paper.close();
    }

    @Override
    protected RootCommandNode<PlayerMock> tree() {
        paper.syncCommands();
        return paper.root();
    }

    /** Since 1.19 the server parses the line with its own tree first. */
    @Override
    protected boolean serverAccepts(PlayerMock player, String line) {
        return paper.dispatcher().accepts(player, line.substring(1));
    }

    @Override
    protected void run(PlayerMock player, String line) {
        paper.dispatcher().run(player, line.substring(1));
    }

    /** Not on Spigot, where Bukkit answers the client and completes a word at a time. */
    @ParameterizedTest
    @ValueSource(strings = {"", "-urgent ", "-color red ", "-color=red -urgent "})
    void greedyTextIsCompletedAsAWhole(String flags) {
        String line = "/mail send @p " + flags;

        assertEquals(Set.of(line + "good day", line + "good night"), completions(line + "good"));
        assertTrue(completions(line + "good ").containsAll(Set.of(line + "good day", line + "good night")));
        assertEquals(Set.of(line + "good night"), completions(line + "good n"));
        assertEquals(Set.of(), completions(line + "very good n"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"mail send @p good n", "shop:mail send @p -urgent good n"})
    void completionsReplaceTheRightPartBehindExecute(String typed) {
        RootCommandNode<PlayerMock> tree = tree();
        tree.addChild(LiteralArgumentBuilder.<PlayerMock>literal("execute")
                              .then(LiteralArgumentBuilder.<PlayerMock>literal("run").redirect(tree))
                              .build());

        assertEquals(List.of("/execute run " + typed + "ight"), new LegacyClient(tree, player()).complete("/execute run " + typed));
    }
}
