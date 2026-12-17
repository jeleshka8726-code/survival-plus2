package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import org.bukkit.entity.WanderingTrader;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.scoreboard.Team;

import java.util.*;

public final class SurvivalPlus extends JavaPlugin implements Listener {
    private final Set<UUID> felling = new HashSet<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        Extras extras = new Extras(this);
        getServer().getPluginManager().registerEvents(extras, this);
        getCommand("sit").setExecutor(extras);
        getCommand("rtp").setExecutor(extras);
        Lore lore = new Lore(this);
        getServer().getPluginManager().registerEvents(lore, this);
        getCommand("r").setExecutor(lore);
        Style style = new Style(this);
        getServer().getPluginManager().registerEvents(style, this);
        getCommand("menu").setExecutor(style);
        getLogger().info("SurvivalPlus работает! Версия " + getPluginMeta().getVersion());

        // ники над головами скрыты
        var board = getServer().getScoreboardManager().getMainScoreboard();
        var team = board.getTeam("hidden");
        if (team == null) team = board.registerNewTeam("hidden");
        team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
        for (Player p : getServer().getOnlinePlayers()) team.addEntry(p.getName());

        // координаты видны, только пока компас в руке
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Player p : getServer().getOnlinePlayers()) {
                // измерение в табе
                var env = p.getWorld().getEnvironment();
                String dim = switch (env) {
                    case NETHER -> "Незер";
                    case THE_END -> "Энд";
                    default -> "Обычный мир";
                };
                NamedTextColor color = switch (env) {
                    case NETHER -> NamedTextColor.RED;
                    case THE_END -> NamedTextColor.LIGHT_PURPLE;
                    default -> NamedTextColor.GREEN;
                };
                p.playerListName(Component.text(p.getName() + " ", NamedTextColor.WHITE)
                        .append(Component.text("[" + dim + "]", color)));

                var inv = p.getInventory();
                if (inv.getItemInMainHand().getType() != Material.COMPASS
                        && inv.getItemInOffHand().getType() != Material.COMPASS) continue;
                Location l = p.getLocation();
                p.sendActionBar(Component.text("X " + l.getBlockX() + "  Y " + l.getBlockY()
                        + "  Z " + l.getBlockZ(), NamedTextColor.GOLD));
            }
        }, 20L, 10L);
    }

    // Присед + топор = дерево целиком
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        Block start = e.getBlock();
        if (felling.contains(p.getUniqueId()) || !p.isSneaking()) return;
        Material held = p.getInventory().getItemInMainHand().getType();
        boolean tree = Tag.LOGS.isTagged(start.getType()) && Tag.ITEMS_AXES.isTagged(held);
        boolean ore = (start.getType().name().endsWith("_ORE") || start.getType() == Material.ANCIENT_DEBRIS)
                && Tag.ITEMS_PICKAXES.isTagged(held);
        if (!tree && !ore) return;
        var toolTag = tree ? Tag.ITEMS_AXES : Tag.ITEMS_PICKAXES;

        Material type = start.getType();
        int limit = getConfig().getInt("tree-limit", 100);
        List<Block> found = new ArrayList<>();
        Set<Block> seen = new HashSet<>();
        Deque<Block> queue = new ArrayDeque<>();
        queue.add(start);
        seen.add(start);
        while (!queue.isEmpty() && found.size() < limit) {
            Block b = queue.poll();
            if (!b.equals(start)) found.add(b);
            for (int x = -1; x <= 1; x++)
                for (int y = tree ? 0 : -1; y <= 1; y++)
                    for (int z = -1; z <= 1; z++) {
                        Block n = b.getRelative(x, y, z);
                        if (n.getType() == type && seen.add(n)) queue.add(n);
                    }
        }

        // на следующем тике; breakBlock учитывает приваты и пишется в CoreProtect
        getServer().getScheduler().runTask(this, () -> {
            felling.add(p.getUniqueId());
            try {
                for (Block b : found) {
                    if (!p.isOnline() || !toolTag.isTagged(p.getInventory().getItemInMainHand().getType())) break;
                    if (b.getType() == type) p.breakBlock(b);
                }
            } finally {
                felling.remove(p.getUniqueId());
            }
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        var team = getServer().getScoreboardManager().getMainScoreboard().getTeam("hidden");
        if (team != null) team.addEntry(e.getPlayer().getName());
    }

    // странствующий торговец продаёт головы игроков за алмаз
    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (!(e.getEntity() instanceof WanderingTrader trader)) return;
        getServer().getScheduler().runTask(this, () -> {
            List<MerchantRecipe> recipes = new ArrayList<>(trader.getRecipes());
            List<Player> players = new ArrayList<>(getServer().getOnlinePlayers());
            Collections.shuffle(players);
            for (Player p : players.subList(0, Math.min(5, players.size()))) {
                ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                head.editMeta(SkullMeta.class, m -> m.setOwningPlayer(p));
                MerchantRecipe r = new MerchantRecipe(head, 3);
                r.addIngredient(new ItemStack(Material.DIAMOND));
                recipes.add(r);
            }
            trader.setRecipes(recipes);
        });
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        if (!getConfig().getBoolean("death-coords", false)) return;
        Location l = e.getEntity().getLocation();
        e.getEntity().sendMessage(Component.text("Вы умерли: " + l.getBlockX() + " " + l.getBlockY() + " "
                + l.getBlockZ() + " (" + l.getWorld().getName() + ")", NamedTextColor.RED));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        NamespacedKey key = new NamespacedKey(this, "daily");
        long now = System.currentTimeMillis();
        long last = p.getPersistentDataContainer().getOrDefault(key, PersistentDataType.LONG, 0L);
        long left = last + 86_400_000L - now;
        if (left > 0) {
            p.sendMessage(Component.text("Приходите через " + (left / 3_600_000) + " ч "
                    + (left / 60_000 % 60) + " мин", NamedTextColor.YELLOW));
            return true;
        }
        Material m = Material.matchMaterial(getConfig().getString("daily-material", "DIAMOND"));
        if (m == null) m = Material.DIAMOND;
        ItemStack item = new ItemStack(m, Math.max(1, getConfig().getInt("daily-amount", 2)));
        p.getInventory().addItem(item).values()
                .forEach(rest -> p.getWorld().dropItem(p.getLocation(), rest));
        p.getPersistentDataContainer().set(key, PersistentDataType.LONG, now);
        p.sendMessage(Component.text("Награда получена!", NamedTextColor.GREEN));
        return true;
    }
}
