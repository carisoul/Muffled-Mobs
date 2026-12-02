package com.wmat.muffledmobs.test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.wmat.muffledmobs.LegacyToml;
import com.wmat.muffledmobs.MuffleConfig;
import com.wmat.muffledmobs.SoundGeometry;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

/**
 * Server-side checks of the parts of the (client-only) mod a server can run: the JSON config and NeoForge TOML
 * migration, and the block geometry behind muffling (wall counting, sealed-room flood fill, cave probing).
 * Each test is a single synchronous method so nothing shares build space with another test.
 */
public class MuffledMobsGameTest implements FabricGameTest {

    private static void check(GameTestHelper helper, boolean ok, String msg) {
        if (!ok) helper.fail(msg);
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void clientOnlyModIsSkippedOnServer(GameTestHelper helper) {
        check(helper, !FabricLoader.getInstance().isModLoaded("muffledmobs"),
                "muffledmobs has environment=client and must not load on a dedicated server");
        helper.succeed();
    }

    /** The modpack's real muffledmobs-client.toml (copied in by runGametest) migrates value for value. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void realTomlMigrates(GameTestHelper helper) throws Exception {
        Path dir = FabricLoader.getInstance().getConfigDir();
        Path toml = dir.resolve(MuffleConfig.LEGACY_FILE);
        Path json = dir.resolve(MuffleConfig.FILE);
        if (!Files.exists(toml)) {
            System.out.println("[muffledmobs test] no real TOML in " + dir + ", skipping real migration check");
            helper.succeed();
            return;
        }
        Files.deleteIfExists(json);
        Map<String, Object> old = LegacyToml.read(toml);
        check(helper, old.size() == 17, "expected 17 options in the real TOML, got " + old.size() + ": " + old.keySet());
        MuffleConfig cfg = MuffleConfig.load(dir);
        check(helper, Files.exists(json), "JSON not written");
        JsonObject root = JsonParser.parseString(Files.readString(json, StandardCharsets.UTF_8)).getAsJsonObject();
        for (Map.Entry<String, Object> e : old.entrySet()) {
            String[] parts = e.getKey().split("\\.", 2);
            check(helper, root.has(parts[0]) && root.getAsJsonObject(parts[0]).has(parts[1]), "JSON lacks " + e.getKey());
            var v = root.getAsJsonObject(parts[0]).get(parts[1]);
            Object want = e.getValue();
            boolean same;
            if (want instanceof Boolean b) same = v.getAsBoolean() == b;
            else if (want instanceof Number n) same = v.getAsDouble() == n.doubleValue();
            else if (want instanceof List<?> l) {
                same = v.isJsonArray() && v.getAsJsonArray().size() == l.size();
                for (int i = 0; same && i < l.size(); i++) same = v.getAsJsonArray().get(i).getAsString().equals(l.get(i));
            } else same = v.getAsString().equals(want);
            check(helper, same, e.getKey() + ": TOML " + want + " but JSON " + v);
            check(helper, root.getAsJsonObject(parts[0]).has("_comment_" + parts[1]), "no comment for " + e.getKey());
        }
        check(helper, cfg.categories().equals(Set.of(SoundSource.HOSTILE, SoundSource.NEUTRAL)) || !old.get("general.categories").equals(List.of("hostile", "neutral")),
                "categories set " + cfg.categories());
        // Loading the written JSON again gives the same file.
        String first = Files.readString(json, StandardCharsets.UTF_8);
        MuffleConfig again = MuffleConfig.load(dir);
        check(helper, again.toJson().equals(first), "JSON does not round-trip");
        helper.succeed();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void configDefaultsClampingAndMigration(GameTestHelper helper) throws Exception {
        Path dir = Files.createTempDirectory("muffledmobs-test");
        try {
            // No files at all: defaults, file written.
            MuffleConfig d = MuffleConfig.load(dir);
            check(helper, Files.exists(dir.resolve(MuffleConfig.FILE)), "default JSON not written");
            check(helper, d.enabled && d.maxDistance == 48 && d.absorptionPerBlock == 0.35 && d.minMuffledVolume == 0.12
                    && d.maxCountedBlocks == 8 && d.lowPassFilter == MuffleConfig.LowPassMode.AUTO
                    && d.highFrequencyPerBlock == 0.3 && d.silenceWhenEnclosed && d.enclosedVolume == 0.0
                    && d.maxRoomSize == 4096 && d.maxRoomRadius == 32 && d.caveDetection
                    && d.caveSurroundFraction == 0.88 && d.caveRayLength == 12 && d.caveSilenceMinBlocks == 2
                    && !d.debugMessages && d.categories.equals(List.of("hostile", "neutral")), "wrong defaults: " + d.toJson());

            // Old TOML with tuned / out-of-range / invalid values.
            Files.delete(dir.resolve(MuffleConfig.FILE));
            Files.writeString(dir.resolve(MuffleConfig.LEGACY_FILE), """
                    [general]
                    \t#Master switch.
                    \tenabled = false
                    \tcategories = ["hostile", "bogus", "PLAYER"]
                    \tmaxDistance = 999
                    [muffling]
                    \tabsorptionPerBlock = 0.5
                    \tminMuffledVolume = -1.0
                    \tmaxCountedBlocks = 0
                    \tlowPassFilter = "off"
                    \thighFrequencyPerBlock = 0.001
                    [enclosure]
                    \tsilenceWhenEnclosed = false
                    \tenclosedVolume = 0.25
                    \tmaxRoomSize = 10
                    \tmaxRoomRadius = 200
                    \tcaveDetection = false
                    \tcaveSurroundFraction = 0.75
                    \tcaveRayLength = 20
                    \tcaveSilenceMinBlocks = 3
                    \tdebugMessages = true
                    """, StandardCharsets.UTF_8);
            MuffleConfig m = MuffleConfig.load(dir);
            check(helper, !m.enabled, "enabled");
            check(helper, m.categories.equals(List.of("hostile", "PLAYER")), "categories " + m.categories);
            check(helper, m.categories().equals(Set.of(SoundSource.HOSTILE, SoundSource.PLAYERS)), "category set " + m.categories());
            check(helper, m.maxDistance == 256, "maxDistance clamp " + m.maxDistance);
            check(helper, m.absorptionPerBlock == 0.5, "absorptionPerBlock");
            check(helper, m.minMuffledVolume == 0.0, "minMuffledVolume clamp");
            check(helper, m.maxCountedBlocks == 1, "maxCountedBlocks clamp");
            check(helper, m.lowPassFilter == MuffleConfig.LowPassMode.OFF, "lowPassFilter");
            check(helper, m.highFrequencyPerBlock == 0.01, "highFrequencyPerBlock clamp");
            check(helper, !m.silenceWhenEnclosed && m.enclosedVolume == 0.25 && m.maxRoomSize == 64
                    && m.maxRoomRadius == 128 && !m.caveDetection && m.caveSurroundFraction == 0.75
                    && m.caveRayLength == 20 && m.caveSilenceMinBlocks == 3 && m.debugMessages, "enclosure: " + m.toJson());

            // The JSON now exists and wins over the TOML; edits to it are read back.
            String text = Files.readString(dir.resolve(MuffleConfig.FILE), StandardCharsets.UTF_8);
            Files.writeString(dir.resolve(MuffleConfig.FILE), text.replace("\"maxDistance\": 256", "\"maxDistance\": 10"));
            MuffleConfig j = MuffleConfig.load(dir);
            check(helper, j.maxDistance == 10 && !j.enabled, "JSON edit not read: " + j.maxDistance);

            // A broken JSON gives defaults and is left alone.
            Files.writeString(dir.resolve(MuffleConfig.FILE), "{ not json");
            MuffleConfig b = MuffleConfig.load(dir);
            check(helper, b.enabled && b.maxDistance == 48, "broken JSON should give defaults");
            check(helper, Files.readString(dir.resolve(MuffleConfig.FILE)).equals("{ not json"), "broken JSON overwritten");
        } finally {
            try (var files = Files.list(dir)) {
                for (Path p : files.toList()) Files.deleteIfExists(p);
            }
            Files.deleteIfExists(dir);
        }
        helper.succeed();
    }

    /** Builds a 5x5x5 stone box with a 3x3x3 air room and checks every geometry query against it. */
    @GameTest(template = EMPTY_STRUCTURE, batch = "geometry")
    public void soundGeometry(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        SoundGeometry.clearCache();

        // Block classification.
        check(helper, SoundGeometry.blocksSound(Blocks.STONE.defaultBlockState()), "stone blocks sound");
        check(helper, !SoundGeometry.blocksSound(Blocks.AIR.defaultBlockState()), "air");
        check(helper, !SoundGeometry.blocksSound(Blocks.OAK_LEAVES.defaultBlockState()), "leaves let sound through");
        check(helper, SoundGeometry.blocksSound(Blocks.GLASS_PANE.defaultBlockState()), "glass pane is a wall");
        check(helper, SoundGeometry.blocksSound(Blocks.OAK_SLAB.defaultBlockState()), "half slab blocks");
        check(helper, !SoundGeometry.blocksSound(Blocks.TORCH.defaultBlockState()), "torch");
        BlockState door = Blocks.OAK_DOOR.defaultBlockState();
        check(helper, SoundGeometry.blocksSound(door.setValue(DoorBlock.OPEN, false)), "closed door blocks");
        check(helper, !SoundGeometry.blocksSound(door.setValue(DoorBlock.OPEN, true)), "open door lets sound through");

        // Built 40 blocks above the test area: the area is fenced (and roofed) by barriers, which block sound too.
        BlockPos base = helper.absolutePos(BlockPos.ZERO).above(40);
        // Box: shell x,z in [2,6], y in [1,5]; air room x,z in [3,5], y in [2,4] (27 blocks).
        for (int x = 2; x <= 6; x++) for (int y = 1; y <= 5; y++) for (int z = 2; z <= 6; z++) {
            boolean inside = x >= 3 && x <= 5 && y >= 2 && y <= 4 && z >= 3 && z <= 5;
            level.setBlockAndUpdate(base.offset(x, y, z), (inside ? Blocks.AIR : Blocks.STONE).defaultBlockState());
        }
        BlockPos center = base.offset(4, 3, 4);
        Vec3 eye = Vec3.atCenterOf(center);

        LongOpenHashSet room = SoundGeometry.floodSealedRoom(level, center, 4096, 32);
        check(helper, room != null && room.size() == 27, "sealed room should be 27 blocks, was " + (room == null ? null : room.size()));
        check(helper, SoundGeometry.floodSealedRoom(level, center, 20, 32) == null, "room bigger than maxSize is not sealed");
        check(helper, SoundGeometry.floodSealedRoom(level, center, 4096, 1) == null, "room wider than maxRadius is not sealed");
        check(helper, !SoundGeometry.exposedToSkyUncached(level, center.getX(), center.getY(), center.getZ()), "room is roofed");
        BlockPos outside = base.offset(7, 3, 4);
        check(helper, SoundGeometry.exposedToSkyUncached(level, outside.getX(), outside.getY(), outside.getZ()), "outside is open sky");
        check(helper, SoundGeometry.openStart(level, center).equals(center), "openStart in air");

        double surround = SoundGeometry.surroundFraction(level, eye, 12);
        check(helper, surround == 1.0, "every probe ray hits the box, fraction " + surround);

        // One wall (x=6) between the room and a point outside; two walls straight through the box.
        Vec3 out = Vec3.atCenterOf(outside);
        check(helper, SoundGeometry.countBlocking(level, eye, out, 8) == 1, "one wall, got " + SoundGeometry.countBlocking(level, eye, out, 8));
        Vec3 left = Vec3.atCenterOf(base.offset(0, 3, 4));
        check(helper, SoundGeometry.countBlocking(level, left, out, 8) == 2, "two walls, got " + SoundGeometry.countBlocking(level, left, out, 8));
        check(helper, SoundGeometry.countBlocking(level, left, out, 1) == 1, "cap");
        Vec3 inRoom = Vec3.atCenterOf(base.offset(3, 2, 3));
        check(helper, SoundGeometry.countBlocking(level, eye, inRoom, 8) == 0, "clear line inside the room");

        // A closed door in the wall keeps the room sealed; opening it leaks the room to the open air.
        BlockPos lower = new BlockPos(6, 2, 4), upper = new BlockPos(6, 3, 4);
        BlockState closed = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST).setValue(DoorBlock.OPEN, false);
        level.setBlockAndUpdate(base.offset(lower), closed.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        level.setBlockAndUpdate(base.offset(upper), closed.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        LongOpenHashSet withDoor = SoundGeometry.floodSealedRoom(level, center, 4096, 32);
        check(helper, withDoor != null && withDoor.size() == 27, "closed door: still sealed, " + (withDoor == null ? null : withDoor.size()));
        level.setBlockAndUpdate(base.offset(lower), closed.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER).setValue(DoorBlock.OPEN, true));
        level.setBlockAndUpdate(base.offset(upper), closed.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER).setValue(DoorBlock.OPEN, true));
        check(helper, SoundGeometry.floodSealedRoom(level, center, 4096, 32) == null, "open door: room leaks to the sky");
        check(helper, SoundGeometry.countBlocking(level, eye, Vec3.atCenterOf(base.offset(7, 2, 4)), 8) == 0,
                "line through the open door");

        // Leaves for a roof do not count: replace the roof by leaves -> open to the sky.
        for (int x = 2; x <= 6; x++) for (int z = 2; z <= 6; z++) level.setBlockAndUpdate(base.offset(x, 5, z), Blocks.OAK_LEAVES.defaultBlockState());
        check(helper, SoundGeometry.exposedToSkyUncached(level, center.getX(), center.getY(), center.getZ()), "leaf roof is not a roof");
        helper.succeed();
    }
}
