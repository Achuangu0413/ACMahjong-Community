package com.achuanrorb.acmahjong;

import com.achuanrorb.acmahjong.core.MahjongRules;
import java.nio.file.*;
import java.util.*;
import java.util.function.Supplier;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;

/** Opt-in console acceptance probe. Owns its controller, temporary store and scenes only. */
final class TableProbe {
    private enum Stage { CLOCKS, BASE, EMPTY, PLAY, CLEAN, SLEEP, UNLOAD, STOP }
    private final ACMahjongPlugin plugin;
    private final PreviewController controller;
    private final Supplier<Map<String,ItemStack>> models;
    private final Runnable done;
    private final World world;
    private final Location origin;
    private final boolean mixed=Boolean.getBoolean("acmahjong.mixedProbe") && !Boolean.getBoolean("acmahjong.recoveryOnly");
    private final int[] counts=mixed?new int[cycles()]:new int[]{1,5,10,20};
    private static int cycles() {
        int value=Integer.getInteger("acmahjong.cycles",1);
        require(value>=1 && value<=10,"cycle bounds");
        return value;
    }
    private final List<MahjongRules> modes=MahjongRules.available();
    private final int rounds=mixed?Integer.getInteger("acmahjong.rounds",1):1;
    private final Map<Preview,List<Integer>> scores=new HashMap<>();
    private int number;
    private int index,age,responses,flights;
    private long start;
    private int sampledTicks;
    private Stage stage;
    private Path file;
    private TableFurniture furniture;
    private TableStore.Site site;
    private final Map<Preview,Preview.ProbeState> previous=new HashMap<>();
    private boolean preserve;
    private List<Preview> tables=List.of();

    TableProbe(ACMahjongPlugin plugin,Supplier<Map<String,ItemStack>> models,Runnable done) {
        if (mixed) {
            int size=Integer.getInteger("acmahjong.tables",20);
            require(size>=4 && size<=50 && rounds>=1 && rounds<=32,"probe bounds");
            Arrays.fill(counts,size);
        }
        this.plugin=plugin;
        this.models=models;
        this.done=done;
        controller=new PreviewController(plugin);
        world=plugin.getServer().getWorlds().getFirst();
        var spawn=world.getSpawnLocation();
        origin=new Location(world,(spawn.getBlockX() & ~15)+3.5,world.getMaxHeight()-10,(spawn.getBlockZ() & ~15)+3.5);
        require(entities()==0 && tickets()==0,"occupied test area or existing tickets");
        enter(Stage.CLOCKS);
    }

