package com.achuanrorb.acmahjong;

import org.bukkit.Location;
import com.achuanrorb.acmahjong.core.MahjongRules;
import com.achuanrorb.acmahjong.core.Meld;
import com.achuanrorb.acmahjong.core.SichuanOpening;
import com.achuanrorb.acmahjong.core.SichuanRules;
import com.achuanrorb.acmahjong.core.SichuanMode;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Interaction;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.joml.Matrix4f;
import java.util.*;

/** Shared backs never receive a face. Each occupant gets a separate, private row. */
final class Preview {

    private static final double SEAT = 2.95;
    private final ACMahjongPlugin plugin;
    private final Location centre;
    private final Map<String,ItemStack> items;
    private final List<Interaction> targets=new ArrayList<>();
    private MahjongRules selectedRules=MahjongRules.standard();
    private String lobbyId=UUID.randomUUID().toString();
    private final List<ItemDisplay> furniture = new ArrayList<>();
    private final ItemDisplay[][] backs = new ItemDisplay[4][HandLayout.COUNT];
    private final Map<UUID,Hand> hands = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Set<UUID> autoWin=new HashSet<>();
    private volatile UUID host;
    private final Map<UUID,Integer> reserved=Collections.synchronizedMap(new HashMap<>());
    private final Map<UUID,Object> retries=new HashMap<>();
    private final String[] participants=new String[4];
    private volatile Set<UUID> viewers=Set.of();
    private int emptyTicks;
    private String menuId;
    private int manualDeadline;
    private String manualEvent;
    private DissolveVote vote;
    private static final int REJOIN_WAIT=10*60*20;
    boolean reserved(Player player) { return reserved.containsKey(player.getUniqueId()); }

    private int ticks;
    private io.papermc.paper.threadedregions.scheduler.ScheduledTask clock;

    void startClock() {
        if (clock==null) clock=plugin.scheduler.table(centre,this::tick);
    }

    int elapsedTicks() { return ticks; }
    boolean clockRunning() { return clock!=null && !clock.isCancelled(); }
    private Flight flight;
    private OpeningSequence opening;
    private final List<ItemDisplay> dice=new ArrayList<>();
    private final List<List<Meld.Kind>> displayedMelds=new ArrayList<>();
    private String call="";
    private int callSeat=-1, callUntil;
    private final List<ItemDisplay> reveal=new ArrayList<>();
    private int revealAge;
    private String lastMove="";
    private static final Display.Brightness FOCUS=new Display.Brightness(15,15);

    private volatile TableRound round;
    private GameSettings settings,pending;
    private volatile String tableId=UUID.randomUUID().toString().substring(0,8);

    String tableId() { return tableId; }
    String description() {
        String state=round==null?"候场":opening!=null || round instanceof SichuanTable?"开局中":settled?"已结算":round instanceof DealRound?"对局中":"练习中";
        return tableId+" · "+(site==null?"临时":"正式")+" · "+centre.getWorld().getName()+" "
                +centre.getBlockX()+" "+centre.getBlockY()+" "+centre.getBlockZ()+" · "+state+" · 在座 "+hands.size()+"/4";
    }

    void applySettings(GameSettings value) {
        pending=value;
        if (round==null) {
            settings=value;
            lobbyId=UUID.randomUUID().toString();
            updateBoard();
        }
    }

    void notifyClear() {
        announce(settings.text("force-clear"));
        for (var id:reserved.keySet()) {
            var player=plugin.getServer().getPlayer(id);
            if (player!=null) player.sendMessage(settings.text("force-clear"));
        }
    }
    private int automaticDelay, responseTicks, discardTicks, zoomTicks;
    private volatile boolean settled;
    private final List<ItemDisplay> groups=new ArrayList<>();
    private final List<ItemDisplay> zooms=new ArrayList<>();
    private final List<ItemDisplay> markers=new ArrayList<>();
    private final int[] flowerCounts=new int[4];
    private final List<ItemDisplay> river=new ArrayList<>();

    private final TableStore.Site site;
    private final int rotation;

    Preview(ACMahjongPlugin plugin, UUID host, Location centre, Map<String,ItemStack> items) {
        this(plugin,host,centre,items,null);
    }

    Preview(ACMahjongPlugin plugin, UUID host, Location centre, Map<String,ItemStack> items,TableStore.Site site) {
        this.site=site;
        rotation=site==null ? 0 : site.facing();
        this.plugin=plugin;
        settings=pending=plugin.settings();
        this.host=host;
        this.centre=centre;
        this.items=items;
    }

    TableStore.Site site() { return site; }
    boolean inWorld(org.bukkit.World world) { return centre.getWorld()==world; }
    boolean idle() {
        return hands.isEmpty() && reserved.isEmpty() && (round==null || settled && round instanceof DealRound d && d.finished());
    }
    boolean within(Location loc,double range) {
        return loc.getWorld()==centre.getWorld() && loc.distanceSquared(centre)<=range*range;
    }
    private int physical(int side) { return (side+rotation)%4; }

    boolean hosts(Player player) {
        return hosts(player.getUniqueId());
    }

    private boolean hosts(UUID id) {
        if (site!=null && idle()) return false;
        return id.equals(host) && (!(round instanceof DealRound) || hands.containsKey(id) || reserved.containsKey(id) || viewers.contains(id));
    }
    boolean canReview(Player player) { return viewers.contains(player.getUniqueId()); }

    private void endParticipation() {
        autoWin.clear();
        viewers=Set.copyOf(participants());
        retries.clear();
        reserved.clear();
    }

    boolean local() { return plugin.scheduler.owns(centre); }
    void onTable(Runnable action) {
        if (local()) action.run();
        else plugin.scheduler.region(centre,action);
    }

    boolean seated(Player player) { return hands.containsKey(player.getUniqueId()); }
    void collectChunks(Set<org.bukkit.Chunk> chunks) {
        for (int x:new int[]{-4,4}) for (int z:new int[]{-4,4})
            chunks.add(centre.clone().add(x,0,z).getChunk());
    }

    void abandon(Player player) {
        retries.remove(player.getUniqueId());
        if (reserved.remove(player.getUniqueId())!=null) {
            autoWin.remove(player.getUniqueId());
            cancelVote("有人退出本场，解散投票已取消。");
            if (player.getUniqueId().equals(host) && !hands.isEmpty()) transferHost();
            player.sendMessage("已放弃原座位，机器人将代打至本场结束。");
        }
    }

    boolean near(Location loc) {
        return within(loc,8);
    }

    static Location centreFor(Player player,int side) {
        var delta=HandLayout.rotate(0,SEAT,side);
        return player.getLocation().subtract(delta.x(),0,delta.z());
    }

    private Location at(double x,double y,double z,int side) {
        var point=HandLayout.rotate(x,z,physical(side));
        Location loc=centre.clone().add(point.x(),y,point.z());
        loc.setYaw(HandLayout.displayYaw(physical(side)));
        loc.setPitch(0);
        return loc;
    }

    private Location tileAt(int side,int index,boolean lift) {
        return at(HandLayout.offset(index),HandLayout.HEIGHT+(lift?HandLayout.LIFT:0),HandLayout.ROW,side);
    }

    // Same anchor as a dealt tile. Opposite rotation to flatMarker (face up).
    // The tabletop is at 1.0025; a .24-scale tile has a half thickness of .06.
    private static Matrix4f rowPose(boolean down) {
        return down ? new Matrix4f().translation(0,(float)(1.063-HandLayout.HEIGHT),0)
                .rotateX(-(float)Math.PI/2).scale(.24f) : new Matrix4f().scaling(.25f);
    }

    private boolean backsDown;
    private void positionBacks(boolean down) {
        if (backsDown==down) return;
        for (var row:backs) for (var back:row) back.setTransformationMatrix(rowPose(down));
        backsDown=down;
    }

    private void showPrivate(Player viewer,Display display) {
        if (Boolean.getBoolean("acmahjong.privacyProbe")) {
            if (display.isVisibleByDefault()) throw new IllegalStateException("Public private display");
            plugin.getLogger().info("P8 private "+viewer.getName()+" "+display.getEntityId()+" "+display.getType());
        }
        viewer.showEntity(plugin,display);
    }

    private ItemDisplay display(String name,Location loc,float scale,boolean privateFace) {
        return loc.getWorld().spawn(loc,ItemDisplay.class,e -> {
            e.setVisibleByDefault(!privateFace);
            e.setPersistent(false);
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setTransformationMatrix(new Matrix4f().scaling(scale));
            e.setItemStack(items.get(name));
            e.setTeleportDuration(settings.animations()?2:0);
        });
    }

    private static <T extends Entity> T ensure(List<T> slots,int index,java.util.function.Supplier<T> spawn) {
        if (index==slots.size()) slots.add(spawn.get());
        else if (!slots.get(index).isValid()) slots.set(index,spawn.get());
        return slots.get(index);
    }

    // Creation and repair use the same layout. Keep every surviving entity and its identity.
    void create() {
        for (int i=0;i<5;i++) {
            int slot=i;
            ensure(labels,i,() -> {
                lastLabels[slot]=null;
                return slot==0 ? label(at(0,2.08,0,0),.42f) : label(at(0,2.45,SEAT,slot-1),.38f);
            });
        }
        updateBoard();
        Location top=at(0,.5,0,0);
        top.setYaw(rotation*90f);
        ensure(furniture,0,() -> display("table",top,4,false));
        ensure(targets,0,() -> target(at(0,.75,0,0),4f,.25f));
        int index=1;
        for (int s=0;s<4;s++) {
            int side=s;
            ensure(furniture,index++,() -> display("chair",at(0,.5,SEAT,side),1,false));
            ensure(targets,s+1,() -> target(at(0,0,SEAT,side),.84f,.94f));
            for (int i=0;i<HandLayout.COUNT;i++) {
                int slot=i;
                backs[s][i]=ensure(furniture,index++,() -> {
                    var back=display("back",tileAt(side,slot,false),.25f,false);
                    back.setTransformationMatrix(rowPose(round==null));
                    return back;
                });
            }
        }
        backsDown=round==null;
    }

    private static long valid(List<? extends Entity> entities) {
        return entities.stream().filter(Entity::isValid).count();
    }

    private boolean canRepair() { return round==null && hands.isEmpty() && reserved.isEmpty(); }

    String details() {
        var deal=round instanceof DealRound d ? d : null;
        var seats=new StringJoiner("  ");
        for (int i=0;i<4;i++) seats.add((i+1)+"号 "+seatName(i,deal));
        return description()+" · 保座 "+reserved.size()+(deal==null?"":" · 第 "+deal.number()+"/"+settings.rounds()+" 局")
                +"\n"+seats+"\n桌椅和牌背 "+valid(furniture)+"/73 · 交互 "+valid(targets)+"/5 · 标签 "+valid(labels)+"/5"
                +" · 异常座位 "+hands.values().stream().filter(Hand::lostSeat).count();
    }

    private long missing() { return 83-valid(furniture)-valid(targets)-valid(labels); }

    String repair() {
        if (!canRepair()) return "仅可修复无人、无保座的候场桌，请先正常结束整场并重置。";
        long count=missing();
        if (count==0) return "基础实体完整，无需修复。";
        create();
        return missing()==0 ? "已补齐 "+count+" 个基础实体。" : "仍有实体缺失，请检查服务端实体限制。";
    }

    void recoverSeats() {
        for (var hand:List.copyOf(hands.values())) {
            if (hand.lostSeat()) checkSeat(hand);
        }
    }

    // Slot zero is the table; slots 1..4 follow the same rotation as the chairs.
    private final List<TextDisplay> labels=new ArrayList<>();
    private final Component[] lastLabels=new Component[5];
    private String warnedEvent;
    private int warnedSecond;

    private TextDisplay label(Location loc,float scale) {
        return loc.getWorld().spawn(loc,TextDisplay.class,e -> {
            e.setPersistent(false);
            e.setBillboard(Display.Billboard.CENTER);
            e.setTransformationMatrix(new Matrix4f().scaling(scale));
            e.setLineWidth(240);
            e.setShadowed(true);
            e.setBrightness(FOCUS);
            e.setViewRange(.25f);
        });
    }

    private void showLabel(int slot,Component text) {
        if (!text.equals(lastLabels[slot])) {
            labels.get(slot).text(text);
            lastLabels[slot]=text;
        }
    }

    private boolean urgent() {
        return flight==null && round instanceof DealRound d && d.turn()>=0 && discardTicks>0 && discardTicks<=100;
    }

    private boolean warnDiscard() {
        if (!urgent()) return false;
        DealRound d=(DealRound)round;
        int seconds=(discardTicks+19)/20;
        if (d.token().equals(warnedEvent) && seconds==warnedSecond) return false;
        warnedEvent=d.token();
        warnedSecond=seconds;
        for (Hand h:hands.values()) if (settings.sounds() && h.side==d.turn() && h.player!=null)
            h.player.playSound(h.player.getLocation(),"block.note_block.pling",.48f,seconds==1?2f:1.5f);
        return true;
    }

    private String seatName(int side,DealRound deal) {
        for (Hand h:hands.values()) if (h.side==side) {
            String name=h.player==null ? "测试玩家" : h.player.getName();
            return deal!=null && !deal.finished() && deal.managed(side) ? name+" · 托管" : name;
        }
        if (deal==null) return "空座";
        String name=participants[side];
        if (name==null) return "机器人";
        if (deal.finished()) return name;
        for (var entry:reserved.entrySet()) if (entry.getValue()==side)
            return name+(plugin.getServer().getPlayer(entry.getKey())==null ? " · 离线" : " · 暂离");
        return name+" · 机器人代打";
    }

    private void updateBoard() {
        // Core has already advanced during flight. Never publish the next turn or scores early.
        if (opening!=null || flight!=null || labels.isEmpty()) return;
        DealRound d=round instanceof DealRound deal ? deal : null;
        int turn=round==null ? -1 : round.turn();
        String heading,phase;
        if (round instanceof SichuanTable sc) {
            heading=sc.opening.mode()==SichuanRules.BLOOD_BATTLE?"四川 · 血战到底":"四川 · 血流成河";
            phase=sc.stage();
        } else if (d==null) {
            heading=selectedRules.title()+" · "+hands.size()+"/4 人 · "+settings.rounds()+" 局";
            phase=round!=null ? "练习 · "+(turn+1)+"号出牌" : settings.text(hands.size()==4 ? "full" : "lobby");
        } else {
            heading=d.dissolved()?d.rules().title():d.boardInfo();
            if (d.dissolved()) phase="本场已解散";
            else if (d.finished()) phase="整场结束";
            else if (d.ended()) phase="局间结算";
            else if (d.waiting()) phase="等待响应 · "+((responseTicks+19)/20)+" 秒";
            else phase=(turn+1)+"号出牌 · "+(discardTicks>0 ? ((discardTicks+19)/20)+" 秒" : "自动出牌");
        }
        showLabel(0,Component.text(heading+"\n",NamedTextColor.GOLD)
                .append(Component.text(phase,urgent()?NamedTextColor.RED:NamedTextColor.AQUA)));
        var totals=d==null ? List.of(0,0,0,0) : d.totals();
        for (int s=0;s<4;s++) {
            String info=(s+1)+"号 · "+seatName(s,d);
            if (d!=null) info+="\n"+totals.get(s)+" 分"+(!d.dissolved() && d.dealer()==s?" · 庄":"");
            if (d!=null && !d.dissolved() && !d.missing(s).isEmpty()) info+=" · "+d.missing(s)+(d.retired(s)?" · 已胡":d.locked(s)?" · 胡×"+d.winCount(s):"");
            if (turn==s) info+=" · 出牌";
            if (callSeat==s && ticks<callUntil) info+=" · 【"+call+"】";
            showLabel(s+1,Component.text(info,turn==s ? (urgent()?NamedTextColor.RED:NamedTextColor.YELLOW) : NamedTextColor.WHITE));
        }
    }

    private Interaction target(Location location,float width,float height) {
        return location.getWorld().spawn(location,Interaction.class,e -> {
            e.setPersistent(false);
            e.setInteractionWidth(width);
            e.setInteractionHeight(height);
            e.setResponsive(true);
        });
    }

    // 0 is the tabletop. 1..4 correspond to the numbered chairs.
    int targetIndex(Entity entity) { return targets.indexOf(entity); }

    private boolean canBegin(UUID id,String token) {
        return round==null && lobbyId.equals(token) && hosts(id) && hands.containsKey(id);
    }

    private boolean adjustRounds(UUID id,String token,int delta) {
        if (!canBegin(id,token) || (delta!=1 && delta!=-1)) return false;
        int count=settings.rounds()+delta;
        if (count<1 || count>32) return false;
        settings=settings.withRounds(count);
        lobbyId=UUID.randomUUID().toString();
        return true;
    }

    private boolean selectMode(UUID id,String token,String mode) {
        if (!canBegin(id,token)) return false;
        var next=MahjongRules.find(mode).orElse(null);
        if (next==null || next==selectedRules || next.handSize()+1>HandLayout.COUNT) return false;
        selectedRules=next;
        lobbyId=UUID.randomUUID().toString();
        updateBoard();
        return true;
    }

    void selectMode(Player player,String token,String mode) {
        UUID id=player.getUniqueId();
        var hand=hands.get(id);
        if (hand==null || player.getVehicle()!=hand.mount || !selectMode(id,token,mode)) {
            player.sendMessage(ChatGuide.warning("玩法已变化，请重新右键桌面。"));
            return;
        }
        announce("桌主已选择"+selectedRules.title()+"。");
        player.sendMessage(lobby(id));
    }

    void quickDeal(Player player,String token) {
        if (!canBegin(player.getUniqueId(),token) || player.getVehicle()!=hands.get(player.getUniqueId()).mount) {
            if (canBegin(player.getUniqueId(),lobbyId) && !hands.get(player.getUniqueId()).lostSeat()) {
                player.sendMessage(ChatGuide.warning("候场状态已变化，请确认后重新开局。"));
                player.sendMessage(lobby(player.getUniqueId()));
            } else player.sendMessage(ChatGuide.warning("开局按钮已失效，请重新右键桌面。"));
            return;
        }
        deal(player);
    }

    boolean inMatch() { return round instanceof DealRound || round instanceof SichuanTable; }

    private String hostLabel() {
        Hand owner=hands.get(host);
        return owner==null?"未入座":(owner.side+1)+" 号";
    }

    private void seatGuide(Player player,Hand hand) {
        player.sendMessage(ChatGuide.seat(hand.side+1,hands.size(),hosts(player),hostLabel(),lobbyId));
    }

