package com.wmat.muffledmobs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import net.minecraft.sounds.SoundSource;

/**
 * Client config: {@code config/muffledmobs.json}, sections {@code general}, {@code muffling} and {@code enclosure}
 * with the same option names, defaults and ranges as the NeoForge version's {@code muffledmobs-client.toml}, which
 * is migrated once if the JSON does not exist yet. Out-of-range numbers are clamped; invalid values fall back to the
 * default. The loaded values are an immutable-after-publish snapshot ({@link #get()}), safe to read from the sound
 * thread.
 */
public final class MuffleConfig {
    public enum LowPassMode { AUTO, ON, OFF }

    private static final Logger LOG = LoggerFactory.getLogger(MuffledMobs.MOD_ID);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public static final String FILE = MuffledMobs.MOD_ID + ".json";
    public static final String LEGACY_FILE = MuffledMobs.MOD_ID + "-client.toml";

    // general
    public boolean enabled = true;
    public List<String> categories = List.of("hostile", "neutral");
    public int maxDistance = 48;
    // muffling
    public double absorptionPerBlock = 0.35;
    public double minMuffledVolume = 0.12;
    public int maxCountedBlocks = 8;
    public LowPassMode lowPassFilter = LowPassMode.AUTO;
    public double highFrequencyPerBlock = 0.3;
    // enclosure
    public boolean silenceWhenEnclosed = true;
    public double enclosedVolume = 0.0;
    public int maxRoomSize = 4096;
    public int maxRoomRadius = 32;
    public boolean caveDetection = true;
    public double caveSurroundFraction = 0.88;
    public int caveRayLength = 12;
    public int caveSilenceMinBlocks = 2;
    public boolean debugMessages = false;

    private Set<SoundSource> categorySet;

    public MuffleConfig() {}

    // ---------------------------------------------------------------------------------------------------------
    // Current snapshot
    // ---------------------------------------------------------------------------------------------------------

    private static volatile MuffleConfig current;

    /** The loaded config. Only valid once {@link #ready()}. */
    public static MuffleConfig get() {
        MuffleConfig c = current;
        return c != null ? c : DEFAULTS;
    }

    private static final MuffleConfig DEFAULTS = new MuffleConfig();

    /** False until the config file has been loaded; values must not be used before then. */
    public static boolean ready() {
        return current != null;
    }

    public static void set(MuffleConfig cfg) {
        cfg.categories(); // build the set before publishing
        current = cfg;
    }

    // ---------------------------------------------------------------------------------------------------------
    // Derived values
    // ---------------------------------------------------------------------------------------------------------

    static SoundSource parse(String s) {
        String key = s.trim().toLowerCase(Locale.ROOT);
        for (SoundSource src : SoundSource.values()) {
            if (src.getName().equals(key)) return src;
        }
        return null;
    }

    public Set<SoundSource> categories() {
        Set<SoundSource> set = categorySet;
        if (set == null) {
            set = categories.stream().map(MuffleConfig::parse).filter(Objects::nonNull)
                    .collect(Collectors.toUnmodifiableSet());
            categorySet = set;
        }
        return set;
    }

    public boolean lowPassEnabled() {
        return switch (lowPassFilter) {
            case ON -> true;
            case OFF -> false;
            case AUTO -> !MuffledMobs.otherFilterModLoaded();
        };
    }

    // ---------------------------------------------------------------------------------------------------------
    // Loading / saving
    // ---------------------------------------------------------------------------------------------------------

    /** Raw value lookup by section and key: Boolean, Number, String, List or null. */
    private interface Source {
        Object get(String section, String key);
    }

