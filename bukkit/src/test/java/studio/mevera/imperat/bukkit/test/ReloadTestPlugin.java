package studio.mevera.imperat.bukkit.test;

import org.bukkit.plugin.java.JavaPlugin;
import studio.mevera.imperat.BukkitCommandSource;
import studio.mevera.imperat.BukkitImperat;
import studio.mevera.imperat.backend.capability.impl.ModernPaperRegistration;

/** Wires the modern Paper backend during {@code onEnable}, the only time lifecycle handlers may be added. */
public class ReloadTestPlugin extends JavaPlugin {

    private BukkitImperat<BukkitCommandSource> imperat;
    private ModernPaperRegistration<BukkitCommandSource> registration;

    @Override
    public void onEnable() {
        imperat = BukkitImperat.builder(this).build();
        registration = new ModernPaperRegistration<>();
        // The adventure provider is only used to wrap senders, which these tests never do.
        registration.initialize(this, imperat, null);
    }

    public BukkitImperat<BukkitCommandSource> getImperat() {
        return imperat;
    }

    public ModernPaperRegistration<BukkitCommandSource> getRegistration() {
        return registration;
    }
}