    private Component lobby(UUID id) {
        Component text=Component.text(selectedRules.title()+"  ·  已入座 "+hands.size()+"/4",TableStyle.GOLD)
                .append(Component.newline());
        for (int side=0;side<4;side++) {
            int seat=side;
            var occupant=hands.entrySet().stream().filter(e -> e.getValue().side==seat).findFirst();
            boolean mine=occupant.isPresent() && id.equals(occupant.get().getKey());
            boolean owner=occupant.isPresent() && occupant.get().getKey().equals(host);
            String label=occupant.isEmpty()?"空":owner?"桌主":mine?"你":"已坐";
            text=text.append(Component.text((side==0?"":"  ")+(side+1)+" "+label,
                    owner?NamedTextColor.GOLD:mine?NamedTextColor.AQUA:occupant.isEmpty()?NamedTextColor.GREEN:NamedTextColor.GRAY));
        }
        text=text.append(ChatGuide.hint("\n"+selectedRules.deck().size()+" 张牌 · 庄家 "+(selectedRules.handSize()+1)
                +" 张 · 闲家 "+selectedRules.handSize()+" 张"));
        text=text.append(Component.text("\n"+settings.text("rounds"),NamedTextColor.GRAY));
        if (canBegin(id,lobbyId)) {
            int i=0;
            for (var mode:MahjongRules.available()) {
                text=text.append(i++%2==0?Component.newline():Component.text("  "));
                String label=ChatGuide.shortName(mode);
                text=text.append(mode==selectedRules?Component.text("[已选 "+label+"]",NamedTextColor.GREEN)
                        :ChatGuide.button(label,"mode "+lobbyId+" "+mode.id(),"切换为"+mode.title()));
            }
            return text.append(Component.newline()).append(ChatGuide.start(lobbyId));
        }
        return text.append(Component.text(hands.containsKey(id)?"\n等待桌主开局，可右键空椅换座。":"\n空手右键空椅入座。",NamedTextColor.AQUA));
    }

    void useFurniture(Player player,int index) {
        UUID id=player.getUniqueId();
        if (index==0) {
            if (round==null) player.sendMessage(lobby(id));
            else if (round instanceof PracticeRound) player.sendMessage("样牌练习中，左键选牌，F 出牌。");
            else if (seated(player) || reserved(player) || canReview(player)) menu(player,new String[]{"menu"});
            else showRiver(player,-1);
            return;
        }
        int side=index-1;
        if (reserved(player)) {
            if (reserved.get(id)==side) rejoin(player);
            else player.sendMessage(ChatGuide.hint("请右键原座位 "+(reserved.get(id)+1)+" 号椅。  ").append(ChatGuide.rejoin()));
        } else if (seated(player) && hands.get(id).side==side) {
            Hand hand=hands.get(id);
            if (hand.lostSeat()) checkSeat(hand);
            if (hands.get(id)!=hand || hand.lostSeat()) return;
            if (round==null) seatGuide(player,hand);
            else player.sendMessage(ChatGuide.hint("你已坐在 "+index+" 号座位。"));
        } else if (round!=null && !(site!=null && idle())) player.sendMessage(ChatGuide.warning("本桌已开局，不能加入或换座。"));
        else seat(player,side);
    }

    private final class Hand {
        final Player player;
        final int side;
        final List<ItemDisplay> faces = new ArrayList<>();
        ArmorStand mount;
        boolean retried, intentionalExit;
        boolean lostSeat() {
            return player!=null && (!plugin.scheduler.owns(player) || !player.isOnline() || mount==null || !mount.isValid() || player.getVehicle()!=mount);
        }
        int page;
        boolean facesDown;
        void positionFaces(boolean down) {
            if (facesDown==down) return;
            for (var face:faces) face.setTransformationMatrix(rowPose(down));
            facesDown=down;
        }
        String sample(int i) {
            return page==0 ? "back" : TileModels.sample(page,i);
        }
        int selected=-1, selectedRevision=-1, hover=-1;
        String previous="";

        final List<TextDisplay> controls=new ArrayList<>();
        List<ActionRow.Button> buttons=List.of();
        ActionRow.Plane plane=ActionRow.PLAYING;
        TextDisplay banner;
        String panelToken="", bannerText="";
        int panelSelection=-1, highlighted=-1, lastPress=-10;

        TextDisplay privateText(double x,double y,float sx,float sy) {
            return privateText(x,y,plane.z(),sx,sy);
        }

        TextDisplay privateText(double x,double y,double z,float sx,float sy) {
            var loc=at(x,y,z,side);
            loc.setYaw(physical(side)*90f);
            var display=loc.getWorld().spawn(loc,TextDisplay.class,e -> {
                e.setVisibleByDefault(false);
                e.setPersistent(false);
                e.setBillboard(Display.Billboard.FIXED);
                e.setBrightness(FOCUS);
                e.setShadowed(true);
                e.setLineWidth(400);
                e.setViewRange(.25f);
                e.setDefaultBackground(false);
                e.setTransformationMatrix(TableStyle.transform(sx,sy));
            });
            if (player!=null) showPrivate(player,display);
            return display;
        }

        SichuanOpening.View openingView;
        Set<Integer> raised=Set.of();

        void lift(Set<Integer> next) {
            for (int i:raised) if (!next.contains(i)) plugin.scheduler.move(faces.get(i),tileAt(side,i,false));
            for (int i:next) if (!raised.contains(i)) plugin.scheduler.move(faces.get(i),tileAt(side,i,true));
            raised=next;
        }

        void clearPanel() {
            openingView=null;
            if (!raised.isEmpty()) lift(Set.of());
            clearButtons();
        }

        void clearButtons() {
            controls.forEach(Entity::remove);
            controls.clear();
            buttons=List.of();
            if (banner!=null) banner.remove();
            banner=null;
            panelToken=bannerText="";
            panelSelection=highlighted=-1;
        }

        void paint(int index,boolean active) {
            TableStyle.button(controls.get(index),buttons.get(index),active,settings.animations());
        }

        int targetButton() {
            return targetButton(plane,buttons);
        }

        int targetButton(ActionRow.Plane plane,List<ActionRow.Button> buttons) {
            if (buttons.isEmpty() || player==null) return -1;
            var eye=player.getEyeLocation();
            var p=eye.toVector().subtract(centre.toVector());
            var dir=eye.getDirection();
            return ActionRow.pick(plane,buttons,p.getX(),p.getY(),p.getZ(),dir.getX(),dir.getY(),dir.getZ(),physical(side));
        }

        void renderRow(ActionRow.Plane position,List<ActionRow.Key> keys) {
            plane=position;
            buttons=ActionRow.layout(keys);
            renderButtons(plane,buttons,controls);
            banner=privateText(0,plane.infoY(),.43f,.46f);
            banner.setBackgroundColor(TableStyle.PANEL);
        }

        void renderButtons(ActionRow.Plane position,List<ActionRow.Button> row,List<TextDisplay> displays) {
            for (var b:row) {
                var display=privateText(b.x(),position.y(),position.z(),b.scaleX(),.60f);
                displays.add(display);
                TableStyle.button(display,b,false,false);
            }
        }

        ItemDisplay zoom;
        boolean compact;
        void positionZoom(boolean small) {
            if (zoom==null || compact==small) return;
            compact=small;
            plugin.scheduler.move(zoom,small?at(0,ActionRow.QUICK.y(),ActionRow.Z,side):at(0,2.01,.48,side));
            zoom.setTransformationMatrix(new Matrix4f().scaling(small?ActionRow.COMPACT_TILE:.54f));
        }

        void highlight() {
            int hit=player!=null && player.getInventory().getItemInMainHand().getType().isAir()?targetButton():-1;
            if (hit!=highlighted) {
                if (highlighted>=0) paint(highlighted,false);
                if (hit>=0) paint(hit,true);
                highlighted=hit;
            }
        }

        final List<TextDisplay> extras=new ArrayList<>();
        List<ActionRow.Button> extraButtons=List.of();
        List<Shortcut> shortcuts=List.of();
        String shortcutToken="";
        Shortcut view;
        TextDisplay detail;
        int extraHover=-1, pageIndex, detailRevision=-1, confirmUntil;
        List<String> pages=List.of();

        void clearExtras() {
            extras.forEach(Entity::remove);
            extras.clear();
            extraButtons=List.of();
            positionZoom(false);
            shortcuts=List.of();
            shortcutToken="";
            extraHover=-1;
            view=null;
            clearDetail();
        }

        void clearDetail() {
            if (detail!=null) detail.remove();
            detail=null;
            pages=List.of();
            detailRevision=-1;
            pageIndex=0;
        }

        String extrasToken(DealRound d) {
            if (d==null) return lobbyId;
            if (vote!=null) return vote.token;
            return settled?d.token():menuId;
        }

        List<Shortcut> options(UUID id,DealRound d) {
            if (d==null) return Shortcut.lobby(canBegin(id,lobbyId));
            if (view==Shortcut.DISSOLVE || view==Shortcut.AGREE || view==Shortcut.AGAIN || view==Shortcut.LOBBY)
                return List.of(Shortcut.CANCEL,Shortcut.CONFIRM);
            if (view==Shortcut.VOTE) return vote.pending(id)?List.of(Shortcut.AGREE,Shortcut.REFUSE,Shortcut.CLOSE):List.of(Shortcut.CLOSE);
            if (view==Shortcut.RESULT) {
                var keys=new ArrayList<Shortcut>();
                if (pages.size()>1) keys.add(Shortcut.NEXT_PAGE);
                if (d.finished() && hosts(id)) keys.addAll(List.of(Shortcut.AGAIN,Shortcut.LOBBY));
                keys.add(Shortcut.MORE);
                keys.add(Shortcut.CLOSE);
                return keys;
            }
            if (view==null) {
                if (vote!=null) return List.of(Shortcut.VOTE,Shortcut.MORE);
                return settled?List.of(Shortcut.RESULT,Shortcut.MORE):List.of(Shortcut.MORE);
            }
            if (view==Shortcut.MORE && !d.finished()) {
                var keys=new ArrayList<>(Shortcut.settings(d.ended(),d.managed(side),canAutoWin(this),autoWin.contains(id)));
                keys.add(keys.size()-1,vote==null?Shortcut.DISSOLVE:Shortcut.VOTE);
                return keys;
            }
            if (view==Shortcut.DATA || view==Shortcut.MORE)
                return d.dissolved()?List.of(Shortcut.SCORE,Shortcut.HISTORY,Shortcut.CLOSE):
                        List.of(Shortcut.SCORE,Shortcut.HISTORY,Shortcut.RIVER,Shortcut.CLOSE);
            return pages.size()>1?List.of(Shortcut.PREV,Shortcut.NEXT_PAGE,Shortcut.BACK,Shortcut.CLOSE):List.of(Shortcut.BACK,Shortcut.CLOSE);
        }

        List<String> detailLines(DealRound d) {
            if (view==Shortcut.VOTE || view==Shortcut.AGREE)
                return List.of(vote.initiator+" 发起解散", "同意 "+vote.count()+"/"+vote.voters.size()+" · 剩余 "+vote.seconds()+" 秒",
                        view==Shortcut.AGREE?"确认同意？未完成局作废":"未完成局作废，保留已结算积分");
            if (view==Shortcut.DISSOLVE) return List.of("确认发起解散投票？","需全体真人同意，未完成局作废","保留已结算积分，投票期间继续打牌");
            if (view==Shortcut.AGAIN || view==Shortcut.LOBBY)
                return List.of("确认"+view.key.caption()+"？","本场积分和战绩将清空",view==Shortcut.AGAIN?
                        d.rules().title()+" · "+settings.rounds()+" 局 · 空座补机器人":"恢复默认玩法和局数");
            if (view==Shortcut.RULES && selectedRules instanceof SichuanMode sc) return List.of(
                    sc.branch()+" · 108 张，庄 14 闲 13","先换同花色三张，方向全桌随机","选缺万、筒或条，先打完缺门",
                    "可碰杠不可吃，过胡到下次摸牌",sc==SichuanMode.BATTLE?"胡后退出，三家胡或摸完结束":"胡后锁听，可多次胡，只打新摸牌，摸完结束","3 番封顶 8 分，自摸另加 1 分",
                    "暗杠各 2，明杠放杠者 2，补杠各 1","杠上炮转移杠分，流局查花猪、大叫和退税");
            if (view==Shortcut.RULES) return selectedRules.id().equals("fuzhou")?
                    List.of("福州麻将 · 144 张，庄 17 闲 16","补花后开金，金牌可代牌，不能打出","可吃碰杠，支持抢金、三金倒等","空手点牌，再点出牌或按 F"):
                    List.of("广州鸡平胡 · 136 张，庄 14 闲 13","无花无鬼，鸡胡可接炮，支持一炮多响","可吃碰杠，字牌不能吃，可抢补杠","空手点牌，再点出牌或按 F");
            if (view==Shortcut.HISTORY) return d.history(names());
            var lines=new ArrayList<String>();
            if (view==Shortcut.SCORE) {
                var players=names();
                var totals=d.totals();
                for (int i=0;i<4;i++) lines.add(players.get(i)+"  "+ScoreboardText.signed(totals.get(i))+" 分");
            } else {
                var drops=visibleDrops(d);
                for (int seat=0;seat<4;seat++) {
                    var tiles=new StringJoiner(" ");
                    for (var drop:drops) if (drop.side()==seat)
                        tiles.add(TileModels.label(drop.tile())+(drop.claim().isEmpty()?"":"→"+drop.claim()));
                    lines.add((seat+1)+"号  "+(tiles.length()==0?"尚未出牌":tiles));
                }
            }
            return lines;
        }

        void updateExtras(UUID id,DealRound d) {
            String token=extrasToken(d);
            if (flight!=null) return; // Rebuild river pages only after the public discard lands.
            if (d!=null && d.waiting() && !d.menu(side).isEmpty()) {
                if (!extras.isEmpty()) clearExtras();
                return;
            }
            if (!shortcutToken.equals(token)) {
                clearExtras();
                shortcutToken=token;
                if (vote!=null) view=Shortcut.VOTE;
                else if (d!=null && settled) view=Shortcut.RESULT;
            }
            if (shortcuts.contains(Shortcut.CONFIRM) && (ticks>=confirmUntil || view==Shortcut.AGREE && !vote.pending(id))) {
                clearDetail();
                view=vote!=null?Shortcut.VOTE:settled?Shortcut.RESULT:Shortcut.MORE;
            }
            var position=d==null?ActionRow.OPTIONS:ActionRow.QUICK;
            if (view!=null && view!=Shortcut.MORE && view!=Shortcut.DATA) {
                int revision=d==null?0:d.revision();
                if (view==Shortcut.VOTE || view==Shortcut.AGREE) revision=vote.seconds()*10+vote.count();
                if (detail==null || detailRevision!=revision) {
                    pages=view==Shortcut.RESULT?d.resultPages(names()):Shortcut.pages(detailLines(d));
                    pageIndex=Math.min(pageIndex,pages.size()-1);
                    detailRevision=revision;
                    if (detail==null) detail=privateText(0,position.infoY(),position.z(),.39f,.40f);
                    String title=view.key.caption();
                    if (view==Shortcut.RESULT && !d.dissolved()) {
                        var score=d.result();
                        title="第"+d.number()+"局 · "+ScoreboardText.outcome(score);
                        if (!score.winningSeats().isEmpty()) title+=" · "+String.join("、",score.winningSeats().stream().map(s -> (s+1)+"号胡").toList());
                    }
                    if (pages.size()>1) title+="   ·   "+(pageIndex+1)+"/"+pages.size();
                    boolean urgent=(view==Shortcut.VOTE || view==Shortcut.AGREE) && vote.seconds()<=5;
                    detail.setBackgroundColor(urgent?TableStyle.URGENT:TableStyle.PANEL);
                    detail.text(TableStyle.card(title,pages.get(pageIndex),view==Shortcut.SCORE || view==Shortcut.RESULT && pageIndex==0,urgent));
                }
            }
            var keys=options(id,d);
            if (!keys.equals(shortcuts)) {
                extras.forEach(Entity::remove);
                extras.clear();
                extraHover=-1;
                shortcuts=keys;
                extraButtons=ActionRow.shortcuts(position,keys.stream().map(k -> k.key).toList());
                renderButtons(position,extraButtons,extras);
            }
            positionZoom(extraButtons.size()>1 || detail!=null);
            int hit=player!=null && player.getInventory().getItemInMainHand().getType().isAir()?targetButton(position,extraButtons):-1;
            if (hit!=extraHover) {
                if (extraHover>=0) TableStyle.button(extras.get(extraHover),extraButtons.get(extraHover),false,settings.animations());
                if (hit>=0) TableStyle.button(extras.get(hit),extraButtons.get(hit),true,settings.animations());
                extraHover=hit;
            }
        }

        boolean pressExtra(UUID id,int index) {
            var d=round instanceof DealRound game?game:null;
            if (hands.get(id)!=this || index<0 || index>=shortcuts.size() || ticks-lastPress<5 || opening!=null || flight!=null
                    || round!=null && d==null || !shortcutToken.equals(extrasToken(d))
                    || d!=null && d.waiting() && !d.menu(side).isEmpty() || !shortcuts.equals(options(id,d))) return false;
            var action=shortcuts.get(index);
            if (action==Shortcut.CONFIRM && ticks>=confirmUntil) return false;
            lastPress=ticks;
            if (action!=Shortcut.PREV && action!=Shortcut.NEXT_PAGE) clearDetail();
            switch (action) {
                case PLUS,LESS -> {
                    if (!adjustRounds(id,shortcutToken,action==Shortcut.PLUS?1:-1)) {
                        if (player!=null) player.sendActionBar(Component.text("每场可选 1～32 局",NamedTextColor.YELLOW));
                        return false;
                    }
                }
                case RULES -> view=view==Shortcut.RULES?null:Shortcut.RULES;
                case LEAVE -> { leave(player); return true; }
                case CLOSE -> view=null;
                case BACK -> view=Shortcut.DATA;
                case MORE,DATA,SCORE,HISTORY,RIVER,VOTE,RESULT -> view=action;
                case DISSOLVE,AGREE,AGAIN,LOBBY -> { view=action; confirmUntil=ticks+200; }
                case CANCEL -> view=vote!=null?Shortcut.VOTE:settled?Shortcut.RESULT:Shortcut.MORE;
                case REFUSE -> castVote(player,shortcutToken,false);
                case CONFIRM -> {
                    if (view==Shortcut.DISSOLVE && vote==null && !d.finished()) requestVote(player);
                    else if (view==Shortcut.AGREE && vote!=null && vote.pending(id)) castVote(player,shortcutToken,true);
                    else if ((view==Shortcut.AGAIN || view==Shortcut.LOBBY) && settled && d.finished() && hosts(id)) {
                        boolean again=view==Shortcut.AGAIN;
                        int count=settings.rounds();
                        reset();
                        if (again) {
                            selectedRules=d.rules();
                            settings=settings.withRounds(count);
                            deal(player);
                        }
                        return true;
                    } else return false;
                    view=vote==null?null:Shortcut.VOTE;
                }
                case PREV,NEXT_PAGE -> {
                    pageIndex=Math.floorMod(pageIndex+(action==Shortcut.PREV?-1:1),pages.size());
                    detailRevision=-1;
                }
                case ON,OFF -> setAutoWin(id,d,this,action==Shortcut.ON);
                case AUTO -> enableAuto(d,this);
                case RESUME -> { if (!resume(player)) return false; }
                case WATCH -> { watch(player); return true; }
            }
            clickSound(action==Shortcut.CLOSE || action==Shortcut.BACK || action==Shortcut.CANCEL?.95f:
                    action==Shortcut.CONFIRM || action==Shortcut.ON?1.75f:1.35f);
            if (hands.get(id)==this && round==d && flight==null) updateExtras(id,d);
            return true;
        }


