package com.achuanrorb.acmahjong;

import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import org.bukkit.*;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import java.io.IOException;
import java.util.*;
import java.util.function.Supplier;
import com.achuanrorb.acmahjong.TableStore.Site;

/** Persistent furniture is separate from the temporary session and its host. */
final class TableFurniture {
    static final String KIT="acmahjong:table_kit";
    private final ACMahjongPlugin plugin;
    private final List<Preview> active;
    private final Supplier<Map<String,ItemStack>> models;
    private final TableStore store;
    private final Runnable updateChunks;

    TableFurniture(ACMahjongPlugin plugin,List<Preview> active,Supplier<Map<String,ItemStack>> models,
                   TableStore store,Runnable updateChunks) {
        this.plugin=plugin;
        this.active=active;
        this.models=models;
        this.store=store;
        this.updateChunks=updateChunks;
    }

    static boolean isKit(ItemStack stack) {
        return stack!=null && !stack.isEmpty() && KIT.equals(String.valueOf(CraftEngineItems.getCustomItemId(stack)));
    }

    boolean near(Location loc) {
        return store.sites().stream().anyMatch(s -> s.near(loc.getWorld().getUID(),loc.getX(),loc.getY(),loc.getZ()));
    }

    private static Location centre(World world,Site s) { return new Location(world,s.x()+.5,s.y(),s.z()+.5); }

    List<Site> sleeping() { return store.sites().stream().filter(s -> live(s)==null).toList(); }

    private Preview live(Site s) {
        for (var scene:active) if (s.equals(scene.site())) return scene;
        return null;
    }

    private Preview spawn(World world,Site s) {
        var scene=new Preview(plugin,null,centre(world,s),models.get(),s);
        try {
            scene.create();
            return scene;
        } catch (RuntimeException failure) {
            scene.clear();
            throw failure;
        }
    }

    // No global chunk loading on startup. Keep occupied tables awake; release idle
    // scenes before their last ticket goes away. Restore from records, not entities.
    void syncRegions(List<Location> observers) {
        for (var site:store.sites()) {
            var world=plugin.getServer().getWorld(site.world());
            if (world==null) continue;
            var loc=centre(world,site);
            boolean wake=observers.stream().anyMatch(p -> p.getWorld()==world && p.distanceSquared(loc)<=32*32);
            if (!wake && live(site)==null) continue;
            plugin.scheduler.region(loc,() -> {
                if (!store.sites().contains(site)) return;
                var scene=live(site);
                if (scene!=null) {
                    if (!scene.idle() || observers.stream().anyMatch(p -> scene.within(p,48))) return;
                    if (!active.remove(scene)) return;
                    scene.clear();
                } else {
                    if (!wake || !world.isChunkLoaded(site.x()>>4,site.z()>>4)) return;
                    active.add(spawn(world,site));
                }
                updateChunks.run();
            });
        }
    }

    void sync(List<Location> observers) {
        boolean changed=active.removeIf(t -> {
            if (t.site()==null || !t.idle() || observers.stream().anyMatch(loc -> t.within(loc,48))) return false;
            t.clear();
            return true;
        });
        for (var site:store.sites()) {
            var world=plugin.getServer().getWorld(site.world());
            if (world==null || live(site)!=null || !world.isChunkLoaded(site.x()>>4,site.z()>>4)) continue;
            var loc=centre(world,site);
            if (observers.stream().noneMatch(p -> p.getWorld()==world && p.distanceSquared(loc)<=32*32)) continue;
            try {
                active.add(spawn(world,site));
                changed=true;
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Cannot restore table "+site+": "+e.getMessage());
            }
        }
        if (changed) updateChunks.run();
    }

