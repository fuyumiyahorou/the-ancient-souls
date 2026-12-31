package dev.theancientsouls.landmarks;

import dev.theancientsouls.landmarks.Landmarks.Site;
import dev.theancientsouls.travel.Travel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import dev.theancientsouls.adventure.cache.CachePlacement;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.level.block.Blocks.*;

/** One chunk, two or three floors. All interactions use vanilla blocks and saved block entities. */
final class Dungeon extends Feature<NoneFeatureConfiguration> {
    private final Site site;
    private final int floor;
    private final DungeonSpacing spacing;

    Dungeon(Site site) {
        super(NoneFeatureConfiguration.CODEC);
        this.site = site;
        this.spacing = new DungeonSpacing(site.id);
        this.floor = switch (site) {
            case TOMB -> -7;
            case FOUNDRY -> -6;
            case HOLLOW -> -12;
        };
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        if (level.getLevel().dimension() != site.dimension) return false;
        BlockPos sample = context.origin();
        if (Landmarks.reserved(level, sample)) return false;
        // Explicit /place feature calls bypass placement modifiers, including the rarity roll.
        if (!(level instanceof ServerLevel) && !spacing.accepts(level, context.chunkGenerator(), sample)) return false;
        // count_on_every_layer samples a random column per Nether cave. Stay in that same chunk.
        BlockPos origin = sample.offset(8 - (sample.getX() & 15), 0, 8 - (sample.getZ() & 15));
        if (site == Site.FOUNDRY) {
            if (hasFoundry(level, origin)) return false;
            origin = foundryFloor(level, origin);
            if (origin == null) return false;
        } else if (!fits(level, origin)) return false;
        build(level,origin,context.random());
        return true;
    }

    void build(WorldGenLevel level, BlockPos origin, RandomSource random) {
        var rooms = new Rooms(level, origin, random);
        switch (site) {
            case TOMB -> rooms.tomb();
            case FOUNDRY -> rooms.foundry();
            case HOLLOW -> rooms.hollow();
        }
    }

    // CountOnEveryLayer can reach several suitable ledges in a single decoration pass.
    // Check only the active column's original shrine, never a neighbouring chunk.
    static boolean hasFoundry(WorldGenLevel world, BlockPos center) {
        for (var at : world.getChunk(center).getBlockEntitiesPos()) {
            if (at.getX() == center.getX() + 2 && at.getZ() == center.getZ() - 4
                    && world.getBlockEntity(at) instanceof BarrelBlockEntity barrel
                    && Site.FOUNDRY.id.equals(barrel.getPersistentData().getString(Landmarks.SHRINE))) return true;
        }
        return false;
    }

    // The placement samples a random cave column. Anchor the entrance to an actual ledge
    // in the same stratum, allowing the rear workshop to be cut into a natural cliff.
    private BlockPos foundryFloor(WorldGenLevel world, BlockPos sample) {
        for (int n=0; n<=20; ++n) {
            int dy = (n % 2 == 0 ? -n : n+1) / 2;
            var entry = sample.offset(0,dy,7);
            if (world.isOutsideBuildHeight(entry) || !world.isEmptyBlock(entry)
                    || !world.isEmptyBlock(entry.above()) || !terrain(world.getBlockState(entry.below()))) continue;
            var candidate = entry.north(7);
            if (fits(world,candidate)) return candidate;
        }
        return null;
    }

    private boolean fits(WorldGenLevel level, BlockPos origin) {
        BlockPos low = origin.offset(-7, floor - 1, -7), high = origin.offset(7, site == Site.HOLLOW ? 8 : 6, 7);
        if (level.isOutsideBuildHeight(low) || level.isOutsideBuildHeight(high)
                || !level.ensureCanWrite(low) || !level.ensureCanWrite(high)
                || !level.getWorldBorder().isWithinBounds(low) || !level.getWorldBorder().isWithinBounds(high)) return false;
        // The layer below the floor is never written. Check bearing capacity there,
        // so a buried vein under the floor is preserved without disqualifying the site.
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int gaps = 0, open = 0;
        for (int x = -7; x <= 7; x++) for (int z = -7; z <= 7; z++) {
            boolean door = z == 7 && Math.abs(x) <= 1;
            p.setWithOffset(origin, x, floor - 1, z);
            var base = level.getBlockState(p);
            if (base.hasBlockEntity() || !base.getFluidState().isEmpty() ||
                    !base.isFaceSturdy(level, p, Direction.UP) && !base.is(SOUL_SAND)) return false;
            for (int y = floor; y <= clearance(x, z); y++) {
                p.setWithOffset(origin, x, y, z);
                BlockState state = level.getBlockState(p);
                if (state.isAir() || state.is(SNOW) || state.is(SHORT_GRASS) || state.is(FERN)) {
                    if (site == Site.FOUNDRY && y == 1) ++open;
                    // Allow small hollows behind the sealed walls, never a floating entrance.
                    if (door && y == -2 || y <= -3 && (++gaps > (site == Site.FOUNDRY ? 100 : 48) || site == Site.HOLLOW)) return false;
                } else if (y > (door ? 0 : 2) && site != Site.FOUNDRY || !terrain(state)
                        || state.hasBlockEntity() || !state.getFluidState().isEmpty()) return false;
            }
        }
        return site != Site.FOUNDRY || open >= 32;
    }

