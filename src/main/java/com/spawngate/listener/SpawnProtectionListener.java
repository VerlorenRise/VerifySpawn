package com.spawngate.listener;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import com.spawngate.manager.ProtectionManager;
import com.spawngate.manager.ProtectionManager.Access;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.PistonMoveReaction;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.inventory.InventoryHolder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SpawnProtectionListener implements Listener {

    private final ProtectionManager protection;

    public SpawnProtectionListener(ProtectionManager protection) {
        this.protection = protection;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        deny(event, player, protection.access(player, event.getBlock()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void forgetBrokenBlock(BlockBreakEvent event) {
        protection.setPlacedBy(event.getBlock(), null);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockReplace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        // The world already has the new block. Check the ownership at each replaced position.
        for (BlockState state : replacedBlocks(event)) {
            if (!state.getType().isAir() && deny(event, player, protection.access(player, state.getBlock()))) return;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void recordPlacement(BlockPlaceEvent event) {
        if (!event.canBuild()) return;
        String owner = event.getPlayer().getUniqueId().toString();
        for (BlockState state : replacedBlocks(event)) {
            protection.setPlacedBy(state.getBlock(), owner);
        }
    }

    private List<BlockState> replacedBlocks(BlockPlaceEvent event) {
        if (event instanceof BlockMultiPlaceEvent multiPlace) {
            return multiPlace.getReplacedBlockStates();
        }
        return List.of(event.getBlockReplacedState());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Block clicked = event.getClickedBlock();
        Player player = event.getPlayer();
        if (clicked == null) return;
        Access access = protection.access(player, clicked);
        if (access == Access.ALLOWED) return;

        if (event.getAction() == Action.RIGHT_CLICK_BLOCK
                && player.isSneaking() && event.getMaterial().isBlock()) {
            // Let the held block be placed adjacent to the protected block.
            event.setUseInteractedBlock(Event.Result.DENY);
            return;
        }
        deny(event, player, access);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        InventoryHolder holder = event.getInventory().getHolder();
        if (holder instanceof DoubleChest chest) {
            if (!denyInventory(event, player, chest.getLeftSide())) denyInventory(event, player, chest.getRightSide());
        } else {
            denyInventory(event, player, holder);
        }
    }

    private boolean denyInventory(InventoryOpenEvent event, Player player, InventoryHolder holder) {
        return holder instanceof BlockState state && deny(event, player, protection.access(player, state.getBlock()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        Player player = event.getPlayer();
        deny(event, player, protection.access(player, event.getBlock()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        Player player = event.getPlayer();
        deny(event, player, protection.access(player, event.getBlock()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent event) {
        if (event.getPlayer() != null) {
            protection.setPlacedBy(event.getEntity(), event.getPlayer().getUniqueId().toString());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent event) {
        if (event.getPlayer() != null) {
            protection.setPlacedBy(event.getEntity(), event.getPlayer().getUniqueId().toString());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        deny(event, player, protection.access(player, event.getRightClicked()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractAtEntity(PlayerInteractAtEntityEvent event) {
        onInteractEntity(event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onManipulateArmorStand(PlayerArmorStandManipulateEvent event) {
        onInteractEntity(event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent event) {
        denyDamage(event, event.getRemover(), event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        denyDamage(event, event.getDamager(), event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleDamage(VehicleDamageEvent event) {
        denyDamage(event, event.getAttacker(), event.getVehicle());
    }

    private void denyDamage(Cancellable event, Entity attacker, Entity target) {
        Object source = attacker instanceof Projectile projectile ? projectile.getShooter() : attacker;
        if (source instanceof Player player) {
            deny(event, player, protection.access(player, target));
        }
    }

    private boolean deny(Cancellable event, Player player, Access access) {
        if (access == Access.ALLOWED) return false;
        event.setCancelled(true);
        if (access == Access.LOADING) {
            player.sendActionBar(Component.text("Проверяем историю блоков. Повторите действие через секунду."));
        } else {
            protection.sendRestrictedWarning(player);
        }
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockDestroy(BlockDestroyEvent event) {
        protection.setPlacedBy(event.getBlock(), null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBurn(BlockBurnEvent event) {
        protection.setPlacedBy(event.getBlock(), null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLeavesDecay(LeavesDecayEvent event) {
        protection.setPlacedBy(event.getBlock(), null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplosion(BlockExplodeEvent event) {
        forgetBlocks(event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplosion(EntityExplodeEvent event) {
        forgetBlocks(event.blockList());
    }

    private void forgetBlocks(List<Block> blocks) {
        for (Block block : blocks) {
            protection.setPlacedBy(block, null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        Block block = event.getBlock();
        if (event.getEntity() instanceof FallingBlock falling) {
            if (event.getTo().isAir() || event.getTo() == Material.WATER) {
                protection.setPlacedBy(falling, protection.getPlacedBy(block));
            } else {
                protection.setPlacedBy(block, protection.getPlacedBy(falling));
                return;
            }
        }
        protection.setPlacedBy(block, null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        moveBlocks(event.getBlocks(), event.getDirection());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        moveBlocks(event.getBlocks(), event.getDirection());
    }

    private void moveBlocks(List<Block> blocks, BlockFace direction) {
        Map<Block, String> moved = new HashMap<>();
        for (Block block : blocks) {
            if (block.getPistonMoveReaction() != PistonMoveReaction.BREAK) {
                moved.put(block.getRelative(direction), protection.getPlacedBy(block));
            }
            protection.setPlacedBy(block, null);
        }
        moved.forEach(protection::setPlacedBy);
    }
}
