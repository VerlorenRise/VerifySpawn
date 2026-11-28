package com.spawngate.task;

import com.spawngate.SpawnGatePlugin;
import com.spawngate.data.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

public class PlaytimeTask extends BukkitRunnable {

    private final SpawnGatePlugin plugin;

    public PlaytimeTask(SpawnGatePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        long targetSeconds = plugin.getVerificationManager().getTargetSeconds();

        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerData data = plugin.getDatabaseManager().getCached(player.getUniqueId());
            if (data == null) continue;

            if (plugin.getVerificationManager().updatePlaytime(player, data)
                    && data.getPlaytimeSeconds() >= targetSeconds) {
                plugin.getVerificationManager().triggerAutoVerify(player, data);
            }
        }

        plugin.getDatabaseManager().saveAll();
    }
}
