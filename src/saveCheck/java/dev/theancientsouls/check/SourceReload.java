package dev.theancientsouls.check;

import dev.theancientsouls.ecology.Ecology;
import dev.theancientsouls.ecology.Ecology.Encounter;
import dev.theancientsouls.equipment.Equipment;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.event.level.ChunkDataEvent;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Move a stripped beam across x=15/0. Only the independent site coordinate follows the player. */
public final class SourceReload {
    private static final boolean ENABLED = "sourcecheck".equals(System.getProperty("tas.saveCheck"));
    private static final String SITE = "tas_save_check:source_site";
    private static final String PLACED = "the_ancient_souls:placed_resources";
    private static CompletableFuture<Void> pending;
    private static BlockPos beam;
    private static long ready;
    private static boolean complete;

    // Keep the subscriber independent of gameplay types for baseline launches
    // without the mod. Read the actual chunk input before any re-encode.
    @EventBusSubscriber(modid = "tas_save_check", value = Dist.CLIENT)
    public static final class DiskReader {
        private static final boolean AUDIT = "sourcecheck".equals(System.getProperty("tas.saveCheck"))
                && Boolean.getBoolean("tas.fieldAudit");
        private static final Map<Long, int[]> DISK = new ConcurrentHashMap<>();

        @SubscribeEvent
        public static void read(ChunkDataEvent.Load event) {
            if (!AUDIT || !(event.getChunk() instanceof LevelChunk chunk)
                    || chunk.getLevel().dimension() != Level.OVERWORLD) return;
            var data = event.getData().getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY);
            if (data.contains(PLACED, Tag.TAG_INT_ARRAY))
                DISK.putIfAbsent(chunk.getPos().toLong(), data.getIntArray(PLACED).clone());
        }
    }

    private static void use(ServerPlayer p, BlockPos pos) {
        var hit = new BlockHitResult(pos.getCenter().add(0, .5, 0), Direction.UP, pos, false);
        var result = p.gameMode.useItemOn(p, p.serverLevel(), p.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        expect(result.consumesAction(), "item use failed at " + pos + " with " + p.getMainHandItem());
    }

    private static void place(ServerPlayer p, BlockPos at, Item item) {
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        use(p, at.below());
        expect(p.getMainHandItem().isEmpty(), "placement did not consume " + item);
    }

    private static void expectOrigin(ServerLevel world, BlockPos at, Block block, boolean placed, Encounter kind) {
        var state = world.getBlockState(at);
        expect(state.is(block) && Ecology.isPlaced(world, at) == placed && Ecology.encounter(world, at, state) == kind,
                "origin " + at + " " + state + " expected " + block + " placed=" + placed + " kind=" + kind);
    }

    private static void prepare(ServerPlayer p) {
        expect(!p.getPersistentData().contains(SITE) && p.getInventory().isEmpty(), "source fixture is not new");
        var world = p.serverLevel();
        var spawn = new ChunkPos(p.blockPosition());
        beam = spawn.getBlockAt(15, 192, 6);
        var center = beam.south(2);
        for (var pos : BlockPos.betweenClosed(center.offset(-4, -1, -4), center.offset(4, 10, 4)))
            world.setBlock(pos, (pos.getY() < center.getY() ? Blocks.STONE : Blocks.AIR).defaultBlockState(), Block.UPDATE_CLIENTS);
        p.teleportTo(world, center.getX() + .5, center.getY(), center.getZ() + .5, 180, 0);
        p.getPersistentData().putLong(SITE, beam.asLong());

        var ore = beam.south(4);
        var farm = ore.west(2);
        var tree = ore.east(2);
        place(p, beam, Items.BIRCH_LOG);
        place(p, ore, Items.IRON_ORE);
        world.setBlockAndUpdate(ore.west(), Blocks.IRON_ORE.defaultBlockState());
        world.setBlockAndUpdate(farm.below(), Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7));
        place(p, farm, Items.WHEAT_SEEDS);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BONE_MEAL, 8));
        for (int i = 0; i < 8 && !((CropBlock) Blocks.WHEAT).isMaxAge(world.getBlockState(farm)); i++) use(p, farm);
        world.setBlockAndUpdate(tree.below(), Blocks.DIRT.defaultBlockState());
        place(p, tree, Items.BIRCH_SAPLING);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BONE_MEAL, 64));
        for (int i = 0; i < 64 && world.getBlockState(tree).is(Blocks.BIRCH_SAPLING); i++) use(p, tree);
        expectOrigin(world, beam, Blocks.BIRCH_LOG, true, Encounter.NONE);
        expectOrigin(world, tree, Blocks.BIRCH_LOG, false, Encounter.TREE);
        p.setItemInHand(InteractionHand.MAIN_HAND, Equipment.create("axe", "iron"));
        use(p, beam);
        use(p, tree);
        expectOrigin(world, beam, Blocks.STRIPPED_BIRCH_LOG, true, Encounter.NONE);
        expectOrigin(world, tree, Blocks.STRIPPED_BIRCH_LOG, false, Encounter.TREE);
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        world.setBlockAndUpdate(beam.west(), Blocks.STICKY_PISTON.defaultBlockState()
                .setValue(PistonBaseBlock.FACING, Direction.EAST));
        world.setBlockAndUpdate(beam.west(2), Blocks.REDSTONE_BLOCK.defaultBlockState());
        System.out.println("TAS_SOURCE_PLANTED site=" + beam + " hand=birch_log,iron_ore,wheat_seeds,birch_sapling stripped=2");
    }

    private static int packed(BlockPos pos) {
        return (pos.getY() << 8) | ((pos.getX() & 15) << 4) | (pos.getZ() & 15);
    }

    private static void check(ServerLevel world, boolean reopen, boolean extended) {
        var ore = beam.south(4);
        var at = extended ? beam.east() : beam;
        var vacated = extended ? beam : beam.east();
        expectOrigin(world, at, Blocks.STRIPPED_BIRCH_LOG, true, Encounter.NONE);
        expectOrigin(world, vacated, extended ? Blocks.PISTON_HEAD : Blocks.AIR, false, Encounter.NONE);
        expectOrigin(world, ore, Blocks.IRON_ORE, true, Encounter.NONE);
        expectOrigin(world, ore.west(), Blocks.IRON_ORE, false, Encounter.ORE);
        expectOrigin(world, ore.east(2), Blocks.STRIPPED_BIRCH_LOG, false, Encounter.TREE);
        expectOrigin(world, ore.west(2), Blocks.WHEAT, false, Encounter.CROP);
        var west = world.getChunkAt(beam);
        var east = world.getChunkAt(beam.east());
        expect(west != east, "piston did not cross a chunk boundary");
        for (var chunk : new LevelChunk[]{west, east}) {
            int[] expected = chunk == west ? (extended ? new int[]{packed(ore)} : new int[]{packed(beam), packed(ore)})
                    : (extended ? new int[]{packed(at)} : new int[0]);
            var data = chunk.writeAttachmentsToNBT(world.registryAccess());
            int[] actual = data == null ? new int[0] : data.getIntArray(PLACED);
            Arrays.sort(actual);
            expect(Arrays.equals(actual, expected), "packed origins at " + chunk.getPos() + " " + Arrays.toString(actual));
            if (reopen && extended)
                expect(Arrays.equals(DiskReader.DISK.get(chunk.getPos().toLong()), expected),
                        "disk int[] mismatch " + chunk.getPos());
        }
        System.out.println("TAS_SOURCE_" + (!reopen ? "SAVE" : extended ? "REOPEN" : "PULL")
                + " site=" + beam + " chunks=2 intArray=true disk=" + (reopen && extended)
                + " beam=" + at + " placed=2 unmarked=ore,tree,crop");
    }

    private static void step(ServerPlayer p, boolean reopen) {
        var world = p.serverLevel();
        if (beam == null) {
            var server = world.getServer();
            var folder = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
            expect(ENABLED && SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName())
                    && folder.getParent().endsWith("build/save-check/saves")
                    && folder.getFileName().toString().matches("tas-sourcecheck-[a-z0-9-]+")
                    && server.isSingleplayerOwner(p.getGameProfile()) && world.dimension() == Level.OVERWORLD
                    && p.isAlive() && !p.isCreative() && !p.isSpectator(), "not the disposable source fixture");
            if (reopen) {
                expect(p.getPersistentData().contains(SITE, Tag.TAG_LONG), "missing saved source location");
                beam = BlockPos.of(p.getPersistentData().getLong(SITE));
                check(world, true, true);
                world.setBlockAndUpdate(beam.west(2), Blocks.AIR.defaultBlockState());
            } else prepare(p);
            ready = world.getGameTime() + 8;
        } else if (world.getGameTime() >= ready) {
            check(world, reopen, !reopen);
            complete = true;
        }
    }

    static boolean tick(Minecraft mc, boolean reopen) {
        if (pending != null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending = null;
        }
        if (mc.screen != null) return false;
        if (complete) {
            var at = reopen ? beam : beam.east();
            if (!mc.level.getBlockState(at).is(Blocks.STRIPPED_BIRCH_LOG)) return false;
            System.out.println("TAS_SOURCE_CLIENT reopen=" + reopen + " beam=" + at);
            return true;
        }
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        pending = server.submit(() -> step(server.getPlayerList().getPlayer(id), reopen));
        return false;
    }
}
