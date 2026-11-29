package com.spawngate;

import com.spawngate.data.PlayerData;
import com.spawngate.database.DatabaseManager;
import com.spawngate.listener.SpawnProtectionListener;
import com.spawngate.manager.ProtectionManager;
import com.spawngate.manager.VerificationManager;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SpawnProtectionTest {

    private SpawnGatePlugin plugin;
    private YamlConfiguration config;

    @BeforeEach void setUp() {
        plugin = mock(SpawnGatePlugin.class);
        config = new YamlConfiguration();
        when(plugin.getConfig()).thenReturn(config);
    }

    @Test void naturalAndGuestOwnedChestStayUsableAfterVerifiedPlayerOpensIt() {
        when(plugin.getName()).thenReturn("SpawnGate");
        DatabaseManager database = mock(DatabaseManager.class);
        when(plugin.getDatabaseManager()).thenReturn(database);
        when(plugin.getVerificationManager()).thenReturn(new VerificationManager(plugin));
        Player guest = player(database, "Guest", false);
        Player otherGuest = player(database, "Other", false);
        Player verified = player(database, "Verified", true);
        Block chest = mock(Block.class);
        BlockState replaced = mock(BlockState.class);
        when(replaced.getType()).thenReturn(Material.AIR);
        when(replaced.getBlock()).thenReturn(chest);
        Chunk chunk = mock(Chunk.class);
        when(chest.getChunk()).thenReturn(chunk);
        when(chest.getX()).thenReturn(2000);
        PersistentDataContainer container = testContainer();
        when(chunk.getPersistentDataContainer()).thenReturn(container);

        ProtectionManager protection = new ProtectionManager(plugin);
        SpawnProtectionListener listener = new SpawnProtectionListener(protection);
        assertFalse(interact(listener, chest, guest).isCancelled());
        assertFalse(breakBlock(listener, chest, guest).isCancelled());

        BlockPlaceEvent place = new BlockPlaceEvent(chest, replaced, chest,
                new ItemStack(Material.CHEST), guest, true, EquipmentSlot.HAND);
        listener.recordPlacement(place);

        assertFalse(interact(listener, chest, verified).isCancelled());
        assertFalse(interact(listener, chest, guest).isCancelled());
        assertTrue(interact(listener, chest, otherGuest).isCancelled());
        assertTrue(breakBlock(listener, chest, otherGuest).isCancelled());

        // A new manager reads the ownership already saved in the chunk.
        ProtectionManager reloaded = new ProtectionManager(plugin);
        assertEquals(ProtectionManager.Access.FOREIGN, reloaded.access(otherGuest, chest));
        assertEquals(ProtectionManager.Access.ALLOWED, reloaded.access(guest, chest));

        BlockBreakEvent ownedBreak = breakBlock(listener, chest, guest);
        assertFalse(ownedBreak.isCancelled());
        listener.forgetBrokenBlock(ownedBreak);
        assertFalse(interact(listener, chest, otherGuest).isCancelled());
        assertNull(protection.getPlacedBy(chest));

        // CoreProtect can have a name for a player whose UUID is no longer in the server cache.
        protection.setPlacedBy(chest, "name:gUeSt");
        assertEquals(ProtectionManager.Access.ALLOWED, protection.access(guest, chest));
        assertEquals(ProtectionManager.Access.FOREIGN, protection.access(otherGuest, chest));
        assertEquals(ProtectionManager.Access.ALLOWED, protection.access(verified, chest));
    }

    @Test void oldDefaultMigratesToThreeHoursAndRefreshesMessagesOnce() throws Exception {
        config.set("config-version", 2);
        config.set("spawn.radius", 200);
        config.set("verification.auto-verify-hours", 48);
        config.set("messages.spawn-restricted", "<red><b>✖ Взаимодействие со спавном заблокировано!</b></red>\n"
                + "<gray>Вы находитесь в зоне спавна (200 блоков).</gray>\nОсталось <remaining_time>\n");
        config.set("messages.rules-completed", "Вы наиграете 48 часов для снятия ограничений на спавне");

        migrate();
        assertEquals(3, config.getInt("config-version"));
        assertEquals(3, config.getInt("verification.auto-verify-hours"));
        assertFalse(config.contains("spawn"));
        assertFalse(config.getString("messages.spawn-restricted").contains("спавна"));
        assertTrue(config.getString("messages.spawn-restricted").contains("<remaining_time>"));
        assertTrue(config.getString("messages.rules-completed").contains("<hours>"));

        config.set("verification.auto-verify-hours", 48);
        migrate();
        assertEquals(48, config.getInt("verification.auto-verify-hours"));
        verify(plugin, times(1)).saveConfig();
    }

    @Test void freshConfigUsesThreeHoursAndExistingCustomThresholdPersists() throws Exception {
        try (var reader = new InputStreamReader(getClass().getResourceAsStream("/config.yml"), StandardCharsets.UTF_8)) {
            config.setDefaults(YamlConfiguration.loadConfiguration(reader));
        }
        assertEquals(10800, new VerificationManager(plugin).getTargetSeconds());
        config.set("config-version", 1);
        config.set("verification.auto-verify-hours", 12);
        config.set("messages.auto-verified", "Свой текст.");
        migrate();
        assertEquals(12, config.getInt("verification.auto-verify-hours"));
        assertEquals("Свой текст.", config.getString("messages.auto-verified"));
    }

    private Player player(DatabaseManager database, String name, boolean verified) {
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn(name);
        PlayerData data = new PlayerData(id, name, true, 1, verified, 0);
        when(database.getCached(id)).thenReturn(data);
        when(database.getOrLoad(id, name)).thenReturn(data);
        return player;
    }

    private PersistentDataContainer testContainer() {
        PersistentDataContainer container = mock(PersistentDataContainer.class);
        Map<NamespacedKey, String> entries = new HashMap<>();
        when(container.get(any(), eq(PersistentDataType.STRING))).thenAnswer(call -> entries.get(call.getArgument(0)));
        when(container.has(any(), eq(PersistentDataType.STRING))).thenAnswer(call -> entries.containsKey(call.getArgument(0)));
        doAnswer(call -> {
            entries.put(call.getArgument(0), call.getArgument(2));
            return null;
        }).when(container).set(any(), eq(PersistentDataType.STRING), anyString());
        doAnswer(call -> {
            entries.remove(call.getArgument(0));
            return null;
        }).when(container).remove(any());
        return container;
    }

    private PlayerInteractEvent interact(SpawnProtectionListener listener, Block block, Player player) {
        PlayerInteractEvent event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, null,
                block, org.bukkit.block.BlockFace.UP, EquipmentSlot.HAND);
        listener.onInteract(event);
        return event;
    }

    private BlockBreakEvent breakBlock(SpawnProtectionListener listener, Block block, Player player) {
        BlockBreakEvent event = new BlockBreakEvent(block, player);
        listener.onBlockBreak(event);
        return event;
    }

    private void migrate() throws Exception {
        var upgrade = SpawnGatePlugin.class.getDeclaredMethod("upgradeConfig");
        upgrade.setAccessible(true);
        upgrade.invoke(plugin);
    }
}
