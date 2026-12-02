package com.wmat.muffledmobs;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

/**
 * Decides, per mob sound, whether to play it normally, muffle it or silence it, and remembers the decision so the
 * sound engine mixin (volume) and the OpenAL filter hook can apply it.
 */
public final class Muffler {
    private Muffler() {}

    public enum Enclosure { OPEN, CAVE, SEALED }

    /** What to do with one sound. volume is a multiplier; highFreq is the low-pass HF gain (1 = unfiltered). */
    public record Muffle(float volume, float highFreq, long computedAt) {
        boolean silent() { return volume <= 0f; }
    }

    /** Smallest volume a muffle may give a looping sound: vanilla stops/skips tickable sounds at exactly 0. */
    public static final float TICKABLE_FLOOR = 1.0E-4f;

    /** Sounds we've judged, by identity. Read from the main thread (volume) and the sound thread (filter). */
    private static final Map<SoundInstance, Muffle> JUDGED = Collections.synchronizedMap(new WeakHashMap<>());

    // Enclosure state, recomputed on the client tick. Only touched on the main thread.
    private static Enclosure enclosure = Enclosure.OPEN;
    private static LongOpenHashSet room;
    private static BlockPos lastListenerBlock;
    private static long lastScanTick = Long.MIN_VALUE;
    private static Enclosure lastShown;

    private static final int RESCAN_INTERVAL = 10;
    private static final int MIN_RESCAN_GAP = 3;
    private static final int TICKABLE_REJUDGE_INTERVAL = 10;

    public static void reset() {
        JUDGED.clear();
        enclosure = Enclosure.OPEN;
        room = null;
        lastListenerBlock = null;
        lastScanTick = Long.MIN_VALUE;
        lastShown = null;
        SoundGeometry.clearCache();
    }

    /** The config file was reloaded: rescan the enclosure on the next tick. */
    public static void configChanged() {
        lastScanTick = Long.MIN_VALUE;
    }

    public static Enclosure enclosure() {
        return enclosure;
    }

    /** Client tick: keep the enclosure state fresh. */
    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        MuffleConfig cfg = MuffleConfig.get();
        if (level == null || mc.player == null || !MuffleConfig.ready() || !cfg.enabled) {
            enclosure = Enclosure.OPEN;
            room = null;
            return;
        }
        Vec3 eye = listenerPos(mc);
        BlockPos block = BlockPos.containing(eye);
        long now = level.getGameTime();
        long since = now - lastScanTick;
        if (since >= 0 && lastScanTick != Long.MIN_VALUE) {
            if (since < MIN_RESCAN_GAP) return;
            if (block.equals(lastListenerBlock) && since < RESCAN_INTERVAL) return;
        }
        lastListenerBlock = block;
        lastScanTick = now;

        room = null;
        enclosure = Enclosure.OPEN;
        if (cfg.silenceWhenEnclosed) {
            BlockPos start = SoundGeometry.openStart(level, block);
            LongOpenHashSet sealed = start == null ? null : SoundGeometry.floodSealedRoom(level, start,
                    cfg.maxRoomSize, cfg.maxRoomRadius);
            if (sealed != null) {
                room = sealed;
                enclosure = Enclosure.SEALED;
            } else if (cfg.caveDetection
                    && !SoundGeometry.exposedToSkyUncached(level, block.getX(), block.getY(), block.getZ())
                    && SoundGeometry.surroundFraction(level, eye, cfg.caveRayLength)
                        >= cfg.caveSurroundFraction) {
                enclosure = Enclosure.CAVE;
            }
        }

