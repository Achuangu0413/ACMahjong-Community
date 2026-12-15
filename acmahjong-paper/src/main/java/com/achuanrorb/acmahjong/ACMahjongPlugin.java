package com.achuanrorb.acmahjong;

import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;

public final class ACMahjongPlugin extends JavaPlugin implements Listener {
    final GameScheduler scheduler=new GameScheduler(this);
    private final PreviewController preview = new PreviewController(this);
    private static final String TOKEN = "acmahjong:validation_token";

    private GameSettings defaults;
    private volatile GameSettings settings;
    GameSettings settings() { return settings; }
    GameSettings defaults() { return defaults; }

    void reloadSettings() throws java.io.IOException,org.bukkit.configuration.InvalidConfigurationException {
        GameSettings candidate;
        var dir=getDataFolder().toPath();
        try (var config=java.nio.file.Files.newBufferedReader(dir.resolve("config.yml"));
             var messages=java.nio.file.Files.newBufferedReader(dir.resolve("messages.yml"))) {
            candidate=GameSettings.read(config,messages,defaults);
        }
        settings=candidate;
    }

    @Override
    public void onEnable() {
        try (var config=getTextResource("config.yml"); var messages=getTextResource("messages.yml")) {
            defaults=GameSettings.read(config,messages,null);
        } catch (Exception e) { throw new IllegalStateException("Invalid bundled defaults",e); }
        for (var file:java.util.List.of("config.yml","messages.yml"))
            if (!new java.io.File(getDataFolder(),file).exists()) saveResource(file,false);
        settings=defaults;
        try { reloadSettings(); }
        catch (Exception e) { getLogger().warning("配置无效，使用内置默认值，源文件未改动："+e.getMessage()); }
        preview.loadTables();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(preview, this);
        scheduler.repeatGlobal(40L,preview::expire);
        scheduler.repeatGlobal(1L,preview::maintain);
        var root = Objects.requireNonNull(getCommand("acmahjong"));
        root.setTabCompleter((sender, command, label, args) -> CommandHints.complete(
                sender instanceof Player, developer(sender), sender::hasPermission, args));
        root.setExecutor((sender, command, label, args) -> {
            if (args.length > 0 && !args[0].equalsIgnoreCase("help") && preview.execute(sender,args)) return true;
            if (sender instanceof Player) {
                sender.sendMessage(sender.hasPermission("acmahjong.table")
                        ? "福州 / 广州鸡平胡 · /acmahjong table 建桌，右键空椅入座，桌主用 /acmahjong deal 开局。"
                        : "福州 / 广州鸡平胡 · 右键空椅入座，桌主用 /acmahjong deal 开局。");
                sender.sendMessage("空手左键选牌或点击桌面按钮，F 也可出牌。右键桌面或 /acmahjong menu 打开菜单。");
                sender.sendMessage("/acmahjong watch 暂离保座，rejoin 回座，leave 放弃本场座位。");
                if (developer(sender)) sender.sendMessage("开发测试 · /acmahjong dev token | faces 1-3 | start");
            }
            var actions = CommandHints.admin(sender::hasPermission);
            if (!actions.isEmpty()) sender.sendMessage("牌桌管理 · /acmahjong admin " + String.join(" | ", actions));
            return true;
        });
        // CraftEngine may have completed its initial load before listener registration.
        if (CraftEngineItems.byId(TOKEN) != null) checkToken();
    }

    boolean developer(org.bukkit.command.CommandSender sender) {
        return CommandHints.developer(Boolean.getBoolean("acmahjong.dev"), sender::hasPermission);
    }

    void giveToken(Player player) {
        ItemStack stack = buildToken();
        if (stack == null) player.sendMessage("验证牌未就绪，请检查 CraftEngine 资源。");
        else if (player.getInventory().addItem(stack).isEmpty()) {
            player.sendMessage("已获得 ACMahjong 验证牌。");
            getLogger().info("Delivered " + TOKEN + " to " + player.getName());
        } else player.sendMessage("背包已满，请留出一个空位后重试。");
    }

    @EventHandler
    public void onReload(CraftEngineReloadEvent event) {
        scheduler.global(this::checkToken);
    }

    private void checkToken() {
        if (buildToken() == null) {
            getLogger().warning("Missing " + TOKEN + "; check CraftEngine/resources/acmahjong/configuration/items.yml");
        } else {
            getLogger().info("CraftEngine ready: " + TOKEN);
            preview.resourcesReady();
        }
    }

    private ItemStack buildToken() { return build(TOKEN); }

    ItemStack build(String id) {
        var definition = CraftEngineItems.byId(id);
        if (definition == null) return null;
        var stack = definition.buildBukkitItem();
        if (stack == null || stack.getType().isAir() || stack.getAmount() != 1) return null;
        return id.equals(String.valueOf(CraftEngineItems.getCustomItemId(stack))) ? stack : null;
    }

    @Override
    public void onDisable() {
        scheduler.stopGlobal();
        preview.close();
        getLogger().info("ACMahjong stopped.");
    }
}
