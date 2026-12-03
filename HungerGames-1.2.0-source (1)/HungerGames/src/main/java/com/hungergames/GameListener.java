package com.hungergames;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;

import java.util.UUID;

public final class GameListener implements Listener {
    private final HungerGamesPlugin plugin;

    public GameListener(HungerGamesPlugin plugin) {
        this.plugin = plugin;
    }

    private Game at(Block b) {
        return plugin.gameInWorld(b.getWorld());
    }

    // ---------------------------------------------------------------- players

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.lobby().leave(e.getPlayer());
        Game g = plugin.gameOf(e.getPlayer().getUniqueId());
        if (g != null) g.leave(e.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!e.hasChangedPosition()) return;
        Game g = plugin.gameOf(e.getPlayer().getUniqueId());
        if (g != null) g.handleMove(e);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (plugin.lobby().has(p.getUniqueId())) {
            e.setCancelled(true);
            return;
        }
        Game g = plugin.gameOf(p.getUniqueId());
        if (g != null) g.handleDamage(e, p);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerDeath(PlayerDeathEvent e) {
        Game g = plugin.gameOf(e.getEntity().getUniqueId());
        if (g != null) g.handleVanillaDeath(e);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Game g = plugin.gameOf(e.getPlayer().getUniqueId());
        if (g != null) g.handleRespawn(e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (plugin.lobby().has(p.getUniqueId())) {
            e.setCancelled(true);
            return;
        }
        Game g = plugin.gameOf(p.getUniqueId());
        if (g != null && g.state() != Game.State.RUNNING) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (plugin.lobby().has(e.getPlayer().getUniqueId())) {
            e.setCancelled(true);
            return;
        }
        Game g = plugin.gameOf(e.getPlayer().getUniqueId());
        if (g != null && (g.state() == Game.State.WAITING || g.state() == Game.State.LOBBY_COUNTDOWN
                || g.state() == Game.State.FREEZE || g.isSpectator(e.getPlayer().getUniqueId()))) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        Game g = plugin.gameOf(id);
        if (g == null) return;
        if (g.state() == Game.State.FREEZE || g.isSpectator(id)) {
            e.setCancelled(true);
            return;
        }
        Block b = e.getClickedBlock();
        if (b != null && e.getAction() == Action.RIGHT_CLICK_BLOCK && b.getType() == Material.BEACON) e.setCancelled(true);
    }

    /** Keeps the game mode we set (Multiverse and others like to force the world's default). */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onGameMode(PlayerGameModeChangeEvent e) {
        org.bukkit.GameMode locked = plugin.lockedMode(e.getPlayer().getUniqueId());
        if (locked != null && e.getNewGameMode() != locked) e.setCancelled(true);
    }

    // ---------------------------------------------------------------- lobby items + vote menus

    @EventHandler(priority = EventPriority.HIGH)
    public void onLobbyItem(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        if (!plugin.lobby().has(p.getUniqueId())) return;
        e.setCancelled(true);
        plugin.lobby().handleItemUse(p, e.getItem());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onLobbyClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        Inventory top = e.getView().getTopInventory();
        if (top.getHolder() instanceof VoteMenu menu) {
            e.setCancelled(true);
            if (e.getClickedInventory() == top) plugin.lobby().handleMenuClick(p, menu, e.getSlot());
            return;
        }
        if (plugin.lobby().has(p.getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onLobbyDrag(InventoryDragEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getView().getTopInventory().getHolder() instanceof VoteMenu || plugin.lobby().has(p.getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent e) {
        if (plugin.lobby().has(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    // ---------------------------------------------------------------- mutts + event mobs

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent e) {
        for (Game g : plugin.games()) {
            if (g.isHordeMob(e.getEntity())) {
                Entity target = e.getTarget();
                if (target == null || !g.hordeMayTarget(target)) e.setCancelled(true);
                return;
            }
            if (g.isMutt(e.getEntity())) {
                Entity target = e.getTarget();
                if (target == null || !g.muttMayTarget(e.getEntity(), target)) e.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler
    public void onEntityDeath(EntityDeathEvent e) {
        for (Game g : plugin.games()) {
            if (g.isHordeMob(e.getEntity())) {
                g.handleHordeDeath(e);
                return;
            }
            if (g.isMutt(e.getEntity())) {
                g.handleMuttDeath(e);
                return;
            }
        }
    }

    /** While we spawn a Mutt / horde mob, override other plugins that cancel monster spawns. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMuttSpawn(CreatureSpawnEvent e) {
        if (plugin.muttSpawning && e.isCancelled()) e.setCancelled(false);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        Game g = plugin.gameInWorld(e.getLocation().getWorld());
        if (g != null && e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM) e.setCancelled(true);
    }

    // ---------------------------------------------------------------- airdrops

    @EventHandler
    public void onInvClick(InventoryClickEvent e) {
        for (Game g : plugin.games()) g.checkAirdrop(e.getInventory());
    }

    @EventHandler
    public void onInvDrag(InventoryDragEvent e) {
        for (Game g : plugin.games()) g.checkAirdrop(e.getInventory());
    }

    @EventHandler
    public void onInvClose(InventoryCloseEvent e) {
        for (Game g : plugin.games()) g.checkAirdrop(e.getInventory());
    }

    // ---------------------------------------------------------------- blocks + map reset logging

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Game g = at(e.getBlock());
        if (g == null) return;
        if (g.isProtected(e.getBlock())) {
            e.setCancelled(true);
            return;
        }
        if (plugin.gameOf(e.getPlayer().getUniqueId()) == g && !g.allowBreak()) {
            e.setCancelled(true);
            return;
        }
        g.record(e.getBlock(), true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Game g = at(e.getBlock());
        if (g == null) return;
        if (plugin.gameOf(e.getPlayer().getUniqueId()) == g && !g.allowPlace()) {
            e.setCancelled(true);
            return;
        }
        if (e instanceof BlockMultiPlaceEvent m) {
            for (BlockState s : m.getReplacedBlockStates()) g.record(s);
        } else {
            g.record(e.getBlockReplacedState());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        Game g = plugin.gameInWorld(e.getLocation().getWorld());
        if (g == null) return;
        e.blockList().removeIf(g::isProtected);
        for (Block b : e.blockList()) g.record(b, true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        Game g = at(e.getBlock());
        if (g == null) return;
        e.blockList().removeIf(g::isProtected);
        for (Block b : e.blockList()) g.record(b, true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        Game g = at(e.getBlock());
        if (g != null) g.record(e.getToBlock(), false);
    }

    @EventHandler(ignoreCancelled = true)
    public void onForm(BlockFormEvent e) {
        Game g = at(e.getBlock());
        if (g != null) g.record(e.getBlock(), false);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFade(BlockFadeEvent e) {
        Game g = at(e.getBlock());
        if (g != null) g.record(e.getBlock(), false);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        Game g = at(e.getBlock());
        if (g == null) return;
        if (g.isProtected(e.getBlock())) {
            e.setCancelled(true);
            return;
        }
        g.record(e.getBlock(), true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        Game g = at(e.getBlock());
        if (g != null) g.record(e.getBlock(), false);
    }

    @EventHandler(ignoreCancelled = true)
    public void onLeaves(LeavesDecayEvent e) {
        Game g = at(e.getBlock());
        if (g != null) g.record(e.getBlock(), false);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityChange(EntityChangeBlockEvent e) {
        Game g = at(e.getBlock());
        if (g != null) g.record(e.getBlock(), false);
    }

    @EventHandler(ignoreCancelled = true)
    public void onGrow(StructureGrowEvent e) {
        Game g = plugin.gameInWorld(e.getLocation().getWorld());
        if (g == null) return;
        for (BlockState s : e.getBlocks()) g.record(s);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        Game g = at(e.getBlock());
        if (g != null) g.record(e.getBlock(), false);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        Game g = at(e.getBlock());
        if (g != null) g.record(e.getBlock(), false);
    }
}