    private static String obstruction(World world,Site s) {
        if (s.y()<=world.getMinHeight() || s.y()+2>=world.getMaxHeight()) return "超出世界高度范围。";
        var pos=centre(world,s);
        for (int x=s.x()-3;x<=s.x()+3;x++) for (int z=s.z()-3;z<=s.z()+3;z++) {
            if (!world.isChunkLoaded(x>>4,z>>4) || !world.getWorldBorder().isInside(new Location(world,x+.5,s.y(),z+.5)))
                return "请在世界边界内已加载的区域放置。";
            var floor=world.getBlockAt(x,s.y()-1,z);
            if (!floor.isSolid() || !floor.getBlockData().isFaceSturdy(BlockFace.UP,BlockSupport.FULL))
                return "麻将桌需要 7×7 格平坦、完整的实心地面。";
            for (int y=s.y();y<s.y()+3;y++) if (!world.getBlockAt(x,y,z).isEmpty())
                return "请留出 7×7 格、上方 3 格高的空地。";
        }
        if (!world.getNearbyEntities(pos.clone().add(0,1.5,0),3.5,1.5,3.5,
                e -> e instanceof org.bukkit.entity.ArmorStand || e instanceof org.bukkit.entity.Interaction
                        || e instanceof org.bukkit.entity.Display || e instanceof org.bukkit.entity.Vehicle).isEmpty())
            return "附近有家具或载具，请换一处空地。";
        return null;
    }

    void place(PlayerInteractEvent event) {
        var player=event.getPlayer();
        var block=event.getClickedBlock();
        if (!player.hasPermission("acmahjong.place") || (player.getGameMode()!=GameMode.SURVIVAL && player.getGameMode()!=GameMode.CREATIVE)) {
            player.sendMessage("当前没有放置麻将桌的权限或游戏模式不允许放置。");
            return;
        }
        if (block==null || event.getBlockFace()!=BlockFace.UP || player.isInsideVehicle()) {
            player.sendMessage("请站在地面上，用主手右键点击地面上表面作为桌心。");
            return;
        }
        var world=block.getWorld();
        var site=new Site(world.getUID(),block.getX(),block.getY()+1,block.getZ(),
                Math.floorMod(Math.round(player.getYaw()/90f)+2,4),player.getUniqueId());
        var loc=centre(world,site);
        if (near(loc) || active.stream().anyMatch(t -> t.near(loc))) {
            player.sendMessage("附近已有牌桌，桌心间距须大于 8 格。");
            return;
        }
        var reason=obstruction(world,site);
        if (reason!=null) { player.sendMessage(reason); return; }
        try {
            var inv=player.getInventory();
            if (!install(world,site,inv,inv.getHeldItemSlot())) { player.sendMessage("套件或位置已变化，请重新放置。"); return; }
            player.sendMessage(ChatGuide.hint("已放置麻将桌。空手右键任意空椅。\n首位入座者为桌主。  ")
                    .append(ChatGuide.button("回收空桌","pickup","仅放置者可在空桌旁回收")));
        } catch (IOException | RuntimeException e) { failed(player,e); }
    }

    private boolean install(World world,Site site,Inventory inv,int slot) throws IOException {
        var stack=inv.getItem(slot);
        if (!isKit(stack) || live(site)!=null || near(centre(world,site))) return false;
        var scene=spawn(world,site);
        try {
            if (!store.add(site)) return false;
            inv.setItem(slot,stack.getAmount()==1 ? null : stack.asQuantity(stack.getAmount()-1));
            active.add(scene);
        } finally {
            if (!active.contains(scene)) scene.clear();
        }
        updateChunks.run();
        return true;
    }

    void pickup(Player player) {
        var loc=player.getLocation();
        for (var s:store.sites()) {
            if (!loc.getWorld().getUID().equals(s.world()) || centre(loc.getWorld(),s).distanceSquared(loc)>16) continue;
            if (!s.owner().equals(player.getUniqueId())) { player.sendMessage("只有放置者能拆除这张麻将桌。"); return; }
            var scene=live(s);
            if (scene!=null && !scene.idle()) { player.sendMessage("请等待对局结束、全部玩家离座后再回收。"); return; }
            try {
                player.sendMessage(reclaim(s,player.getUniqueId(),player.getInventory()) ? "已回收一套麻将桌。" : "请留出一个背包空位并检查套件是否就绪。");
            } catch (IOException | RuntimeException e) { failed(player,e); }
            return;
        }
        player.sendMessage("请站到正式麻将桌中心 4 格以内。临时样桌请使用 /acmahjong clear。");
    }

