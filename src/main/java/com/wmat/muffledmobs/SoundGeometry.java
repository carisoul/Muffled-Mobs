package com.wmat.muffledmobs;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Block-level geometry: what blocks sound, ray occlusion, sealed room flood fill, cave probing. */
public final class SoundGeometry {
    private SoundGeometry() {}

    private static final Map<BlockState, Boolean> BLOCKS_SOUND = new ConcurrentHashMap<>();

    public static void clearCache() {
        BLOCKS_SOUND.clear();
    }

    /**
     * Whether a block acts as a wall for sound. Full blocks, slabs, stairs and other blocks that fill at least
     * half their space do; so do closed doors/trapdoors and glass panes / bars, which are thin but used as walls.
     */
    public static boolean blocksSound(BlockState state) {
        if (state.isAir()) return false;
        Boolean cached = BLOCKS_SOUND.get(state);
        if (cached != null) return cached;
        boolean result = computeBlocksSound(state);
        BLOCKS_SOUND.put(state, result);
        return result;
    }

    private static boolean computeBlocksSound(BlockState state) {
        if (state.is(BlockTags.LEAVES)) return false; // foliage lets sound through and must not make forests "caves"
        if (state.getBlock() instanceof DoorBlock || state.getBlock() instanceof TrapDoorBlock) {
            return state.hasProperty(BlockStateProperties.OPEN) && !state.getValue(BlockStateProperties.OPEN);
        }
        if (state.getBlock() instanceof IronBarsBlock) return true; // glass panes & iron bars
        VoxelShape shape;
        try {
            shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (Throwable t) {
            // Some modded blocks need a real level; fall back to opacity.
            return state.canOcclude();
        }
        if (shape.isEmpty()) return false;
        double volume = 0;
        for (AABB box : shape.toAabbs()) {
            double dx = Mth.clamp(box.maxX, 0, 1) - Mth.clamp(box.minX, 0, 1);
            double dy = Mth.clamp(box.maxY, 0, 1) - Mth.clamp(box.minY, 0, 1);
            double dz = Mth.clamp(box.maxZ, 0, 1) - Mth.clamp(box.minZ, 0, 1);
            if (dx > 0 && dy > 0 && dz > 0) volume += dx * dy * dz;
        }
        return volume >= 0.5;
    }

    public static boolean blocksSound(Level level, BlockPos pos) {
        return blocksSound(level.getBlockState(pos));
    }

    /**
     * Number of sound-blocking blocks a straight line from {@code from} to {@code to} passes through, not counting
     * the block either endpoint is in. Stops counting at {@code cap}.
     */
    public static int countBlocking(Level level, Vec3 from, Vec3 to, int cap) {
        int x = Mth.floor(from.x), y = Mth.floor(from.y), z = Mth.floor(from.z);
        int ex = Mth.floor(to.x), ey = Mth.floor(to.y), ez = Mth.floor(to.z);
        double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
        int stepX = dx > 0 ? 1 : dx < 0 ? -1 : 0;
        int stepY = dy > 0 ? 1 : dy < 0 ? -1 : 0;
        int stepZ = dz > 0 ? 1 : dz < 0 ? -1 : 0;
        double tDeltaX = stepX == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dx);
        double tDeltaY = stepY == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dy);
        double tDeltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dz);
        double tMaxX = stepX == 0 ? Double.POSITIVE_INFINITY : (stepX > 0 ? (x + 1 - from.x) : (from.x - x)) * tDeltaX;
        double tMaxY = stepY == 0 ? Double.POSITIVE_INFINITY : (stepY > 0 ? (y + 1 - from.y) : (from.y - y)) * tDeltaY;
        double tMaxZ = stepZ == 0 ? Double.POSITIVE_INFINITY : (stepZ > 0 ? (z + 1 - from.z) : (from.z - z)) * tDeltaZ;

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int count = 0;
        int guard = Math.abs(ex - x) + Math.abs(ey - y) + Math.abs(ez - z) + 3;
        while (guard-- > 0) {
            if (tMaxX < tMaxY && tMaxX < tMaxZ) {
                if (tMaxX > 1) break;
                x += stepX; tMaxX += tDeltaX;
            } else if (tMaxY < tMaxZ) {
                if (tMaxY > 1) break;
                y += stepY; tMaxY += tDeltaY;
            } else {
                if (tMaxZ > 1) break;
                z += stepZ; tMaxZ += tDeltaZ;
            }
            if (x == ex && y == ey && z == ez) break;
            if (blocksSound(level, pos.set(x, y, z)) && ++count >= cap) break;
        }
        return count;
    }

    /** Highest sound-blocking (non-leaves) block in a column, or Integer.MIN_VALUE if none below the surface. */
    private static int roofY(Level level, int x, int z) {
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
        int min = level.getMinBuildHeight();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = top; y >= min; y--) {
            if (blocksSound(level, p.set(x, y, z))) return y;
        }
        return Integer.MIN_VALUE;
    }

    /** True when no sound-blocking roof (leaves don't count) is above this position. */
    public static boolean exposedToSkyUncached(Level level, int x, int y, int z) {
        if (level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) <= y) return true;
        return roofY(level, x, z) <= y;
    }

    /** First non-blocking cell to flood from: the listener's own, or the one below / beside it (eye in a slab). */
    public static BlockPos openStart(Level level, BlockPos eye) {
        if (!blocksSound(level, eye)) return eye;
        if (!blocksSound(level, eye.below())) return eye.below();
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (!blocksSound(level, eye.relative(d))) return eye.relative(d);
        }
        return null;
    }

    /**
     * Flood-fills the air space around {@code start}. Returns the set of packed positions if it is sealed: it never
     * reaches open sky, never exceeds {@code maxSize} blocks and never extends past {@code maxRadius}. Otherwise null.
     */
    // Scratch structures reused between scans (main thread only).
    private static final LongArrayFIFOQueue QUEUE = new LongArrayFIFOQueue();
    private static final Long2IntOpenHashMap ROOFS = new Long2IntOpenHashMap();

    public static LongOpenHashSet floodSealedRoom(Level level, BlockPos start, int maxSize, int maxRadius) {
        if (blocksSound(level, start)) return null;
        LongOpenHashSet visited = new LongOpenHashSet();
        LongArrayFIFOQueue queue = QUEUE;
        queue.clear();
        Long2IntOpenHashMap roofs = ROOFS;
        roofs.clear();
        long startKey = start.asLong();
        visited.add(startKey);
        queue.enqueue(startKey);
        int r2 = maxRadius * maxRadius;
        int minY = level.getMinBuildHeight(), maxY = level.getMaxBuildHeight();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        while (!queue.isEmpty()) {
            long key = queue.dequeueLong();
            int x = BlockPos.getX(key), y = BlockPos.getY(key), z = BlockPos.getZ(key);
            if (level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) <= y) return null;
            long col = (((long) x) << 32) ^ (z & 0xFFFFFFFFL);
            int roof = roofs.containsKey(col) ? roofs.get(col) : roofY(level, x, z);
            roofs.put(col, roof);
            if (roof <= y) return null;
            for (int i = 0; i < 6; i++) {
                int nx = x, ny = y, nz = z;
                switch (i) {
                    case 0 -> nx++;
                    case 1 -> nx--;
                    case 2 -> ny++;
                    case 3 -> ny--;
                    case 4 -> nz++;
                    default -> nz--;
                }
                if (ny < minY || ny >= maxY) return null; // leaks out of the world: not a room
                long nKey = BlockPos.asLong(nx, ny, nz);
                if (visited.contains(nKey)) continue;
                if (!level.isLoaded(p.set(nx, ny, nz))) return null;
                if (blocksSound(level, p)) continue;
                int ox = nx - start.getX(), oy = ny - start.getY(), oz = nz - start.getZ();
                if (ox * ox + oy * oy + oz * oz > r2) return null;
                visited.add(nKey);
                if (visited.size() > maxSize) return null;
                queue.enqueue(nKey);
            }
        }
        return visited;
    }

    private static final Vec3[] PROBE_DIRS = fibonacciSphere(64);

    private static Vec3[] fibonacciSphere(int n) {
        Vec3[] dirs = new Vec3[n];
        double golden = Math.PI * (3 - Math.sqrt(5));
        for (int i = 0; i < n; i++) {
            double y = 1 - (i + 0.5) * 2.0 / n;
            double r = Math.sqrt(1 - y * y);
            double theta = golden * i;
            dirs[i] = new Vec3(Math.cos(theta) * r, y, Math.sin(theta) * r);
        }
        return dirs;
    }

    /** Fraction of probe rays from {@code eye} that hit a sound-blocking block within {@code length}. */
    public static double surroundFraction(Level level, Vec3 eye, int length) {
        int hits = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        BlockPos own = BlockPos.containing(eye);
        for (Vec3 dir : PROBE_DIRS) {
            for (double t = 0.25; t <= length; t += 0.5) {
                p.set(Mth.floor(eye.x + dir.x * t), Mth.floor(eye.y + dir.y * t), Mth.floor(eye.z + dir.z * t));
                if (p.equals(own)) continue;
                if (blocksSound(level, p)) {
                    hits++;
                    break;
                }
            }
        }
        return hits / (double) PROBE_DIRS.length;
    }
}