    /**
     * Reads {@code dir/muffledmobs.json}. If it is missing, takes the values from the old NeoForge
     * {@code dir/muffledmobs-client.toml} when that exists, else the defaults, and writes the JSON.
     */
    public static MuffleConfig load(Path dir) {
        Path json = dir.resolve(FILE);
        MuffleConfig cfg = new MuffleConfig();
        try {
            if (Files.exists(json)) {
                JsonObject root = JsonParser.parseString(Files.readString(json, StandardCharsets.UTF_8)).getAsJsonObject();
                cfg.read((section, key) -> {
                    JsonElement s = root.get(section);
                    if (s == null || !s.isJsonObject()) return null;
                    return toJava(s.getAsJsonObject().get(key));
                });
            } else {
                Path toml = dir.resolve(LEGACY_FILE);
                if (Files.exists(toml)) {
                    Map<String, Object> old = LegacyToml.read(toml);
                    cfg.read((section, key) -> old.get(section + "." + key));
                    LOG.info("Migrated {} to {}", LEGACY_FILE, FILE);
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.error("Could not read {}, using defaults", json, e);
            return new MuffleConfig(); // keep the broken file so the user can fix it
        }
        cfg.save(json);
        return cfg;
    }

    private void read(Source src) {
        enabled = bool(src, "general", "enabled", enabled);
        categories = stringList(src, "general", "categories", categories);
        maxDistance = intIn(src, "general", "maxDistance", maxDistance, 4, 256);

        absorptionPerBlock = doubleIn(src, "muffling", "absorptionPerBlock", absorptionPerBlock, 0.0, 1.0);
        minMuffledVolume = doubleIn(src, "muffling", "minMuffledVolume", minMuffledVolume, 0.0, 1.0);
        maxCountedBlocks = intIn(src, "muffling", "maxCountedBlocks", maxCountedBlocks, 1, 64);
        lowPassFilter = lowPass(src.get("muffling", "lowPassFilter"), lowPassFilter);
        highFrequencyPerBlock = doubleIn(src, "muffling", "highFrequencyPerBlock", highFrequencyPerBlock, 0.01, 1.0);

        silenceWhenEnclosed = bool(src, "enclosure", "silenceWhenEnclosed", silenceWhenEnclosed);
        enclosedVolume = doubleIn(src, "enclosure", "enclosedVolume", enclosedVolume, 0.0, 1.0);
        maxRoomSize = intIn(src, "enclosure", "maxRoomSize", maxRoomSize, 64, 65536);
        maxRoomRadius = intIn(src, "enclosure", "maxRoomRadius", maxRoomRadius, 4, 128);
        caveDetection = bool(src, "enclosure", "caveDetection", caveDetection);
        caveSurroundFraction = doubleIn(src, "enclosure", "caveSurroundFraction", caveSurroundFraction, 0.5, 1.0);
        caveRayLength = intIn(src, "enclosure", "caveRayLength", caveRayLength, 4, 48);
        caveSilenceMinBlocks = intIn(src, "enclosure", "caveSilenceMinBlocks", caveSilenceMinBlocks, 1, 64);
        debugMessages = bool(src, "enclosure", "debugMessages", debugMessages);
        categorySet = null;
    }

    /** The file content for these values. */
    public String toJson() {
        JsonObject root = new JsonObject();

        JsonObject general = section(root, "general");
        put(general, "enabled", "Master switch. Default: true", new JsonPrimitive(enabled));
        JsonArray cats = new JsonArray();
        categories.forEach(cats::add);
        put(general, "categories", "Sound categories treated as 'mob' sounds. Valid: master, music, record, weather, "
                + "block, hostile, neutral, player, ambient, voice. Default: [\"hostile\", \"neutral\"]", cats);
        put(general, "maxDistance", "Sounds farther away than this (blocks) are left alone. Default: 48, range: 4 ~ 256",
                new JsonPrimitive(maxDistance));

        JsonObject muffling = section(root, "muffling");
        put(muffling, "absorptionPerBlock", "Fraction of volume each blocking block between you and the mob takes away "
                + "(applied multiplicatively). Default: 0.35, range: 0.0 ~ 1.0", new JsonPrimitive(absorptionPerBlock));
        put(muffling, "minMuffledVolume", "Muffled (not silenced) sounds never drop below this volume multiplier. "
                + "Default: 0.12, range: 0.0 ~ 1.0", new JsonPrimitive(minMuffledVolume));
        put(muffling, "maxCountedBlocks", "Stop counting blocking blocks after this many. Default: 8, range: 1 ~ 64",
                new JsonPrimitive(maxCountedBlocks));
        put(muffling, "lowPassFilter", "Low-pass 'through the wall' filter. AUTO = on unless Dynamic Sound Filters is "
                + "installed (it applies its own obstruction filter and would overwrite ours). Allowed values: AUTO, ON, "
                + "OFF. Default: AUTO", new JsonPrimitive(lowPassFilter.name()));
        put(muffling, "highFrequencyPerBlock", "High-frequency gain kept per blocking block (lower = more muffled). "
                + "Default: 0.3, range: 0.01 ~ 1.0", new JsonPrimitive(highFrequencyPerBlock));

        JsonObject enclosure = section(root, "enclosure");
        put(enclosure, "silenceWhenEnclosed", "When you're sealed in a room/cave pocket (or surrounded by rock), mobs on "
                + "the other side of the walls are silenced. Default: true", new JsonPrimitive(silenceWhenEnclosed));
        put(enclosure, "enclosedVolume", "Volume multiplier used instead of silence when enclosed (0 = fully silent). "
                + "Default: 0.0, range: 0.0 ~ 1.0", new JsonPrimitive(enclosedVolume));
        put(enclosure, "maxRoomSize", "Largest air space (in blocks) still counted as a sealed room. Default: 4096, "
                + "range: 64 ~ 65536", new JsonPrimitive(maxRoomSize));
        put(enclosure, "maxRoomRadius", "Largest distance from you a sealed room may extend. Default: 32, range: 4 ~ 128",
                new JsonPrimitive(maxRoomRadius));
        put(enclosure, "caveDetection", "Also treat you as enclosed when nearly every direction hits blocks nearby and "
                + "there is no sky above (large caves, leaky buildings). Default: true", new JsonPrimitive(caveDetection));
        put(enclosure, "caveSurroundFraction", "Fraction of probe rays that must hit a block for cave detection. "
                + "Default: 0.88, range: 0.5 ~ 1.0", new JsonPrimitive(caveSurroundFraction));
        put(enclosure, "caveRayLength", "Length (blocks) of cave detection probe rays. Default: 12, range: 4 ~ 48",
                new JsonPrimitive(caveRayLength));
        put(enclosure, "caveSilenceMinBlocks", "In cave mode, mobs are only silenced when at least this many blocks are "
                + "in the way (fewer = just muffled). Default: 2, range: 1 ~ 64", new JsonPrimitive(caveSilenceMinBlocks));
        put(enclosure, "debugMessages", "Show your current enclosure state above the hotbar. Default: false",
                new JsonPrimitive(debugMessages));

        return GSON.toJson(root) + System.lineSeparator();
    }

    /** Writes the file only if its content would change. */
    public void save(Path json) {
        String text = toJson();
        try {
            if (Files.exists(json) && Files.readString(json, StandardCharsets.UTF_8).equals(text)) return;
            Files.createDirectories(json.getParent());
            Files.writeString(json, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.error("Could not write {}", json, e);
        }
    }

    private static JsonObject section(JsonObject root, String name) {
        JsonObject o = new JsonObject();
        root.add(name, o);
        return o;
    }

    private static void put(JsonObject section, String key, String comment, JsonElement value) {
        section.addProperty("_comment_" + key, comment);
        section.add(key, value);
    }

    private static Object toJava(JsonElement e) {
        if (e == null || e.isJsonNull()) return null;
        if (e.isJsonPrimitive()) {
            JsonPrimitive p = e.getAsJsonPrimitive();
            if (p.isBoolean()) return p.getAsBoolean();
            if (p.isNumber()) return p.getAsDouble();
            return p.getAsString();
        }
        if (e.isJsonArray()) {
            List<Object> list = new ArrayList<>();
            for (JsonElement item : e.getAsJsonArray()) list.add(toJava(item));
            return list;
        }
        return null;
    }

    private static boolean bool(Source src, String section, String key, boolean def) {
        return src.get(section, key) instanceof Boolean b ? b : def;
    }

    private static double doubleIn(Source src, String section, String key, double def, double min, double max) {
        if (!(src.get(section, key) instanceof Number n)) return def;
        double v = n.doubleValue();
        if (Double.isNaN(v)) return def;
        return Math.max(min, Math.min(max, v));
    }

    private static int intIn(Source src, String section, String key, int def, int min, int max) {
        if (!(src.get(section, key) instanceof Number n)) return def;
        double v = n.doubleValue();
        if (Double.isNaN(v)) return def;
        return (int) Math.max(min, Math.min(max, Math.round(v)));
    }

    /** Unknown categories are dropped (like the NeoForge list validator); a non-list falls back to the default. */
    private static List<String> stringList(Source src, String section, String key, List<String> def) {
        if (!(src.get(section, key) instanceof List<?> list)) return def;
        List<String> out = new ArrayList<>();
        for (Object o : list) {
            if (o instanceof String s && parse(s) != null) out.add(s);
        }
        return List.copyOf(out);
    }

    private static LowPassMode lowPass(Object o, LowPassMode def) {
        if (!(o instanceof String s)) return def;
        for (LowPassMode m : LowPassMode.values()) {
            if (m.name().equalsIgnoreCase(s.trim())) return m;
        }
        return def;
    }
}