    private boolean terrain(BlockState state) {
        return site.terrain.contains(state.getBlock()) || switch (site) {
            case TOMB -> state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(Blocks.BLUE_ICE)
                    || state.is(POWDER_SNOW) || state.is(COARSE_DIRT) || state.is(PODZOL);
            case FOUNDRY -> state.is(MAGMA_BLOCK);
            case HOLLOW -> false;
        };
    }

    // Above the terrace, reserve the gate, chimneys and flight volume only.
    private int clearance(int x, int z) {
        return switch (site) {
            case TOMB -> z == -5 && Math.abs(x) <= 3 ? 6 : z == 6 && Math.abs(x) <= 2 ? 4 : 3;
            case FOUNDRY -> Math.abs(x) == 5 && z == -6 ? 6 : Math.abs(x) <= 3 && z < 0 ? 5 : 3;
            case HOLLOW -> Math.abs(x) <= 3 && z <= 4 ? 8 : 3;
        };
    }

    static void store(WorldGenLevel level, BlockPos pos, RandomSource random, String table) {
        var barrel = CachePlacement.create(level, pos, Direction.NORTH);
        if (barrel == null) return;
        if (table.equals("dungeon_supplies")
                && dev.theancientsouls.expedition.WorldPressure.generationStage(level.getLevel()) >= 3)
            table += "_advanced";
        var id = ResourceLocation.fromNamespaceAndPath(MOD_ID, "chests/" + table);
        barrel.setLootTable(ResourceKey.create(Registries.LOOT_TABLE, id), CachePlacement.seed(random.nextLong()));
        barrel.setChanged();
    }

    private final class Rooms {
        final WorldGenLevel level;
        final BlockPos origin;
        final RandomSource random;

        Rooms(WorldGenLevel level, BlockPos origin, RandomSource random) {
            this.level = level;
            this.origin = origin;
            this.random = random;
        }

        void put(int x, int y, int z, BlockState state) {
            level.setBlock(origin.offset(x, y, z), state, Block.UPDATE_CLIENTS);
        }

        void put(int x, int y, int z, Block block) {
            put(x, y, z, block.defaultBlockState());
        }

        void fill(int x1, int y1, int z1, int x2, int y2, int z2, Block block) {
            for (int x = x1; x <= x2; x++)
                for (int y = y1; y <= y2; y++)
                    for (int z = z1; z <= z2; z++) put(x, y, z, block);
        }

        void shell(Block brick, Block trim) {
            for (int x = -7; x <= 7; x++) {
                for (int z = -7; z <= 7; z++) {
                    int radius = Math.max(Math.abs(x), Math.abs(z));
                    Block paving = radius == 7 || random.nextInt(8) == 0 ? trim : brick;
                    put(x, floor, z, paving);
                    for (int y = floor + 1; y < -2; y++) put(x, y, z, radius == 7 ? brick : AIR);
                    if (radius==7) {
                        int bay=Math.min(Math.abs(x),Math.abs(z));
                        var light=site==Site.FOUNDRY?SHROOMLIGHT:SEA_LANTERN;
                        for (int y=floor+1;y<=-3;y++) {
                            if (bay%3==0 || y==floor+1 || y==-3) put(x,y,z,trim);
                            if (bay%3==1 && y==floor+2) put(x,y,z,light);
                        }
                    }
                    put(x, -2, z, brick);
                    put(x, -1, z, paving);
                    int ceiling = site == Site.FOUNDRY ? clearance(x,z) : 2;
                    for (int y = 0; y <= ceiling; y++)
                        if (!level.isEmptyBlock(origin.offset(x, y, z))) put(x, y, z, AIR);
                }
            }
            if (random.nextInt(3) == 0) put(3, 0, 6, Travel.WAYSTONE.get());
        }

