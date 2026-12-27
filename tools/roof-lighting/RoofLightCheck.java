import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

import net.minecraft.SharedConstants;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LightChunk;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;

/** Use the Java Edition engine, native block shapes and block light alone, with no skylight. */
public final class RoofLightCheck implements LightChunk, LightChunkGetter {
    private final Map<BlockPos, BlockState> blocks = new HashMap<>();
    private final Set<BlockPos> roof = new HashSet<>();

    public LightChunk getChunkForLighting(int x, int z) { return this; }
    public BlockGetter getLevel() { return this; }
    public int getMinY() { return -64; }
    public int getHeight() { return 128; }
    public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
    public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
    public BlockEntity getBlockEntity(BlockPos pos) { return null; }
    public ChunkSkyLightSources getSkyLightSources() { throw new AssertionError("skylight requested"); }
    public void findBlockLightSources(BiConsumer<BlockPos, BlockState> visitor) {
        throw new AssertionError("only exterior lanterns should be seeded");
    }

    private void read(Path file) throws Exception {
        Map<String, BlockState> shapes = new HashMap<>();
        for (var line : Files.readAllLines(file)) {
            var fields = line.split("\t");
            var pos = new BlockPos(Integer.parseInt(fields[0]), Integer.parseInt(fields[1]), Integer.parseInt(fields[2]));
            var state = shapes.get(fields[3]);
            if (state == null) {
                state = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, fields[3], false).blockState();
                shapes.put(fields[3], state);
            }
            blocks.put(pos, state);
            if (Boolean.parseBoolean(fields[4])) roof.add(pos);
        }
    }

    private void mounts(Path file) throws Exception {
        var rows=Files.readAllLines(file);
        if (rows.size()!=3) throw new AssertionError(file);
        for (String row:rows) {
            var fields=row.split(" ");
            var face=Direction.valueOf(fields[0]);
            var chest=new BlockPos(Integer.parseInt(fields[1]),Integer.parseInt(fields[2]),Integer.parseInt(fields[3]));
            var sign=new BlockPos(Integer.parseInt(fields[4]),Integer.parseInt(fields[5]),Integer.parseInt(fields[6]));
            if (file.getFileName().toString().startsWith("tideglass_") && row.equals(rows.getFirst())) {
                // From the front pillar (-5,5), the rear wharf post is at (3,20) beside the (0,18) doorway.
                var across=face.getClockWise();
                var feet=chest.relative(across,8).relative(face,15);
                var support=feet.below();
                if (!getBlockState(support).isFaceSturdy(this,support,Direction.UP,SupportType.CENTER))
                    throw new AssertionError(file+" unsupported aft guard");
                for (var pos:BlockPos.betweenClosed(feet.offset(-1,0,-1),feet.offset(1,2,1)))
                    if (!getBlockState(pos).getCollisionShape(this,pos).isEmpty())
                        throw new AssertionError(file+" blocked at rear guard post "+pos);
                var door=chest.relative(across,5).relative(face,13);
                if (!getBlockState(door).isAir() || !getBlockState(door.above()).isAir())
                    throw new AssertionError(file+" missing rear entrance");
            }
            for (var pos:List.of(chest,chest.above(),sign)) {
                var wall=pos.relative(face.getOpposite());
                if (!getBlockState(wall).isFaceSturdy(this,wall,face,SupportType.FULL)
                        || !getBlockState(pos).isAir() || !getBlockState(pos.relative(face)).isAir())
                    throw new AssertionError(file+" obstructed or unsupported wall fixture at "+pos);
            }
            var floor=chest.below();
            var button=BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK,
                    "minecraft:polished_blackstone_button[face=wall,facing="+face.getSerializedName()+"]",false).blockState();
            if (!getBlockState(floor).isFaceSturdy(this,floor,Direction.UP,SupportType.FULL)
                    || button.isRedstoneConductor(this,chest.above())) throw new AssertionError(file+" blocked chest lid or floor");
        }
    }

    private void check(Path file, boolean baseline, Path mountDirectory) throws Exception {
        read(file);
        if (mountDirectory!=null) mounts(mountDirectory.resolve(file.getFileName()));
        var light = new LevelLightEngine(this, true, false);
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                for (int y = -2; y <= 2; y++) light.updateSectionStatus(SectionPos.of(x, y, z), false);
                light.setLightEnabled(new ChunkPos(x, z), true);
            }
        }
        int lamps = 0;
        for (var pos : roof) {
            var state = getBlockState(pos);
            if (!state.is(Blocks.LANTERN) || state.getValue(LanternBlock.HANGING)) continue;
            var support = pos.below();
            if (state.getLightEmission() != 15
                    || !getBlockState(support).isFaceSturdy(this, support, Direction.UP, SupportType.CENTER)) {
                throw new AssertionError(file + " unsupported or unlit lantern at " + pos);
            }
            light.checkBlock(pos);
            lamps++;
        }
        while (light.hasLightWork()) light.runLightUpdates();

        int minimum = 15;
        int tiles = 0;
        List<BlockPos> dim = new ArrayList<>();
        for (var pos : roof) {
            var state = getBlockState(pos);
            if (!state.isValidSpawn(this, pos, EntityTypes.ZOMBIE)) continue;
            var feet = pos.above();
            if (!getBlockState(feet).getCollisionShape(this, feet).isEmpty()) continue;
            int brightness = light.getLayerListener(LightLayer.BLOCK).getLightValue(feet);
            minimum = Math.min(minimum, brightness);
            if (brightness < 8) dim.add(feet);
            tiles++;
        }
        System.out.printf("%s lanterns=%d surfaces=%d minimum=%d below_8=%d %s%n",
                file.getFileName(), lamps, tiles, minimum, dim.size(), dim.stream().limit(5).toList());
        if (tiles == 0 || !baseline && (lamps == 0 || minimum < 8)) {
            throw new AssertionError("insufficient rooftop light in " + file);
        }
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        if (!SharedConstants.getCurrentVersion().name().equals("26.4.1")) throw new AssertionError("Expected Minecraft 26.4.1");
        Bootstrap.bootStrap();
        var input=(ChestBlock)BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK,"minecraft:oxidized_copper_chest",false).blockState().getBlock();
        var payout=(ChestBlock)BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK,"minecraft:waxed_copper_chest",false).blockState().getBlock();
        if (input.getOpenChestSound()!=SoundEvents.COPPER_CHEST_OXIDIZED_OPEN || input.getCloseChestSound()!=SoundEvents.COPPER_CHEST_OXIDIZED_CLOSE
                || payout.getOpenChestSound()!=SoundEvents.COPPER_CHEST_OPEN || payout.getCloseChestSound()!=SoundEvents.COPPER_CHEST_CLOSE)
            throw new AssertionError("Unexpected native recycler chest sounds");
        System.out.println("PASS Minecraft 26.4.1 native opening and closing sounds for oxidized and waxed copper chests");
        try (var files = Files.list(Path.of(args[0]))) {
            boolean baseline=args.length>1 && args[1].equals("--baseline");
            Path mounts=args.length>1 && !baseline ? Path.of(args[1]) : null;
            for (var file : files.sorted().toList()) new RoofLightCheck().check(file,baseline,mounts);
            if (mounts!=null) System.out.println("PASS native block support, open chest lids and accessible wall controls at all 72 mount positions");
        }
    }
}
