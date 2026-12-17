package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

final class Extras implements Listener, CommandExecutor {
    private final SurvivalPlus plugin;
    private final Map<UUID, Long> rtpTime = new HashMap<>();

    Extras(SurvivalPlus plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        if (command.getName().equals("sit")) sit(p);
        else rtp(p);
        return true;
    }

    private void sit(Player p) {
        if (p.isInsideVehicle() || !p.getLocation().subtract(0, 0.1, 0).getBlock().getType().isSolid()) return;
        ItemDisplay seat = p.getWorld().spawn(p.getLocation(), ItemDisplay.class, d -> d.setPersistent(false));
        seat.addPassenger(p);
    }

    @EventHandler
    public void onDismount(EntityDismountEvent e) {
        if (e.getDismounted() instanceof ItemDisplay seat && !seat.isPersistent()) {
            plugin.getServer().getScheduler().runTask(plugin, seat::remove);
        }
    }

    private void rtp(Player p) {
        World world = p.getWorld();
        if (world.getEnvironment() != World.Environment.NORMAL) {
            say(p, "Только в обычном мире", NamedTextColor.RED);
            return;
        }
        long now = System.currentTimeMillis();
        if (now - rtpTime.getOrDefault(p.getUniqueId(), 0L) < 300_000L) {
            say(p, "Телепорт доступен раз в 5 минут", NamedTextColor.YELLOW);
            return;
        }
        rtpTime.put(p.getUniqueId(), now);
        int r = Math.max(100, plugin.getConfig().getInt("rtp-radius", 2000));
        int x = ThreadLocalRandom.current().nextInt(-r, r + 1);
        int z = ThreadLocalRandom.current().nextInt(-r, r + 1);
        world.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk -> {
            Block ground = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            Location to = ground.getLocation().add(0.5, 1, 0.5);
            Material m = ground.getType();
            if (!m.isSolid() || m == Material.MAGMA_BLOCK || m == Material.CACTUS
                    || !world.getWorldBorder().isInside(to)) {
                rtpTime.remove(p.getUniqueId());
                say(p, "Неудачное место, попробуйте /rtp ещё раз", NamedTextColor.YELLOW);
                return;
            }
            p.teleportAsync(to);
        });
    }

    // сломал спелый урожай: он сажается заново за счёт одного семени из дропа
    @EventHandler(ignoreCancelled = true)
    public void onDrop(BlockDropItemEvent e) {
        if (!(e.getBlockState().getBlockData() instanceof Ageable crop) || crop.getAge() < crop.getMaximumAge()) return;
        Material type = e.getBlockState().getType();
        Material seed = switch (type) {
            case WHEAT -> Material.WHEAT_SEEDS;
            case CARROTS -> Material.CARROT;
            case POTATOES -> Material.POTATO;
            case BEETROOTS -> Material.BEETROOT_SEEDS;
            case NETHER_WART -> Material.NETHER_WART;
            default -> null;
        };
        if (seed == null) return;
        for (Item item : e.getItems()) {
            ItemStack stack = item.getItemStack();
            if (stack.getType() != seed) continue;
            if (stack.getAmount() > 1) {
                stack.setAmount(stack.getAmount() - 1);
                item.setItemStack(stack);
            } else {
                e.getItems().remove(item);
            }
            crop.setAge(0);
            Block block = e.getBlock();
            plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (block.getType() == Material.AIR && block.canPlace(crop)) block.setBlockData(crop);
            });
            return;
        }
    }

    private void say(Player p, String text, NamedTextColor color) {
        p.sendMessage(Component.text(text, color));
    }
}
