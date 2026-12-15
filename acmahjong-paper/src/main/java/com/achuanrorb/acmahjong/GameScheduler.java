package com.achuanrorb.acmahjong;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** Paper scheduling boundary. Cross-region state access still needs a separate audit. */
final class GameScheduler {
    private final Plugin plugin;

    GameScheduler(Plugin plugin) { this.plugin=plugin; }

    private static final boolean REGION_THREADED=regionThreaded();

    private static boolean regionThreaded() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer",false,GameScheduler.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException absent) { return false; }
    }

    boolean folia() { return REGION_THREADED; }

    boolean owns(org.bukkit.entity.Entity entity) {
        return !REGION_THREADED || org.bukkit.Bukkit.isOwnedByCurrentRegion(entity);
    }

    boolean owns(Location location) {
        return !REGION_THREADED || org.bukkit.Bukkit.isOwnedByCurrentRegion(location);
    }

    boolean face(Player player,Location seat) {
        if (!REGION_THREADED) return player.teleport(player.getLocation().setDirection(seat.getDirection()));
        // Rotate at the current eye position. No teleport, pending seat or async mount.
        Location target=player.getEyeLocation().add(seat.getDirection().multiply(8));
        player.lookAt(target.getX(),target.getY(),target.getZ(),io.papermc.paper.entity.LookAnchor.EYES);
        return true;
    }

    void move(org.bukkit.entity.Display display,Location destination) {
        if (!REGION_THREADED) {
            display.teleport(destination);
            return;
        }
        display.teleportAsync(destination).whenComplete((moved,error) -> {
            if (error!=null) plugin.getLogger().log(java.util.logging.Level.WARNING,"Display movement failed",error);
            else if (!moved) plugin.getLogger().warning("Display movement rejected");
        });
    }

    void global(Runnable action) {
        plugin.getServer().getGlobalRegionScheduler().run(plugin,task -> action.run());
    }

    void repeatGlobal(long period,Runnable action) {
        plugin.getServer().getGlobalRegionScheduler().runAtFixedRate(plugin,task -> action.run(),period,period);
    }

    void region(Location location,Runnable action) {
        plugin.getServer().getRegionScheduler().run(plugin,location,task -> action.run());
    }

    ScheduledTask table(Location centre,Runnable action) {
        return plugin.getServer().getRegionScheduler().runAtFixedRate(plugin,centre,task -> action.run(),1L,1L);
    }

    void player(Player player,long delay,Runnable action) {
        player.getScheduler().execute(plugin,() -> {
            if (player.isOnline()) action.run();
        },null,delay);
    }

    void stopGlobal() { plugin.getServer().getGlobalRegionScheduler().cancelTasks(plugin); }
}