        void lobbyPanel(UUID id) {
            if (!panelToken.equals(lobbyId)) {
                clearPanel();
                panelToken=lobbyId;
                var keys=new ArrayList<ActionRow.Key>();
                boolean owner=canBegin(id,lobbyId);
                if (owner) {
                    var modes=MahjongRules.available();
                    for (int i=0;i<modes.size();i++) {
                        var mode=modes.get(i);
                        String label=mode instanceof SichuanMode sc?sc.branch():mode.title().split("·",2)[0];
                        keys.add(new ActionRow.Key(label,mode==selectedRules?ActionRow.Kind.SELECTED:ActionRow.Kind.MODE,i));
                    }
                    keys.add(new ActionRow.Key("开始游戏",ActionRow.Kind.START,-1));
                }
                renderRow(ActionRow.LOBBY,keys);
                bannerText="  "+selectedRules.title()+"  ·  "+hands.size()+"/4 人  ·  "+settings.rounds()+" 局"+(owner?"":"  ·  等待桌主")+"  ";
                banner.text(Component.text(bannerText,TableStyle.GOLD));
            }
            highlight();
        }

        boolean pressLobby(UUID id,int index) {
            if (plane!=ActionRow.LOBBY || !canBegin(id,panelToken) || hands.get(id)!=this
                    || index<0 || index>=buttons.size() || ticks-lastPress<3) return false;
            var key=buttons.get(index).key();
            lastPress=ticks;
            if (key.kind()==ActionRow.Kind.START) {
                if (player==null) return false;
                quickDeal(player,panelToken);
            } else if (key.kind()!=ActionRow.Kind.MODE || !selectMode(id,panelToken,MahjongRules.available().get(key.choice()).id())) return false;
            clickSound();
            return true;
        }

        void panel(DealRound d) {
            if (opening!=null || flight!=null || d.dissolved()) { if (banner!=null) clearPanel(); return; }
            var menu=d.menu(side);
            boolean mine=d.turn()==side && d.manual(side);
            boolean next=d.ended() && !d.finished() && player!=null && hosts(player) && vote==null;
            int selection=mine && selectedRevision==d.revision()?selected:-1;
            boolean show=!menu.isEmpty() || mine || next;
            if (!show) { if (banner!=null) clearPanel(); return; }
            if (!panelToken.equals(d.token()) || panelSelection!=selection) {
                clearPanel();
                panelToken=d.token();
                panelSelection=selection;
                renderRow(ActionRow.PLAYING,d.actionKeys(side,selection,next));
            }
            highlight();
            int seconds=((d.waiting()?responseTicks:discardTicks)+19)/20;
            String title=next?"本局结束  ·  累计 "+d.totals().get(side)+" 分":d.waiting()?
                    (d.actor()+1)+"号"+(d.robbing()?"补杠 ":"打出 ")+TileModels.label(d.offered()):
                    selection>=0?"已选 "+TileModels.label(d.hand(side).get(selection)):d.locked(side)?"已胡锁听 · 只打新摸牌":"轮到你出牌";
            String line="  "+title+(next?"":"   ·   "+seconds+" 秒")+"  ";
            if (!line.equals(bannerText)) {
                bannerText=line;
                boolean warning=!next && seconds<=5;
                banner.setBackgroundColor(warning?TableStyle.URGENT:TableStyle.PANEL);
                banner.text(Component.text(line,warning?NamedTextColor.WHITE:TableStyle.GOLD));
            }
        }

        boolean press(DealRound d,int index) {
            if (index<0 || index>=buttons.size() || !panelToken.equals(d.token()) || ticks-lastPress<3) return false;
            var key=buttons.get(index).key();
            var token=panelToken;
            lastPress=ticks;
            boolean accepted=switch(key.kind()) {
                case PLAY -> selected==panelSelection && selected>=0 && selectedRevision==d.revision()
                        && d.turn()==side && d.manual(side) && player!=null && play(player);
                case NEXT -> player!=null && hosts(player) && vote==null && next(token);
                default -> submitChoice(this,d,token,key.choice());
            };
            if (accepted) clickSound();
            return accepted;
        }

        void clickSound() { clickSound(1.5f); }
        void clickSound(float pitch) {
            if (settings.sounds() && player!=null)
                player.playSound(player.getLocation(),"block.wooden_button.click_on",.34f,pitch);
        }

        void focus(int hit) {
            if (hover==hit) return;
            if (hover>=0) faces.get(hover).setBrightness(null);
            hover=hit;
            if (hover>=0) faces.get(hover).setBrightness(FOCUS);
        }

        void openingPanel(SichuanTable sc) {
            var token=sc.opening.view(side);
            if (openingView!=token) {
                clearButtons();
                lift(sc.raised(side));
                openingView=token;
                panelToken=UUID.randomUUID().toString();
                renderRow(ActionRow.PLAYING,sc.keys(side));
            }
            highlight();
            boolean active=!token.confirmed();
            boolean warning=active && sc.seconds()<=5;
            String line="  "+sc.prompt(side)+(active?" · "+sc.seconds()+" 秒":"")+"  ";
            if (!line.equals(bannerText)) {
                bannerText=line;
                banner.setBackgroundColor(warning?TableStyle.URGENT:TableStyle.PANEL);
                banner.text(Component.text(line,warning?NamedTextColor.WHITE:TableStyle.GOLD));
            }
            boolean selecting=active && sc.opening.phase()==SichuanOpening.Phase.EXCHANGE;
            focus(selecting && highlighted<0 && player!=null && player.getInventory().getItemInMainHand().getType().isAir()?aim():-1);
            String text=selecting?"空手左键选同花色三张 · 再点取消":sc.prompt(side);
            if (player!=null && (ticks%20==0 || !text.equals(previous))) {
                player.sendActionBar(Component.text(text,NamedTextColor.AQUA));
                previous=text;
            }
        }

        boolean openingAction(SichuanTable sc,int button,int slot) {
            if (round!=sc || openingView==null || openingView!=sc.opening.view(side) || ticks-lastPress<3) return false;
            int revision=sc.revision();
            boolean ok=button>=0 ? sc.press(side,openingView,button) : sc.toggle(side,openingView,slot);
            if (ok) {
                lastPress=ticks;
                clickSound();
                if (sc.revision()!=revision) refreshTable();
                openingPanel(sc);
            } else if (player!=null && slot>=0 && !openingView.confirmed() && sc.opening.phase()==SichuanOpening.Phase.EXCHANGE) {
                player.sendActionBar(Component.text("请选择同花色三张，点已选牌可取消",NamedTextColor.RED));
            }
            return ok;
        }

        void openingMenu(SichuanTable sc,String[] args) {
            openingPanel(sc);
            if (args.length!=1) {
                if (args.length!=3 || !panelToken.equals(args[1])) return;
                int action;
                try { action=Integer.parseInt(args[2]); } catch (NumberFormatException ignored) { return; }
                if (!openingAction(sc,action,-1-action)) return;
            }
            Component text=Component.text(sc.prompt(side)+" ",NamedTextColor.GOLD);
            if (!openingView.confirmed() && sc.opening.phase()==SichuanOpening.Phase.EXCHANGE) {
                for (int i=0;i<sc.hand(side).size();i++) text=text.append(Component.text("["+TileModels.label(sc.hand(side).get(i))+"]",
                        raised.contains(i)?NamedTextColor.GREEN:NamedTextColor.GRAY)
                        .clickEvent(ClickEvent.runCommand("/acmahjong menu "+panelToken+" "+(-1-i))));
            }
            for (int i=0;i<buttons.size();i++) text=text.append(Component.text("["+buttons.get(i).key().caption()+"]",NamedTextColor.AQUA)
                    .clickEvent(ClickEvent.runCommand("/acmahjong menu "+panelToken+" "+i)));
            player.sendMessage(text);
        }

        void hint() {
            if (player==null || mount==null || player.getVehicle()!=mount) return;
            if (round instanceof SichuanTable sc) { openingPanel(sc); return; }
            if (round==null) lobbyPanel(player.getUniqueId());
            else if (round instanceof DealRound deal) panel(deal);
            if (round==null || round instanceof DealRound) updateExtras(player.getUniqueId(),(DealRound)round);
            boolean mine=round!=null && round.turn()==side;
            boolean ready=flight==null && (round==null || mine) && !(round instanceof DealRound d && d.managed(side));
            focus(ready && highlighted<0 && extraHover<0 && player.getInventory().getItemInMainHand().getType().isAir() ? aim() : -1);
            String text;
            if (flight!=null) text=lastMove;
            else if (round instanceof DealRound d && d.managed(side)) text=turnMessage();
            else if (round!=null && !mine) text=lastMove+"  ·  "+turnMessage();
            else {
                int index=selected>=0 ? selected : hover;
                boolean drawn=round instanceof DealRound game ? game.drawn() && index==game.hand(side).size()-1
                        : index==HandLayout.COUNT-1;
                String tile=index<0 ? "" : "  ·  "+TileModels.label(round==null ? sample(index) : round.hand(side).get(index))
                        +" #"+(index+1)+(page==0 && drawn ? "（摸入）" : "");
                String action=selected<0 ? "空手左键选牌" : mine ? "点出牌或按 F  ·  再点牌取消" : "再点取消";
                text=(mine ? "轮到你" : "座位 "+(side+1))+tile+"  ·  "+action;
            }
            if (round instanceof DealRound deal) {
                if (flight==null && deal.waiting()) {
                    text=lastMove+" · "+(deal.menu(side).isEmpty()?"等待响应":"准星对准按钮，空手左键")+" · "+((responseTicks+19)/20)+"秒";
                } else if (flight==null && !deal.menu(side).isEmpty()) text="左键点桌面按钮 · "+text;
                if (flight==null && discardTicks>0) text=((discardTicks+19)/20)+"秒 · "+text;
                if (deal.managed(side) && !deal.finished()) text="托管中 · /acmahjong resume 解除  |  "+text;
                text=deal.status()+"  |  "+text;
            }
            if (banner!=null && round instanceof DealRound d && !d.menu(side).isEmpty()) {
                text=player.getInventory().getItemInMainHand().getType().isAir()?"对准桌面按钮，左键确认  ·  右键查看菜单":"请先空手，再左键点击按钮";
            }
            if (flight==null && round instanceof DealRound deal) {
                String hint=deal.waitHint(side,selectedRevision==deal.revision()?selected:-1,ticks);
                if (!hint.isEmpty()) {
                    int remaining=deal.waiting()?responseTicks:discardTicks;
                    String action=!deal.menu(side).isEmpty()?"左键操作 · ":mine?"F 出牌 · ":"";
                    text=(remaining>0?((remaining+19)/20)+"秒 · ":"")+action+hint;
                }
            }
            if (round==null && hover<0) text=hosts(player)?"空手左键选择玩法或开始游戏  ·  空座由机器人补齐":"等待桌主开局  ·  右键空椅换座";
            if (highlighted>=0 && buttons.get(highlighted).key().kind()!=ActionRow.Kind.PLAY)
                text="左键确认  ·  "+buttons.get(highlighted).key().caption();
            if (extraHover>=0) {
                var shortcut=shortcuts.get(extraHover);
                text=switch(shortcut) {
                    case CONFIRM -> "左键确认"+view.key.caption()+"  ·  "+Math.max(0,(confirmUntil-ticks+19)/20)+" 秒";
                    case LEAVE -> "左键离开候场座位";
                    case DISSOLVE -> "发起解散投票  ·  需全体真人同意";
                    case ON -> "左键开启自动胡牌";
                    case OFF -> "左键关闭自动胡牌";
                    case WATCH -> "暂离保座，机器人代打  ·  空手右键原椅回座";
                    case AUTO -> "左键开启托管，机器人立即接管";
                    case RULES -> view==Shortcut.RULES?"再次点击收起说明":"左键查看玩法说明";
                    default -> "左键确认  ·  "+shortcut.key.caption();
                };
            }
            if (ticks%20==0 || !text.equals(previous)) {
                player.sendActionBar(Component.text(text,mine && urgent() ? NamedTextColor.RED : mine && flight==null ? NamedTextColor.GOLD : NamedTextColor.AQUA));
                previous=text;
            }
        }

        void refresh() {
            clearPanel();
            focus(-1);
            if (selected>=0) plugin.scheduler.move(faces.get(selected),tileAt(side,selected,false));
            selected=selectedRevision=-1;
            positionFaces(round==null && page==0);
            List<String> row=round==null ? List.of() : round.hand(side);
            for (int i=0;i<faces.size();i++) {
                String name=round==null ? sample(i) : i<row.size() ? row.get(i) : null;
                var face=faces.get(i);
                face.setTeleportDuration(settings.animations()?2:0);
                if (face.getLocation().distanceSquared(tileAt(side,i,false))>1e-7) plugin.scheduler.move(face,tileAt(side,i,false));
                face.setItemStack(name==null ? ItemStack.empty() : items.get(name));
            }
        }

        Hand(Player player,int side) { this.player=player; this.side=side; }

        void draw() {
            for (int i=0;i<HandLayout.COUNT;i++) {
                String model=sample(i);
                var face=display(model,tileAt(side,i,false),.25f,true);
                faces.add(face);
                if (player!=null) {
                    player.hideEntity(plugin,backs[side][i]);
                    showPrivate(player,face);
                }
            }
            positionFaces(round==null && page==0);
        }

        void remove() {
            if (zoom!=null) {
                zooms.remove(zoom);
                zoom.remove();
                zoom=null;
            }
            clearExtras();
            clearPanel();
            if (player!=null && plugin.scheduler.owns(player)) {
                player.sendActionBar(Component.empty());
                for (var back:backs[side]) player.showEntity(plugin,back);
            }
            faces.forEach(Entity::remove);
            if (mount!=null) {
                mount.remove();
                if (player!=null && plugin.isEnabled() && plugin.scheduler.owns(player) && player.isOnline())
                    plugin.scheduler.player(player,1L,() -> ensureSafeExit(player,side));
            }
        }

        int aim() {
            if (round==null && page==0) return -1;
            Location eye=player.getEyeLocation();
            var dir=eye.getDirection();
            var local=eye.toVector().subtract(centre.toVector());
            if (round instanceof SichuanTable sc) {
                int mask=0;
                for (int slot:raised) mask|=1<<slot;
                int slot=HandLayout.pickRaised(local.getX(),local.getY(),local.getZ(),dir.getX(),dir.getY(),dir.getZ(),physical(side),mask);
                return slot<sc.hand(side).size()?slot:-1;
            }
            int hit=HandLayout.pick(local.getX(),local.getY(),local.getZ(),dir.getX(),dir.getY(),dir.getZ(),physical(side),selected);
            return round instanceof DealRound && hit>=round.hand(side).size() ? -1 : hit;
        }

        boolean click() {
            if (mount==null || player.getVehicle()!=mount) return false;
            if (opening!=null || flight!=null || ticks-lastPress<3) return true;
            if (round instanceof SichuanTable sc) {
                openingAction(sc,targetButton(),aim());
                return true;
            }
            int extra=targetButton(round==null?ActionRow.OPTIONS:ActionRow.QUICK,extraButtons);
            if (extra>=0) { pressExtra(player.getUniqueId(),extra); return true; }
            if (round==null) {
                int button=targetButton();
                if (button>=0) { pressLobby(player.getUniqueId(),button); return true; }
            } else if (round instanceof DealRound d) {
                int button=targetButton();
                if (button>=0) { press(d,button); return true; }
                if (d.managed(side) || d.ended()) return true;
            }
            int hit=aim();
            if (hit<0) return false;
            if (round!=null && round.turn()!=side) return true;
            if (round instanceof DealRound deal && !deal.legalSlot(side,hit)) {
                player.sendActionBar(Component.text(deal.locked(side)?"已胡锁听，只可打新摸入的牌":"请先打完定缺牌 · "+deal.missing(side),NamedTextColor.RED));
                return true;
            }
            if (round instanceof DealRound deal && deal.hand(side).get(hit).equals(deal.gold())) {
                if (selected>=0) plugin.scheduler.move(faces.get(selected),tileAt(side,selected,false));
                selected=selectedRevision=-1;
                clearPanel();
                player.sendActionBar(Component.text(settings.text("gold"),NamedTextColor.RED));
                return true;
            }
            if (selected>=0) plugin.scheduler.move(faces.get(selected),tileAt(side,selected,false));
            selected=selected==hit ? -1 : hit;
            selectedRevision=round==null ? -1 : round.revision();
            if (selected>=0) plugin.scheduler.move(faces.get(selected),tileAt(side,selected,true));
            if (settings.sounds()) player.playSound(player.getLocation(),"block.wooden_button.click_on",.28f,selected<0 ? 1.2f : 1.7f);
            hint();
            return true;
        }
    }

    boolean click(Player player) {
        Hand hand=hands.get(player.getUniqueId());
        return hand!=null && hand.click();
    }

    private String turnMessage() {
        if (round instanceof DealRound d && d.waiting()) return "等待响应";
        if (round instanceof DealRound d && d.ended()) return d.finished()?"全场结束 · /acmahjong score":"右键桌面查看积分 · 等待桌主开下一局";
        return round.turn()<0 ? "练习结束，桌主可 /acmahjong reset 重置。" : "轮到座位 "+(round.turn()+1)+" 出牌。";
    }

    private void announce(String message) {
        for (Hand hand:hands.values()) if (hand.player!=null) hand.player.sendMessage(ChatGuide.hint(message));
    }

    private void refreshTable() {
        positionBacks(round==null);
        for (int s=0;s<4;s++) {
            // Empty practice seats keep a row of backs without joining the turn order.
            int count=round==null || round.turn()==s ? HandLayout.COUNT : HandLayout.COUNT-1;
            if (round instanceof SichuanTable sc) count=sc.hand(s).size();
            if (round instanceof DealRound deal) count=deal.hand(s).size();
            for (int i=0;i<HandLayout.COUNT;i++) {
                backs[s][i].setItemStack(i<count ? items.get("back") : ItemStack.empty());
            }
        }
        hands.values().forEach(Hand::refresh);
        if (round instanceof DealRound deal && !deal.dissolved()) {
            for (int s=0;s<4;s++) {
                var flowers=deal.flowers(s);
                while (flowerCounts[s]<flowers.size()) {
                    addFlower(s,flowers.get(flowerCounts[s]));
                }
            }
        }
    }

    private void addFlower(int seat,String id) {
        int i=flowerCounts[seat]++;
        flatMarker(id,at((i%20-9.5)*.142,1.054,1.60-(i/20)*.205,seat),.185f);
    }

    private void flatMarker(String id,Location location,float scale) {
        var marker=display(id,location,scale,false);
        marker.setTransformationMatrix(new Matrix4f().rotateX((float)Math.PI/2).scale(scale));
        marker.setBrightness(FOCUS);
        markers.add(marker);
    }

    void deal(Player player) {
        if (round!=null) {
            player.sendMessage(settled && round instanceof DealRound d && !d.finished()
                    ? "继续本场请用 /acmahjong next，reset 会清空整场积分。" : "请先 /acmahjong reset 重置整场。");
            return;
        }
        Hand owner=hands.get(player.getUniqueId());
        if (owner==null || !hosts(player) || owner.lostSeat()) {
            player.sendMessage(ChatGuide.warning("请桌主坐稳后再开局，若已离座请重新右键空椅。"));
            return;
        }
        for (Hand h:hands.values()) participants[h.side]=h.player.getName();
        beginDeal(new DealRound(com.achuanrorb.acmahjong.core.Match.randomDealer(settings.rounds(),selectedRules),
                java.util.concurrent.ThreadLocalRandom.current().nextLong(),
                hands.values().stream().map(h -> h.side).collect(java.util.stream.Collectors.toSet())));
    }

