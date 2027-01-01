package studio.mevera.imperat.smoke;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;

/**
 * Tries out Imperat on a real server. The self test runs once after every start. Afterwards the commands stay available
 * to players, see {@link SmokeCommand}.
 */
public final class ImperatSmokePlugin extends JavaPlugin {

    /** Shuts the server down after the self test when this system property is {@code true}. */
    private static final String EXIT_PROPERTY = "imperat.smoke.exit";

    @Override
    public void onEnable() {
        Answers answers = new Answers();
        ServerRoute server = new ServerRoute(answers);
        // Before Imperat, whose listener for the same event executes the line.
        getServer().getPluginManager().registerEvents(server, this);
        BrigadierRoute brigadier = new BrigadierRoute(server, answers);
        brigadier.listen(this);

        BukkitImperat<BukkitCommandSource> imperat = createImperat(this, answers);

        SmokeReport report = new SmokeReport(getServer().getLogger()::info, KnownFailures.UNTIL_FIXED);
        SelfTest selfTest = new SelfTest(this, imperat, answers, report, server, brigadier, () -> {
            if (Boolean.getBoolean(EXIT_PROPERTY)) {
                Bukkit.shutdown();
            }
        });
        // The first tick comes after the server has published its commands.
        getServer().getScheduler().runTask(this, selfTest::start);
    }

    static BukkitImperat<BukkitCommandSource> createImperat(Plugin plugin, Answers answers) {
        BukkitImperat<BukkitCommandSource> imperat = BukkitImperat.builder(plugin)
                                                             .argType(Offset.class, new OffsetArgumentType())
                                                             .argType(Warp.class, Warp.TYPE)
                                                             .build();
        imperat.registerCommand(new SmokeCommand(imperat, answers));
        imperat.registerCommand(new FlyCommand(answers));
        return imperat;
    }
}
