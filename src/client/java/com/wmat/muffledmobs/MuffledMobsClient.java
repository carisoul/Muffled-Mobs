package com.wmat.muffledmobs;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Client entrypoint. Sound hooks (start of a sound, OpenAL source set-up, sound engine reload) are mixins in
 * {@link com.wmat.muffledmobs.mixin.SoundEngineMixin}, because Fabric API has no sound events.
 */
public final class MuffledMobsClient implements ClientModInitializer {
    private static final int CONFIG_CHECK_INTERVAL = 40;

    private static Path configDir;
    private static FileTime configStamp;
    private static int configCheck;

    @Override
    public void onInitializeClient() {
        configDir = FabricLoader.getInstance().getConfigDir();
        loadConfig();
        MuffledMobs.otherFilterModLoaded(); // decide once, early

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (++configCheck >= CONFIG_CHECK_INTERVAL) {
                configCheck = 0;
                reloadIfChanged();
            }
            Muffler.tick(mc);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> Muffler.reset());
        // NeoForge's client LevelEvent.Unload: the old client level is gone when the level changes (dimension change).
        ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((mc, level) -> Muffler.reset());
    }

    private static void loadConfig() {
        MuffleConfig.set(MuffleConfig.load(configDir));
        configStamp = stamp();
    }

    /** Like NeoForge's config file watcher: picks up edits to the JSON while the game runs. */
    private static void reloadIfChanged() {
        FileTime now = stamp();
        if (now != null && !now.equals(configStamp)) {
            loadConfig();
            Muffler.configChanged();
        }
    }

    private static FileTime stamp() {
        try {
            Path file = configDir.resolve(MuffleConfig.FILE);
            return Files.exists(file) ? Files.getLastModifiedTime(file) : null;
        } catch (Exception e) {
            return null;
        }
    }
}