        // The last step's lower edge meets the chamber floor. Keep full standing clearance.
        void descent(int left, int right, int depth, Block stairs) {
            for (int step = 1; step <= depth; step++) {
                int z = 7 - step;
                fill(left, -step + 1, z, right, 2, z, AIR);
                for (int x = left; x <= right; x++)
                    put(x, -step, z, stairs.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH));
            }
        }

        void ladder(int x, int z, int bottom, int top, Block support) {
            fill(x, bottom, z - 1, x, top, z - 1, support);
            for (int y = bottom; y <= top; y++)
                put(x, y, z, LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.SOUTH));
        }

        void supplies(int x, int y, int z, String table) {
            store(level, origin.offset(x, y, z), random, table);
        }

        void shrine(int x, int y, int z) {
            Landmarks.relic(level, origin.offset(x, y, z), random, site, site == Site.HOLLOW);
        }

        void tomb() {
            shell(STONE_BRICKS, CRACKED_STONE_BRICKS);
            descent(-1, 1, 6, DEEPSLATE_BRICK_STAIRS);
            // The funerary gate and sunken landing lead straight to a vaulted arena.
            for (int x : new int[]{-2, 2}) {
                fill(x, 0, 1, x, 0, 6, DEEPSLATE_BRICK_SLAB);
                fill(x, 0, 6, x, 3, 6, DEEPSLATE_BRICKS);
                put(x, 4, 6, SOUL_LANTERN);
                fill(x, 0, 1, x, 1, 1, CHISELED_STONE_BRICKS);
                put(x, 2, 1, SOUL_LANTERN);
            }
            // A broken frost arch and paired graves make the entrance readable from the valley.
            for (int sign : new int[]{-1,1}) {
                fill(sign*3,0,-5,sign*3,3,-5,DEEPSLATE_TILES);
                put(sign*3,4,-5,CHISELED_STONE_BRICKS);
                put(sign*3,5,-5,SOUL_LANTERN);
                fill(sign*2,0,-5,sign*2,3,-5,PACKED_ICE);
                put(sign*2,4,-5,DEEPSLATE_BRICKS);
                put(sign,4,-5,DEEPSLATE_BRICK_SLAB);
                put(sign,5,-5,DEEPSLATE_TILES);
                for (int z : new int[]{-4,1}) {
                    int x = sign*5;
                    put(x,0,z,CHISELED_STONE_BRICKS);
                    put(x,1,z,SOUL_LANTERN);
                    fill(x,0,z+1,x,0,z+2,STONE_BRICK_SLAB);
                    put(x,0,z+3,CRACKED_STONE_BRICKS);
                    put(x-sign,0,z,PACKED_ICE);
                }
                fill(sign*7,0,-6,sign*7,0,2,STONE_BRICK_WALL);
                put(sign*6,0,6,DEEPSLATE_TILES);
                put(sign*6,1,6,SOUL_LANTERN);
            }
            put(0,0,-5,STONE_BRICKS);
            put(0,1,-5,SEA_LANTERN);
            put(0,2,-5,Blocks.BLUE_ICE);
            put(0,5,-5,CHISELED_DEEPSLATE);
            put(0,6,-5,DEEPSLATE_BRICK_SLAB);
            fill(-1, 3, 6, 1, 3, 6, STONE_BRICKS);
            put(0, 4, 6, CHISELED_STONE_BRICKS);
            for (int side : new int[]{-1, 1}) {
                // Stepped side aisles frame the stair. Frosted windows look
                // across the graveyard and mark the underground crypt below.
                for (int z=-4;z<=0;z++) {
                    put(side*3,0,z,DEEPSLATE_BRICKS);
                    put(side*3,1,z,z%2==0?CHISELED_DEEPSLATE:PACKED_ICE);
                    put(side*3,2,z,z%2==0?DEEPSLATE_TILES:Blocks.BLUE_ICE);
                    put(side*3,3,z,DEEPSLATE_TILE_SLAB);
                    put(side*2,0,z,z%2==0?STONE_BRICK_STAIRS.defaultBlockState()
                            .setValue(StairBlock.FACING,side<0?Direction.WEST:Direction.EAST):STONE_BRICK_SLAB.defaultBlockState());
                }
                for (int z:new int[]{-4,0}) {
                    put(side*2,2,z,DEEPSLATE_BRICK_SLAB);
                    put(side*2,3,z,CHISELED_DEEPSLATE);
                }
                for (int z:new int[]{-5,-1}) {
                    put(side*3,-3,z,CHISELED_DEEPSLATE);
                    put(side*5,-3,z,DEEPSLATE_TILES);
                }
                for (int z=-4;z<=-2;z++) put(side*4,-3,z,DEEPSLATE_BRICKS);
                // A low passage beneath the top steps links both aisles behind the tombs.
                fill(2 * side, -6, 1, 2 * side, -3, 4, DEEPSLATE_BRICKS);
                fill(2 * side, -3, 5, 2 * side, -3, 6, DEEPSLATE_BRICKS);
                fill(4 * side, -6, -5, 4 * side, -3, -5, DEEPSLATE_BRICKS);
                fill(4 * side, -6, -1, 4 * side, -3, -1, DEEPSLATE_BRICKS);
                put(4 * side, -5, -1, SEA_LANTERN);
                put(3 * side, -6, 1, CHISELED_STONE_BRICKS);
                fill(3 * side, -6, 2, 3 * side, -6, 3, DEEPSLATE_TILE_SLAB);
                put(3 * side, -5, 1, SOUL_LANTERN);
                fill(side, -6, -6, side, -4, -6, PACKED_ICE);
                put(side, -3, -6, SEA_LANTERN);
            }
            fill(-1, -7, -4, 1, -7, -2, CHISELED_STONE_BRICKS);
            put(0, -7, -3, Blocks.BLUE_ICE);
            shrine(0, -6, -5);
            if (level.getBlockEntity(origin.offset(0, -6, -5)) instanceof net.minecraft.world.level.block.entity.BarrelBlockEntity cache) {
                cache.getPersistentData().putBoolean(TombWatch.PENDING, true);
                cache.setChanged();
            }
            supplies(-5, -6, 1, "dungeon_supplies");
            // A caretaker's shaft beside the western graves opens into the supply
            // aisle. The door folds against the ladder, leaving the south landing clear.
            ladder(-6, -1, -6, -1, DEEPSLATE_BRICKS);
            put(-6, -4, -2, SEA_LANTERN);
            put(-6, 0, -2, CHISELED_STONE_BRICKS);
            put(-6, 1, -2, SOUL_LANTERN);
            put(-6, 0, -1, SPRUCE_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.FACING, Direction.SOUTH));
            fill(-6, -7, 2, -4, -7, 5, PACKED_ICE);
            fill(4, -6, 3, 4, -3, 3, DEEPSLATE_BRICKS);
            fill(6, -6, 3, 6, -3, 3, DEEPSLATE_BRICKS);
            put(6, -6, 3, DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.WEST));
            if (level.getBlockEntity(origin.offset(6, -6, 3)) instanceof DispenserBlockEntity trap)
                trap.setItem(0, new ItemStack(Items.ARROW, 6));
            put(5, -6, 3, STONE_PRESSURE_PLATE);
            supplies(5, -6, 6, "tomb_ossuary");
        }

        void foundry() {
            shell(POLISHED_BLACKSTONE_BRICKS, CRACKED_POLISHED_BLACKSTONE_BRICKS);
            // Broken chimneys, furnace bank and an open central bridge. The catwalk has
            // two exits below it, so a fall never leaves the player in a sealed pit.
            for (int side : new int[]{-1, 1}) {
                int x = side * 5;
                fill(x, 0, -6, x, side == -1 ? 6 : 4, -6, POLISHED_BASALT);
                fill(x, 1, -6, x, 2, -6, SHROOMLIGHT);
                fill(side * 3, 0, -5, side * 3, 3, -5, BASALT);
                fill(side * 2, 0, 5, side * 2, 2, 5, CHISELED_POLISHED_BLACKSTONE);
                put(side * 2, 3, 5, SHROOMLIGHT);
                fill(side * 3, -5, -5, side * 3, -3, -5, BASALT);
                fill(side * 3, -5, 4, side * 3, -3, 4, BASALT);
                put(side * 3, -4, 4, SHROOMLIGHT);
            }
            // Slag cracks lead to the shafts. Suspended lamps leave the centre open for the blaze.
            for (int s : new int[]{-1,1}) {
                // The nave's twin counterweighted cranes straddle the furnace.
                for (int z=-4;z<=-1;z++) {
                    put(3*s,3,z,POLISHED_BLACKSTONE_BRICKS);
                    put(3*s,4,z,z==-4 || z==-1?CHISELED_POLISHED_BLACKSTONE:POLISHED_BLACKSTONE_BRICK_SLAB);
                }
                fill(3*s,0,-1,3*s,2,-1,POLISHED_BASALT);
                fill(3*s,1,-3,3*s,2,-3,CHAIN);
                put(3*s,0,-3,CAULDRON);
                put(s*2,3,-5,CHISELED_POLISHED_BLACKSTONE);
                fill(3*s,-3,-4,3*s,-3,-1,POLISHED_BASALT);
                put(3*s,-4,-2,IRON_BARS);
                put(3*s,-5,-2,CAULDRON);
                fill(4*s,0,-6,4*s,2,-6,POLISHED_BLACKSTONE_BRICKS);
                put(4*s,3,-6,POLISHED_BLACKSTONE_BRICK_SLAB);
                fill(6*s,0,-6,6*s,2,-6,BLACKSTONE);
                put(6*s,3,-6,MAGMA_BLOCK);
                put(5*s,3,-5,SHROOMLIGHT);
                fill(5*s,0,-1,5*s,2,-1,BASALT);
                put(5*s,3,-1,CHISELED_POLISHED_BLACKSTONE);
                put(4*s,3,-1,POLISHED_BLACKSTONE_BRICK_SLAB);
                put(4*s,2,-1,CHAIN);
                put(4*s,1,-1,LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING,true));
                fill(2*s,0,1,2*s,0,3,POLISHED_BLACKSTONE_BRICK_WALL);
                put(2*s,0,0,CHISELED_POLISHED_BLACKSTONE);
                put(2*s,0,4,CHISELED_POLISHED_BLACKSTONE);
                put(3*s,0,5,POLISHED_BLACKSTONE_BRICK_SLAB);
                put(2*s,1,4,MAGMA_BLOCK);
            }
            fill(-3, 3, -5, 3, 3, -5, POLISHED_BLACKSTONE_BRICKS);
            put(0,4,-5,CHISELED_POLISHED_BLACKSTONE);
            put(0,5,-5,SHROOMLIGHT);
            fill(-1,-1,-5,1,-1,-5,SHROOMLIGHT);
            put(0,-1,1,SHROOMLIGHT);
            put(0,-1,3,SHROOMLIGHT);
            fill(-3, -2, 1, -2, -1, 3, AIR);
            fill(2, -2, 1, 3, -1, 3, AIR);
            fill(-1, -1, 1, 1, -1, 3, POLISHED_BASALT);
            fill(4, 0, 4, 6, 0, 4, BLAST_FURNACE);
            put(5, 0, 3, SMITHING_TABLE);
            supplies(4, 0, 5, "dungeon_supplies");
            shrine(2, 0, -4);
            descent(-6, -5, 5, POLISHED_BLACKSTONE_BRICK_STAIRS);
            ladder(5, -4, -5, -1, POLISHED_BASALT);
            // A slag channel bisects the lower works. A staggered set of cool blocks
            // and a long way round the far wall offer different routes to the ingots.
            fill(-6, -6, -3, 5, -6, 0, MAGMA_BLOCK);
            fill(-2, -6, 0, -1, -6, 0, POLISHED_BASALT);
            fill(-1, -6, -2, -1, -6, -1, POLISHED_BASALT);
            fill(-1, -6, -3, 0, -6, -3, POLISHED_BASALT);
            fill(-6, -5, -6, -4, -5, -6, GILDED_BLACKSTONE);
            put(-5, -4, -6, SHROOMLIGHT);
            supplies(-5, -5, -5, "foundry_slag");
        }

        void hollow() {
            shell(END_STONE_BRICKS, PURPUR_BLOCK);
            // The wing king needs the sky. Keep the summoning barrel and open court
            // on the island surface, away from the two shafts.
            for (int side : new int[]{-1, 1}) {
                for (int z : new int[]{-5, 4}) {
                    fill(3 * side, 0, z, 3 * side, z < 0 ? 3 : 1, z, PURPUR_PILLAR);
                    put(3 * side, z < 0 ? 4 : 2, z, END_ROD);
                }
                fill(2 * side, -1, -4, 2 * side, -1, 3, PURPUR_BLOCK);
            }
            // Fragments of a crystal ring stand behind the relic, outside the flight lane.
            for (int s : new int[]{-1,1}) {
                // Twin buttressed galleries leave both the flight court and
                // the ladder landings clear. Crystal roots descend past the bridge.
                for (int z=-3;z<=1;z++) {
                    put(6*s,0,z,END_STONE_BRICKS);
                    if (z==-3 || z==1) fill(6*s,1,z,6*s,2,z,PURPUR_PILLAR);
                    put(s*6,3,z,z==-1?SEA_LANTERN:PURPUR_BLOCK);
                }
                for (int z:new int[]{-5,1}) {
                    fill(6*s,-11,z,6*s,-7,z,PURPUR_PILLAR);
                    put(6*s,-8,z,SEA_LANTERN);
                    put(5*s,-7,z,END_STONE_BRICKS);
                }
                for (int z=-5;z<=2;z++) put(s*6,-3,z,z%3==0?AMETHYST_BLOCK:PURPUR_BLOCK);
                fill(s*6,-5,-3,s*6,-4,-3,PURPUR_PILLAR);
                fill(3*s,0,-5,3*s,4,-5,PURPUR_PILLAR);
                put(3*s,5,-5,AMETHYST_BLOCK);
                put(3*s,6,-5,END_ROD);
                put(2*s,4,-5,PURPUR_SLAB);
                put(2*s,5,-5,PURPUR_BLOCK);
                put(2*s,6,-5,PURPUR_SLAB);
                put(s,5,-5,AMETHYST_BLOCK);
                put(s,6,-5,PURPUR_BLOCK);
                put(s,7,-5,END_ROD);
                put(3*s,2,4,AMETHYST_BLOCK);
                put(3*s,3,4,AMETHYST_CLUSTER);
                for (int z : new int[]{-5,0}) {
                    int x = 6*s;
                    put(x,0,z,PURPUR_BLOCK);
                    put(x,1,z,AMETHYST_BLOCK);
                    put(x,2,z,AMETHYST_CLUSTER);
                    put(x-s,0,z,PURPUR_SLAB);
                }
                for (int z : new int[]{-3,0,3}) put(2*s,-1,z,SEA_LANTERN);
                fill(s*7,0,-4,s*7,0,-1,PURPUR_SLAB);
            }
            put(0,6,-5,SEA_LANTERN);
            put(0,7,-5,AMETHYST_BLOCK);
            put(0,8,-5,AMETHYST_CLUSTER);
            shrine(0, 0, -5);
            fill(-6, -6, -6, -4, -6, 6, PURPUR_BLOCK);
            fill(4, -6, -6, 6, -6, 6, PURPUR_BLOCK);
            descent(-6, -5, 5, PURPUR_STAIRS);
            supplies(-5, -5, -1, "dungeon_supplies");
            // Broken short crossing or a bent ledge at the south wall. The lower
            // crystal garden catches falls, with a climb back to the western landing.
            put(-3, -6, 0, END_STONE_BRICKS);
            fill(-1, -6, 0, 0, -6, 0, END_STONE_BRICKS);
            fill(2, -6, 0, 3, -6, 0, END_STONE_BRICKS);
            fill(-3, -6, 4, -2, -6, 4, END_STONE_BRICKS);
            fill(-2, -6, 5, 2, -6, 5, END_STONE_BRICKS);
            fill(2, -6, 4, 3, -6, 4, END_STONE_BRICKS);
            for (int x : new int[]{-5, -2, 2, 5}) {
                for (int z : new int[]{-4, 2}) {
                    int top = -10 + random.nextInt(2);
                    fill(x, -11, z, x, top, z, AMETHYST_BLOCK);
                    put(x, top + 1, z, AMETHYST_CLUSTER);
                    put(x, -12, z + 1, SEA_LANTERN);
                }
            }
            ladder(-5, -4, -11, -6, PURPUR_PILLAR);
            supplies(5, -5, -5, "hollow_gallery");
            put(5, -5, 2, AMETHYST_BLOCK);
            put(5, -4, 2, END_ROD);
            ladder(5, -3, -5, -1, PURPUR_PILLAR);
        }
    }
}