    private boolean reclaim(Site site,UUID actor,Inventory inv) throws IOException {
        var scene=live(site);
        if (scene!=null && !scene.idle()) return false;
        int slot=inv.firstEmpty();
        var kit=plugin.build(KIT);
        if (slot<0 || kit==null || !store.remove(site,actor)) return false;
        inv.setItem(slot,kit);
        if (scene!=null) {
            active.remove(scene);
            scene.clear();
            updateChunks.run();
        }
        return true;
    }

    // Exercise the same inventory, store and scene transitions without touching a player's world blocks or save.
    static void verify(ACMahjongPlugin plugin,Supplier<Map<String,ItemStack>> models) throws IOException {
        var dir=java.nio.file.Files.createTempDirectory("acmahjong-test-");
        var file=dir.resolve("tables.txt");
        var scenes=new ArrayList<Preview>();
        var world=plugin.getServer().getWorlds().getFirst();
        var spawn=world.getSpawnLocation();
        var owner=UUID.randomUUID();
        var kit=Objects.requireNonNull(plugin.build(KIT));
        var inv=plugin.getServer().createInventory(null,9);
        try {
            for (int side=0;side<4;side++) {
                var site=new Site(world.getUID(),spawn.getBlockX(),spawn.getBlockY()+5,spawn.getBlockZ(),side,owner);
                var t=new TableFurniture(plugin,scenes,models,new TableStore(file),() -> {});
                inv.setItem(0,kit.asQuantity(2));
                if (!t.install(world,site,inv,0) || t.install(world,site,inv,0) || inv.getItem(0).getAmount()!=1)
                    throw new IllegalStateException("Duplicate placement");
                var original=scenes.getFirst();
                original.verifyPlaced();
                original.verifyRepair();
                original.verifyPlaced();
                t.sync(List.of());
                original.verifyTargetsRemoved();
                t=new TableFurniture(plugin,scenes,models,new TableStore(file),() -> {});
                t.sync(List.of(spawn));
                t.sync(List.of(spawn));
                if (scenes.size()!=1 || !scenes.getFirst().site().equals(site)) throw new IllegalStateException("Duplicate restore");
                var restored=scenes.getFirst();
                restored.verifyPlaced();
                String oldId=restored.tableId();
                new PreviewController(plugin).forceClear(restored);
                restored.verifyPlaced();
                if (oldId.equals(restored.tableId()) || !new TableStore(file).sites().equals(List.of(site)))
                    throw new IllegalStateException("Admin clear changed furniture");
                if (t.reclaim(site,UUID.randomUUID(),inv)) throw new IllegalStateException("Wrong owner");
                for (int i=1;i<9;i++) inv.setItem(i,kit);
                if (t.reclaim(site,owner,inv)) throw new IllegalStateException("Full inventory");
                inv.clear();
                if (!t.reclaim(site,owner,inv) || t.reclaim(site,owner,inv) || !isKit(inv.getItem(0))
                        || inv.getItem(0).getAmount()!=1 || inv.firstEmpty()!=1 || !scenes.isEmpty()
                        || !new TableStore(file).sites().isEmpty()) throw new IllegalStateException("Invalid pickup");
                restored.verifyTargetsRemoved();
            }
        } finally {
            scenes.forEach(Preview::clear);
            java.nio.file.Files.deleteIfExists(file);
            java.nio.file.Files.deleteIfExists(dir);
        }
    }

    private void failed(Player player,Exception e) {
        plugin.getLogger().log(java.util.logging.Level.SEVERE,"Table furniture operation failed",e);
        player.sendMessage("麻将桌操作异常，请联系管理员查看日志。");
    }
}
