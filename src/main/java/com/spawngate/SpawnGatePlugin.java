package com.spawngate;

import com.spawngate.command.RulesCommand;
import com.spawngate.command.SpawnGateCommand;
import com.spawngate.command.VerifyCommand;
import com.spawngate.data.PlayerData;
import com.spawngate.database.DatabaseManager;
import com.spawngate.hook.AuthMeHook;
import com.spawngate.hook.LuckPermsHook;
import com.spawngate.listener.AuthMeListener;
import com.spawngate.listener.PlayerConnectionListener;
import com.spawngate.listener.RuleFreezeListener;
import com.spawngate.listener.SpawnProtectionListener;
import com.spawngate.manager.ProtectionManager;
import com.spawngate.manager.RulesManager;
import com.spawngate.manager.VerificationManager;
import com.spawngate.task.PlaytimeTask;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;

public class SpawnGatePlugin extends JavaPlugin {

    private DatabaseManager databaseManager;
    private AuthMeHook authMeHook;
    private LuckPermsHook luckPermsHook;
    private RulesManager rulesManager;
    private ProtectionManager protectionManager;
    private VerificationManager verificationManager;
    private PlaytimeTask playtimeTask;

    @Override
    public void onEnable() {
        // Загрузка конфигураций
        saveDefaultConfig();
        upgradeConfig();

        // Инициализация базы данных SQLite
        this.databaseManager = new DatabaseManager(this);
        this.databaseManager.init();

        // Инициализация хуков
        this.authMeHook = new AuthMeHook(this);
        if (getServer().getPluginManager().isPluginEnabled("LuckPerms")) {
            this.luckPermsHook = new LuckPermsHook(this);
        }

        // Инициализация менеджеров
        this.rulesManager = new RulesManager(this);
        this.rulesManager.load();

        this.protectionManager = new ProtectionManager(this);
        var coreProtect = getServer().getPluginManager().getPlugin("CoreProtect");
        if (coreProtect != null && coreProtect.isEnabled()) {
            protectionManager.enableHistory(coreProtect);
        } else {
            getLogger().info("CoreProtect отсутствует. Владельцы блоков учитываются с момента установки SpawnGate.");
        }
        this.verificationManager = new VerificationManager(this);

        // Регистрация слушателей событий
        PluginManager pm = getServer().getPluginManager();
        pm.registerEvents(new PlayerConnectionListener(this), this);
        pm.registerEvents(new RuleFreezeListener(this), this);
        pm.registerEvents(new SpawnProtectionListener(protectionManager), this);

        // Если есть AuthMe, регистрируем отдельный AuthMe-слушатель
        if (authMeHook.isEnabled()) {
            pm.registerEvents(new AuthMeListener(this), this);
        }

        // Регистрация команд
        VerifyCommand verifyCmd = new VerifyCommand(this, true);
        VerifyCommand unverifyCmd = new VerifyCommand(this, false);
        Objects.requireNonNull(getCommand("verify")).setExecutor(verifyCmd);
        Objects.requireNonNull(getCommand("verify")).setTabCompleter(verifyCmd);

        Objects.requireNonNull(getCommand("unverify")).setExecutor(unverifyCmd);
        Objects.requireNonNull(getCommand("unverify")).setTabCompleter(unverifyCmd);

        Objects.requireNonNull(getCommand("rules")).setExecutor(new RulesCommand(this));

        SpawnGateCommand sgCmd = new SpawnGateCommand(this);
        Objects.requireNonNull(getCommand("spawngate")).setExecutor(sgCmd);
        Objects.requireNonNull(getCommand("spawngate")).setTabCompleter(sgCmd);

        // Запуск задачи отслеживания наигранного времени (каждые 20 секунд = 400 тиков)
        this.playtimeTask = new PlaytimeTask(this);
        this.playtimeTask.runTaskTimer(this, 400L, 400L);

        getLogger().info("=========================================");
        getLogger().info(" SpawnGate v" + getDescription().getVersion() + " успешно запущен!");
        getLogger().info(" Сервер: " + getServer().getName() + " " + getServer().getVersion());
        getLogger().info("=========================================");
    }

    @Override
    public void onDisable() {
        if (playtimeTask != null) {
            playtimeTask.cancel();
        }

        // Размораживаем всех игроков при выключении плагина во избежание зависания
        if (rulesManager != null) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (rulesManager.isFrozen(player.getUniqueId())) {
                    rulesManager.unfreezePlayer(player);
                }
            }
        }

        if (databaseManager != null) {
            long now = System.nanoTime();
            for (Player player : Bukkit.getOnlinePlayers()) {
                PlayerData data = databaseManager.getCached(player.getUniqueId());
                if (data != null) data.finishPlaytime(now);
            }
            databaseManager.close();
        }

        getLogger().info("SpawnGate успешно выключен.");
    }

    public void reloadPlugin() {
        reloadConfig();
        if (rulesManager != null) {
            rulesManager.load();
        }
    }

    private void upgradeConfig() {
        var config = getConfig();
        if (config.getInt("config-version", 1) >= 3) return;

        config.set("spawn", null);
        if (config.getLong("verification.auto-verify-hours", 48) == 48) {
            config.set("verification.auto-verify-hours", 3);
        }

        updateMessage("spawn-restricted", "<red><b>✖ Взаимодействие со спавном заблокировано!</b></red>",
                "<red><b>✖ Этот блок или предмет поставил другой игрок.</b></red>");
        updateMessage("spawn-restricted", "(?m)^ *<gray>Вы находитесь в зоне спавна .*?</gray>\\R", "");
        updateMessage("spawn-restricted", "Чтобы взаимодействовать со спавном, подайте заявку в нашем Discord:",
                "Для верификации подайте заявку в нашем Discord.");
        updateMessage("rules-completed", "Вам открыт доступ к выживанию за пределами зоны спавна \\(.*?\\)\\.",
                "Вам открыт доступ к выживанию. Гостям доступны свои блоки и блоки, созданные миром.");
        updateMessage("rules-completed", "48 часов для снятия ограничений на спавне",
                "<b><hours> ч.</b> для автоматической верификации");
        updateMessage("auto-verified", "48 часов", "<hours> ч.");
        updateMessage("auto-verified", "Все ограничения на спавне для вас полностью сняты\\.", "Ограничения гостевого режима сняты.");
        updateMessage("manual-verified", "Ограничения на спавне сняты\\.", "Ограничения гостевого режима сняты.");
        updateMessage("offline-verified", "Ограничения на спавне сняты\\.", "Ограничения гостевого режима сняты.");
        updateMessage("manual-unverified", "Ограничения в зоне спавна снова действуют\\.",
                "Гостевой режим снова действует.");

        config.set("config-version", 3);
        saveConfig();
    }

    private void updateMessage(String key, String oldText, String replacement) {
        String path = "messages." + key;
        String original = getConfig().getString(path);
        if (original != null) {
            String updated = original.replaceAll(oldText, replacement);
            if (!updated.equals(original)) getConfig().set(path, updated);
        }
    }

    public DatabaseManager getDatabaseManager() {
        return databaseManager;
    }

    public AuthMeHook getAuthMeHook() {
        return authMeHook;
    }

    public LuckPermsHook getLuckPermsHook() {
        return luckPermsHook;
    }

    public RulesManager getRulesManager() {
        return rulesManager;
    }

    public ProtectionManager getProtectionManager() {
        return protectionManager;
    }

    public VerificationManager getVerificationManager() {
        return verificationManager;
    }
}