    private void beginDeal(DealRound deal) {
        hands.values().forEach(Hand::clearExtras);
        hands.values().forEach(Hand::clearPanel);
        menuId=UUID.randomUUID().toString();
        if (deal.preparing()) {
            round=deal.prepare(settings.discard()*20);
            hands.values().forEach(h -> h.page=0);
            refreshTable();
            updateBoard();
            return;
        }
        round=deal;
        if (!settings.animations()) {
            hands.values().forEach(h -> h.page=0);
            if (deal.gold()!=null && !deal.claimed()) flatMarker(deal.gold(),at(0,1.105,0,hands.isEmpty()?0:hands.values().iterator().next().side),.38f);
            revealDeal(deal);
            return;
        }
        opening=new OpeningSequence(deal);
        positionBacks(false);
        for (var row:backs) for (var back:row) back.setItemStack(ItemStack.empty());
        for (Hand h:hands.values()) {
            h.page=0;
            h.positionFaces(false);
            h.focus(-1);
            if (h.selected>=0) plugin.scheduler.move(h.faces.get(h.selected),tileAt(h.side,h.selected,false));
            h.selected=h.selectedRevision=-1;
            h.faces.forEach(face -> face.setItemStack(ItemStack.empty()));
            if (h.player!=null) h.player.sendActionBar(Component.text("掷骰定庄",NamedTextColor.GOLD));
        }
        for (int i=0;i<2;i++) {
            var die=display("die",at((i*2-1)*.52,1.32,0,0),.22f,false);
            dice.add(die);
            die.setBrightness(FOCUS);
            die.setInterpolationDuration(1);
            die.setTeleportDuration(1);
        }
        openingLabel(deal);
    }

    private void openingLabel(DealRound d) {
        showLabel(0,Component.text("第 "+d.number()+" 局 · "+opening.stage(),NamedTextColor.GOLD));
        for (int s=0;s<4;s++) showLabel(s+1,Component.text((s+1)+"号 · "+seatName(s,d)
                +(opening.age>=OpeningSequence.LAND && s==d.dealer()?" · 庄":""),NamedTextColor.WHITE));
    }

    private void sound(String key,float pitch) {
        if (!settings.sounds()) return;
        for (Hand h:hands.values()) if (h.player!=null) h.player.playSound(centre,key,.50f,pitch);
    }

    // Local +Y, -Z, +X, -X, +Z, -Y are faces 1..6 in tools/dice.py.
    private static Matrix4f landed(int face) {
        float q=(float)Math.PI/2;
        var m=new Matrix4f();
        return switch (face) {
            case 1 -> m;
            case 2 -> m.rotateX(q);
            case 3 -> m.rotateZ(q);
            case 4 -> m.rotateZ(-q);
            case 5 -> m.rotateX(-q);
            case 6 -> m.rotateX(2*q);
            default -> throw new IllegalArgumentException("die face");
        };
    }

    private void roll(OpeningSequence o) {
        double t=(double)o.age/OpeningSequence.LAND;
        for (int i=0;i<2;i++) {
            int sign=2*i-1;
            var die=dice.get(i);
            double y=1.115+(1-t)*(.20+.64*Math.abs(Math.sin(t*3*Math.PI)));
            plugin.scheduler.move(die,at(sign*(.52-.34*t),y,sign*.12*Math.sin(Math.PI*t),0));
            float angle=(float)((1-t)*Math.PI*4);
            die.setInterpolationDelay(0);
            die.setTransformationMatrix(new Matrix4f().rotateX(sign*angle).rotateZ(angle/2)
                    .mul(landed(i==0?o.first:o.second)).scale(.22f));
        }
        if (o.age%8==0) sound("block.bamboo_wood.place",1.05f+o.age*.025f);
    }

    private void clearDice() {
        dice.forEach(Entity::remove);
        dice.clear();
    }

    private void advanceOpening(DealRound d) {
        var o=opening;
        int age=++o.age;
        if (age<=OpeningSequence.LAND) roll(o);
        if (age==OpeningSequence.DEAL) clearDice();
        int batch=o.batch();
        if (batch>=0) {
            int seat=o.seat(batch), start=o.start(batch);
            for (int i=start;i<o.limit(batch);i++) {
                backs[seat][i].setItemStack(items.get("back"));
                // The owner hides the public backs, so deal backs into the private row too.
                for (Hand h:hands.values()) if (h.side==seat) h.faces.get(i).setItemStack(items.get("back"));
            }
            sound("block.bamboo_wood.hit",1.2f+.1f*(batch%4));
        }
        int flower=age-OpeningSequence.FLOWERS;
        if (flower>=0 && flower<o.flowers.size()) {
            int seat=o.flowers.get(flower);
            addFlower(seat,d.flowers(seat).get(flowerCounts[seat]));
            if (flower%4==0) sound("block.note_block.harp",1.2f+flower*.02f);
        }
        if (age==o.goldAt) {
            flatMarker(d.gold(),at(0,1.105,0,hands.isEmpty()?0:hands.values().iterator().next().side),.38f);
            sound("block.amethyst_block.chime",1.4f);
        }
        if (age==o.end) {
            if (d.claimed()) markers.removeLast().remove();
            opening=null;
            revealDeal(d);
        } else openingLabel(d);
    }

    private void revealDeal(DealRound deal) {
        refreshTable();
        announce(settings.text("start").replace("按 T 点击响应", "空手左键点桌面按钮响应"));
        for (int s=0;s<4;s++) if (flowerCounts[s]>0) announce("座位 "+(s+1)+" 补花："+
                String.join("、",deal.flowers(s).stream().map(TileModels::label).toList()));
        for (Hand hand:hands.values()) if (hand.player!=null)
            hand.player.sendMessage(menuLink().append(riverButton(" [查看牌河]",-1))
                    .append(Component.text("  右键桌面可查看详情",NamedTextColor.GRAY)));
        prompt(deal);
    }

    private static Component menuLink() {
        return ChatGuide.button("对局菜单","menu","查看本局操作与设置");
    }

    private Component menuButton(String label,String action,NamedTextColor color,String tip) {
        return Component.text(" ["+label+"]",color).hoverEvent(Component.text(tip))
                .clickEvent(ClickEvent.runCommand("/acmahjong menu "+menuId+" "+action));
    }

    private Map<String,Component> actions(UUID id,DealRound deal) {
        var buttons=new LinkedHashMap<String,Component>();
        Hand hand=hands.get(id);
        if (hand==null && !reserved.containsKey(id) && !viewers.contains(id)) return buttons;
        if (!deal.dissolved()) buttons.put("river",menuButton("牌河","river",NamedTextColor.AQUA,"查看四家出牌和去向"));
        buttons.put("score",menuButton("积分","score",NamedTextColor.AQUA,"查看最近结算和累计积分"));
        buttons.put("history",menuButton("战绩","history",NamedTextColor.AQUA,"查看本场逐局分差"));
        if (deal.finished()) return buttons;
        if (hand==null) buttons.put("rejoin",menuButton("回座","rejoin",NamedTextColor.GREEN,"返回原座位"));
        else {
            if (!deal.ended()) {
                if (deal.managed(hand.side)) buttons.put("resume",menuButton("解除托管","resume",NamedTextColor.GREEN,"保留已提交的操作，接回后续操作"));
                else {
                    if (canAutoWin(hand)) {
                        boolean enabled=autoWin.contains(id);
                        String action=enabled?"win-off":"win-on";
                        buttons.put(action,menuButton(settings.text(enabled?"win-on-label":"win-off-label"),action,
                                enabled?NamedTextColor.GREEN:NamedTextColor.GRAY,
                                settings.text(enabled?"win-disable-tip":"win-enable-tip")));
                    }
                    buttons.put("auto",menuButton("开启托管","auto",NamedTextColor.YELLOW,"机器人立即接管，含当前待响应操作，持续到手动解除"));
                }
            }
            buttons.put("watch",menuButton("暂离","watch",NamedTextColor.YELLOW,"离座旁观，保留座位，机器人暂时代打"));
            if (settled && hosts(id) && !voting()) buttons.put("next",menuButton("下一局","next",NamedTextColor.GREEN,"继续本场并保留积分"));
        }
        buttons.put("dissolve",menuButton(voting()?"查看投票":"投票解散","dissolve",NamedTextColor.RED,"全体真人同意后解散，保留已结算积分"));
        return buttons;
    }

    private boolean openingBusy(Player player) {
        if (opening==null) return false;
        player.sendMessage(settings.text("opening"));
        return true;
    }

    void menu(Player player,String[] args) {
        if (round instanceof SichuanTable sc) {
            var hand=hands.get(player.getUniqueId());
            if (hand!=null && hand.mount!=null && player.getVehicle()==hand.mount) hand.openingMenu(sc,args);
            return;
        }
        if (round==null && args.length==1 && seated(player)) { player.sendMessage(lobby(player.getUniqueId())); return; }
        if (openingBusy(player)) return;
        if (!(round instanceof DealRound deal)) { player.sendMessage("请先开始正式对局。"); return; }
        var id=player.getUniqueId();
        var buttons=actions(id,deal);
        if (buttons.isEmpty()) return;
        if (args.length!=1) {
            if (args.length!=3 || !args[1].equals(menuId) || !buttons.containsKey(args[2])) {
                player.sendMessage(Component.text("该操作已失效，请重新打开 ").append(menuLink()));
                return;
            }
            switch (args[2]) {
                case "win-on", "win-off" -> {
                    Hand h=hands.get(id);
                    if (player.getVehicle()!=h.mount) { player.sendMessage("请先坐稳。"); return; }
                    boolean enable=args[2].equals("win-on");
                    setAutoWin(id,deal,h,enable);
                    player.sendMessage(Component.text(settings.text(enable?"win-enabled":"win-disabled"))
                            .append(menuLink()));
                }
                case "auto" -> {
                    var h=hands.get(id);
                    if (player.getVehicle()!=h.mount || flight!=null) { player.sendMessage("请坐稳并等待落牌后再开启托管。"); return; }
                    enableAuto(deal,h);
                    player.sendMessage(Component.text(settings.text("managed"))
                            .append(menuButton("解除托管","resume",NamedTextColor.GREEN,"接回后续操作")));
                }
                case "resume" -> resume(player);
                case "next" -> next(deal.token());
                case "watch" -> watch(player);
                case "rejoin" -> rejoin(player);
                case "dissolve" -> requestVote(player);
                case "score" -> score(player);
                case "history" -> history(player);
                case "river" -> showRiver(player,-1);
            }
            return;
        }
        var h=hands.get(id);
        String state=deal.finished()?"已结束":h==null?"暂离":(h.side+1)+"号 · "+(deal.managed(h.side)?"托管中":"手动");
        Component text=Component.text(deal.rules().title()+" · 第"+deal.number()+"/"+settings.rounds()+"局 · "+state,NamedTextColor.GOLD);
        int i=0;
        for (var button:buttons.values()) {
            if (i++%3==0) text=text.append(Component.newline());
            text=text.append(button);
        }
        if (!deal.ended()) text=text.append(Component.text("\n"+settings.text("menu"),NamedTextColor.GRAY));
        player.sendMessage(text);
        if (h!=null && flight==null) sendMenu(deal,h);
    }

    private boolean canAutoWin(Hand hand) {
        return settings.autoWin() && (hand.player==null || hand.player.hasPermission("acmahjong.autowin"));
    }

    private void setAutoWin(UUID id,DealRound deal,Hand hand,boolean enable) {
        if (enable) autoWin.add(id);
        else autoWin.remove(id);
        if (enable && flight==null) submitWin(deal,hand);
    }

    private void enableAuto(DealRound deal,Hand hand) {
        if (deal.turn()==hand.side) {
            manualEvent=deal.token();
            manualDeadline=ticks+discardTicks;
        }
        hand.refresh();
        takeOver(deal,hand.side);
        if (deal.turn()==hand.side) automaticDelay=Math.min(automaticDelay,manualDeadline-ticks);
    }

    private List<String> names() {
        var names=new ArrayList<String>();
        for (int i=1;i<=4;i++) names.add(i+"号 机器人");
        for (int s=0;s<4;s++) if (participants[s]!=null) {
            int side=s;
            boolean present=hands.values().stream().anyMatch(h -> h.side==side);
            names.set(s,(s+1)+"号 "+participants[s]+(present || !viewers.isEmpty()?"":reserved.containsValue(s)?"(暂离)":"(代打)"));
        }
        return names;
    }

    private Set<UUID> participants() {
        if (!viewers.isEmpty()) return viewers;
        var ids=new HashSet<>(hands.keySet());
        ids.addAll(reserved.keySet());
        return ids;
    }

    boolean voting() { return vote!=null; }

    boolean needsVote() {
        return round instanceof DealRound d && !d.finished() && participants().size()>1;
    }

    private void tellVoters(Component message) {
        for (UUID id:participants()) {
            Player player=plugin.getServer().getPlayer(id);
            if (player!=null) player.sendMessage(message);
        }
    }

    private void cancelVote(String reason) {
        if (vote==null) return;
        vote=null;
        tellVoters(Component.text(reason,NamedTextColor.YELLOW));
    }

    void offerVote(Player player) {
        if (vote==null || !vote.pending(player.getUniqueId())) return;
        String cmd="/acmahjong vote "+vote.token+" ";
        player.sendMessage(Component.text("解散本场？未完成局作废，保留已结算积分。剩余 "+vote.seconds()+" 秒，牌局继续。",NamedTextColor.YELLOW)
                .append(Component.text(" [同意]",NamedTextColor.GREEN).clickEvent(ClickEvent.runCommand(cmd+"yes")))
                .append(Component.text(" [拒绝]",NamedTextColor.RED).clickEvent(ClickEvent.runCommand(cmd+"no"))));
    }

    void requestVote(Player player) {
        if (openingBusy(player)) return;
        if (!(round instanceof DealRound d) || d.finished()) {
            player.sendMessage("当前没有可解散的对局。");
            return;
        }
        if (vote!=null) {
            player.sendMessage("已有解散投票，同意 "+vote.count()+"/"+vote.voters.size()+"，剩余 "+vote.seconds()+" 秒。");
            offerVote(player);
            return;
        }
        if (!participants().contains(player.getUniqueId())) return;
        vote=new DissolveVote(participants(),player.getName());
        tellVoters(Component.text(player.getName()+" 发起解散，需 "+vote.voters.size()+" 位真人全部同意。",NamedTextColor.GOLD));
        for (UUID id:vote.voters) {
            Player voter=plugin.getServer().getPlayer(id);
            if (voter!=null && !hands.containsKey(id)) offerVote(voter);
        }
    }

    void castVote(Player player,String token,boolean yes) {
        if (round instanceof DealRound d && d.finished()) cancelVote("全场已结束，投票已关闭。");
        var result=vote==null ? DissolveVote.Result.INVALID : vote.cast(player.getUniqueId(),token,yes);
        switch (result) {
            case INVALID -> player.sendMessage("投票已失效或你已投过票。");
            case DECLINED -> cancelVote("有人拒绝解散，本场继续。");
            case PENDING -> tellVoters(Component.text("解散投票 · 已同意 "+vote.count()+"/"+vote.voters.size()));
            case APPROVED -> {
                vote=null;
                dissolve((DealRound)round);
                tellVoters(Component.text("全体同意，本场已解散。未完成局不计分。",NamedTextColor.GOLD));
                for (UUID id:participants()) {
                    Player voter=plugin.getServer().getPlayer(id);
                    if (voter!=null && !hands.containsKey(id)) score(voter);
                }
            }
        }
    }

    private void dissolve(DealRound deal) {
        deal.dissolve();
        clearRound();
        endParticipation();
        round=deal;
        settled=true;
        refreshTable();
        updateBoard();
    }

    private static Component riverButton(String label,int seat) {
        return Component.text(label,NamedTextColor.AQUA).clickEvent(ClickEvent.runCommand(
                seat<0?"/acmahjong river":"/acmahjong river "+(seat+1)));
    }

    void showRiver(Player player,int seat) {
        if (openingBusy(player)) return;
        if (!(round instanceof DealRound deal) || deal.dissolved()) {
            player.sendMessage("当前没有可查看的牌河。");
            return;
        }
        Component text=riverText(deal,seat);
        if (seated(player) || reserved(player) || canReview(player)) text=text.append(Component.newline()).append(menuLink());
        player.sendMessage(text);
    }

    private List<DealRound.Drop> visibleDrops(DealRound deal) {
        var drops=deal.drops();
        return flight!=null && flight.age<7 ? drops.subList(0,drops.size()-1) : drops;
    }

    private Component riverText(DealRound deal,int seat) {
        var drops=visibleDrops(deal);
        Component text=Component.text("第"+deal.number()+"局 · 牌河  ",NamedTextColor.GOLD)
                .append(riverButton("[四家]",-1)).append(riverButton(" [刷新]",seat));
        if (drops.isEmpty()) return text.append(Component.text("\n尚无人出牌",NamedTextColor.GRAY));
        var last=drops.getLast();
        text=text.append(Component.text("\n最近出牌  "+(last.side()+1)+"号 "+TileModels.label(last.tile())
                +(last.claim().isEmpty()?"":" → "+last.claim()),NamedTextColor.YELLOW));
        for (int side=0;side<4;side++) {
            if (seat>=0 && seat!=side) continue;
            text=text.append(Component.newline()).append(riverButton("["+(side+1)+"号] ",side));
            int count=0;
            for (var drop:drops) {
                if (drop.side()!=side) continue;
                if (count++>0 && count%7==1) text=text.append(Component.text("\n       "));
                String label=TileModels.label(drop.tile());
                boolean claimed=!drop.claim().isEmpty();
                String suffix=claimed ? (seat<0?"*":"→"+drop.claim()) : "";
                var color=claimed ? NamedTextColor.GRAY : drop==last ? NamedTextColor.YELLOW : NamedTextColor.WHITE;
                Component tile=Component.text(label+suffix+" ",color);
                if (claimed) tile=tile.hoverEvent(Component.text(label+" → "+drop.claim()));
                text=text.append(tile);
            }
            if (count==0) text=text.append(Component.text("—",NamedTextColor.GRAY));
        }
        return text.append(Component.text(seat<0?"\n* 已被取走，点座位看去向":"\n按出牌先后排列，箭头表示去向",NamedTextColor.GRAY));
    }

    void score(Player player) {
        if (openingBusy(player)) return;
        if (!(round instanceof DealRound deal)) { player.sendMessage("当前没有正式牌局。"); return; }
        if (flight!=null) { player.sendMessage("请等待出牌动画结束。"); return; }
        var lines=deal.scores(names());
        var text=Component.text(deal.rules().title()+"  ·  "+lines.getFirst(),NamedTextColor.GOLD);
        for (int i=1;i<lines.size();i++) text=text.append(Component.text("\n"+lines.get(i),
                i==1 ? NamedTextColor.YELLOW : NamedTextColor.WHITE));
        if (deal.ended() && hosts(player) && !deal.finished()) {
            text=text.append(Component.text("\n[下一局]",NamedTextColor.GREEN)
                    .clickEvent(ClickEvent.runCommand("/acmahjong next "+deal.token())));
        }
        if (deal.ended()) text=text.append(Component.text("  [查看战绩]",NamedTextColor.AQUA)
                .clickEvent(ClickEvent.runCommand("/acmahjong history")));
        if (deal.finished()) text=text.append(Component.text("\n全场结束 · 桌主可 reset 后重新开场",NamedTextColor.GOLD));
        player.sendMessage(text.append(Component.newline()).append(menuLink()));
    }

