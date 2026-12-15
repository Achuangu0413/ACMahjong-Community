package com.achuanrorb.acmahjong;

import com.achuanrorb.acmahjong.core.MahjongRules;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;

/** Empty fixture only. Each region owns a separate table, clock and chunk ticket. */
final class RegionProbe {
    static void start(ACMahjongPlugin plugin,Supplier<Map<String,ItemStack>> models) {
        var world=plugin.getServer().getWorlds().getFirst();
        var modes=MahjongRules.available();
        var remaining=new AtomicInteger(modes.size());
        for (int i=0;i<modes.size();i++) {
            var centre=new Location(world,8.5+2048*i,world.getMaxHeight()-10,8.5);
            var mode=modes.get(i);
            int seed=27+i;
            plugin.scheduler.region(centre,() -> {
                if (!Bukkit.isOwnedByCurrentRegion(centre)) throw new IllegalStateException("Wrong region");
                var chunk=centre.getChunk();
                if (!chunk.addPluginChunkTicket(plugin)) throw new IllegalStateException("Existing ticket");
                var scene=new Preview(plugin,UUID.randomUUID(),centre,models.get());
                try {
                    scene.create();
                    scene.startProbe(seed,mode,1);
                    scene.startClock();
                    plugin.getLogger().info("P8 started "+mode.id()+" chunk="+chunk.getX());
                    plugin.getServer().getRegionScheduler().runAtFixedRate(plugin,centre,task -> {
                        if (!scene.probeState().settled() && scene.elapsedTicks()<6000) return;
                        task.cancel();
                        try {
                            scene.probeSettlement(mode,1,true,List.of(0,0,0,0));
                        } finally {
                            scene.clear();
                            chunk.removePluginChunkTicket(plugin);
                        }
                        scene.verifyTargetsRemoved();
                        if (scene.clockRunning() || chunk.getPluginChunkTickets().contains(plugin)
                                || Arrays.stream(chunk.getEntities()).anyMatch(e -> e instanceof Display || e instanceof Interaction))
                            throw new IllegalStateException("Region cleanup failed");
                        plugin.getLogger().info("P8 cleared "+mode.id()+" ticks="+scene.elapsedTicks());
                        if (remaining.decrementAndGet()==0) plugin.getLogger().info("P8 PASS region tables");
                    },10,10);
                } catch (RuntimeException failure) {
                    scene.clear();
                    chunk.removePluginChunkTicket(plugin);
                    throw failure;
                }
            });
        }
    }
}
