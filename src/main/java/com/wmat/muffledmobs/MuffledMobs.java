package com.wmat.muffledmobs;

import net.fabricmc.loader.api.FabricLoader;

/** Mod id and environment checks shared by the config and the client code. */
public final class MuffledMobs {
    public static final String MOD_ID = "muffledmobs";

    private static final String[] FILTER_MODS = {"dynamicsoundfilters", "sound_physics_remastered"};

    private static volatile Boolean otherFilterMod;

    private MuffledMobs() {}

    /** A mod that owns OpenAL direct filters (Dynamic Sound Filters, Sound Physics Remastered) is installed. */
    public static boolean otherFilterModLoaded() {
        Boolean b = otherFilterMod;
        if (b == null) otherFilterMod = b = detectFilterMod();
        return b;
    }

    private static boolean detectFilterMod() {
        for (String id : FILTER_MODS) {
            if (isModLoaded(id)) return true;
        }
        return false;
    }

    /**
     * Fabric Loader first; under Sinytra Connector the NeoForge mods (Dynamic Sound Filters is one) may not be
     * visible there, so NeoForge's own mod list is asked too, by reflection, when it exists.
     */
    static boolean isModLoaded(String id) {
        if (FabricLoader.getInstance().isModLoaded(id)) return true;
        try {
            Class<?> modList = Class.forName("net.neoforged.fml.ModList");
            Object list = modList.getMethod("get").invoke(null);
            return list != null && (Boolean) modList.getMethod("isLoaded", String.class).invoke(list, id);
        } catch (ClassNotFoundException e) {
            return false; // plain Fabric
        } catch (Throwable t) {
            return false;
        }
    }
}