    private void log(String text) { plugin.getLogger().info("P4 "+text); }
    private static void require(boolean ok,String message) { if (!ok) throw new IllegalStateException(message); }
    private int tickets() { return world.getPluginChunkTickets().getOrDefault(plugin,List.of()).size(); }
    private int entities() {
        return (int)world.getEntities().stream().filter(e -> e instanceof Display || e instanceof Interaction
                || e instanceof ArmorStand || e instanceof Item).filter(e -> {
            var p=e.getLocation();
            return p.getY()>=origin.getY()-4 && Math.abs(p.getX()-origin.getX())<56 && Math.abs(p.getZ()-origin.getZ())<90
                    || site!=null && p.getY()>=site.y()-4 && Math.abs(p.getX()-site.x())<6 && Math.abs(p.getZ()-site.z())<6;
        }).count();
    }
    private void enter(Stage next) {
        stage=next;
        age=0;
        start=System.nanoTime();
    }
    private void sample() {
        // Older builds return a fixed ring, newer builds a time window with a variable count.
        long[] times=Arrays.stream(plugin.getServer().getTickTimes()).filter(t -> t>0).sorted().toArray();
        int n=times.length;
        String timing=n==0?"MSPT unavailable":String.format(Locale.ROOT,
                "MSPT samples=%d avg=%.3f p95=%.3f max=%.3f",n,
                Arrays.stream(times).average().orElseThrow()/1e6,times[n-1-n/20]/1e6,times[n-1]/1e6);
        log(String.format(Locale.ROOT,"%s n=%d ticks=%d elapsed=%.2fs entities=%d tickets=%d %s round=%d heapMiB=%d gcMs=%d tps1m=%.2f",
                stage,tables.size(),age,(System.nanoTime()-start)/1e9,entities(),tickets(),timing,number,
                java.lang.management.ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed()>>20,
                java.lang.management.ManagementFactory.getGarbageCollectorMXBeans().stream()
                        .mapToLong(java.lang.management.GarbageCollectorMXBean::getCollectionTime).sum(),plugin.getServer().getTPS()[0]));
    }
    private void populate() {
        for (int i=0;i<counts[index];i++) {
            var loc=origin.clone().add(i%5*9,0,i/5*9);
            controller.addProbe(new Preview(plugin,UUID.randomUUID(),loc,models.get()));
        }
        tables=controller.probeScenes();
        require(entities()==83*tables.size(),"empty scene count");
        enter(Stage.EMPTY);
    }
    void step() {
        try {
            require(plugin.getServer().getOnlinePlayers().isEmpty(),"player joined");
            age++;
            switch (stage) {
                case CLOCKS -> checkClocks();
                case BASE -> { if (age==140) { sample(); populate(); } }
                case EMPTY -> {
                    if (age!=120) return;
                    sample();
                    number=1;
                    for (int i=0;i<tables.size();i++) tables.get(i).startProbe(27+i,
                            mixed?modes.get(i%modes.size()):MahjongRules.standard(),rounds);
                    responses=flights=0;
                    enter(Stage.PLAY);
                }
                case PLAY -> play();
                case CLEAN -> {
                    if (age!=20) return;
                    checkClean();
                    if (++index<counts.length) populate();
                    else if (mixed) {
                        close();
                        log("PASS mixed settlement and cleanup");
                    } else prepareFurniture();
                }
                case SLEEP -> sleep();
                case UNLOAD -> unload();
                case STOP -> { if (age>=600) close(); }
            }
        } catch (Exception failure) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE,"P4 failed "+stage+" tick="+age,failure);
            close();
        }
    }
    // Sample real region tasks from the global observer. Never advance a table by hand.
    private void checkClocks() {
        if (age==1) {
            for (int i=0;i<2;i++) controller.addProbe(new Preview(plugin,UUID.randomUUID(),
                    origin.clone().add(i*9,0,0),models.get()));
            tables=controller.probeScenes();
        }
        var first=tables.getFirst();
        var second=tables.getLast();
        if (age==11) {
            require(first.clockRunning() && second.clockRunning(),"clock registration");
            require(first.elapsedTicks()==second.elapsedTicks() && first.elapsedTicks()>0,"clock skew");
            first.startClock();
            second.reset();
            sampledTicks=second.elapsedTicks();
        }
        if (age==31) {
            require(first.elapsedTicks()==sampledTicks+20 && second.elapsedTicks()==sampledTicks+20,"duplicate clock or reset drift");
            controller.forceClear(first);
            require(!first.clockRunning(),"clock after removal");
        }
        if (age==51) {
            require(first.elapsedTicks()==sampledTicks+20 && second.elapsedTicks()==sampledTicks+40,"stale or stalled clock");
            controller.close();
            require(!second.clockRunning(),"clock after shutdown");
            tables=List.of();
            checkClean();
            log("PASS independent clocks: 20 ticks each, removed +0, neighbour +20");
            enter(Boolean.getBoolean("acmahjong.recoveryOnly")?Stage.CLEAN:Stage.BASE);
            if (stage==Stage.CLEAN) index=counts.length-1;
        }
    }

    private void play() {
        var tokens=new HashSet<String>();
        int settled=0;
        for (var table:tables) {
            var state=table.probeState();
            require(tokens.add(state.token()),"shared action token");
            var old=previous.put(table,state);
            if (old!=null) {
                if (old.delay()>1) require(state.delay()==old.delay()-1,"turn clock drift");
                if (old.response()>1) require(state.response()==old.response()-1,"response clock drift");
                if (old.flightAge()>=0) require(state.flightAge()==(old.flightAge()==10?-1:old.flightAge()+1),"flight clock drift");
                if (old.settled()) require(old.equals(state),"settled neighbour changed");
            }
            if (state.flightAge()==0) flights++;
            if (state.response()==16 && state.flightAge()<0) responses++;
            if (state.settled()) settled++;
        }
        if (mixed && (age==100 || age>230 && age%500==0)) sample();
        if (age==230) {
            sample();
            require(tables.stream().allMatch(t -> t.probeState().settled() || t.probeState().revision()>0),"stalled table");
        }
        if (mixed) {
            require(age<6000,"mixed table stalled");
            if (index%2==1) {
                if (age<125) return;
                tables.forEach(Preview::probeInterrupt);
                log("interrupt/reset n="+tables.size()+" cycle="+(index+1));
                cleanup();
                return;
            }
            if (age<230 || settled<tables.size()) return;
            var completed=new TreeMap<String,Integer>();
            for (int i=0;i<tables.size();i++) {
                var rules=modes.get(i%modes.size());
                var table=tables.get(i);
                scores.put(table,table.probeSettlement(rules,number,number==rounds,
                        scores.getOrDefault(table,List.of(0,0,0,0))));
                completed.merge(rules.id(),1,Integer::sum);
            }
            log("mixed completed="+completed+" round="+number+" entities="+entities()+" tickets="+tickets());
        } else if (age<230 || (tables.size()==20 && settled<2 && age<3200)) return;
        log("PLAY n="+tables.size()+" ticks="+age+" flights="+flights+" responses="+responses+" settled="+settled);
        if (!mixed && tables.size()==20) require(settled>=2 && responses>0,"missing parallel settlements/responses");
        if (mixed) {
            for (int i=0;i<tables.size();i++) {
                var table=tables.get(i);
                var token=previous.get(table).token();
                var foreign=previous.get(tables.get((i+1)%tables.size())).token();
                require(!table.next(foreign) && table.next(token)==(number<rounds) && !table.next(token),"next token");
            }
            if (number<rounds) {
                previous.clear();
                number++;
                responses=flights=0;
                enter(Stage.PLAY);
                return;
            }
        }
        cleanup();
    }
    private void cleanup() {
        scores.clear();
        if (tables.size()>1 && !(mixed && index%2==1)) {
            var other=tables.get(1);
            var before=other.probeState();
            controller.forceClear(tables.getFirst());
            require(before.equals(other.probeState()) && origin.getChunk().getPluginChunkTickets().contains(plugin),"neighbour disturbed");
        }
        previous.clear();
        controller.close();
        tables.forEach(Preview::verifyTargetsRemoved);
        tables=List.of();
        enter(Stage.CLEAN);
    }
    private void checkClean() {
        int left=entities(),pins=tickets();
        log(stage+" residual="+left+" tickets="+pins);
        require(left==0 && pins==0,"residue");
    }
    private void prepareFurniture() throws Exception {
        if (System.getProperty("acmahjong.probeRun")==null) file=Files.createTempDirectory("acmahjong-p4-").resolve("tables.txt");
        else {
            var path=controller.tablePath();
            Files.createDirectory(path.getParent());
            file=path;
        }
        var store=new TableStore(file);
        // Keep the complete scene inside a single, previously unloaded chunk.
        int cx=origin.getBlockX()>>4, cz=origin.getBlockZ()>>4;
        UUID owner=UUID.fromString(System.getProperty("acmahjong.probeRun",UUID.randomUUID().toString()));
        for (int radius=7;radius>=4 && site==null;radius--) {
            for (int[] dir:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}) {
                int x=cx+radius*dir[0],z=cz+radius*dir[1];
                if (world.isChunkLoaded(x,z) || !world.isChunkGenerated(x,z)) continue;
                site=new TableStore.Site(world.getUID(),x*16+8,origin.getBlockY(),z*16+8,2,owner);
                log("unloaded fixture chunk="+x+","+z);
                break;
            }
        }
        require(site!=null,"need generated non-resident chunk");
        require(store.add(site),"fixture");
        furniture=controller.probeFurniture(store);
        wake();
        controller.probeScenes().getFirst().startProbe(27);
        enter(Stage.SLEEP);
    }
    private void wake() {
        var loc=new Location(world,site.x(),site.y(),site.z());
        loc.getChunk().load();
        furniture.sync(List.of(loc));
        furniture.sync(List.of(loc));
        var scenes=controller.probeScenes();
        require(scenes.size()==1 && scenes.getFirst().site().equals(site) && entities()==83,"wake");
        scenes.getFirst().verifyPlaced();
    }
    private void sleep() throws Exception {
        var table=controller.probeScenes().getFirst();
        require(table.clockRunning(),"missing furniture clock");
        require(age<180,"missing flight");
        if (table.probeState().flightAge()!=4) return;
        var console=plugin.getServer().getConsoleSender();
        var before=table.probeState();
        controller.execute(console,new String[]{"admin","info",table.tableId()});
        controller.execute(console,new String[]{"admin","repair",table.tableId()});
        require(before.equals(table.probeState()),"repair disturbed live table");
        controller.execute(console,new String[]{"admin","clear",table.tableId()});
        table.verifyRepair();
        controller.execute(console,new String[]{"admin","repair",table.tableId()});
        table.verifyPlaced();
        require(entities()==83 && new TableStore(file).sites().equals(List.of(site)),"clear changed inventory or record");
        furniture.sync(List.of());
        require(!table.clockRunning(),"sleeping clock");
        checkClean();
        world.unloadChunkRequest(site.x()>>4,site.z()>>4);
        enter(Stage.UNLOAD);
    }
    private void unload() throws Exception {
        if (world.isChunkLoaded(site.x()>>4,site.z()>>4)) {
            require(age<600,"chunk still loaded");
            return;
        }
        log("observed unloaded chunk after ticks="+age);
        furniture=controller.probeFurniture(new TableStore(file));
        wake();
        controller.probeScenes().getFirst().startProbe(28);
        preserve=System.getProperty("acmahjong.probeRun")!=null;
        log("PASS restored furniture; stop within 30s to verify live cleanup");
        enter(Stage.STOP);
    }
    static void restore(ACMahjongPlugin plugin,TableFurniture furniture,PreviewController controller) {
        var site=furniture.sleeping().getFirst();
        require(site.owner().equals(UUID.fromString(System.getProperty("acmahjong.probeRun"))),"unexpected owner");
        World world=Objects.requireNonNull(plugin.getServer().getWorld(site.world()));
        var loc=new Location(world,site.x(),site.y(),site.z());
        var chunk=loc.getChunk();
        require(Arrays.stream(chunk.getEntities()).noneMatch(e -> e instanceof Display || e instanceof Interaction),"saved displays");
        try {
            furniture.sync(List.of(loc));
            furniture.sync(List.of(loc));
            var scenes=controller.probeScenes();
            require(scenes.size()==1 && scenes.getFirst().site().equals(site),"restart duplicate");
            scenes.getFirst().verifyPlaced();
            require(Arrays.stream(chunk.getEntities()).filter(e -> e instanceof Display || e instanceof Interaction).count()==83,"restart entities");
            plugin.getLogger().info("P4 restart idle owner="+site.owner()+" entities=83");
        } finally { furniture.sync(List.of()); }
        require(controller.probeScenes().isEmpty() && !chunk.getPluginChunkTickets().contains(plugin),"restart cleanup");
        var file=controller.tablePath();
        try {
            require(new TableStore(file).sites().equals(List.of(site)),"changed fixture");
            Files.delete(file);
            Files.delete(file.getParent());
        } catch (java.io.IOException failure) { throw new IllegalStateException(failure); }
        plugin.getLogger().info("P4 restart PASS");
    }

    void shutdown() { close(preserve); }
    private void close() { close(false); }
    private void close(boolean retainFixture) {
        try {
            controller.close();
            checkClean();
        } finally {
            done.run();
            if (file!=null && !retainFixture) try {
                Files.deleteIfExists(file);
                Files.deleteIfExists(file.getParent());
            } catch (java.io.IOException e) { plugin.getLogger().warning("P4 cleanup: "+e); }
        }
    }
}
