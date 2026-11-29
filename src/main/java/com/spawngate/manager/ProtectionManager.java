package com.spawngate.manager;

import com.spawngate.SpawnGatePlugin;
import com.spawngate.data.PlayerData;
import com.spawngate.hook.CoreProtectHistory;
import com.spawngate.util.TimeFormatter;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.NamespacedKey;
import org.bukkit.plugin.Plugin;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

public class ProtectionManager {

    public enum Access { ALLOWED, FOREIGN, LOADING }

    private CoreProtectHistory history;
    private final SpawnGatePlugin plugin;
    private final NamespacedKey entityOwnerKey;

    public ProtectionManager(SpawnGatePlugin plugin) {
        this.plugin = plugin;
        this.entityOwnerKey = new NamespacedKey(plugin, "placed_by");
    }

    public void enableHistory(Plugin coreProtect) {
        history = CoreProtectHistory.connect(plugin, coreProtect, this);
    }

    public void prepareHistory(Player player) {
        if (history != null && isRestricted(player)) history.ready(player.getChunk());
    }

    public String getPlacedBy(Block block) {
        return block.getChunk().getPersistentDataContainer().get(blockKey(block), PersistentDataType.STRING);
    }

    public void setPlacedBy(Block block, String owner) {
        if (history != null) history.changed(block);
        setOwner(block.getChunk().getPersistentDataContainer(), blockKey(block), owner);
    }

    public String getPlacedBy(Entity entity) {
        return entity.getPersistentDataContainer().get(entityOwnerKey, PersistentDataType.STRING);
    }

    public void setPlacedBy(Entity entity, String owner) {
        setOwner(entity.getPersistentDataContainer(), entityOwnerKey, owner);
    }

    private NamespacedKey blockKey(Block block) {
        // Chunk storage already identifies the world and chunk.
        String position = "placed/" + (block.getX() & 15) + "/" + block.getY() + "/" + (block.getZ() & 15);
        return new NamespacedKey(entityOwnerKey.getNamespace(), position);
    }

    private void setOwner(PersistentDataContainer data, NamespacedKey key, String owner) {
        if (owner != null) {
            data.set(key, PersistentDataType.STRING, owner);
        } else if (data.has(key, PersistentDataType.STRING)) {
            data.remove(key);
        }
    }

    public Access access(Player player, Block block) {
        String owner = getPlacedBy(block);
        if (owner == null && history != null && isRestricted(player) && !history.ready(block.getChunk())) {
            return Access.LOADING;
        }
        return access(player, owner);
    }

    public Access access(Player player, Entity entity) {
        return access(player, getPlacedBy(entity));
    }

    private Access access(Player player, String owner) {
        if (owner == null || owner.equals(player.getUniqueId().toString())
                || owner.equalsIgnoreCase("name:" + player.getName())) return Access.ALLOWED;
        return isRestricted(player) ? Access.FOREIGN : Access.ALLOWED;
    }

    private boolean isRestricted(Player player) {
        if (player.hasPermission("spawngate.bypass") || player.isOp()) {
            return false;
        }

        PlayerData data = plugin.getDatabaseManager().getCached(player.getUniqueId());
        if (data == null) {
            data = plugin.getDatabaseManager().getOrLoad(player.getUniqueId(), player.getName());
        }

        return !data.isVerified();
    }

    public void sendRestrictedWarning(Player player) {
        PlayerData data = plugin.getDatabaseManager().getOrLoad(player.getUniqueId(), player.getName());
        long cooldownSec = plugin.getConfig().getLong("verification.message-cooldown-seconds", 5);
        if (!data.checkAndSetWarningCooldown(cooldownSec * 1000L)) {
            return;
        }

        long remainingSeconds = Math.max(0, plugin.getVerificationManager().getTargetSeconds() - data.getPlaytimeSeconds());
        String formattedRemaining = TimeFormatter.formatRemainingTime(remainingSeconds);
        String discordUrl = plugin.getConfig().getString("verification.discord-url", "https://discord.gg/CAf7PbhZBW");
        String template = plugin.getConfig().getString("messages.spawn-restricted", "");
        String formattedMsg = template
                .replace("<discord>", discordUrl)
                .replace("<remaining_time>", formattedRemaining);

        player.sendMessage(MiniMessage.miniMessage().deserialize(formattedMsg));
    }
}