    void history(Player player) {
        if (openingBusy(player)) return;
        if (!(round instanceof DealRound deal) || flight!=null) { player.sendMessage("当前无法查看战绩。"); return; }
        var lines=deal.history(names());
        player.sendMessage(Component.text(String.join("\n",lines),NamedTextColor.AQUA).append(Component.newline()).append(menuLink()));
    }

    private void finishDeal(DealRound deal) {
        if (settled) return;
        settled=true;
        if (deal.finished()) {
            cancelVote("全场已结束，投票已关闭。");
            endParticipation();
        }
        clearZoom();
        lastMove="";
        automaticDelay=0;
        var score=deal.result();
        score.winningSeats().forEach(seat -> {
            // Publish separate face-up copies only after the engine confirms a winner.
            for (var back:backs[seat]) back.setItemStack(ItemStack.empty());
            for (var hand:hands.values()) if (hand.side==seat)
                hand.faces.forEach(face -> face.setItemStack(ItemStack.empty()));
            var row=deal.revealHand(seat);
            revealAge=0;
            for (int i=0;i<row.size();i++) {
                double x=(i-(row.size()-1)*.5)*.19;
                if (!settings.animations()) {
                    flatMarker(row.get(i),at(x,1.067,1.84,seat),.25f);
                    continue;
                }
                var face=display(row.get(i),at(x,HandLayout.HEIGHT,1.84,seat),.25f,false);
                face.setBrightness(FOCUS);
                face.setInterpolationDuration(6);
                face.setTeleportDuration(6);
                markers.add(face);
                reveal.add(face);
            }
            call(seat,"胡", "block.note_block.bell",1.5f);
        });
        String subtitle=score.winningSeats().isEmpty()?"流局":String.join("、",score.winningSeats().stream().map(names()::get).toList());
        for (var h:hands.values()) if (h.player!=null) {
            var player=h.player;
            player.showTitle(net.kyori.adventure.title.Title.title(
                    Component.text(ScoreboardText.outcome(score),NamedTextColor.GOLD),
                    Component.text(subtitle+" · 本局 "+ScoreboardText.signed(score.deltas().get(h.side)),NamedTextColor.WHITE)));
            if (settings.sounds()) player.playSound(centre,!score.winningSeats().isEmpty()?"entity.player.levelup":"block.note_block.chime",.6f,1f);
            h.panel(deal);
        }
    }

    private void animateReveal() {
        if (reveal.isEmpty()) return;
        // Spawn upright first. Tip each pair face-up on subsequent server ticks.
        for (int n=0;n<2 && revealAge<reveal.size();n++) {
            var face=reveal.get(revealAge++);
            face.setInterpolationDelay(0);
            face.setTransformationMatrix(new Matrix4f().rotateX((float)Math.PI/2).scale(.25f));
            plugin.scheduler.move(face,face.getLocation().subtract(0,HandLayout.HEIGHT-1.067,0));
        }
        if (revealAge==reveal.size()) reveal.clear();
    }

    boolean next(String event) {
        if (vote!=null || !settled || flight!=null || !(round instanceof DealRound deal)) return false;
        var next=deal.next(event==null?deal.token():event,java.util.concurrent.ThreadLocalRandom.current().nextLong());
        if (next==null) return false;
        clearRound();
        beginDeal(next);
        return true;
    }

    private void clearZoom() {
        for (Hand hand:hands.values()) hand.zoom=null;
        zooms.forEach(Entity::remove);
        zooms.clear();
        zoomTicks=0;
    }

    // Only a committed public discard or an announced pung upgrade may appear here.
    private void enlarge(int source,String id) {
        clearZoom();
        for (Hand hand:hands.values()) if (hand.side!=source) {
            var face=display(id,at(0,2.01,.48,hand.side),.54f,true);
            face.setBrightness(FOCUS);
            zooms.add(face);
            hand.zoom=face;
            hand.compact=false;
            hand.positionZoom(hand.extraButtons.size()>1 || hand.detail!=null);
            if (hand.player!=null) showPrivate(hand.player,face);
        }
        zoomTicks=34;
    }

    private void call(int seat,String action,String key,float pitch) {
        call=action;
        callSeat=seat;
        callUntil=ticks+30;
        sound(key,pitch);
        updateBoard();
    }

    private void meldFeedback(DealRound deal,int seat) {
        // Compare confirmed kinds only: a pending added kong can still be robbed.
        while (displayedMelds.size()<=seat) displayedMelds.add(List.of());
        var kinds=deal.melds(seat).stream().map(Meld::kind).toList();
        var before=displayedMelds.set(seat,kinds);
        for (int i=0;i<kinds.size();i++) {
            if (i<before.size() && before.get(i)==kinds.get(i)) continue;
            switch (kinds.get(i)) {
                case CHOW -> call(seat,"吃","block.note_block.flute",1.45f);
                case PUNG -> call(seat,"碰","block.note_block.xylophone",1f);
                case OPEN_KONG, ADDED_KONG, CONCEALED_KONG -> call(seat,"杠","block.anvil.land",1.65f);
            }
        }
    }

    private void renderGroups(DealRound deal) {
        groups.forEach(Entity::remove);
        groups.clear();
        for (int seat=0;seat<4;seat++) {
            meldFeedback(deal,seat);
            double x=-1.13;
            for (var meld:deal.melds(seat)) {
                for (var tile:meld.tiles()) {
                    String id=meld.kind()==Meld.Kind.CONCEALED_KONG ? "back" : TileModels.id(tile);
                    var face=display(id,at(x,1.047,1.30,seat),.145f,false);
                    face.setTransformationMatrix(new Matrix4f().rotateX((float)Math.PI/2).scale(.145f));
                    face.setBrightness(FOCUS);
                    groups.add(face);
                    x+=.108;
                }
                x+=.042;
            }
        }
    }

    private void prompt(DealRound deal) {
        responseTicks=deal.botOnlyResponse()?16:deal.waiting()?settings.response()*20:0;
        discardTicks=deal.manual(deal.turn())?settings.discard()*20:0;
        automaticDelay=deal.turn()>=0 && discardTicks==0 ? (host==null?10:22) : 0;
        updateBoard();
        if (deal.ended()) { finishDeal(deal); return; }
        for (var hand:hands.values()) {
            if (submitWin(deal,hand)) return;
        }
        for (var hand:hands.values()) notifyActions(deal,hand);
    }

    // A resolved batch refreshes the table and prompts the next state exactly once.
    private boolean submitWin(DealRound deal,Hand hand) {
        if (hand.player==null || !autoWin.contains(hand.player.getUniqueId())
                || hand.player.getVehicle()!=hand.mount) return false;
        if (!settings.autoWin() || !hand.player.hasPermission("acmahjong.autowin")) {
            autoWin.remove(hand.player.getUniqueId());
            return false;
        }
        int revision=deal.revision();
        if (!deal.chooseWin(hand.side,deal.token())) return false;
        hand.player.sendMessage(settings.text("win-submitted"));
        if (revision==deal.revision()) return false;
        afterDecision(deal);
        return true;
    }

    private void notifyActions(DealRound deal,Hand hand) {
        if (hand.player==null) return;
        hand.panel(deal);
        if (!deal.menu(hand.side).isEmpty() && settings.sounds()) hand.player.playSound(centre,"block.note_block.bell",.55f,1.3f);
    }

    private void sendMenu(DealRound deal,Hand hand) {
        var menu=deal.menu(hand.side);
        if (menu.isEmpty() || hand.player==null) return;
        var line=Component.text(deal.waiting()?lastMove+" · 剩余"+((responseTicks+19)/20)+"秒 ":"本回合可选 ",NamedTextColor.YELLOW);
        for (int i=0;i<menu.size();i++) {
            var button=Component.text(" ["+menu.get(i).label()+"] ",NamedTextColor.AQUA)
                    .clickEvent(ClickEvent.runCommand("/acmahjong choose "+deal.token()+" "+i));
            line=line.append(button);
        }
        hand.player.sendMessage(line.append(menuLink()));
        if (settings.sounds()) hand.player.playSound(centre,"block.note_block.bell",.55f,1.3f);
    }

    private int remainingTime(DealRound deal) {
        return deal.token().equals(manualEvent) ? Math.max(1,manualDeadline-ticks) : settings.discard()*20;
    }

    boolean resume(Player player) {
        if (opening!=null) return false;
        Hand hand=hands.get(player.getUniqueId());
        if (hand==null || player.getVehicle()!=hand.mount || !(round instanceof DealRound deal)
                || !deal.resume(hand.side)) return false;
        player.sendMessage(settings.text("resume"));
        if (flight==null && deal.turn()==hand.side) {
            automaticDelay=0;
            discardTicks=remainingTime(deal);
            if (!submitWin(deal,hand)) notifyActions(deal,hand);
        }
        return true;
    }

    private void notifyTimeout(Hand hand,DealRound deal,String action) {
        if (hand.player==null) return;
        if (deal.managed(hand.side)) {
            hand.player.sendMessage(Component.text(action+"。连续两次超时，已自动托管。",NamedTextColor.YELLOW)
                    .append(Component.text("[解除托管]",NamedTextColor.AQUA)
                            .clickEvent(ClickEvent.runCommand("/acmahjong resume"))));
        } else hand.player.sendMessage(action+"。再次超时将自动托管，手动操作可清零。");
    }

    boolean choose(Player player,String token,int index) {
        var hand=hands.get(player.getUniqueId());
        if (hand==null || hand.mount!=player.getVehicle() || opening!=null || flight!=null || !(round instanceof DealRound deal)) return false;
        return submitChoice(hand,deal,token,index);
    }

    private boolean submitChoice(Hand hand,DealRound deal,String token,int index) {
        if (round!=deal || flight!=null || opening!=null || !deal.manual(hand.side)) return false;
        int rev=deal.revision();
        if (!deal.choose(hand.side,token,index)) return false;
        hand.clearPanel();
        if (rev!=deal.revision()) afterDecision(deal);
        else if (hand.player!=null) hand.player.sendActionBar(Component.text("已选择，等待其他玩家。",NamedTextColor.GREEN));
        return true;
    }

    private void afterDecision(DealRound deal) {
        clearZoom();
        var notices=deal.winNotices();
        if (!notices.isEmpty()) {
            announce(String.join("，",notices));
            if (!deal.ended()) sound("entity.player.levelup",1.3f);
        }
        int count=0;
        for (int s=0;s<4;s++) count+=deal.riverSize(s);
        if (river.size()>count) river.removeLast().remove();
        if (deal.robbing()) {
            lastMove="座位 "+(deal.actor()+1)+" 申请补杠 "+TileModels.label(deal.offered());
            enlarge(deal.actor(),deal.offered());
        } else if (deal.turn()>=0) lastMove="";
        renderGroups(deal);
        refreshTable();
        prompt(deal);
    }

    private void clearMarkers() {
        opening=null;
        clearDice();
        displayedMelds.clear();
        callSeat=-1;
        reveal.clear();
        clearZoom();
        responseTicks=discardTicks=0;
        groups.forEach(Entity::remove);
        groups.clear();
        markers.forEach(Entity::remove);
        markers.clear();
        Arrays.fill(flowerCounts,0);
        automaticDelay=0;
    }

    void gallery(Player player,int page) {
        var hand=hands.get(player.getUniqueId());
        if (round!=null) { player.sendMessage("请桌主先重置练习，再查看牌面。"); return; }
        hand.page=page;
        hand.refresh();
        player.sendMessage("牌面预览 "+page+"/3 · "+List.of("万子＋花季","筒子＋风箭＋春","条子＋花季").get(page-1)+" · 空手瞄准查看牌名。");
    }

    void start(Player player) {
        Hand first=hands.get(player.getUniqueId());
        if (first==null) { player.sendMessage("桌主请先入座。"); return; }
        if (round!=null) { player.sendMessage("请先 /acmahjong reset 重置练习。"); return; }
        hands.values().forEach(h -> h.page=0);
        hands.values().forEach(Hand::clearExtras);
        round=new PracticeRound(hands.values().stream().map(h -> h.side).toList(),first.side);
        refreshTable();
        announce("样牌练习 · 空手左键选牌，再点取消，按 F 确认出牌。"+turnMessage());
    }

    private void clearRound() {
        lobbyId=UUID.randomUUID().toString();
        vote=null;
        viewers=Set.of();
        manualEvent=null;
        if (settled) for (var hand:hands.values()) if (hand.player!=null) hand.player.clearTitle();
        settled=false;
        flight=null;
        hands.values().forEach(h -> h.page=0);
        lastMove="";
        round=null;
        hands.values().forEach(Hand::clearExtras);
        hands.values().forEach(Hand::clearPanel);
        clearMarkers();
        river.forEach(Entity::remove);
        river.clear();
    }

    void reset() {
        selectedRules=MahjongRules.standard();
        autoWin.clear();
        tableId=UUID.randomUUID().toString().substring(0,8);
        retries.clear();
        reserved.clear();
        Arrays.fill(participants,null);
        emptyTicks=0;
        clearRound();
        settings=pending;
        if (site!=null && !hands.containsKey(host)) releaseHost();
        refreshTable();
        updateBoard();
        announce(settings.text("reset"));
    }

    private void discard(Hand hand,TableRound.Discard move,List<String> before) {
        if (hand!=null) hand.clearPanel();
        if (settings.animations()) {
            flight=new Flight(hand,move,before);
            return;
        }
        int slot=move.position();
        var end=at((slot%6-2.5)*.19,1.067,.77+(slot/6)*.265,move.side());
        var tile=display(move.tile(),end,.25f,false);
        tile.setTransformationMatrix(new Matrix4f().rotateX((float)Math.PI/2).scale(.25f));
        river.add(tile);
        lastMove="座位 "+(move.side()+1)+" 打出 "+TileModels.label(move.tile());
        if (round instanceof DealRound) enlarge(move.side(),move.tile());
        sound("block.bamboo_wood.place",1.45f);
        refreshTable();
        if (round instanceof DealRound deal) prompt(deal);
    }

    // One timeline per table. Reset/clear drops it; there are no delayed callbacks
    // that could write to a later round. Only a committed discard becomes public.
    private final class Flight {
        final ItemDisplay tile;
        final Location end, apex;
        final Hand next;
        final int drawSlot;
        final TableRound.Discard discard;
        int age;

        Flight(Hand source,TableRound.Discard move,List<String> before) {
            discard=move;
            int slot=move.position();
            end=at((slot%6-2.5)*.19,1.067,.77+(slot/6)*.265,move.side());
            Location from=source==null ? tileAt(move.side(),round.hand(move.side()).size(),false) : tileAt(source.side,source.selected,true);
            apex=from.clone().add(end.toVector().subtract(from.toVector()).multiply(.5));
            apex.setY(centre.getY()+1.48);
            tile=display(move.tile(),from,.25f,false);
            river.add(tile);
            next=hands.values().stream().filter(h -> h.side==round.turn()).findFirst().orElse(null);
            drawSlot=next==null ? -1 : round.hand(next.side).size()-1;
            backs[move.side()][source==null?round.hand(move.side()).size():before.size()-1].setItemStack(ItemStack.empty());
            lastMove="座位 "+(move.side()+1)+" 打出 "+TileModels.label(move.tile());
            if (source==null) return;
            source.focus(-1);
            // Reuse the discarded private display as the vacant draw slot. Move
            // surviving displays with their original texture, including duplicates.
            var original=List.copyOf(source.faces);
            var vacant=original.get(source.selected);
            vacant.setItemStack(ItemStack.empty());
            List<Integer> order=new ArrayList<>();
            for (int i=0;i<before.size();i++) if (i!=source.selected) order.add(i);
            order.sort(Comparator.comparingInt(i -> round.sortKey(before.get(i))));
            source.selected=source.selectedRevision=-1;
            source.faces.clear();
            for (int i=0;i<order.size();i++) {
                var face=original.get(order.get(i));
                source.faces.add(face);
                face.setTeleportDuration(5);
                plugin.scheduler.move(face,tileAt(source.side,i,false));
            }
            source.faces.add(vacant);
            source.faces.addAll(original.subList(before.size(),original.size()));
        }

        void advance() {
            switch (++age) {
                case 1 -> {
                    tile.setTeleportDuration(3);
                    plugin.scheduler.move(tile,apex);
                    tile.setInterpolationDuration(6);
                    tile.setInterpolationDelay(0);
                    tile.setTransformationMatrix(new Matrix4f().rotateX((float)Math.PI/2).scale(.25f));
                }
                case 4 -> plugin.scheduler.move(tile,end);
                case 7 -> {
                    if (round instanceof DealRound) enlarge(discard.side(),discard.tile());
                    if (settings.sounds() && host!=null) for (Player viewer:centre.getWorld().getPlayers()) {
                        if (plugin.scheduler.owns(viewer) && near(viewer.getLocation())) viewer.playSound(end,"block.bamboo_wood.place",.55f,1.45f);
                    }
                    if (next!=null && hands.containsValue(next)) {
                        var face=next.faces.get(drawSlot);
                        face.setTeleportDuration(0);
                        plugin.scheduler.move(face,at(HandLayout.offset(drawSlot),1.39,1.46,next.side));
                        face.setItemStack(items.get(round.hand(next.side).get(drawSlot)));
                        backs[next.side][drawSlot].setItemStack(items.get("back"));
                    }
                }
                case 8 -> {
                    if (next!=null && hands.containsValue(next)) {
                        var face=next.faces.get(drawSlot);
                        face.setTeleportDuration(3);
                        plugin.scheduler.move(face,tileAt(next.side,drawSlot,false));
                        if (settings.sounds() && next.player!=null) next.player.playSound(centre,"block.bamboo_wood.hit",.45f,1.7f);
                    }
                }
                case 11 -> {
                    refreshTable();
                    flight=null;
                    if (round instanceof DealRound deal) prompt(deal);
                }
            }
        }
    }

    void tick() {
        if (plugin.scheduler.folia()) {
            for (var row:List.copyOf(hands.values()))
                if (row.player!=null && !plugin.scheduler.owns(row.player)) detach(row.player,true);
        }
        ticks++;
        if (vote!=null && round instanceof DealRound d && d.finished()) cancelVote("全场已结束，投票已关闭。");
        if (vote!=null && vote.tick()) cancelVote("解散投票超时，未获全体同意，本场继续。");
        if (hands.isEmpty() && settled && round instanceof DealRound deal) {
            emptyTicks++;
            if (reserved.isEmpty() && !deal.finished() && emptyTicks>=60) {
                emptyTicks=0;
                next(deal.token());
            }
        } else emptyTicks=0;
        if (opening!=null) {
            advanceOpening((DealRound)round);
            return;
        }
        if (round instanceof SichuanTable sc) {
            int revision=sc.revision();
            sc.tick();
            if (sc.deal!=null && sc.opening.phase()==SichuanOpening.Phase.READY) {
                sc.deal.begin(sc.opening);
                round=sc.deal;
                revealDeal(sc.deal);
                return;
            }
            if (sc.revision()!=revision) refreshTable();
            if (ticks%2==0) hands.values().forEach(Hand::hint);
            if (ticks%5==0) updateBoard();
            return;
        }
        animateReveal();
        if (zoomTicks>0 && !(round instanceof DealRound d && d.waiting()) && --zoomTicks==0) clearZoom();
        if (flight!=null) flight.advance();
        else if (round instanceof DealRound deal && deal.waiting() && --responseTicks==0) {
            var expired=deal.expireResponses(deal.token());
            for (Hand hand:hands.values()) if (expired.contains(hand.side)) notifyTimeout(hand,deal,"响应超时，已过");
            afterDecision(deal);
        }
        else if (round instanceof DealRound deal && deal.turn()>=0) {
            if (discardTicks>0 && --discardTicks==0) automaticTurn(deal,true);
            else if (automaticDelay>0 && --automaticDelay==0) automaticTurn(deal,false);
        }
        warnDiscard();
        if (ticks%5==0 || (discardTicks>0 && discardTicks%20==0) || (responseTicks>0 && responseTicks%20==0)) updateBoard();
        if (ticks%2==0) hands.values().forEach(Hand::hint);
    }

