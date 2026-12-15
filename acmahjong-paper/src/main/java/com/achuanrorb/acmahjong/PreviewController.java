package com.achuanrorb.acmahjong;

import java.util.*;
import org.bukkit.entity.Player;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.inventory.*;
import org.bukkit.event.*;
import org.bukkit.event.player.*;

final class PreviewController implements Listener {
    private final List<Preview> active = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final ACMahjongPlugin plugin;
    private TableFurniture furniture;
    private volatile boolean ready;

    // An explicit run UUID isolates a two-process restart check from player data.
    java.nio.file.Path tablePath() {
        var root=plugin.getDataFolder().toPath();
        String run=System.getProperty("acmahjong.probeRun");
        if (Boolean.getBoolean("acmahjong.probe") && run!=null)
            root=root.resolve("probe-"+UUID.fromString(run));
        return root.resolve("tables.txt");
    }

    void loadTables() {
        try {
            var store=new TableStore(tablePath());
            furniture=new TableFurniture(plugin,active,this::models,store,this::updateChunks);
            plugin.getLogger().info("Loaded "+store.sites().size()+" permanent table records; waiting for nearby players.");
        } catch (java.io.IOException e) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE,"Permanent tables disabled; check tables.txt before restarting.",e);
        }
    }

    void resourcesReady() {
        ready=plugin.build(TableFurniture.KIT)!=null;
        if (!ready) plugin.getLogger().warning("Missing acmahjong:table_kit; check CraftEngine resources.");
        syncFurniture();
    }

    private void syncFurniture() {
        if (!ready || furniture==null) return;
        var online=plugin.getServer().getOnlinePlayers();
        if (!plugin.scheduler.folia()) {
            furniture.sync(online.stream().map(Player::getLocation).toList());
            return;
        }
        var observers=new java.util.concurrent.ConcurrentLinkedQueue<org.bukkit.Location>();
        var pending=new java.util.concurrent.atomic.AtomicInteger(1);
        Runnable done=() -> {
            if (pending.decrementAndGet()==0) furniture.syncRegions(List.copyOf(observers));
        };
        for (var player:online) {
            pending.incrementAndGet();
            if (!player.getScheduler().execute(plugin,() -> {
                try { if (player.isOnline()) observers.add(player.getLocation()); }
                finally { done.run(); }
            },done,1L)) done.run();
        }
        done.run();
    }

    private boolean available(Player player) {
        if (ready && furniture!=null) return true;
        player.sendMessage("正式麻将桌暂不可用，请联系管理员检查资源和牌桌存档。");
        return false;
    }
    private final Set<org.bukkit.Chunk> pinned=java.util.concurrent.ConcurrentHashMap.newKeySet();

    // A ticket belongs to the plugin, so neighbouring tables must share it.
    private void updateChunks() {
        Set<org.bukkit.Chunk> required=new HashSet<>();
        var local=active.stream().filter(Preview::local).toList();
        for (var scene:local) scene.collectChunks(required);
        for (var chunk:required) {
            if (pinned.contains(chunk)) continue;
            chunk.addPluginChunkTicket(plugin);
            pinned.add(chunk);
        }
        for (var scene:local) scene.startClock();
        pinned.removeIf(chunk -> {
            if (required.contains(chunk) || plugin.scheduler.folia() && !org.bukkit.Bukkit.isOwnedByCurrentRegion(
                    chunk.getWorld(),chunk.getX(),chunk.getZ())) return false;
            chunk.removePluginChunkTicket(plugin);
            if (Boolean.getBoolean("acmahjong.regionProbe") && chunk.getPluginChunkTickets().contains(plugin))
                throw new IllegalStateException("Ticket still held after release");
            return true;
        });
        if (Boolean.getBoolean("acmahjong.regionProbe")) {
            for (var chunk:required) if (!chunk.getPluginChunkTickets().contains(plugin))
                throw new IllegalStateException("Missing active table ticket");
            plugin.getLogger().info("P8 local tables="+local.size()+" tickets="+required.size()+" total="+pinned.size());
        }
    }

    PreviewController(ACMahjongPlugin plugin) { this.plugin=plugin; }

    private Map<String,ItemStack> models() {
        Map<String,ItemStack> result=new HashMap<>();
        var names=new ArrayList<>(List.of("table","chair","back","die"));
        names.addAll(TileModels.ids());
        for (String name : names) {
            ItemStack item=plugin.build("acmahjong:"+name);
            if (item==null) throw new IllegalStateException("Missing model: "+name);
            result.put(name,item);
        }
        return result;
    }

    private static boolean permitted(org.bukkit.permissions.Permissible sender,String action) {
        return sender.hasPermission("acmahjong.admin."+action);
    }

    private boolean admin(org.bukkit.command.CommandSender sender,String[] args) {
        if (args.length<2) return false;
        String action=args[1].toLowerCase(Locale.ROOT);
        boolean targeted=Set.of("info","repair","clear").contains(action);
        if (!targeted && !Set.of("list","reload").contains(action)) return false;
        if (args.length!=(targeted?3:2)) return false;
        if (!permitted(sender,action)) {
            sender.sendMessage(plugin.settings().text("no-permission"));
            return true;
        }
        switch (action) {
            case "list" -> {
                var sleeping=furniture==null?List.<TableStore.Site>of():furniture.sleeping();
                sender.sendMessage(ChatGuide.hint("ACMahjong · 活动桌 "+active.size()+" · 休眠桌 "+sleeping.size()));
                boolean links=sender instanceof Player && permitted(sender,"info");
                for (var t:active) t.onTable(() -> {
                    if (!active.contains(t)) return;
                    if (links) {
                        sender.sendMessage(ChatGuide.hint(t.description()+" ").append(
                                ChatGuide.button("详情","admin info "+t.tableId(),"查看牌桌状态和实体检查结果")));
                    } else sender.sendMessage(ChatGuide.hint(t.description()));
                });
                for (var s:sleeping) {
                    var world=plugin.getServer().getWorld(s.world());
                    sender.sendMessage("休眠 · "+(world==null?s.world():world.getName())+" "+s.x()+" "+s.y()+" "+s.z());
                }
            }
            case "info", "repair", "clear" -> {
                var found=active.stream().filter(t -> t.tableId().equalsIgnoreCase(args[2])).toList();
                if (found.size()!=1) { sender.sendMessage("未找到唯一活动桌，请用 /acmahjong admin list 核对桌号。"); break; }
                var t=found.getFirst();
                t.onTable(() -> {
                    if (!active.contains(t) || !t.tableId().equalsIgnoreCase(args[2])) {
                        sender.sendMessage("牌桌已变更，请重新查询桌号。");
                        return;
                    }
                    adminTable(sender,action,t);
                });
            }
            case "reload" -> {
                try { plugin.reloadSettings(); }
                catch (Exception e) {
                    plugin.getLogger().warning("ACMahjong 配置重载失败："+e.getMessage());
                    sender.sendMessage("配置重载失败，已保留原配置。请检查控制台日志。");
                    break;
                }
                active.forEach(t -> t.onTable(() -> { if (active.contains(t)) t.applySettings(plugin.settings()); }));
                sender.sendMessage(plugin.settings().text("reload"));
            }
        }
        return true;
    }

    private void adminTable(org.bukkit.command.CommandSender sender,String action,Preview t) {
        if (action.equals("info")) { sender.sendMessage(t.details()); return; }
        if (action.equals("repair")) {
            try {
                String result=t.repair();
                plugin.getLogger().info(sender.getName()+" repair "+t.description()+" · "+result);
                sender.sendMessage(result);
            } catch (RuntimeException e) {
                plugin.getLogger().log(java.util.logging.Level.SEVERE,"Repair failed: "+t.description(),e);
                sender.sendMessage("修复未完成，请检查日志并重新查询牌桌。");
            }
            return;
        }
        plugin.getLogger().info(sender.getName()+" force clear: "+t.description());
        forceClear(t);
        sender.sendMessage(t.site()==null?"已强制清理临时桌。":"本场已强制结束，正式桌椅和归属保留。");
    }

    void forceClear(Preview t) {
        t.notifyClear();
        if (t.site()!=null) t.clearSession();
        else {
            active.remove(t);
            t.clear();
            updateChunks();
        }
    }

    private TableProbe probe;

    TableFurniture probeFurniture(TableStore store) {
        return new TableFurniture(plugin,active,this::models,store,this::updateChunks);
    }

    void addProbe(Preview scene) {
        active.add(scene);
        scene.create();
        updateChunks();
    }

    List<Preview> probeScenes() { return List.copyOf(active); }

    // Replay a real four-page wait without touching an active table or sending player messages.
    private static void verifyWaitHints() {
        var deal=new DealRound(new com.achuanrorb.acmahjong.core.Match(0),7L,Set.of(0,1,2,3),false);
        for (int step=0;step<40;step++) {
            if (deal.waiting()) deal.resolve();
            else deal.play(deal.turn(),deal.automaticSlot(),deal.revision());
        }
        int seat=deal.turn();
        int slot=deal.hand(seat).indexOf("dot3");
        String first="听(1/4) 一万最多3张可接炮、四万最多4张可接炮";
        if (slot<0 || !deal.waitHint(seat,slot,79).equals("打三筒后"+first)
                || !deal.waitHint(seat,slot,118).equals("打三筒后"+first)
                || !deal.waitHint(seat,slot,119).contains("听(2/4) 一筒最多1张仅自摸")
                || !deal.waitHint(seat,-1,120).isEmpty()
                || !deal.waitHint(seat,slot,121).equals("打三筒后"+first)
                || deal.play(seat,slot,deal.revision())==null
                || !deal.waitHint(seat,-1,122).equals(first))
            throw new IllegalStateException("Private wait preview, paging or discard mismatch");
    }

    private void verifyScene(Preview scene) {
        verifyWaitHints();
        try {
            scene.applySettings(plugin.defaults());
            scene.create();
            scene.verify();
            scene.verifySettings();
            var user=new org.bukkit.permissions.PermissibleBase(null);
            try {
                for (String action:List.of("list","reload","clear","info","repair")) if (permitted(user,action))
                    throw new IllegalStateException("Admin permission granted to non-op: "+action);
                for (String permission:List.of("acmahjong.table","acmahjong.autowin")) {
                    if (!user.hasPermission(permission)) throw new IllegalStateException("Missing default: "+permission);
                    user.addAttachment(plugin,permission,false);
                    if (user.hasPermission(permission)) throw new IllegalStateException("Cannot deny: "+permission);
                }
                user.addAttachment(plugin,"acmahjong.admin.list",true);
                if (!permitted(user,"list") || permitted(user,"reload") || permitted(user,"clear") || permitted(user,"info") || permitted(user,"repair"))
                    throw new IllegalStateException("Admin permissions not isolated");
            } finally { user.clearPermissions(); }
            var isolated=new PreviewController(plugin);
            isolated.active.add(scene);
            isolated.forceClear(scene);
            if (!isolated.active.isEmpty()) throw new IllegalStateException("Temporary table not removed");
        } finally { scene.clear(); }
        scene.verifyTargetsRemoved();
        try { TableFurniture.verify(plugin,this::models); }
        catch (java.io.IOException e) { throw new IllegalStateException("Furniture storage test",e); }
    }

    private void verifyAtSpawn(org.bukkit.command.CommandSender sender,org.bukkit.Location spawn) {
        var scene=new Preview(plugin,null,spawn,models());
        // Empty worlds may have no loaded spawn chunks. Release only tickets acquired here.
        Set<org.bukkit.Chunk> required=new HashSet<>();
        var acquired=new ArrayList<org.bukkit.Chunk>();
        scene.collectChunks(required);
        try {
            for (var chunk:required) if (chunk.addPluginChunkTicket(plugin)) acquired.add(chunk);
            verifyScene(scene);
        } finally {
            for (var chunk:acquired) chunk.removePluginChunkTicket(plugin);
        }
        sender.sendMessage("ACMahjong verified: Sichuan exchange/suit/battle/flow/settlement/next, private table buttons/countdown/chow/cleanup, Guangzhou lobby/deal/bots/settlement, wait preview/counts/paging/cancel/discard, settings/reload/timers/no-animation/admin permissions, kit/place/rotate/restore/repair/owner/pickup, dice/deal/flowers/gold/interrupt, public board/seat labels/countdown, table/four chairs/lobby/cleanup, menu/autoplay, river/reveal/claim, dissolve/cleanup, offline takeover/empty table, discard/response timeout, autoplay/resume, 8-round settlement/reveal/next, private zoom/response/chow/short hand, deal/flowers/gold/river/reset, 42 gallery faces, 73 public displays, 68 private faces hidden by default, solo/duo empty seats retain 16 backs, 96 animated discards, interrupt/reset, cleared");
    }

    boolean execute(org.bukkit.command.CommandSender sender,String[] args) {
        if (sender instanceof ConsoleCommandSender && args[0].equals("regions")
                && Boolean.getBoolean("acmahjong.regionProbe") && ready && active.isEmpty()
                && furniture!=null && furniture.sleeping().isEmpty() && plugin.getServer().getOnlinePlayers().isEmpty()) {
            RegionProbe.start(plugin,this::models);
            return true;
        }
        if (sender instanceof ConsoleCommandSender && args[0].equals("probe") && Boolean.getBoolean("acmahjong.probe")) {
            if (args.length==2 && args[1].equals("restore") && System.getProperty("acmahjong.probeRun")!=null
                    && ready && probe==null && active.isEmpty() && furniture!=null && furniture.sleeping().size()==1
                    && plugin.getServer().getOnlinePlayers().isEmpty()) {
                TableProbe.restore(plugin,furniture,this);
                return true;
            }
            if (probe!=null || !ready || !active.isEmpty() || furniture==null || !furniture.sleeping().isEmpty()
                    || !plugin.getServer().getOnlinePlayers().isEmpty()) {
                sender.sendMessage("Probe requires an empty, ready server");
                return true;
            }
            probe=new TableProbe(plugin,this::models,() -> probe=null);
            return true;
        }
        if (args[0].equalsIgnoreCase("admin")) return admin(sender,args);
        if (sender instanceof ConsoleCommandSender && args.length==1 && args[0].equalsIgnoreCase("test")) {
            var spawn=plugin.getServer().getWorlds().getFirst().getSpawnLocation();
            plugin.scheduler.region(spawn,() -> verifyAtSpawn(sender,spawn));
            return true;
        }
        if (!(sender instanceof Player player)) return false;
        Preview own=active.stream().filter(t -> t.hosts(player)).findFirst().orElse(null);
        Preview current=seated(player);
        Preview saved=reservation(player);
        Preview participant=current!=null ? current : saved;
        String command=args[0].toLowerCase(Locale.ROOT);
        if (saved!=null && command.equals("table")) {
            player.sendMessage(ChatGuide.hint("已有保留座位  ").append(ChatGuide.rejoin()));
            return true;
        }
        if (participant!=null && !participant.local() || own!=null && !own.local()) {
            boolean vote=command.equals("vote") && args.length==3 && Set.of("yes","no").contains(args[2]);
            if (saved!=null && (command.equals("leave") || vote || command.equals("dissolve") && args.length==1)) {
                String session=saved.tableId();
                saved.onTable(() -> {
                    if (!active.contains(saved) || !saved.tableId().equals(session) || !saved.reserved(player)
                            || plugin.getServer().getPlayer(player.getUniqueId())!=player) return;
                    if (vote) saved.castVote(player,args[1],args[2].equals("yes"));
                    else if (command.equals("dissolve")) saved.requestVote(player);
                    else saved.abandon(player);
                });
            } else player.sendMessage("请回到原牌桌附近再操作，或用 /acmahjong leave 放弃保留座位。");
            return true;
        }
        switch (command) {
            case "kit" -> {
                if (args.length!=1) return false;
                if (!player.hasPermission("acmahjong.kit")) player.sendMessage("没有领取麻将桌套件的权限。");
                else if (available(player)) {
                    var kit=plugin.build(TableFurniture.KIT);
                    if (kit==null || !player.getInventory().addItem(kit).isEmpty()) player.sendMessage("请检查背包空间和套件资源。");
                    else player.sendMessage(ChatGuide.hint("已领取桌椅，主手右键 7×7 平地中心。\n上方需留空 3 格。"));
                }
            }
            case "pickup" -> {
                if (args.length!=1) return false;
                if (available(player)) furniture.pickup(player);
            }
            case "menu" -> {
                Preview table=participant!=null ? participant : active.reversed().stream()
                        .filter(t -> t.local() && t.canReview(player)).findFirst().orElse(null);
                if (table==null) player.sendMessage(ChatGuide.warning("空手右键空椅入座，再右键桌面打开菜单。"));
                else table.menu(player,args);
            }
            case "river" -> {
                if (args.length>2 || args.length==2 && !args[1].matches("[1-4]")) {
                    player.sendMessage("用 /acmahjong river 查看四家，末尾加 1～4 查看单家。");
                    return true;
                }
                Preview table=participant;
                if (table==null) {
                    var nearby=active.stream().filter(t -> t.local() && t.near(player.getLocation())).toList();
                    if (nearby.size()!=1) {
                        player.sendMessage("请靠近一张牌桌，确保 8 格内只有一桌。");
                        return true;
                    }
                    table=nearby.getFirst();
                }
                table.showRiver(player,args.length==1?-1:Integer.parseInt(args[1])-1);
            }
            case "dissolve" -> {
                if (args.length!=1) return false;
                if (participant==null) player.sendMessage("只有本场保留座位的真人可发起解散。");
                else participant.requestVote(player);
            }
            case "vote" -> {
                if (participant==null || args.length!=3 || !(args[2].equals("yes") || args[2].equals("no")))
                    player.sendMessage("请使用本场最新投票按钮。");
                else participant.castVote(player,args[1],args[2].equals("yes"));
            }
            case "rejoin" -> {
                if (saved==null) player.sendMessage(current!=null?"你已在座位上。":"当前没有保留的座位。");
                else saved.rejoin(player);
            }
            case "resume" -> {
                if (current==null || !current.resume(player)) player.sendMessage("当前没有可解除的托管。");
            }
            case "next" -> {
                if (own==null || current!=own) player.sendMessage("只有已入座的桌主可以开始下一局。");
                else if (own.voting()) player.sendMessage("请等待解散投票结束再开下一局。");
                else if (args.length>2 || !own.next(args.length==2?args[1]:null))
                    player.sendMessage("无法继续：请在本局结束后使用最新的下一局按钮。");
            }
            case "score", "history" -> {
                Preview review=participant;
                if (review==null) review=active.reversed().stream().filter(t -> t.local() && t.canReview(player)).findFirst().orElse(null);
                if (review==null) player.sendMessage("当前没有可查看的战绩。");
                else if (command.equals("history")) review.history(player);
                else review.score(player);
            }
            case "choose" -> {
                if (args.length!=3 || !args[2].matches("[0-9]") || current==null
                        || !current.choose(player,args[1],Integer.parseInt(args[2])))
                    player.sendMessage("该操作已失效，请使用最新的操作提示。");
            }
            case "mode" -> {
                if (args.length!=3 || own==null || current!=own) player.sendMessage("请桌主在候场菜单选择玩法。");
                else own.selectMode(player,args[1],args[2]);
            }
            case "deal" -> {
                if (current==null) player.sendMessage(ChatGuide.warning("请先空手右键空椅入座。"));
                else if (current!=own) player.sendMessage(ChatGuide.warning("由桌主开局，请等待桌主操作。"));
                else if (args.length==2) own.quickDeal(player,args[1]);
                else if (args.length==1) own.deal(player);
                else return false;
            }
            case "dev" -> {
                if (!plugin.developer(player)) {
                    player.sendMessage(ChatGuide.warning(plugin.settings().text("no-permission")));
                    return true;
                }
                if (args.length==2 && args[1].equalsIgnoreCase("token")) plugin.giveToken(player);
                else if (args.length==2 && args[1].equalsIgnoreCase("start")) {
                    if (own==null) player.sendMessage("只有桌主能开始练习。");
                    else own.start(player);
                } else if (args.length==3 && args[1].equalsIgnoreCase("faces") && args[2].matches("[1-3]")) {
                    if (current==null) player.sendMessage("请先建桌或入座。");
                    else current.gallery(player,Integer.parseInt(args[2]));
                } else return false;
            }
            case "reset" -> {
                if (args.length!=1) return false;
                if (own==null) player.sendMessage("只有桌主能重置牌桌。");
                else if (own.needsVote()) player.sendMessage("多人对局请先 /acmahjong dissolve 投票解散。");
                else own.reset();
            }
            case "play" -> {
                if (current==null || !current.play(player)) player.sendMessage(ChatGuide.warning("请入座并等待桌主开局。"));
            }
            case "clear" -> {
                if (own==null) player.sendMessage("只有桌主能收桌。请用 /acmahjong watch 离座。");
                else if (own.needsVote()) player.sendMessage("多人对局请先 /acmahjong dissolve 投票解散。");
                else if (own.site()!=null) {
                    own.clearSession();
                    player.sendMessage(ChatGuide.hint("本场已结束，正式桌椅已保留。  ").append(ChatGuide.button("回收空桌","pickup","仅放置者可回收")));
                } else {
                    active.remove(own);
                    own.clear();
                    updateChunks();
                    player.sendMessage(ChatGuide.hint("临时桌已收起。"));
                }
            }
            case "watch" -> {
                if (current!=null) current.watch(player);
                else if (saved!=null) saved.watch(player);
                else player.sendMessage("当前没有入座。");
            }
            case "leave" -> {
                if (current!=null) current.leave(player);
                else if (saved!=null) saved.abandon(player);
                else player.sendMessage("当前没有可放弃的座位。");
            }
            case "table" -> {
                if (!player.hasPermission("acmahjong.table")) {
                    player.sendMessage(ChatGuide.warning(plugin.settings().text("no-permission")));
                    return true;
                }
                if (own!=null || current!=null || player.isInsideVehicle()) {
                    player.sendMessage("请先离座、离开载具或收起自己的样桌。");
                    return true;
                }
                int side=Math.floorMod(Math.round(player.getYaw()/90f)+2,4);
                var centre=Preview.centreFor(player,side);
                if ((furniture!=null && furniture.near(centre)) || active.stream().anyMatch(t -> t.near(centre))) {
                    player.sendMessage("附近已有样桌，请用 /acmahjong seat 1~4 入座或走远些再建桌。");
                    return true;
                }
                var scene=new Preview(plugin,player.getUniqueId(),centre,models());
                try {
                    scene.create();
                    scene.seat(player,side);
                    if (scene.seated(player)) {
                        active.add(scene);
                        updateChunks();
                        String note=plugin.settings().text("table-created");
                        if (!note.equals("按 T 点击正式开局，或输入 /acmahjong deal。"))
                            player.sendMessage(ChatGuide.hint(note));
                    }
                } finally {
                    if (!active.contains(scene)) scene.clear();
                }
            }
            case "seat" -> {
                if (args.length!=2 || !args[1].matches("[1-4]")) return false;
                if (saved!=null) {
                    player.sendMessage("对局中不能换座，将返回你的原座位。");
                    saved.rejoin(player);
                    return true;
                }
                Preview table=current!=null ? current : own;
                if (table==null) {
                    var nearby=active.stream().filter(t -> t.local() && t.near(player.getLocation())).toList();
                    if (nearby.size()!=1) {
                        player.sendMessage("请靠近一张样桌，确保 8 格内只存在一桌。");
                        return true;
                    }
                    table=nearby.getFirst();
                }
                table.seat(player,Integer.parseInt(args[1])-1);
            }
            default -> { return false; }
        }
        return true;
    }

    private Preview reservation(Player player) {
        return active.stream().filter(t -> t.reserved(player)).findFirst().orElse(null);
    }

    private void restore(Player player) {
        plugin.scheduler.player(player,1L,() -> {
            if (!player.isOnline() || seated(player)!=null) return;
            var saved=reservation(player);
            if (saved!=null) {
                String session=saved.tableId();
                saved.rejoin(player);
                saved.onTable(() -> {
                    if (active.contains(saved) && session.equals(saved.tableId()) && player.isOnline()
                            && (saved.reserved(player) || saved.seated(player))) saved.offerVote(player);
                });
            }
        });
    }

    @EventHandler public void join(PlayerJoinEvent event) { restore(event.getPlayer()); }
    @EventHandler public void respawn(PlayerRespawnEvent event) { restore(event.getPlayer()); }

    void help(org.bukkit.command.CommandSender sender) {
        Preview current=sender instanceof Player p?seated(p):null;
        boolean reserved=sender instanceof Player p && reservation(p)!=null;
        ChatGuide.help(sender,plugin.developer(sender),current!=null,reserved,current!=null && current.inMatch());
    }

    private Preview seated(Player player) {
        return active.stream().filter(t -> t.seated(player)).findFirst().orElse(null);
    }

    private Preview furniture(org.bukkit.entity.Entity target) {
        if (!(target instanceof org.bukkit.entity.Interaction)) return null;
        for (var scene:active) if (scene.local() && scene.targetIndex(target)>=0) return scene;
        return null;
    }

    @EventHandler(ignoreCancelled=true)
    public void onFurniture(PlayerInteractEntityEvent event) { interactFurniture(event); }

    @EventHandler(ignoreCancelled=true)
    public void onFurnitureAt(PlayerInteractAtEntityEvent event) { interactFurniture(event); }

    private final Map<UUID,Integer> recentClicks=new java.util.concurrent.ConcurrentHashMap<>();
    private volatile int clock;

    private void interactFurniture(PlayerInteractEntityEvent event) {
        var scene=furniture(event.getRightClicked());
        if (scene==null) return;
        event.setCancelled(true);
        var player=event.getPlayer();
        if (event.getHand()!=EquipmentSlot.HAND || !player.getInventory().getItemInMainHand().getType().isAir()
                || !scene.near(player.getLocation())) return;
        // One gesture may produce both at-entity and ordinary interaction events.
        UUID id=player.getUniqueId();
        if (recentClicks.putIfAbsent(id,clock)!=null) return;
        for (var other:active) if (other!=scene && (other.seated(player) || other.reserved(player) || other.hosts(player))) {
            player.sendMessage("你已有其他牌桌或保留座位，请先处理原牌桌。");
            return;
        }
        scene.useFurniture(player,scene.targetIndex(event.getRightClicked()));
    }

    // A ray through a private tile can hit the public tabletop behind it.
    // Paper marks non-damaging Interaction hits cancelled before dispatch.
    @EventHandler
    public void onFurnitureAttack(io.papermc.paper.event.player.PrePlayerAttackEntityEvent event) {
        var scene=furniture(event.getAttacked());
        if (scene==null) return;
        event.setCancelled(true);
        var player=event.getPlayer();
        if (scene.seated(player) && player.getInventory().getItemInMainHand().getType().isAir()) scene.click(player);
    }

    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void onPlace(PlayerInteractEvent event) {
        if (event.getHand()!=EquipmentSlot.HAND || event.getAction()!=org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK
                || event.useItemInHand()==Event.Result.DENY || !TableFurniture.isKit(event.getItem())) return;
        event.setCancelled(true);
        if (available(event.getPlayer())) furniture.place(event);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand()!=EquipmentSlot.HAND || !event.getAction().isLeftClick()) return;
        Player player=event.getPlayer();
        var scene=seated(player);
        if (scene!=null && player.getInventory().getItemInMainHand().getType().isAir() && scene.click(player)) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled=true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        var player=event.getPlayer();
        var scene=seated(player);
        if (scene!=null && player.getInventory().getItemInMainHand().getType().isAir() && scene.play(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void onTeleport(PlayerTeleportEvent event) {
        // Paper also teleports riders internally when attaching or ejecting them.
        if (event.getCause()==PlayerTeleportEvent.TeleportCause.DISMOUNT
                || event.getCause()==PlayerTeleportEvent.TeleportCause.UNKNOWN) return;
        var player=event.getPlayer();
        var scene=seated(player);
        if (scene!=null && scene.local()) scene.teleporting(player);
    }

    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void onDismount(org.bukkit.event.entity.EntityDismountEvent event) {
        if (event.getEntity() instanceof Player player) {
            var scene=seated(player);
            if (scene!=null) scene.dismounted(player,event.getDismounted());
        }
    }

    private void disconnect(Player player) {
        for (var scene:active) {
            if (!scene.seated(player) && !scene.hosts(player) && !scene.reserved(player)) continue;
            String session=scene.tableId();
            scene.onTable(() -> {
                if (!active.contains(scene) || !session.equals(scene.tableId())) return;
                if (scene.disconnect(player) && active.remove(scene)) {
                    scene.clear();
                    updateChunks();
                }
            });
        }
    }

    void maintain() {
        clock++;
        if (!recentClicks.isEmpty()) recentClicks.values().removeIf(t -> clock-t>=5);
        if (probe!=null) probe.step();
    }

    void expire() {
        for (var scene:active) scene.onTable(() -> {
            if (!active.contains(scene)) return;
            scene.recoverSeats();
            if (!scene.expired()) return;
            if (scene.site()!=null) scene.clearSession();
            else if (active.remove(scene)) {
                scene.clear();
                updateChunks();
            }
        });
        syncFurniture();
    }

    @EventHandler(priority=EventPriority.MONITOR,ignoreCancelled=true)
    public void unload(org.bukkit.event.world.WorldUnloadEvent event) {
        if (active.removeIf(t -> {
            if (!t.inWorld(event.getWorld())) return false;
            t.clear();
            return true;
        })) updateChunks();
    }

    @EventHandler public void quit(PlayerQuitEvent event) { disconnect(event.getPlayer()); }
    @EventHandler public void worldChange(PlayerChangedWorldEvent event) { disconnect(event.getPlayer()); restore(event.getPlayer()); }
    @EventHandler public void death(org.bukkit.event.entity.PlayerDeathEvent event) { disconnect(event.getEntity()); }
    void close() {
        if (probe!=null) probe.shutdown();
        // Folia stops region ticking before plugin disable. Entity removal here has no
        // owning world data. Nonpersistent views and tickets die with the world.
        if (plugin.scheduler.folia() && plugin.getServer().isStopping()) {
            active.forEach(Preview::stopClock);
            active.clear();
            pinned.clear();
            plugin.getLogger().info("Folia shutdown: table clocks stopped; world owns transient views and tickets.");
            return;
        }
        active.forEach(Preview::clear);
        active.clear();
        updateChunks();
    }
}
