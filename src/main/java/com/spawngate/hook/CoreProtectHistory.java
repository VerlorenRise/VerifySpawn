package com.spawngate.hook;

import com.spawngate.SpawnGatePlugin;
import com.spawngate.manager.ProtectionManager;
import net.coreprotect.CoreProtect;
import net.coreprotect.CoreProtectAPI;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

public final class CoreProtectHistory {
    private record ChunkId(UUID world, int x, int z) {}
    private record Position(int x, int y, int z) {}
    private record Placement(Position position, Material material, String username) {}

    private final SpawnGatePlugin plugin;
    private final CoreProtectAPI api;
    private final ProtectionManager protection;
    private final NamespacedKey completed;
    // Only accessed on the server thread. Ignore changes made while the history is loading.
    private final Map<ChunkId, Set<Position>> pending = new HashMap<>();

    private CoreProtectHistory(SpawnGatePlugin plugin, CoreProtectAPI api, ProtectionManager protection) {
        this.plugin = plugin;
        this.api = api;
        this.protection = protection;
        this.completed = new NamespacedKey(plugin, "block_history_imported");
    }

    public static CoreProtectHistory connect(SpawnGatePlugin plugin, Plugin core, ProtectionManager protection) {
        if (core instanceof CoreProtect coreProtect && coreProtect.getAPI().isEnabled()
                && coreProtect.getAPI().APIVersion() >= 12) {
            plugin.getLogger().info("Восстановление владельцев старых блоков из CoreProtect включено.");
            return new CoreProtectHistory(plugin, coreProtect.getAPI(), protection);
        }
        plugin.getLogger().warning("История блоков недоступна. Проверьте версию CoreProtect и настройку api-enabled.");
        return null;
    }

    public boolean ready(Chunk chunk) {
        if (chunk.getPersistentDataContainer().has(completed, PersistentDataType.BYTE)) return true;
        World world = chunk.getWorld();
        ChunkId id = new ChunkId(world.getUID(), chunk.getX(), chunk.getZ());
        if (!pending.containsKey(id)) {
            pending.put(id, new HashSet<>());
            Location center = new Location(world, id.x * 16 + 8, 0, id.z * 16 + 8);
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> load(id, center));
        }
        return false;
    }

    public void changed(Block block) {
        if (pending.isEmpty()) return;
        ChunkId id = new ChunkId(block.getWorld().getUID(), block.getX() >> 4, block.getZ() >> 4);
        Set<Position> changes = pending.get(id);
        if (changes != null) changes.add(new Position(block.getX(), block.getY(), block.getZ()));
    }

    private void load(ChunkId id, Location center) {
        try {
            List<Placement> placements = readPlacements(id, center);
            Bukkit.getScheduler().runTask(plugin, () -> apply(id, placements.iterator()));
        } catch (RuntimeException ex) {
            if (!plugin.isEnabled()) return;
            plugin.getLogger().log(Level.WARNING, "Не удалось загрузить историю CoreProtect для " + id, ex);
            Bukkit.getScheduler().runTaskLater(plugin, () -> pending.remove(id), 100L);
        }
    }

    private List<Placement> readPlacements(ChunkId id, Location center) {
        Set<Position> seen = new HashSet<>();
        List<Placement> placements = new ArrayList<>();
        int pageSize = 4096;
        for (int offset = 0; ; offset += pageSize) {
            // CoreProtect returns newest first. Include removals and system actors so an
            // older player placement cannot revive after that block has been replaced.
            List<String[]> rows = api.performPartialLookup(Integer.MAX_VALUE, null, null, null, null,
                    new ArrayList<>(List.of(0, 1)), 12, center, offset, pageSize);
            if (rows == null) throw new IllegalStateException("CoreProtect lookup unavailable");
            for (String[] raw : rows) {
                var row = api.parseResult(raw);
                if (row.isRolledBack() || (row.getX() >> 4) != id.x || (row.getZ() >> 4) != id.z) continue;
                Position pos = new Position(row.getX(), row.getY(), row.getZ());
                if (!seen.add(pos) || row.getActionId() != 1) continue;
                String user = row.getPlayer();
                if (user != null && !user.isBlank() && !user.startsWith("#")) {
                    placements.add(new Placement(pos, row.getType(), user));
                }
            }
            if (rows.size() < pageSize) return placements;
        }
    }

    private void apply(ChunkId id, Iterator<Placement> placements) {
        World world = Bukkit.getWorld(id.world);
        if (world == null || !world.isChunkLoaded(id.x, id.z)) {
            pending.remove(id);
            return;
        }

        Set<Position> changes = pending.get(id);
        for (int count = 0; count < 256 && placements.hasNext(); count++) {
            Placement entry = placements.next();
            Position pos = entry.position;
            if (changes.contains(pos) || pos.y < world.getMinHeight() || pos.y >= world.getMaxHeight()) continue;
            Block block = world.getBlockAt(pos.x, pos.y, pos.z);
            if (block.getType() == entry.material && protection.getPlacedBy(block) == null) {
                // The public block history identifies players by name. Use the local UUID
                // when available without making a blocking player-profile lookup.
                OfflinePlayer known = Bukkit.getOfflinePlayerIfCached(entry.username);
                protection.setPlacedBy(block, known == null ? "name:" + entry.username : known.getUniqueId().toString());
            }
        }
        if (placements.hasNext()) {
            Bukkit.getScheduler().runTask(plugin, () -> apply(id, placements));
            return;
        }
        world.getChunkAt(id.x, id.z).getPersistentDataContainer().set(completed, PersistentDataType.BYTE, (byte) 1);
        pending.remove(id);
    }
}
