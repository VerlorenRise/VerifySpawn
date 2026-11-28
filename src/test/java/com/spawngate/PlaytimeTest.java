package com.spawngate;

import com.spawngate.data.PlayerData;
import com.spawngate.database.DatabaseManager;
import com.spawngate.hook.AuthMeHook;
import com.spawngate.manager.VerificationManager;
import com.spawngate.task.PlaytimeTask;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlaytimeTest {

    @Test void playtimeCountsEachOnlineSessionOnceIncludingItsFinalPartialInterval() {
        PlayerData data = new PlayerData(UUID.randomUUID(), "Guest", true, 1, false, 10750);

        data.updatePlaytime(0);
        data.updatePlaytime(SECONDS.toNanos(20));
        data.updatePlaytime(SECONDS.toNanos(40));
        data.finishPlaytime(SECONDS.toNanos(43));
        data.finishPlaytime(SECONDS.toNanos(45));
        assertEquals(10793, data.getPlaytimeSeconds());

        data.updatePlaytime(SECONDS.toNanos(1000));
        assertEquals(10793, data.getPlaytimeSeconds());
        data.updatePlaytime(SECONDS.toNanos(1007));
        assertEquals(10800, data.getPlaytimeSeconds());
    }

    @Test void autoVerificationRequiresThreeHoursAndAnAuthenticatedPlayerWhoAcceptedRules() {
        SpawnGatePlugin plugin = mock(SpawnGatePlugin.class);
        DatabaseManager database = mock(DatabaseManager.class);
        AuthMeHook auth = mock(AuthMeHook.class);
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        PlayerData data = new PlayerData(id, "Guest", false, 1, false, 10800);
        VerificationManager manager = spy(new VerificationManager(plugin));
        doNothing().when(manager).triggerAutoVerify(player, data);
        when(plugin.getVerificationManager()).thenReturn(manager);
        when(plugin.getAuthMeHook()).thenReturn(auth);
        when(plugin.getDatabaseManager()).thenReturn(database);
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        when(database.getCached(id)).thenReturn(data);
        when(player.getUniqueId()).thenReturn(id);

        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getOnlinePlayers).thenReturn(List.of(player));
            PlaytimeTask task = new PlaytimeTask(plugin);
            task.run();
            data.setRulesCompleted(true);
            task.run();
            verify(manager, never()).triggerAutoVerify(player, data);

            when(auth.isAuthenticated(player)).thenReturn(true);
            data.setPlaytimeSeconds(10799);
            task.run();
            verify(manager, never()).triggerAutoVerify(player, data);

            data.setPlaytimeSeconds(10800);
            task.run();
            verify(manager).triggerAutoVerify(player, data);
        }
    }
}
