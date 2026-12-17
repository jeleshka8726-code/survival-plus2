package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.NotePlayEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.entity.Player;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// фанатские механики по мотивам MineShield IV
final class Lore implements Listener, CommandExecutor {
    private final SurvivalPlus plugin;
    private final NamespacedKey brushKey, radioKey;
    private final Map<Location, String> touched = new HashMap<>(); // сбрасывается при рестарте

    Lore(SurvivalPlus plugin) {
        this.plugin = plugin;
        brushKey = new NamespacedKey(plugin, "brush");
        radioKey = new NamespacedKey(plugin, "radio");

        ShapelessRecipe brush = new ShapelessRecipe(brushKey, item(Material.BRUSH, brushKey, "Светящаяся кисть"));
        brush.addIngredient(Material.BRUSH);
        brush.addIngredient(Material.GLOWSTONE_DUST);
        plugin.getServer().addRecipe(brush);

        ShapelessRecipe radio = new ShapelessRecipe(radioKey, item(Material.NOTE_BLOCK, radioKey, "Радио"));
        radio.addIngredient(Material.IRON_INGOT);
        radio.addIngredient(Material.COPPER_INGOT);
        radio.addIngredient(Material.REDSTONE);
        plugin.getServer().addRecipe(radio);

        plugin.getServer().getScheduler().runTaskTimer(plugin, this::zone, 40L, 40L);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::invisible, 6000L, 6000L); // раз в 5 минут
        file = new File(plugin.getDataFolder(), "radios.yml");
        data = YamlConfiguration.loadConfiguration(file);
    }

    // поставленные радио: "мир,x,y,z" -> волна
    private final File file;
    private final YamlConfiguration data;

    private String id(Block b) {
        return b.getWorld().getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ();
    }

    private boolean placed(Block b) {
        return b.getType() == Material.NOTE_BLOCK && data.contains(id(b));
    }

    private void set(Block b, Integer wave) {
        data.set(id(b), wave);
        try {
            data.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Не удалось сохранить radios.yml: " + ex.getMessage());
        }
    }

    // есть ли рядом радио на этой волне
    private boolean near(Player p, int wave, double distance) {
        for (String key : data.getKeys(false)) {
            String[] k = key.split(",");
            if (!k[0].equals(p.getWorld().getName()) || (wave != 0 && data.getInt(key) != wave)) continue;
            Location l = new Location(p.getWorld(), Integer.parseInt(k[1]), Integer.parseInt(k[2]), Integer.parseInt(k[3]));
            if (l.distanceSquared(p.getLocation()) <= distance * distance) return true;
        }
        return false;
    }

    private int nearestWave(Player p) {
        for (int wave = 1; wave <= 20; wave++) if (near(p, wave, 4)) return wave;
        return 0;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRadioBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        if (!placed(b)) return;
        e.setDropItems(false);
        if (e.getPlayer().getGameMode() != GameMode.CREATIVE) {
            ItemStack drop = item(Material.NOTE_BLOCK, radioKey, "Радио");
            int wave = data.getInt(id(b));
            drop.editMeta(m -> m.getPersistentDataContainer().set(radioKey, PersistentDataType.INTEGER, wave));
            b.getWorld().dropItemNaturally(b.getLocation(), drop);
        }
        set(b, null);
        for (var d : b.getWorld().getNearbyEntitiesByType(ItemDisplay.class, b.getLocation().add(0.5, 0.5, 0.5), 0.3)) {
            if (d.getPersistentDataContainer().has(radioKey)) d.remove();
        }
    }

    // радио не взрывается, не горит, не двигается поршнями и не играет ноты
    @EventHandler
    public void onExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(this::placed);
    }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(this::placed);
    }

    @EventHandler
    public void onBurn(BlockBurnEvent e) {
        if (placed(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler
    public void onPush(BlockPistonExtendEvent e) {
        if (e.getBlocks().stream().anyMatch(this::placed)) e.setCancelled(true);
    }

    @EventHandler
    public void onPull(BlockPistonRetractEvent e) {
        if (e.getBlocks().stream().anyMatch(this::placed)) e.setCancelled(true);
    }

    @EventHandler
    public void onNote(NotePlayEvent e) {
        if (placed(e.getBlock())) e.setCancelled(true);
    }

    // поверх нотного блока рисуется модель радио из ресурспака
    private void skin(Block b) {
        b.getWorld().spawn(b.getLocation().add(0.5, 0.5, 0.5), ItemDisplay.class, d -> {
            d.setItemStack(item(Material.NOTE_BLOCK, radioKey, "Радио"));
            var t = d.getTransformation();
            t.getScale().set(1.01f);
            d.setTransformation(t);
            d.setBrightness(new Display.Brightness(13, 13));
            d.getPersistentDataContainer().set(radioKey, PersistentDataType.INTEGER, 1);
        });
    }

    private ItemStack item(Material material, NamespacedKey key, String name) {
        ItemStack stack = new ItemStack(material);
        stack.editMeta((ItemMeta m) -> {
            m.displayName(Component.text(name, NamedTextColor.AQUA));
            m.getPersistentDataContainer().set(key, PersistentDataType.INTEGER, 1);
            if (key.equals(radioKey)) {
                var cmd = m.getCustomModelDataComponent();
                cmd.setStrings(List.of("radio"));
                m.setCustomModelDataComponent(cmd);
            }
        });
        return stack;
    }

    private boolean is(ItemStack s, NamespacedKey key) {
        return s != null && s.hasItemMeta() && s.getItemMeta().getPersistentDataContainer().has(key);
    }

    // канал хранится в самом радио
    private int channel(ItemStack radio) {
        return radio.getItemMeta().getPersistentDataContainer().get(radioKey, PersistentDataType.INTEGER);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        touched.put(e.getBlock().getLocation(), e.getPlayer().getName());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        touched.put(e.getBlock().getLocation(), e.getPlayer().getName());
        if (is(e.getItemInHand(), radioKey)) {
            set(e.getBlockPlaced(), channel(e.getItemInHand()));
            skin(e.getBlockPlaced());
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        ItemStack held = p.getInventory().getItemInMainHand();
        Block block = e.getClickedBlock();

        // клик по поставленному радио меняет волну (с Shift можно строить рядом)
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && block != null && placed(block)
                && !p.isSneaking() && !is(held, brushKey)) {
            e.setCancelled(true);
            int next = data.getInt(id(block)) % 20 + 1;
            set(block, next);
            p.sendActionBar(Component.text("Волна " + next, NamedTextColor.AQUA));
        } else if (is(held, radioKey) && e.getAction() == Action.RIGHT_CLICK_AIR) {
            int next = channel(held) % 20 + 1;
            held.editMeta(m -> m.getPersistentDataContainer().set(radioKey, PersistentDataType.INTEGER, next));
            p.sendActionBar(Component.text("Волна " + next, NamedTextColor.AQUA));
        } else if (is(held, brushKey) && e.getAction() == Action.RIGHT_CLICK_BLOCK && block != null) {
            String who = touched.get(block.getLocation());
            p.sendMessage(Component.text(who == null ? "Следов нет..." : "Отпечатки: " + who, NamedTextColor.YELLOW));
        } else if (block != null && e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            touched.put(block.getLocation(), p.getName());
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p) || args.length == 0) return false;
        ItemStack held = p.getInventory().getItemInMainHand();
        int wave = is(held, radioKey) ? channel(held) : nearestWave(p);
        if (wave == 0) {
            p.sendMessage(Component.text("Возьмите радио в руку или подойдите к нему", NamedTextColor.RED));
            return true;
        }
        broadcast(wave, String.join(" ", args));
        return true;
    }

    // сообщения анонимные; слышат все, у кого есть радио на этой волне
    private void broadcast(int wave, String text) {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            boolean hears = near(p, wave, 16);
            for (ItemStack s : p.getInventory().getContents()) {
                if (is(s, radioKey) && channel(s) == wave) hears = true;
            }
            if (!hears) continue;
            p.sendMessage(Component.text("[Волна " + wave + "] " + text, NamedTextColor.AQUA));
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 0.6f);
        }
    }

    // Зона: за радиусом от спавна темнота и урон
    private void zone() {
        int radius = plugin.getConfig().getInt("zone-radius", 0);
        if (radius <= 0) return;
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            World w = p.getWorld();
            if (w.getEnvironment() != World.Environment.NORMAL || p.getGameMode() != GameMode.SURVIVAL) continue;
            Location spawn = w.getSpawnLocation();
            if (Math.hypot(p.getX() - spawn.getX(), p.getZ() - spawn.getZ()) <= radius) continue;
            p.sendActionBar(Component.text("Вы в Зоне. Возвращайтесь!", NamedTextColor.DARK_RED));
            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 80, 0));
            p.damage(3);
        }
    }

    // Невидимка: видно только частицы, иногда морзянка на волне 15
    private void invisible() {
        List<Player> players = new ArrayList<>(plugin.getServer().getOnlinePlayers());
        if (players.isEmpty() || !plugin.getConfig().getBoolean("invisible-one", true)) return;
        Player p = players.get(ThreadLocalRandom.current().nextInt(players.size()));
        Location start = p.getLocation().add(p.getLocation().getDirection().setY(0).multiply(-6));
        for (int i = 0; i < 6; i++) {
            Location step = start.clone().add(i * 0.6, 0.1, 0);
            plugin.getServer().getScheduler().runTaskLater(plugin,
                    () -> step.getWorld().spawnParticle(Particle.SOUL, step, 3, 0.1, 0, 0.1, 0), i * 10L);
        }
        p.playSound(start, Sound.BLOCK_SCULK_SENSOR_CLICKING, 1f, 0.5f);
        if (ThreadLocalRandom.current().nextInt(3) == 0) broadcast(15, "...-  -..  ..");
    }
}
