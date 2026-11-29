package net.raphimc.viabedrock.generator;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Writes the Java block-state collision boxes used by the native step-sound query. */
public final class CollisionShapeDumper {

    public static void main(final String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        final List<BlockState> states = new ArrayList<>();
        for (final BlockState state : Block.BLOCK_STATE_REGISTRY) {
            states.add(state);
        }
        states.sort(Comparator.comparingInt(Block.BLOCK_STATE_REGISTRY::getId));

        final List<Integer> ids = new ArrayList<>(states.size());
        final List<Integer> starts = new ArrayList<>(states.size() + 1);
        final List<Float> boxes = new ArrayList<>();
        for (final BlockState state : states) {
            ids.add(Block.BLOCK_STATE_REGISTRY.getId(state));
            starts.add(boxes.size() / 6);
            for (final AABB box : state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs()) {
                if (box.minX == box.maxX || box.minY == box.maxY || box.minZ == box.maxZ) {
                    continue;
                }
                boxes.add((float) box.minX);
                boxes.add((float) box.minY);
                boxes.add((float) box.minZ);
                boxes.add((float) box.maxX);
                boxes.add((float) box.maxY);
                boxes.add((float) box.maxZ);
            }
        }
        starts.add(boxes.size() / 6);

        final ListTag boxTags = new ListTag();
        for (final float value : boxes) {
            boxTags.add(FloatTag.valueOf(value));
        }

        final CompoundTag root = new CompoundTag();
        root.put("state_ids", new IntArrayTag(ids.stream().mapToInt(Integer::intValue).toArray()));
        root.put("box_starts", new IntArrayTag(starts.stream().mapToInt(Integer::intValue).toArray()));
        root.put("boxes", boxTags);
        final Path output = Path.of(args.length > 0 ? args[0]
                : "../src/main/resources/assets/viabedrock/data/java/collision_shapes.nbt").toAbsolutePath();
        Files.createDirectories(output.getParent());
        NbtIo.writeCompressed(root, output);
        System.out.println("Wrote " + output + " with " + states.size() + " states and " + (boxes.size() / 6) + " boxes");
    }

}
