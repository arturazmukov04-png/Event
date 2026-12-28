package ru.smp.bloodblade;

import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;

/** Участники и защита арены. */
public class EventListeners implements Listener {
    private final BloodBladePlugin plugin;

    public EventListeners(BloodBladePlugin plugin) { this.plugin = plugin; }

    private boolean guarded(Block b) {
        return plugin.arena != null && plugin.state != BloodBladePlugin.State.IDLE
                && plugin.state != BloodBladePlugin.State.COUNTDOWN && plugin.arena.contains(b.getLocation());
    }

    private boolean fighter(Player p) { return plugin.fighters.contains(p.getUniqueId()); }

    @EventHandler public void onBreak(BlockBreakEvent e) { if (guarded(e.getBlock())) e.setCancelled(true); }
    @EventHandler public void onPlace(BlockPlaceEvent e) { if (guarded(e.getBlock())) e.setCancelled(true); }
    @EventHandler public void onBucket(PlayerBucketEmptyEvent e) { if (guarded(e.getBlock())) e.setCancelled(true); }
    @EventHandler public void onFill(PlayerBucketFillEvent e) { if (guarded(e.getBlock())) e.setCancelled(true); }
    @EventHandler public void onFlow(BlockFromToEvent e) { if (guarded(e.getToBlock())) e.setCancelled(true); }
    @EventHandler public void onIgnite(BlockIgniteEvent e) { if (guarded(e.getBlock())) e.setCancelled(true); }
    @EventHandler public void onForm(BlockFormEvent e) { if (guarded(e.getBlock())) e.setCancelled(true); }
    @EventHandler public void onSpread(BlockSpreadEvent e) { if (guarded(e.getBlock())) e.setCancelled(true); }
    @EventHandler public void onExplode(EntityExplodeEvent e) { e.blockList().removeIf(this::guarded); }
    @EventHandler public void onBlockExplode(BlockExplodeEvent e) { e.blockList().removeIf(this::guarded); }
    @EventHandler public void onChange(EntityChangeBlockEvent e) { if (guarded(e.getBlock())) e.setCancelled(true); }

    @EventHandler public void onPiston(BlockPistonExtendEvent e) {
        if (guarded(e.getBlock()) || e.getBlocks().stream().anyMatch(b -> guarded(b.getRelative(e.getDirection()))))
            e.setCancelled(true);
    }

    @EventHandler public void onSpawn(CreatureSpawnEvent e) {
        if (guarded(e.getLocation().getBlock())) e.setCancelled(true);
    }

    // PvP между участниками разрешён даже внутри приватов
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPvp(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim) || !fighter(victim)) return;
        Object source = e.getDamager() instanceof Projectile pr ? pr.getShooter() : e.getDamager();
        if (source instanceof Player attacker && fighter(attacker)) e.setCancelled(false);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        if (!fighter(p)) return;
        if (plugin.getConfig().getBoolean("keep-inventory", true)) {
            e.setKeepInventory(true);
            e.setKeepLevel(true);
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
        plugin.eliminate(p);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        BloodBladePlugin.Return r = plugin.returns.remove(p.getUniqueId());
        if (r == null) return;
        e.setRespawnLocation(r.loc());
        plugin.getServer().getScheduler().runTask(plugin, () -> p.setGameMode(r.mode()));
        plugin.saveReturns();
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) {
        plugin.joined.remove(e.getPlayer().getUniqueId());
        if (!fighter(e.getPlayer())) return;
        plugin.sendBack(e.getPlayer());
        plugin.eliminate(e.getPlayer());
    }

    @EventHandler public void onJoin(PlayerJoinEvent e) {
        if (!fighter(e.getPlayer())) plugin.sendBack(e.getPlayer()); // возврат после сбоя
    }

    @EventHandler public void onTeleport(PlayerTeleportEvent e) {
        var cause = e.getCause();
        if (fighter(e.getPlayer()) && (cause == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                || cause == PlayerTeleportEvent.TeleportCause.CONSUMABLE_EFFECT)) e.setCancelled(true);
    }

    @EventHandler public void onGlide(EntityToggleGlideEvent e) {
        if (e.isGliding() && e.getEntity() instanceof Player p && fighter(p)) e.setCancelled(true);
    }

    @EventHandler public void onDrop(PlayerDropItemEvent e) {
        if (fighter(e.getPlayer())) e.setCancelled(true);
    }

    // никаких /home, /tpa и т.п. во время боя
    @EventHandler public void onCommand(PlayerCommandPreprocessEvent e) {
        if (!fighter(e.getPlayer()) || e.getPlayer().hasPermission("bloodblade.admin")) return;
        e.setCancelled(true);
        BloodBladePlugin.msg(e.getPlayer(), "Команды во время боя отключены.");
    }
}