    private void automaticTurn(DealRound deal,boolean timeout) {
        int seat=deal.turn();
        var before=deal.hand(seat);
        Hand hand=hands.values().stream().filter(h -> h.side==seat).findFirst().orElse(null);
        int slot=timeout ? deal.automaticSlot() : -1;
        var move=timeout ? deal.expireDiscard(seat,deal.revision()) : deal.botTurn(deal.revision());
        if (move==null) { afterDecision(deal); return; }
        if (hand!=null) {
            if (timeout) notifyTimeout(hand,deal,"出牌超时，已打出"+TileModels.label(move.tile()));
            hand.selected=timeout ? slot : before.lastIndexOf(move.tile());
        }
        discard(hand,move,before);
    }

    boolean play(Player player) {
        Hand hand=hands.get(player.getUniqueId());
        if (round==null || hand==null || player.getVehicle()!=hand.mount) return false;
        if (opening!=null || flight!=null || round.turn()!=hand.side || hand.selected<0) return true;
        var before=round.hand(hand.side);
        var move=round.play(hand.side,hand.selected,hand.selectedRevision);
        if (move!=null) discard(hand,move,before);
        return true;
    }

    void seat(Player player,int side) {
        if (!local() || !plugin.scheduler.owns(player) || !player.isOnline() || player.isDead()) return;
        if (site!=null && round!=null && idle()) reset();
        if (round!=null) { player.sendMessage("练习中，请等桌主重置后再入座或换座。"); return; }
        mount(player,side,false);
    }

    void rejoin(Player player) {
        if (!local()) {
            player.sendMessage(ChatGuide.hint("请回到原桌 8 格内并离开载具。  ").append(ChatGuide.rejoin()));
            return;
        }
        UUID id=player.getUniqueId();
        retries.remove(id);
        Integer side=reserved.get(player.getUniqueId());
        if (side==null || !(round instanceof DealRound || round instanceof SichuanTable)) return;
        if (opening!=null || flight!=null) {
            // Do not restore a private row until the presentation is complete.
            String session=tableId;
            Object token=new Object();
            retries.put(id,token);
            plugin.scheduler.player(player,11L,() -> {
                if (local() && session.equals(tableId) && retries.remove(id,token)
                        && side.equals(reserved.get(id)) && !seated(player)) rejoin(player);
            });
            return;
        }
        if (!near(player.getLocation()) || player.isInsideVehicle() || player.isDead()) {
            player.sendMessage(ChatGuide.hint("请回到原桌 8 格内并离开载具。  ").append(ChatGuide.rejoin()));
            return;
        }
        mount(player,side,true);
    }

    // A marker has zero height. The player attachment is 0.60 above the feet.
    // Measure support from the floor, independently of the passenger attachment.
    private Location anchor(int side) {
        Location pos=at(0,.62,SEAT,side);
        pos.setYaw(physical(side)*90+180);
        pos.setPitch(24);
        return pos;
    }

    private boolean safeFloor(Player player,Location floor) {
        return plugin.scheduler.owns(floor) && floor.isChunkLoaded()
                && floor.clone().subtract(0,.1,0).getBlock().isSolid()
                && floor.getBlock().isPassable() && !floor.getBlock().isLiquid()
                && floor.clone().add(0,1,0).getBlock().isPassable() && !player.collidesAt(floor);
    }

    private void ensureSafeExit(Player player,int side) {
        if (player.isDead() || player.isInsideVehicle() || seated(player) || !local()) return;
        Location here=player.getLocation(), floor=at(0,0,SEAT,side);
        if (here.getWorld()!=floor.getWorld() || here.distanceSquared(floor)>2.25
                || (here.getY()>=floor.getY() && !player.collidesAt(here))) return;
        for (int offset:new int[]{0,1,-1}) {
            Location exit=at(offset,0,SEAT,side);
            if (!safeFloor(player,exit)) continue;
            exit.setDirection(here.getDirection());
            player.teleportAsync(exit);
            return;
        }
    }

    private ArmorStand spawnSeat(Location pos) {
        return pos.getWorld().spawn(pos,ArmorStand.class,e -> {
            e.setPersistent(false); e.setGravity(false); e.setInvisible(true);
            e.setInvulnerable(true); e.setMarker(true); e.setSilent(true);
        });
    }

    private void traceSeat(Hand hand,String action) {
        if (!Boolean.getBoolean("acmahjong.seatDebug") || hand.player==null || !plugin.scheduler.owns(hand.player)) return;
        plugin.getLogger().info("[Seat] table="+tableId+" seat="+(hand.side+1)+" action="+action
                +" count="+hands.size()+" mounted="+(hand.mount!=null && hand.player.getVehicle()==hand.mount)
                +" valid="+(hand.mount!=null && hand.mount.isValid())+" exit="+hand.intentionalExit
                +" relativeY="+Math.round((hand.player.getLocation().getY()-centre.getY())*100)/100.0);
    }

    // Both dismount callbacks and periodic checks may observe the same loss.
    // Keep the original hand and host during one local lobby recovery only.
    private void checkSeat(Hand hand) {
        Player player=hand.player;
        UUID id=player.getUniqueId();
        if (hands.get(id)!=hand || !hand.lostSeat()) return;
        traceSeat(hand,"失去骑乘");
        if (!plugin.scheduler.owns(player) || !player.isOnline() || player.isDead()) {
            detach(player,true);
            return;
        }
        Location floor=at(0,0,SEAT,hand.side);
        if (round==null && !hand.retried && !hand.intentionalExit && !player.isSneaking()
                && !player.isInsideVehicle() && player.getWorld()==floor.getWorld()
                && player.getLocation().distanceSquared(floor)<.81 && safeFloor(player,floor)) {
            hand.retried=true;
            if (hand.mount==null || !hand.mount.isValid()) hand.mount=spawnSeat(anchor(hand.side));
            if (hand.mount.isValid() && hand.mount.getWorld()==floor.getWorld() && hand.mount.getPassengers().isEmpty()
                    && hand.mount.getLocation().distanceSquared(anchor(hand.side))<.01
                    && hand.mount.addPassenger(player) && !hand.lostSeat()) {
                traceSeat(hand,"恢复骑乘");
                return;
            }
        }
        if (hands.get(id)!=hand) return;
        if (round==null) {
            detach(player,true);
            player.sendMessage(Component.text("已离座，空手右键空椅可重新入座。",NamedTextColor.YELLOW));
        } else watch(player);
    }

    private void mount(Player player,int side,boolean returning) {
        UUID id=player.getUniqueId();
        Hand old=hands.get(id);
        if (hands.values().stream().anyMatch(h -> h!=old && h.side==side)) {
            player.sendMessage(ChatGuide.warning("该座位已有人，请选择其他座位。"));
            return;
        }
        Location pos=anchor(side);
        if (!near(player.getLocation()) || !safeFloor(player,at(0,0,SEAT,side))
                || (player.isInsideVehicle() && (old==null || player.getVehicle()!=old.mount))) {
            player.sendMessage(ChatGuide.warning("请靠近样桌、离开其他载具，并检查座位上下是否有空间及实心地面。"));
            return;
        }
        // A lobby seat change must not transfer the host to another guest.
        if (old!=null) {
            hands.remove(id);
            old.remove();
        }
        Hand hand=new Hand(player,side);
        hands.put(id,hand);
        boolean ok=false;
        try {
            hand.mount=spawnSeat(pos);
            if (!hand.mount.isValid() || hands.get(id)!=hand || !player.isOnline()
                    || player.isDead() || !plugin.scheduler.owns(player) || !near(player.getLocation())
                    || !hand.mount.addPassenger(player) || player.getVehicle()!=hand.mount) {
                player.sendMessage(ChatGuide.warning("入座失败，请重试。"));
                return;
            }
            plugin.scheduler.face(player,pos);
            hand.draw();
            if (returning && round instanceof SichuanTable sc) {
                hand.refresh();
                sc.resume(side);
                reserved.remove(id);
                hand.openingPanel(sc);
                ok=true;
                return;
            }
            if (returning) {
                var deal=(DealRound)round;
                hand.refresh();
                if (settled && !deal.dissolved() && deal.result().winningSeats().contains(side))
                    hand.faces.forEach(face -> face.setItemStack(ItemStack.empty()));
                reserved.remove(id);
                emptyTicks=0;
                if (hands.size()==1 && (!reserved.containsKey(host) || plugin.getServer().getPlayer(host)==null)) host=id;
                deal.resume(side);
                ok=true;
                player.sendMessage(ChatGuide.hint("已回到 "+(side+1)+" 号座位，下一次操作由你接手。"+(hosts(player)?"你是桌主。":"")));
                if (settled) score(player);
                else if (flight==null && deal.turn()==side) {
                    automaticDelay=0;
                    discardTicks=remainingTime(deal);
                    if (!submitWin(deal,hand)) notifyActions(deal,hand);
                }
                return;
            }
            ok=true;
            if (site!=null && host==null) {
                host=id;
            }
            lobbyId=UUID.randomUUID().toString();
            hand.lobbyPanel(id);
            hand.updateExtras(id,null);
            seatGuide(player,hand);
            traceSeat(hand,"入座");
        } finally {
            if (!ok && hands.remove(id,hand)) {
                if (round==null) lobbyId=UUID.randomUUID().toString();
                hand.remove();
                if (site!=null && id.equals(host)) releaseHost();
            }
        }
    }

    void leave(Player player) { detach(player,false); }

    void watch(Player player) {
        detach(player,true);
        if (round instanceof DealRound d && d.finished()) return;
        if (reserved(player)) {
            player.sendMessage(Component.text("已保留 "+(reserved.get(player.getUniqueId())+1)+" 号座位，机器人暂时代打。空手右键原椅回座。",NamedTextColor.YELLOW)
                    .append(Component.text("[回到原座]",NamedTextColor.AQUA)
                            .clickEvent(ClickEvent.runCommand("/acmahjong rejoin"))));
            player.sendMessage(menuLink());
            if (hosts(player)) player.sendMessage(ChatGuide.hint("你仍是桌主。"));
        } else player.sendMessage(ChatGuide.hint("已离座，可空手右键空椅入座。"));
    }

    private void detach(Player player,boolean temporary) {
        UUID id=player.getUniqueId();
        Hand hand=hands.remove(id);
        if (hand==null) return;
        traceSeat(hand,"离座");
        hand.remove();
        if (round instanceof SichuanTable sc) {
            if (temporary) reserveSeat(id,hand.side);
            else if (id.equals(host)) releaseHost();
            sc.away(hand.side);
            return;
        }
        if (!(round instanceof DealRound deal)) {
            if (round!=null) reset();
            else lobbyId=UUID.randomUUID().toString();
            if (site!=null && id.equals(host)) releaseHost();
            return;
        }
        if (deal.finished()) {
            player.sendMessage(exitMessage(deal));
            if (site!=null && id.equals(host)) releaseHost();
            return;
        }
        if (!temporary) autoWin.remove(id);
        if (!temporary) cancelVote("有人退出本场，解散投票已取消。");
        if (temporary) reserveSeat(id,hand.side);
        else player.sendMessage("已主动离座，本场剩余对局由机器人代打，不能重新入座。");
        takeOver(deal,hand.side);
        if (!temporary && id.equals(host) && !hands.isEmpty()) transferHost();
        announce((hand.side+1)+" 号"+(temporary?"暂离，已保留座位。":"离座，机器人将代打至本场结束。"));
    }

    private String exitMessage(DealRound deal) {
        return (deal.dissolved()?"本场已解散":"全场已结束")+"，已离座。可用 /acmahjong history 查看战绩。";
    }

    private void reserveSeat(UUID id,int side) {
        reserved.putIfAbsent(id,side);
    }

    private void takeOver(DealRound deal,int side) {
        deal.takeOver(side);
        if (opening!=null || flight!=null || settled) return;
        if (deal.turn()==side) {
            discardTicks=0;
            automaticDelay=host==null?10:22;
        } else if (deal.botOnlyResponse()) responseTicks=Math.min(responseTicks,16);
    }

    private void releaseHost() {
        if (hands.isEmpty()) host=null;
        else transferHost();
    }

    void clearSession() {
        if (site==null) throw new IllegalStateException("Not permanent furniture");
        var rows=List.copyOf(hands.values());
        hands.clear();
        rows.forEach(Hand::remove);
        reset();
    }

    private void transferHost() {
        Player next=hands.values().iterator().next().player;
        host=next.getUniqueId();
        next.sendMessage(Component.text("原桌主已离开，你是新桌主。",TableStyle.GOLD));
        if (round==null) seatGuide(next,hands.get(host));
        if (settled) score(next);
    }

    boolean disconnect(Player player) {
        var row=hands.get(player.getUniqueId());
        if (row!=null && row.player!=player) return false;
        retries.remove(player.getUniqueId());
        detach(player,true);
        return afterDisconnect(player.getUniqueId());
    }

    private boolean afterDisconnect(UUID id) {
        if (!hosts(id)) return false;
        if (hands.isEmpty()) return !(round instanceof DealRound || round instanceof SichuanTable);
        transferHost();
        return false;
    }

    boolean expired() {
        // Exchange and suit selection already belong to a live match. Bots advance both phases.
        if (!hands.isEmpty() || round instanceof SichuanTable) return false;
        if (round instanceof DealRound deal)
            return settled && (reserved.isEmpty() && viewers.isEmpty() ? deal.finished() && emptyTicks>=200 : emptyTicks>=REJOIN_WAIT);
        if (site!=null) return false;
        Player owner=plugin.getServer().getPlayer(host);
        return owner==null || !plugin.scheduler.owns(owner) || !near(owner.getLocation());
    }

    void teleporting(Player player) {
        Hand hand=hands.get(player.getUniqueId());
        if (hand!=null) hand.intentionalExit=true;
    }

    void dismounted(Player player,Entity vehicle) {
        Hand hand=hands.get(player.getUniqueId());
        if (hand==null || hand.mount!=vehicle) return;
        // Older 1.21 APIs lack getCurrentInput. Prefer releasing to trapping a rider.
        try { hand.intentionalExit|=player.isSneaking() || player.getCurrentInput().isSneak(); }
        catch (NoSuchMethodError unavailable) { hand.intentionalExit=true; }
        // Quit, world change or death can also dismount the player in this tick.
        plugin.scheduler.player(player,1L,() -> {
            if (local() && hands.get(player.getUniqueId())==hand && hand.mount==vehicle)
                checkSeat(hand);
        });
    }

    private void verifyRowPoses(List<Hand> rows,boolean down) {
        for (Hand row:rows) for (int i=0;i<HandLayout.COUNT;i++) {
            for (var tile:List.of(backs[row.side][i],row.faces.get(i))) {
                var pose=tile.getTransformation();
                var normal=new org.joml.Vector3f(0,0,1).rotate(pose.getRightRotation())
                        .mul(pose.getScale()).rotate(pose.getLeftRotation());
                if (Math.abs(normal.y-(down?.24f:0))>.001f || Math.abs(normal.z-(down?0:.25f))>.001f
                        || Math.abs(pose.getTranslation().y-(down?1.063-HandLayout.HEIGHT:0))>.001
                        || down && !tile.getItemStack().isSimilar(items.get("back")))
                    throw new IllegalStateException("Row pose at seat "+row.side+", slot "+i+", down="+down);
            }
        }
    }

    private void verifyBacks(int activeSide) {
        refreshTable();
        for (int s=0;s<4;s++) {
            for (int i=0;i<HandLayout.COUNT;i++) {
                var stack=backs[s][i].getItemStack();
                boolean expected=i<16 || s==activeSide;
                if (expected ? !stack.isSimilar(items.get("back")) : !stack.isEmpty())
                    throw new IllegalStateException("Unexpected back at seat "+s+", slot "+i);
            }
        }
    }

    private void verifyFurniture(List<Hand> rows) {
        if (targets.size()!=5 || targetIndex(furniture.getFirst())!=-1)
            throw new IllegalStateException("Incorrect interactive target count");
        for (int i=0;i<5;i++) {
            var e=targets.get(i);
            var expected=i==0?at(0,.75,0,0):at(0,0,SEAT,i-1);
            if (targetIndex(e)!=i || !e.isValid() || e.isPersistent() || !e.isResponsive()
                    || e.getLocation().distanceSquared(expected)>1e-6
                    || Math.abs(e.getInteractionWidth()-(i==0?4f:.84f))>.001
                    || Math.abs(e.getInteractionHeight()-(i==0?.25f:.94f))>.001)
                throw new IllegalStateException("Invalid table target "+i+" valid="+e.isValid()+" responsive="+e.isResponsive()
                        +" persistent="+e.isPersistent()+" pos="+e.getLocation()+" size="+e.getInteractionWidth()+"x"+e.getInteractionHeight());
        }
        UUID owner=UUID.randomUUID(),guest=UUID.randomUUID();
        host=owner;
        String old=lobbyId;
        if (canBegin(owner,old)) throw new IllegalStateException("Unseated start");
        hands.put(owner,rows.get(0));
        hands.put(guest,rows.get(1));
        if (!canBegin(owner,old) || canBegin(guest,old) || lobby(owner).children().getLast().equals(lobby(guest).children().getLast()))
            throw new IllegalStateException("Lobby permissions");
        var start=lobby(owner).children().getLast().clickEvent();
        if (start==null || !start.equals(ClickEvent.runCommand("/acmahjong deal "+old))
                || lobby(guest).children().stream().anyMatch(c -> c.clickEvent()!=null)
                || !lobby(owner).toString().contains("血流成河")) throw new IllegalStateException("Lobby chat actions");
        if (selectMode(guest,old,"fuzhou") || selectMode(owner,old,"unpublished") || selectMode(owner,old,"fuzhou")
                || !canBegin(owner,old) || !lobby(owner).toString().contains("144 张牌"))
            throw new IllegalStateException("Invalid lobby rules");
        Hand leader=hands.get(owner), spectator=hands.get(guest);
        leader.lobbyPanel(owner);
        spectator.lobbyPanel(guest);
        var previous=List.copyOf(leader.controls);
        if (previous.size()!=MahjongRules.available().size()+1 || previous.stream().anyMatch(e -> e.isVisibleByDefault() || e.isPersistent())
                || !spectator.controls.isEmpty() || spectator.banner.isVisibleByDefault() || !spectator.bannerText.contains("2/4")
                || leader.buttons.getFirst().key().kind()!=ActionRow.Kind.SELECTED || spectator.pressLobby(guest,1)
                || leader.pressLobby(guest,1)) throw new IllegalStateException("Private lobby controls");
        if (selectMode(guest,old,"guangdong") || !leader.pressLobby(owner,1) || leader.pressLobby(owner,2)
                || canBegin(owner,old) || !lobby(owner).toString().contains("136 张牌")) throw new IllegalStateException("Mode switch");
        leader.lobbyPanel(owner);
        spectator.lobbyPanel(guest);
        if (previous.stream().anyMatch(Entity::isValid) || !spectator.bannerText.contains("广州鸡平胡")
                || leader.buttons.get(1).key().kind()!=ActionRow.Kind.SELECTED || leader.pressLobby(owner,0)
                || !selectMode(owner,lobbyId,"fuzhou")) throw new IllegalStateException("Lobby refresh");
        leader.updateExtras(owner,null);
        spectator.updateExtras(guest,null);
        var original=settings;
        String before=lobbyId;
        if (spectator.shortcuts.contains(Shortcut.PLUS) || adjustRounds(guest,before,1)
                || !spectator.pressExtra(guest,spectator.shortcuts.indexOf(Shortcut.RULES))
                || spectator.detail==null || spectator.detail.isVisibleByDefault() || spectator.detail.isPersistent())
            throw new IllegalStateException("Private rules and lobby roles");
        var rulesDisplay=spectator.detail;
        int delta=settings.rounds()==32?-1:1;
        if (!adjustRounds(owner,before,delta) || settings.rounds()!=original.rounds()+delta || canBegin(owner,before)
                || adjustRounds(owner,before,delta) || adjustRounds(owner,lobbyId,2)) throw new IllegalStateException("Lobby count token");
        spectator.updateExtras(guest,null);
        if (rulesDisplay.isValid()) throw new IllegalStateException("Stale lobby details");
        settings=original.withRounds(1);
        if (adjustRounds(owner,lobbyId,-1)) throw new IllegalStateException("Minimum rounds");
        settings=original.withRounds(32);
        if (adjustRounds(owner,lobbyId,1)) throw new IllegalStateException("Maximum rounds");
        settings=original;
        round=new PracticeRound(List.of(0,1),0);
        if (canBegin(owner,old) || canRepair()) throw new IllegalStateException("Active lobby operations");
        clearRound();
        if (canBegin(owner,old) || !canBegin(owner,lobbyId)) throw new IllegalStateException("Stale start");
        hands.clear();
        host=null;
    }

