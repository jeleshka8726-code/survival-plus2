package me.server.survivalplus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.server.ServerListPingEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.List;

// название в списке серверов, оформление таба и меню
final class Style implements Listener, CommandExecutor {
    private final SurvivalPlus plugin;

    private static final class Menu implements InventoryHolder {
        Inventory inventory;
        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    Style(SurvivalPlus plugin) {
        this.plugin = plugin;
        plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            Component header = text("tab-header");
            Component footer = text("tab-footer");
            for (Player p : plugin.getServer().getOnlinePlayers()) p.sendPlayerListHeaderAndFooter(header, footer);
        }, 20L, 40L);
    }

    private Component text(String key) {
        return MiniMessage.miniMessage().deserialize(plugin.getConfig().getString(key, ""));
    }

    @EventHandler
    public void onPing(ServerListPingEvent e) {
        e.motd(text("motd"));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        Menu menu = new Menu();
        menu.inventory = plugin.getServer().createInventory(menu, 27, text("menu-title"));
        menu.inventory.setItem(10, icon(Material.DIAMOND, "<aqua>Ежедневная награда"));
        menu.inventory.setItem(12, icon(Material.OAK_STAIRS, "<gold>Сесть"));
        menu.inventory.setItem(14, icon(Material.ENDER_PEARL, "<light_purple>Случайный телепорт"));
        menu.inventory.setItem(16, icon(Material.BOOK, "<green>Крафты",
                "<gray>Кисть: кисть + светопыль", "<gray>Радио: железо + медь + редстоун"));
        p.openInventory(menu.inventory);
        return true;
    }

    private ItemStack icon(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        stack.editMeta(m -> {
            m.displayName(MiniMessage.miniMessage().deserialize(name));
            m.lore(List.of(lore).stream().map(MiniMessage.miniMessage()::deserialize).toList());
        });
        return stack;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        String command = switch (e.getSlot()) {
            case 10 -> "survivalplus:daily";
            case 12 -> "survivalplus:sit";
            case 14 -> "survivalplus:rtp";
            default -> null;
        };
        if (command == null) return;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            p.closeInventory();
            p.performCommand(command);
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }
}
