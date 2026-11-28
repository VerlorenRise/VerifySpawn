package com.spawngate.manager;

import com.spawngate.SpawnGatePlugin;
import com.spawngate.data.PlayerData;
import com.spawngate.util.TimeFormatter;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

public class ProtectionManager {

    private final SpawnGatePlugin plugin;
    private final NamespacedKey entityOwnerKey;

    public ProtectionManager(SpawnGatePlugin plugin) {
        this.plugin = plugin;
        this.entityOwnerKey = new NamespacedKey(plugin, "placed_by");
    }

    public String getPlacedBy(Block block) {
        return block.getChunk().getPersistentDataContainer().get(blockKey(block), PersistentDataType.STRING);
    }

    public void setPlacedBy(Block block, String owner) {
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

    public boolean isProtectedFrom(Player player, Block block) {
        return isProtectedFrom(player, getPlacedBy(block));
    }

    public boolean isProtectedFrom(Player player, Entity entity) {
        return isProtectedFrom(player, getPlacedBy(entity));
    }

    private boolean isProtectedFrom(Player player, String owner) {
        return owner != null && !owner.equals(player.getUniqueId().toString()) && isRestricted(player);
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