    void verifySettings() {
        var defaults=plugin.defaults();
        var custom=new GameSettings(2,7,4,false,false,false,defaults.messages());
        applySettings(custom);
        var match=new com.achuanrorb.acmahjong.core.Match(0,2);
        var d=new DealRound(match,27,Set.of(0,1,2,3),false);
        beginDeal(d);
        if (opening!=null || discardTicks!=140 || !d.boardInfo().contains("1/2") || !settings.text("start").contains("7 秒"))
            throw new IllegalStateException("Custom settings not applied");
        tick();
        applySettings(defaults);
        if (discardTicks!=139 || settings!=custom || settings.autoWin()) throw new IllegalStateException("Reload changed live turn");
        int windows=0;
        for (int n=1;n<=2;n++) {
            if (n==2) {
                var following=d.next(d.token(),29);
                clearRound();
                d=following;
                beginDeal(d);
            }
            int steps=0;
            while (!settled) {
                if (++steps>300 || settings!=custom || opening!=null || flight!=null) throw new IllegalStateException("Custom timeline");
                if (d.waiting()) {
                    if (responseTicks!=80) throw new IllegalStateException("Response timeout not configured");
                    windows++;
                    d.resolve();
                    afterDecision(d);
                } else {
                    int seat=d.turn();
                    var before=d.hand(seat);
                    discard(null,d.play(seat,d.automaticSlot(),d.revision()),before);
                }
            }
            if (d.finished()!=(n==2) || !d.scores(names()).getFirst().contains(n+" / 2") || !reveal.isEmpty())
                throw new IllegalStateException("Custom match length");
        }
        reset();
        if (windows==0 || settings!=defaults) throw new IllegalStateException("Settings not restored");
    }

    void verifyRepair() {
        String id=tableId;
        var kept=targets.getFirst();
        var seat=UUID.randomUUID();
        targets.getLast().remove();
        backs[2][4].remove();
        labels.getFirst().remove();
        reserved.put(seat,0);
        repair();
        if (missing()!=3) throw new IllegalStateException("Reserved table repaired");
        reserved.remove(seat);
        repair();
        var replaced=backs[2][4];
        repair();
        if (missing()!=0 || targets.getFirst()!=kept || replaced!=backs[2][4] || !id.equals(tableId)
                || !replaced.isValid() || labels.getFirst().text().equals(Component.empty()) || !details().contains("73/73"))
            throw new IllegalStateException("Furniture repair failed");
    }

    void verifyPlaced() {
        if (site==null || host!=null || !idle() || targets.size()!=5 || labels.size()!=5 || furniture.size()!=73)
            throw new IllegalStateException("Invalid furniture restoration");
        for (int i=0;i<4;i++) {
            var delta=HandLayout.rotate(0,SEAT,i+site.facing());
            if (targets.get(i+1).getLocation().distanceSquared(centre.clone().add(delta.x(),0,delta.z()))>1e-6)
                throw new IllegalStateException("Permanent chair rotation");
        }
    }

    // Real display rows, no fake network connections.
    void startProbe(int seed) { startProbe(seed,MahjongRules.standard(),settings.rounds()); }
    void startProbe(int seed,MahjongRules rules,int rounds) {
        for (int side=0;side<4;side++) {
            var row=new Hand(null,side);
            UUID id=UUID.randomUUID();
            if (side==0) host=id;
            hands.put(id,row);
            row.draw();
        }
        beginDeal(new DealRound(new com.achuanrorb.acmahjong.core.Match(0,rounds,rules),seed,Set.of()));
    }

    record ProbeState(String token,int revision,int response,int delay,int flightAge,boolean settled) {}
    ProbeState probeState() {
        if (round instanceof SichuanTable sc) return new ProbeState(sc.deal.token(),0,0,0,-1,false);
        var d=(DealRound)round;
        return new ProbeState(d.token(),d.revision(),responseTicks,automaticDelay,flight==null?-1:flight.age,settled);
    }

    List<Integer> probeSettlement(MahjongRules rules,int number,boolean last,List<Integer> prior) {
        if (!settled || !(round instanceof DealRound d) || d.rules()!=rules || d.number()!=number
                || d.dissolved() || d.finished()!=last || d.totals().stream().mapToInt(Integer::intValue).sum()!=0)
            throw new IllegalStateException("Invalid settlement");
        for (int i=0;i<4;i++) if (prior.get(i)+d.result().deltas().get(i)!=d.totals().get(i))
            throw new IllegalStateException("Score drift");
        return List.copyOf(d.totals());
    }

    void probeInterrupt() {
        var d=(DealRound)round;
        var before=List.copyOf(d.totals());
        if (d.ended()) throw new IllegalStateException("Expected active deal");
        dissolve(d);
        if (!d.dissolved() || !before.equals(d.totals()) || next(d.token()))
            throw new IllegalStateException("Interrupted score or token");
        reset();
        if (round!=null || flight!=null || !river.isEmpty() || !groups.isEmpty())
            throw new IllegalStateException("Reset residue");
    }

    void verifyTargetsRemoved() {
        if (opening!=null || !dice.isEmpty() || !reveal.isEmpty() || !labels.isEmpty() || !targets.isEmpty()) throw new IllegalStateException("Stale table targets");
    }

    void verify() {
        if (labels.size()!=5 || labels.stream().anyMatch(e -> e.isPersistent() || !e.isVisibleByDefault())
                || !labels.getFirst().text().toString().contains("空手右键空椅入座")) throw new IllegalStateException("Lobby labels");
        if (furniture.size()!=73 || furniture.stream().anyMatch(e -> !e.isVisibleByDefault()))
            throw new IllegalStateException("Invalid public scene");
        List<Hand> rows=new ArrayList<>();
        try {
            for (int side=0;side<4;side++) {
                Hand row=new Hand(null,side);
                rows.add(row);
                row.draw();
                for (int i=0;i<HandLayout.COUNT;i++) {
                    var face=row.faces.get(i);
                    if (face.isVisibleByDefault() || !face.getItemStack().isSimilar(items.get("back"))
                            || !backs[side][i].getItemStack().isSimilar(items.get("back")))
                        throw new IllegalStateException("Invalid face/back isolation");
                }
            }
            verifyRowPoses(rows,true);
            verifyFurniture(rows);
            Set<String> seen=new HashSet<>();
            Hand viewer=rows.getFirst();
            for (int page=1;page<=3;page++) {
                viewer.page=page;
                viewer.refresh();
                for (int i=0;i<HandLayout.COUNT;i++) {
                    String id=viewer.sample(i);
                    var face=viewer.faces.get(i);
                    if (face.isVisibleByDefault() || !face.getItemStack().isSimilar(items.get(id))
                            || !backs[0][i].getItemStack().isSimilar(items.get("back")))
                        throw new IllegalStateException("Gallery mismatch: "+id);
                    seen.add(id);
                }
            }
            if (seen.size()!=42 || !seen.equals(TileModels.ids())) throw new IllegalStateException("Missing faces");
            viewer.page=0;
            // Reproduce a solo start, a discard, and a second start with two empty seats.
            round=new PracticeRound(List.of(1),1);
            verifyBacks(1);
            round.play(1,0,0);
            verifyBacks(1);
            reset();
            round=new PracticeRound(List.of(0,2),0);
            verifyBacks(0);
            round.play(0,16,0);
            verifyBacks(2);
            round=new PracticeRound(List.of(0,1,2,3),0);
            for (var row:rows) hands.put(UUID.randomUUID(),row);
            refreshTable();
            verifyRowPoses(rows,false);
            for (int n=0;n<96;n++) {
                Hand source=rows.get(round.turn());
                source.selected=n%17;
                var before=round.hand(source.side);
                var move=round.play(round.turn(),source.selected,n);
                flight=new Flight(source,move,before);
                var expected=round.hand(source.side);
                for (int i=0;i<16;i++) {
                    var face=source.faces.get(i);
                    if (face.isVisibleByDefault() || !face.getItemStack().isSimilar(items.get(expected.get(i))))
                        throw new IllegalStateException("Private hand order mismatch");
                }
                for (int t=0;t<11;t++) tick();
                if (flight!=null) throw new IllegalStateException("Flight did not finish");
                var tile=river.get(n);
                if (!tile.isVisibleByDefault() || !tile.getItemStack().isSimilar(items.get(move.tile())))
                    throw new IllegalStateException("Invalid public discard");
            }
            verifyBacks(-1);
            reset();
            round=new PracticeRound(List.of(0),0);
            refreshTable();
            for (int i=0;i<3;i++) {
                var before=round.hand(0);
                rows.get(0).selected=16-i;
                flight=new Flight(rows.get(0),round.play(0,16-i,i),before);
                for (int t=0;t<8;t++) tick();
                if (!rows.get(0).faces.get(16).getItemStack().isSimilar(items.get(round.hand(0).get(16))))
                    throw new IllegalStateException("Solo draw mismatch");
                if (i!=2) for (int t=0;t<3;t++) tick();
            }
            reset();
            for (int t=0;t<12;t++) tick();
            if (flight!=null || !river.isEmpty() || backs[0][16].getItemStack().isEmpty()) throw new IllegalStateException("Reset failed");
            verifyRowPoses(rows,true);
            verifyOpening(rows);
            verifyDissolve(rows);
            verifyOffline();
            verifyPanel(rows);
            verifyTimeouts(rows);
            verifyDeal(rows.getFirst());
            verifyResponses(rows);
            verifySichuanOpening(rows);
            verifyMatch();
            verifyGuangzhou();
            verifySichuan(SichuanMode.BATTLE);
            verifySichuan(SichuanMode.FLOW);
        } finally { hands.clear(); rows.forEach(Hand::remove); }
    }

    private void verifyOpening(List<Hand> rows) {
        hands.clear();
        for (var row:rows) hands.put(UUID.randomUUID(),row);
        for (int stop:new int[]{9,43,73,108}) {
            var d=new DealRound(new com.achuanrorb.acmahjong.core.Match(0),27,Set.of(0));
            beginDeal(d);
            var originals=List.copyOf(dice);
            if (dice.size()!=2 || dice.stream().anyMatch(Entity::isPersistent)) throw new IllegalStateException("Dice");
            int limit=Math.min(stop,opening.end-1);
            for (int t=1;t<=limit;t++) {
                tick();
                if (opening==null || settled || discardTicks!=0 || responseTicks!=0 || automaticDelay!=0
                        || dice.size()!=(t<OpeningSequence.DEAL?2:0)) throw new IllegalStateException("Opening timing");
                if (markers.size()!=Arrays.stream(flowerCounts).sum()+(t>=opening.goldAt?1:0))
                    throw new IllegalStateException("Early gold");
                for (var h:rows) for (var face:h.faces) {
                    var item=face.getItemStack();
                    if (!item.isEmpty() && !item.isSimilar(items.get("back"))) throw new IllegalStateException("Early hand");
                }
            }
            if (stop==73) dissolve(d);
            reset();
            if (opening!=null || !dice.isEmpty() || originals.stream().anyMatch(Entity::isValid) || !markers.isEmpty())
                throw new IllegalStateException("Interrupted opening");
        }
    }

    private void completeOpening() {
        if (opening==null) throw new IllegalStateException("Missing opening");
        int duration=opening.end;
        for (int t=0;t<duration;t++) {
            if (opening==null || settled || discardTicks!=0 || automaticDelay!=0) throw new IllegalStateException("Early prompt");
            tick();
        }
        if (opening!=null || !dice.isEmpty()) throw new IllegalStateException("Opening never ended");
    }

    private void verifyDissolve(List<Hand> rows) {
        hands.clear();
        UUID first=UUID.randomUUID(), second=UUID.randomUUID();
        hands.put(first,rows.getFirst());
        reserved.put(second,1);
        var d=new DealRound(new com.achuanrorb.acmahjong.core.Match(0),27,Set.of(0,1));
        beginDeal(d);
        completeOpening();
        if (!needsVote() || !participants().equals(Set.of(first,second))) throw new IllegalStateException("Voters");
        var h=rows.getFirst();
        h.updateExtras(first,d);
        h.lastPress=ticks-5;
        if (!h.pressExtra(first,0)) throw new IllegalStateException("Open shortcuts");
        h.lastPress=ticks-5;
        if (!h.pressExtra(first,h.shortcuts.indexOf(Shortcut.DISSOLVE)) || voting() || !h.shortcuts.contains(Shortcut.CONFIRM))
            throw new IllegalStateException("Dissolve confirmation");
        h.confirmUntil=ticks;
        h.updateExtras(first,d);
        if (h.shortcuts.contains(Shortcut.CONFIRM)) throw new IllegalStateException("Expired confirmation");
        vote=new DissolveVote(participants(),"桌主");
        h.updateExtras(first,d);
        if (!h.shortcuts.contains(Shortcut.AGREE) || !h.shortcuts.contains(Shortcut.REFUSE) || h.detail.isVisibleByDefault()
                || !h.pages.getFirst().contains("桌主") || !h.pages.getFirst().contains("30 秒")) throw new IllegalStateException("Vote panel");
        h.lastPress=ticks-5;
        if (!h.pressExtra(first,h.shortcuts.indexOf(Shortcut.AGREE)) || vote.count()!=0) throw new IllegalStateException("Approve confirmation");
        var oldVote=h.detail;
        vote=new DissolveVote(participants(),"另一位玩家");
        h.lastPress=ticks-5;
        if (h.pressExtra(first,h.shortcuts.indexOf(Shortcut.CONFIRM))) throw new IllegalStateException("Stale vote");
        vote.cast(first,vote.token,true);
        h.updateExtras(first,d);
        if (oldVote.isValid() || h.shortcuts.contains(Shortcut.AGREE) || !h.pages.getFirst().contains("1/2"))
            throw new IllegalStateException("Duplicate vote");
        var before=d.hand(0);
        h.selected=d.automaticSlot();
        flight=new Flight(h,d.play(0,h.selected,d.revision()),before);
        for (int i=0;i<8;i++) tick();
        dissolve(d);
        if (!labels.getFirst().text().toString().contains("已解散")) throw new IllegalStateException("Dissolved label");
        host=first;
        hands.remove(first);
        if (!exitMessage(d).startsWith("本场已解散，已离座") || !reserved.isEmpty() || !hosts(first) || !viewers.equals(Set.of(first,second)) || hosts(second))
            throw new IllegalStateException("Dissolved seat or review rights");
        host=null;
        hands.put(first,h);
        for (int i=0;i<410;i++) tick();
        if (flight!=null || !river.isEmpty() || !markers.isEmpty() || !zooms.isEmpty() || !groups.isEmpty()
                || !settled || needsVote() || next(d.token()) || d.turn()!=-1 || d.waiting()
                || h.faces.stream().anyMatch(f -> !f.getItemStack().isEmpty()))
            throw new IllegalStateException("Dissolve cleanup failed");
        reset();
    }

    private void verifyOffline() {
        hands.clear();
        var id=UUID.randomUUID();
        host=id;
        for (var mode:List.of(SichuanMode.BATTLE,SichuanMode.FLOW)) {
            var preparing=new DealRound(new com.achuanrorb.acmahjong.core.Match(0,8,mode),27,Set.of(0));
            beginDeal(preparing);
            var sc=(SichuanTable)round;
            reserveSeat(id,0);
            for (var phase:List.of(SichuanOpening.Phase.EXCHANGE,SichuanOpening.Phase.MISSING_SUIT)) {
                sc.away(0);
                if (sc.opening.phase()!=phase || afterDisconnect(id) || expired() || !preparing.managed(0))
                    throw new IllegalStateException("Lost offline Sichuan table at "+phase);
                sc.resume(0);
                if (!preparing.manual(0)) throw new IllegalStateException("Sichuan resume");
                sc.away(0);
                tick();
            }
            if (round!=preparing || !preparing.managed(0) || !hosts(id) || expired())
                throw new IllegalStateException("Lost Sichuan match after opening");
            reset();
        }
        participants[0]="Offline";
        reserveSeat(id,0);
        reserveSeat(id,0);
        var deal=new DealRound(new com.achuanrorb.acmahjong.core.Match(0),27,Set.of(0));
        beginDeal(deal);
        completeOpening();
        if (!hosts(id) || hosts(UUID.randomUUID()) || !Objects.equals(reserved.get(id),0))
            throw new IllegalStateException("Spectator lost seat or host rights");
        host=null;
        takeOver(deal,0);
        updateBoard();
        if (!labels.get(1).text().toString().contains("离线")) throw new IllegalStateException("Offline label");
        for (int t=0;t<4000 && !settled;t++) tick();
        if (!settled || expired() || !deal.managed(0)) throw new IllegalStateException("Offline settlement failed");
        for (int t=0;t<65;t++) tick();
        if (round!=deal) throw new IllegalStateException("Advanced without host");
        emptyTicks=REJOIN_WAIT;
        if (!expired()) throw new IllegalStateException("Abandoned table did not expire");
        retries.clear();
        reserved.clear();
        tick();
        if (round==deal || !((DealRound)round).managed(0)) throw new IllegalStateException("No bot continuation");
        reset();
    }

