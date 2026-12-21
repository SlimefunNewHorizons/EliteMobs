package com.magmaguy.elitemobs.integrations.drakes;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Clean player-facing GUI for DrakesCraft EliteMobs settings.
 * Lets island, town, and ProtectionStones/WorldGuard owners toggle EliteMobs inside
 * their own zone without granting any admin permissions.
 */
final class DrakesEliteMenu implements Listener {

    static final class MenuHolder implements InventoryHolder {
        private final String zoneKey;
        private final boolean canToggle;
        private final boolean currentlyEnabled;
        private Inventory inventory;

        MenuHolder(String zoneKey, boolean canToggle, boolean currentlyEnabled) {
            this.zoneKey = zoneKey;
            this.canToggle = canToggle;
            this.currentlyEnabled = currentlyEnabled;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final DrakesZoneOptInService optInService;

    DrakesEliteMenu(DrakesZoneOptInService optInService) {
        this.optInService = optInService;
    }

    void open(Player player) {
        String worldName = player.getWorld().getName();
        DrakesModalityFilter.WorldMode mode = DrakesModalityFilter.modeOf(worldName);
        if (mode == DrakesModalityFilter.WorldMode.LOCKED_BLOCKED && !player.hasPermission(DrakesModalityFilter.bypassPermission())) {
            player.sendMessage(ChatColor.RED + "[DrakesCraft] " + ChatColor.GRAY
                    + "EliteMobs esta desactivado permanentemente en esta modalidad (100% vanilla).");
            return;
        }

        Optional<DrakesZoneOptInService.ZoneInfo> zoneOpt = optInService.resolveZone(player.getLocation(), player);
        String zoneKey = zoneOpt.map(DrakesZoneOptInService.ZoneInfo::key).orElse(null);
        boolean isOwner = zoneOpt.map(DrakesZoneOptInService.ZoneInfo::playerOwns).orElse(false)
                || player.hasPermission(DrakesModalityFilter.bypassPermission());
        boolean enabledHere = optInService.isSpawnAllowed(worldName, zoneKey);
        boolean canToggle = mode != DrakesModalityFilter.WorldMode.LOCKED_BLOCKED && zoneKey != null && isOwner;

        MenuHolder holder = new MenuHolder(zoneKey, canToggle, enabledHere);
        Inventory inv = Bukkit.createInventory(holder, 27, ChatColor.DARK_PURPLE + "EliteMobs " + ChatColor.GRAY + "· DrakesCraft");
        holder.inventory = inv;

        // Border glass
        ItemStack filler = makeItem(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < 27; i++) {
            inv.setItem(i, filler);
        }

        // Slot 11: Modality Status
        String modeLabel = switch (mode) {
            case ALLOWED_DEFAULT -> ChatColor.GREEN + "Activo por defecto";
            case OPT_IN_ONLY -> ChatColor.YELLOW + "Opcional (Opt-in por zona)";
            case LOCKED_BLOCKED -> ChatColor.RED + "Bloqueado (Vanilla)";
        };
        inv.setItem(11, makeItem(
                Material.COMPASS,
                ChatColor.AQUA + "Estado de esta Modalidad",
                List.of(
                        ChatColor.GRAY + "Mundo: " + ChatColor.WHITE + worldName,
                        ChatColor.GRAY + "Regla: " + modeLabel,
                        ChatColor.GRAY + "Spawn aqui: " + (enabledHere ? ChatColor.GREEN + "SI" : ChatColor.RED + "NO")
                )
        ));

        // Slot 13: Zone Opt-in Toggle
        Material toggleMat = canToggle
                ? (enabledHere ? Material.LIME_DYE : Material.RED_DYE)
                : Material.GRAY_DYE;
        String toggleTitle = canToggle
                ? (enabledHere ? ChatColor.GREEN + "EliteMobs ACTIVO en tu zona" : ChatColor.RED + "EliteMobs DESACTIVADO en tu zona")
                : ChatColor.GRAY + "Sin proteccion propia aqui";
        List<String> toggleLore = new ArrayList<>();
        if (zoneOpt.isPresent()) {
            DrakesZoneOptInService.ZoneInfo z = zoneOpt.get();
            toggleLore.add(ChatColor.GRAY + "Zona: " + ChatColor.WHITE + z.label());
            toggleLore.add(ChatColor.GRAY + "Sistema: " + ChatColor.WHITE + z.provider());
            if (isOwner) {
                toggleLore.add("");
                toggleLore.add(ChatColor.YELLOW + "Click para " + (enabledHere ? "DESACTIVAR" : "ACTIVAR"));
                toggleLore.add(ChatColor.DARK_GRAY + "Solo afecta a tu proteccion/isla/pueblo.");
            } else {
                toggleLore.add("");
                toggleLore.add(ChatColor.RED + "Solo el dueno/alcalde puede cambiarlo.");
            }
        } else {
            toggleLore.add(ChatColor.GRAY + "Parate dentro de tu proteccion,");
            toggleLore.add(ChatColor.GRAY + "isla (SkyBlock/OneBlock) o pueblo (Towny).");
        }
        inv.setItem(13, makeItem(toggleMat, toggleTitle, toggleLore));

        // Slot 15: Arenas & Slimefun Loot info
        inv.setItem(15, makeItem(
                Material.NETHERITE_SWORD,
                ChatColor.GOLD + "Arenas, Jefes y Botin",
                List.of(
                        ChatColor.GRAY + "21 jefes custom de DrakesCraft listos.",
                        ChatColor.GRAY + "Arenas y Dungeons PvE habilitados.",
                        ChatColor.GRAY + "Loot bonus Slimefun: " + ChatColor.YELLOW + "tier medio",
                        ChatColor.DARK_GRAY + "(Sin items OP ni generadores Ventus)"
                )
        ));

        // Slot 22: Close
        inv.setItem(22, makeItem(Material.BARRIER, ChatColor.RED + "Cerrar", List.of()));

        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof MenuHolder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;

        int slot = event.getRawSlot();
        if (slot == 22) {
            player.closeInventory();
            return;
        }
        if (slot == 13 && holder.canToggle && holder.zoneKey != null) {
            boolean next = !holder.currentlyEnabled;
            optInService.setZoneOverride(holder.zoneKey, next);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, next ? 1.2f : 0.8f);
            player.sendMessage(ChatColor.DARK_PURPLE + "[EliteMobs] " + ChatColor.GRAY
                    + "Generacion en tu zona ahora: "
                    + (next ? ChatColor.GREEN + "ACTIVADA" : ChatColor.RED + "DESACTIVADA"));
            open(player);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof MenuHolder) event.setCancelled(true);
    }

    private static ItemStack makeItem(Material material, String name, List<String> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            meta.setLore(lore);
            stack.setItemMeta(meta);
        }
        return stack;
    }
}