        if (cfg.debugMessages && enclosure != lastShown) {
            mc.player.displayClientMessage(Component.literal("[Muffled Mobs] " + switch (enclosure) {
                case OPEN -> "open";
                case CAVE -> "surrounded (cave)";
                case SEALED -> "sealed room (" + room.size() + " blocks)";
            }), true);
        }
        lastShown = enclosure;
    }

    private static Vec3 listenerPos(Minecraft mc) {
        Camera cam = mc.gameRenderer.getMainCamera();
        if (cam.isInitialized()) return cam.getPosition();
        return mc.player.getEyePosition();
    }

    private static long gameTime() {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? 0 : level.getGameTime();
    }

    /** Called when SoundEngine.play starts a sound (main thread). Returns false if the sound should be cancelled. */
    public static boolean onPlay(SoundInstance sound) {
        Muffle m = judge(sound);
        if (sound instanceof TickableSoundInstance) {
            // Looping sounds are re-judged as they go on, so remember them even when they start out of range.
            JUDGED.put(sound, m != null ? m : new Muffle(1f, 1f, gameTime()));
            return true;
        }
        if (m == null) return true;
        if (m.silent()) return false;
        JUDGED.put(sound, m);
        return true;
    }

    /** Volume multiplier for a sound, re-judging long-running (tickable) sounds now and then. Main thread. */
    public static float volumeFactor(SoundInstance sound) {
        Muffle m = JUDGED.get(sound);
        if (m == null) return 1f;
        if (sound instanceof TickableSoundInstance) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.isSameThread()) {
                long now = mc.level.getGameTime();
                if (now - m.computedAt() >= TICKABLE_REJUDGE_INTERVAL || now < m.computedAt()) {
                    Muffle fresh = judge(sound);
                    m = fresh != null ? fresh : new Muffle(1f, 1f, now);
                    JUDGED.put(sound, m);
                }
            }
        }
        return m.volume();
    }

    /** High-frequency gain for the low-pass filter. Any thread. */
    public static float highFreq(SoundInstance sound) {
        Muffle m = JUDGED.get(sound);
        return m == null ? 1f : m.highFreq();
    }

    /** Whether we've judged this sound (i.e. it's a mob sound we may filter). Any thread. */
    public static boolean isJudged(SoundInstance sound) {
        return JUDGED.containsKey(sound);
    }

    /** Returns null if this sound is none of our business, otherwise the muffle to apply. */
    private static Muffle judge(SoundInstance sound) {
        MuffleConfig cfg = MuffleConfig.get();
        if (!MuffleConfig.ready() || !cfg.enabled) return null;
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread()) return null;
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) return null;
        if (sound.isRelative() || sound.getAttenuation() == SoundInstance.Attenuation.NONE) return null;
        if (!cfg.categories().contains(sound.getSource())) return null;

        Vec3 ear = listenerPos(mc);
        Vec3 src = new Vec3(sound.getX(), sound.getY(), sound.getZ());
        double max = cfg.maxDistance;
        if (ear.distanceToSqr(src) > max * max) return null;
        long now = level.getGameTime();

        // Mob sounds are emitted at the feet; probe a few heights up the body and keep the clearest path.
        // Raised probes are only used while they are in open space, so they can't skip over a floor or ceiling.
        int cap = cfg.maxCountedBlocks;
        int blocks = SoundGeometry.countBlocking(level, ear, src.add(0, 0.1, 0), cap);
        for (double up : new double[] {0.6, 1.2}) {
            if (blocks == 0) break;
            Vec3 p = src.add(0, up, 0);
            if (BlockPos.containing(p).equals(BlockPos.containing(src.add(0, 0.1, 0)))
                    || !SoundGeometry.blocksSound(level, BlockPos.containing(p))) {
                blocks = Math.min(blocks, SoundGeometry.countBlocking(level, ear, p, cap));
            }
        }

        boolean behindWalls = switch (enclosure) {
            case SEALED -> !inRoom(level, src);
            case CAVE -> blocks >= cfg.caveSilenceMinBlocks;
            case OPEN -> false;
        };
        if (behindWalls) {
            float v = (float) cfg.enclosedVolume;
            return new Muffle(v, hf(cfg, Math.max(1, blocks)), now);
        }
        if (blocks == 0) return new Muffle(1f, 1f, now);

        double keep = Math.pow(1.0 - cfg.absorptionPerBlock, blocks);
        float volume = (float) Math.max(cfg.minMuffledVolume, keep);
        return new Muffle(volume, hf(cfg, blocks), now);
    }

    private static float hf(MuffleConfig cfg, int blocks) {
        return (float) Math.max(0.02, Math.pow(cfg.highFrequencyPerBlock, blocks));
    }

    /**
     * Whether a sound position belongs to the current sealed room: its block or the one above is room air, or it
     * comes from inside a wall/door that borders the room (e.g. a zombie breaking your door) — those are muffled
     * rather than silenced.
     */
    private static boolean inRoom(ClientLevel level, Vec3 src) {
        LongOpenHashSet r = room;
        if (r == null) return true;
        BlockPos b = BlockPos.containing(src);
        if (r.contains(b.asLong()) || r.contains(b.above().asLong())) return true;
        if (SoundGeometry.blocksSound(level, b)) {
            for (Direction d : Direction.values()) {
                if (r.contains(b.relative(d).asLong())) return true;
            }
        }
        return false;
    }
}