    private void verifyPanel(List<Hand> rows) {
        hands.clear();
        UUID first=UUID.randomUUID(), second=UUID.randomUUID();
        Hand hand=rows.getFirst();
        hands.put(first,hand);
        reserved.put(second,1);
        var d=new DealRound(new com.achuanrorb.acmahjong.core.Match(0),27,Set.of(0,1));
        beginDeal(d);
        completeOpening();
        String opening=menuId;
        if (!actions(first,d).keySet().equals(Set.of("win-on","auto","watch","score","history","river","dissolve"))
                || !actions(second,d).containsKey("rejoin") || actions(second,d).containsKey("auto")
                || !actions(UUID.randomUUID(),d).isEmpty()) throw new IllegalStateException("Incorrect panel roles");
        hand.updateExtras(first,d);
        if (!hand.shortcuts.equals(List.of(Shortcut.MORE)) || hand.extras.getFirst().isVisibleByDefault()
                || hand.pressExtra(second,0) || !hand.pressExtra(first,0) || hand.pressExtra(first,0))
            throw new IllegalStateException("Private shortcut row");
        int start=ticks;
        for (var action:List.of(Shortcut.DATA,Shortcut.SCORE,Shortcut.BACK,Shortcut.HISTORY,Shortcut.BACK,Shortcut.RIVER,
                Shortcut.CLOSE,Shortcut.MORE,Shortcut.ON,Shortcut.OFF,Shortcut.ON)) {
            ticks+=5;
            if (!hand.pressExtra(first,hand.shortcuts.indexOf(action))) throw new IllegalStateException("Shortcut "+action);
            if (action==Shortcut.SCORE || action==Shortcut.HISTORY || action==Shortcut.RIVER) {
                if (hand.detail==null || hand.detail.isVisibleByDefault() || hand.detail.isPersistent() || hand.pages.isEmpty())
                    throw new IllegalStateException("Private detail "+action);
            }
        }
        ticks=start;
        hand.lastPress=ticks-5;
        if (!actions(first,d).containsKey("win-off") || actions(first,d).containsKey("win-on")
                || actions(second,d).containsKey("win-on")) throw new IllegalStateException("Auto win permissions");
        for (int i=0;i<394;i++) tick();
        hand.selected=d.automaticSlot();
        if (!hand.pressExtra(first,hand.shortcuts.indexOf(Shortcut.AUTO)) || !hand.shortcuts.contains(Shortcut.RESUME))
            throw new IllegalStateException("Shortcut autoplay");
        if (hand.selected!=-1 || automaticDelay!=6 || !actions(first,d).containsKey("resume")
                || actions(first,d).containsKey("auto")) throw new IllegalStateException("Incorrect panel autoplay");
        tick();
        if (!d.resume(0) || remainingTime(d)!=5) throw new IllegalStateException("Panel reset timer");
        automaticDelay=0;
        discardTicks=remainingTime(d);
        enableAuto(d,hand);
        for (int i=0;i<5;i++) tick();
        if (flight==null || river.size()!=1) throw new IllegalStateException("Delayed managed discard");
        dissolve(d);
        if (!hand.extras.isEmpty() || hand.detail!=null || !autoWin.isEmpty() || !actions(first,d).keySet().equals(Set.of("score","history"))) throw new IllegalStateException("Finished panel");
        reset();
        beginDeal(new DealRound(new com.achuanrorb.acmahjong.core.Match(0),27,Set.of(0)));
        completeOpening();
        if (opening.equals(menuId)) throw new IllegalStateException("Reused panel id");
        reset();
    }

    private void verifyTimeouts(List<Hand> rows) {
        hands.clear();
        for (Hand row:rows) hands.put(UUID.randomUUID(),row);
        var d=new DealRound(new com.achuanrorb.acmahjong.core.Match(0),27,Set.of(0,1,2,3));
        beginDeal(d);
        completeOpening();
        int rev=d.revision();
        for (int t=1;t<=399;t++) {
            tick();
            if (t>=300 && (warnDiscard() || warnedSecond!=(419-t)/20 || !d.token().equals(warnedEvent)
                    || !labels.getFirst().text().toString().contains("1号出牌"))) throw new IllegalStateException("Countdown "+t);
        }
        if (discardTicks!=1 || d.revision()!=rev || !river.isEmpty()) throw new IllegalStateException("Early timeout");
        tick();
        if (flight==null || river.size()!=1 || d.managed(0) || d.expireDiscard(0,rev)!=null)
            throw new IllegalStateException("Incorrect first timeout");
        for (int t=0;t<11;t++) tick();
        if (flight!=null || (d.waiting()?responseTicks!=200:discardTicks!=400))
            throw new IllegalStateException("Animation consumed decision time");
        for (int t=0;t<5000 && !d.managed(0) && !settled;t++) tick();
        if (!d.managed(0)) throw new IllegalStateException("Missing autoplay");
        for (int t=0;t<5000 && (flight!=null || d.turn()!=0) && !settled;t++) tick();
        if (settled || automaticDelay<=0 || discardTicks!=0) throw new IllegalStateException("Missing bot turn");
        for (int t=0;t<10;t++) tick();
        if (flight==null || flight.discard.side()!=0 || !d.resume(0) || d.resume(0))
            throw new IllegalStateException("Autoplay or resume failed");
        reset();
        for (int t=0;t<401;t++) tick();
        if (flight!=null || !river.isEmpty() || responseTicks!=0 || discardTicks!=0)
            throw new IllegalStateException("Stale timeout");
    }

    private void verifySichuan(SichuanMode mode) {
        var match=new com.achuanrorb.acmahjong.core.Match(0,2,mode);
        beginDeal(new DealRound(match,27,Set.of(),true));
        for (int n=1;n<=2;n++) {
            if (!(round instanceof SichuanTable)) throw new IllegalStateException("Missing exchange");
            for (int i=0;i<10000 && !settled;i++) tick();
            if (!settled || !(round instanceof DealRound d) || d.result().sichuan().isEmpty() || match.history().size()!=n
                    || match.totals().stream().mapToInt(Integer::intValue).sum()!=0 || !d.scores(names()).getFirst().contains(mode.branch()))
                throw new IllegalStateException("Blood battle settlement");
            if (n==1 && !next(d.token())) throw new IllegalStateException("Blood battle continuation");
        }
        reset();
    }

    private void verifyGuangzhou() {
        var mode=MahjongRules.find("guangdong").orElseThrow();
        var match=new com.achuanrorb.acmahjong.core.Match(0,1,mode);
        var deal=new DealRound(match,0,Set.of(),true);
        beginDeal(deal);
        completeOpening();
        if (!markers.isEmpty() || deal.gold()!=null || deal.status().contains("金"))
            throw new IllegalStateException("Unexpected gold in Guangzhou");
        for (int s=0;s<4;s++) for (int i=0;i<HandLayout.COUNT;i++)
            if (backs[s][i].getItemStack().isEmpty()!=(i>=deal.hand(s).size()))
                throw new IllegalStateException("Guangzhou row size");
        for (int i=0;i<5000 && !settled;i++) tick();
        if (!settled || deal.result().winningSeats().isEmpty() || !deal.scores(names()).getFirst().contains("广州")
                || match.history().size()!=1 || match.totals().stream().mapToInt(Integer::intValue).sum()!=0)
            throw new IllegalStateException("Guangzhou settlement");
        reset();
    }

    private void verifyMatch() {
        var match=new com.achuanrorb.acmahjong.core.Match(0);
        long seed=0;
        while (com.achuanrorb.acmahjong.core.OpeningWin.decide(com.achuanrorb.acmahjong.core.Opening.deal(
                0,com.achuanrorb.acmahjong.core.Tile.shuffled(seed))).isEmpty()) seed++;
        beginDeal(new DealRound(match,seed));
        for (int n=1;n<=8;n++) {
            var deal=(DealRound)round;
            completeOpening();
            while (deal.turn()>=0) {
                var h=hands.values().stream().filter(r -> r.side==deal.turn()).findFirst().orElseThrow();
                h.selected=deal.automaticSlot();
                var before=deal.hand(h.side);
                flight=new Flight(h,deal.play(h.side,h.selected,deal.revision()),before);
                for (int t=0;t<11;t++) tick();
            }
            updateBoard();
            if (!labels.getFirst().text().toString().contains(n==8?"整场结束":"局间结算")) throw new IllegalStateException("Board phase");
            for (int s=0;s<4;s++) if (!labels.get(s+1).text().toString().contains(match.totals().get(s)+" 分"))
                throw new IllegalStateException("Seat score");
            if (!settled || match.history().size()!=n || deal.scores(names()).isEmpty())
                throw new IllegalStateException("Missing settlement");
            if (n==8 && (!exitMessage(deal).startsWith("全场已结束，已离座") || viewers.size()!=4 || !reserved.isEmpty()))
                throw new IllegalStateException("Final review rights");
            if (deal.result().winner().isPresent()) {
                if (!call.equals("胡") || reveal.isEmpty()) throw new IllegalStateException("Missing win animation");
                for (int i=0;i<10;i++) tick();
                if (!reveal.isEmpty()) throw new IllegalStateException("Unfinished win animation");
            }
            int shown=markers.size();
            prompt(deal);
            if (markers.size()!=shown || match.history().size()!=n) throw new IllegalStateException("Duplicate result");
            int winner=deal.result().winner().map(w -> w.seat()).orElse(-1);
            for (int seat=0;seat<4;seat++) {
                if (backs[seat][0].getItemStack().isEmpty()!=(seat==winner))
                    throw new IllegalStateException("Incorrect reveal");
            }
            var ids=List.copyOf(hands.keySet());
            host=ids.getFirst();
            var owner=hands.get(host);
            var guest=hands.get(ids.getLast());
            owner.updateExtras(host,deal);
            guest.updateExtras(ids.getLast(),deal);
            if (owner.view!=Shortcut.RESULT || owner.detail.isVisibleByDefault() || owner.detail.isPersistent()
                    || !owner.pages.getFirst().contains(n==8?"最终排名":"本局分差") || owner.shortcuts.contains(Shortcut.AGAIN)!=(n==8)
                    || guest.shortcuts.contains(Shortcut.LOBBY) || guest.shortcuts.contains(Shortcut.AGAIN))
                throw new IllegalStateException("Private settlement and roles");
            var oldResult=owner.detail;
            host=null;
            if (next("stale") || next(deal.token())!=(n<8) || next(deal.token()))
                throw new IllegalStateException("Invalid next round");
            if (n<8 && (oldResult.isValid() || !river.isEmpty() || !groups.isEmpty() || hands.size()!=4))
                throw new IllegalStateException("Round cleanup failed");
        }
        reset();
    }

    // Exercise the private panels in server diagnostics only until full play is available.
    private void verifySichuanOpening(List<Hand> rows) {
        hands.clear();
        for (var row:rows) hands.put(UUID.randomUUID(),row);
        var sc=new SichuanTable(SichuanOpening.start(SichuanRules.BLOOD_BATTLE,0,42),Set.of(0,1,2,3),20);
        round=sc;
        hands.values().forEach(Hand::clearExtras);
        refreshTable();
        var displays=new ArrayList<TextDisplay>();
        for (var row:rows) {
            row.openingPanel(sc);
            for (int i=0;i<sc.hand(row.side).size() && row.raised.size()<3;i++) {
                sc.toggle(row.side,row.openingView,i);
                row.openingPanel(sc);
            }
            if (row.raised.size()!=3 || row.buttons.size()!=1 || row.banner.isVisibleByDefault()
                    || row.controls.getFirst().isVisibleByDefault()) throw new IllegalStateException("Private exchange panel");
            displays.add(row.banner);
            displays.addAll(row.controls);
            row.lastPress=ticks-3;
            if (!row.openingAction(sc,0,-1)) throw new IllegalStateException("Exchange failed");
        }
        for (var row:rows) {
            row.openingPanel(sc);
            if (!row.raised.isEmpty() || row.buttons.size()!=3 || row.controls.stream().anyMatch(Entity::isVisibleByDefault))
                throw new IllegalStateException("Missing suit panel");
            displays.addAll(row.controls);
            displays.add(row.banner);
        }
        for (int i=0;i<20;i++) tick();
        if (sc.opening.phase()!=SichuanOpening.Phase.READY || displays.stream().anyMatch(Entity::isValid))
            throw new IllegalStateException("Stale exchange displays");
        reset();
    }

    private void verifyResponses(List<Hand> rows) {
        hands.clear();
        for (var row:rows) hands.put(UUID.randomUUID(),row);
        for (int seed=0;seed<100;seed++) {
            var d=new DealRound(new com.achuanrorb.acmahjong.core.Match(0),seed,Set.of(3),false);
            if (d.turn()!=0) continue;
            beginDeal(d);
            completeOpening();
            var source=rows.get(0);
            source.selected=d.automaticSlot();
            var before=d.hand(0);
            flight=new Flight(source,d.play(0,source.selected,d.revision()),before);
            for (int t=0;t<6;t++) tick();
            if (!visibleDrops(d).isEmpty()) throw new IllegalStateException("Early river reveal");
            tick();
            if (visibleDrops(d).size()!=1 || riverText(d,-1).children().isEmpty()) throw new IllegalStateException("Missing river");
            for (int t=7;t<11;t++) tick();
            if (zooms.size()!=3 || zooms.stream().anyMatch(Entity::isVisibleByDefault))
                throw new IllegalStateException("Invalid discard enlargement");
            if (!d.waiting() || !d.menu(3).getFirst().label().startsWith("吃")) { reset(); continue; }
            for (int t=0;t<199;t++) tick();
            if (!labels.getFirst().text().toString().contains("等待响应")) throw new IllegalStateException("Response label");
            if (zooms.size()!=3 || !d.waiting()) throw new IllegalStateException("Response expired early");
            String event=d.token();
            var responder=rows.get(3);
            responder.panel(d);
            var oldButtons=List.copyOf(responder.controls);
            var oldBanner=responder.banner;
            if (oldButtons.size()!=d.menu(3).size() || oldBanner==null || oldBanner.isVisibleByDefault()
                    || oldButtons.stream().anyMatch(e -> e.isPersistent() || e.isVisibleByDefault())
                    || !responder.bannerText.contains("1 秒")) throw new IllegalStateException("Private action row");
            int chow=0;
            while (responder.buttons.get(chow).key().choice()!=0) chow++;
            responder.paint(chow,true);
            var selectedButton=oldButtons.get(chow);
            if (!TableStyle.URGENT.equals(oldBanner.getBackgroundColor()) || selectedButton.isShadowed()
                    || selectedButton.getBackgroundColor().asRGB()!=0xFFD16C)
                throw new IllegalStateException("Button focus or countdown style");
            responder.paint(chow,false);
            if (!selectedButton.isShadowed() || selectedButton.getBackgroundColor().asRGB()!=ActionRow.Kind.CHOW.rgb)
                throw new IllegalStateException("Button focus reset");
            var tile=responder.zoom;
            responder.positionZoom(true);
            if (tile==null || tile.getLocation().distanceSquared(at(0,ActionRow.QUICK.y(),ActionRow.Z,3))>1e-6
                    || tile.isVisibleByDefault()) throw new IllegalStateException("Compact discard");
            responder.positionZoom(false);
            if (tile.getLocation().distanceSquared(at(0,2.01,.48,3))>1e-6) throw new IllegalStateException("Restore discard");
            if (!responder.press(d,chow) || responder.press(d,chow) || d.choose(3,event,0))
                throw new IllegalStateException("Stale table action");
            if (tile.isValid() || responder.zoom!=null || oldBanner.isValid() || oldButtons.stream().anyMatch(Entity::isValid)) throw new IllegalStateException("Panel not removed");
            if (!d.drops().getLast().claim().equals("4号吃") || riverText(d,0).children().isEmpty()) throw new IllegalStateException("Lost chow history");
            if (callSeat!=3 || !call.equals("吃") || !river.isEmpty() || groups.size()!=3 || !zooms.isEmpty() || d.hand(3).size()!=14)
                throw new IllegalStateException("Chow projection failed");
            var shortHand=rows.get(3);
            shortHand.selected=d.automaticSlot();
            shortHand.selectedRevision=d.revision();
            shortHand.panel(d);
            if (shortHand.buttons.getLast().key().kind()!=ActionRow.Kind.PLAY) throw new IllegalStateException("Missing discard button");
            shortHand.clearPanel();
            var tiles=d.hand(3);
            flight=new Flight(shortHand,d.play(3,shortHand.selected,d.revision()),tiles);
            for (int t=0;t<11;t++) tick();
            if (shortHand.faces.size()!=17 || !shortHand.faces.get(13).getItemStack().isEmpty())
                throw new IllegalStateException("Short hand mismatch");
            reset();
            if (!groups.isEmpty() || !zooms.isEmpty()) throw new IllegalStateException("Stale displays");
            return;
        }
        throw new IllegalStateException("No chow fixture");
    }

    private void verifyDeal(Hand viewer) {
        hands.clear();
        hands.put(UUID.randomUUID(),viewer);
        var deal=new DealRound(new com.achuanrorb.acmahjong.core.Match(0),27,Set.of(0));
        beginDeal(deal);
        completeOpening();
        if (deal.turn()!=0 || markers.size()<2 || !markers.getLast().getItemStack().isSimilar(items.get(deal.gold())))
            throw new IllegalStateException("Invalid opening markers");
        int steps=0;
        while (!settled) {
            if (++steps>200) throw new IllegalStateException("Deal did not terminate");
            int side=deal.turn();
            if (deal.waiting()) {
                int duration=deal.botOnlyResponse()?16:200;
                for (int t=0;t<duration;t++) tick();
                continue;
            }
            for (int s=0;s<4;s++) {
                if (flowerCounts[s]!=deal.flowers(s).size()) throw new IllegalStateException("Missing flower");
                for (int i=0;i<17;i++) {
                    var back=backs[s][i].getItemStack();
                    if (i<deal.hand(s).size() ? !back.isSimilar(items.get("back")) : !back.isEmpty())
                        throw new IllegalStateException("Invalid shared back");
                }
            }
            for (int i=0;i<deal.hand(0).size();i++) {
                var face=viewer.faces.get(i);
                if (face.isVisibleByDefault() || !face.getItemStack().isSimilar(items.get(deal.hand(0).get(i))))
                    throw new IllegalStateException("Deal privacy mismatch");
            }
            int count=river.size();
            if (side==0 && deal.manual(0)) {
                var before=deal.hand(0);
                viewer.selected=before.getFirst().equals(deal.gold()) ? deal.automaticSlot() : 0;
                var move=deal.play(0,viewer.selected,deal.revision());
                flight=new Flight(viewer,move,before);
            } else for (int t=0;t<10;t++) tick();
            if (flight==null) continue;
            for (int t=0;t<11;t++) tick();
            if (flight!=null || river.size()!=count+1 || !river.getLast().isVisibleByDefault())
                throw new IllegalStateException("Missing public discard");
        }
        reset();
        if (!markers.isEmpty() || !river.isEmpty()) throw new IllegalStateException("Deal reset failed");
    }

    void stopClock() {
        if (clock!=null) {
            clock.cancel();
            clock=null;
        }
    }

    void clear() {
        stopClock();
        vote=null;
        viewers=Set.of();
        retries.clear();
        reserved.clear();
        flight=null;
        var occupants=List.copyOf(hands.values());
        hands.clear();
        occupants.forEach(Hand::remove);
        hands.values().forEach(Hand::clearExtras);
        hands.values().forEach(Hand::clearPanel);
        clearMarkers();
        river.forEach(Entity::remove);
        river.clear();
        labels.forEach(Entity::remove);
        labels.clear();
        targets.forEach(Entity::remove);
        targets.clear();
        furniture.forEach(Entity::remove);
        furniture.clear();
    }
}
