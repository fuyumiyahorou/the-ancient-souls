package dev.theancientsouls.delve;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.GlazedTerracottaBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.Half;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.level.block.Blocks.*;

@EventBusSubscriber(modid=MOD_ID)
public final class DelveRooms {
    private static final String CACHE=MOD_ID+":delve_supplies",STEP=MOD_ID+":delve_step";
    private static final Block[] COLORS={YELLOW_CONCRETE,CYAN_CONCRETE,RED_CONCRETE};
    private static final Block[] TRIM={CHISELED_STONE_BRICKS,CHISELED_POLISHED_BLACKSTONE,CHISELED_DEEPSLATE};
    // A jack o'lantern probes adjacent chunks for golems when placed in a live level.
    private static final Block[] LIGHT={OCHRE_FROGLIGHT,SHROOMLIGHT,PEARLESCENT_FROGLIGHT};
    private static final int[][] SEQUENCES={{0,1,2},{0,2,1},{1,0,2},{1,2,0},{2,0,1},{2,1,0}};
    private DelveRooms() {}

    private static int[] code(long salt) {
        return SEQUENCES[Math.floorMod(salt,SEQUENCES.length)];
    }

    static BlockState floor(DelveMaze maze,int x,int z,int noise) {
        int a=Math.abs(x),b=Math.abs(z),r=Math.max(a,b);
        int wing=x>0 ? (z<0 ? 0 : 1) : 2;
        boolean corner=(x>0 || z>0) && Math.abs(a-24)<=4 && Math.abs(b-24)<=4;
        if (r<=6 || corner) {
            int dx=corner ? Math.abs(a-24) : a,dz=corner ? Math.abs(b-24) : b;
            int distance=Math.max(dx,dz);
            if (distance==0) return LODESTONE.defaultBlockState();
            if (distance==(corner?3:5) || (distance==(corner?4:6) && (dx==0 || dz==0)))
                return (corner ? COLORS[wing] : TRIM[maze.rank-1]).defaultBlockState();
            if (dx==dz && dx==1) return LIGHT[maze.rank-1].defaultBlockState();
        }
        if (x==0 && z<=-21 && z>=-23) return COLORS[code(maze.salt)[-21-z]].defaultBlockState();
        var exit=maze.exit(x,z);
        // Vanilla's unrotated (south-facing) magenta tile points north on its upper face.
        if (exit!=null) return MAGENTA_GLAZED_TERRACOTTA.defaultBlockState()
                .setValue(GlazedTerracottaBlock.FACING,exit.getOpposite());
        if (maze.walk(x,z)) {
            if ((a==24 && b>=16 || b==24 && a>=16) && (x>0 || z>0) && !corner)
                return COLORS[wing].defaultBlockState();
            if ((x&3)==0 || (z&3)==0) return switch (maze.rank) {
                case 1 -> POLISHED_ANDESITE.defaultBlockState();
                case 2 -> POLISHED_BASALT.defaultBlockState();
                default -> CALCITE.defaultBlockState();
            };
        }
        return switch (maze.rank) {
            case 1 -> ((noise&7)==0 ? CRACKED_STONE_BRICKS : STONE_BRICKS).defaultBlockState();
            case 2 -> POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
            default -> DEEPSLATE_TILES.defaultBlockState();
        };
    }

    static BlockState vault(DelveMaze maze,int x,int z) {
        if (maze.walk(x,z)) {
            if ((x&3)==0 && (z&3)==0 && ((x+z)&7)==0) return LIGHT[maze.rank-1].defaultBlockState();
            if (maze.rank==2 && (x%8==0 || z%8==0)) return RED_NETHER_BRICKS.defaultBlockState();
            if (maze.rank==3 && (Math.abs(x-z)%6==0 || Math.abs(x+z)%6==0)) return AMETHYST_BLOCK.defaultBlockState();
        }
        return TRIM[maze.rank-1].defaultBlockState();
    }

    static BlockState wall(DelveMaze maze,int x,int y,int z,int noise) {
        if (z==-29 && y==1 && Math.abs(x)<=2 && x%2==0) return COLORS[(x+2)/2].defaultBlockState();
        if (y==0 || y==4) return TRIM[maze.rank-1].defaultBlockState();
        if (y==2 && (noise&15)==0) return LIGHT[maze.rank-1].defaultBlockState();
        return switch (maze.rank) {
            case 1 -> ((noise&3)==0 ? MOSSY_STONE_BRICKS : STONE_BRICKS).defaultBlockState();
            case 2 -> (y==1 ? RED_NETHER_BRICKS : (noise&3)==0 ? POLISHED_BASALT : BLACKSTONE).defaultBlockState();
            default -> (y==3 ? CALCITE : (noise&3)==0 ? POLISHED_DEEPSLATE : DEEPSLATE_BRICKS).defaultBlockState();
        };
    }

    // Leave the entire arena and all three side-room hitboxes clear, up to the vault.
    static BlockState arcade(int rank,int x,int y,int z) {
        int a=Math.abs(x),b=Math.abs(z);
        if (Math.max(a,b)<=6 || a>=20 && b>=20 || z<=-20 && a<=4) return null;
        if (rank==1 && (Math.abs(a-24)<=4 && b<=4 || a<=4 && Math.abs(z-24)<=4)) {
            int dx=a>4?a-24:x,dz=a>4?z:z-24;
            if (Math.abs(dx)==2 && Math.abs(dz)==2)
                return (y==0?MOSSY_STONE_BRICKS:y==2?SHROOMLIGHT:y==4?CHISELED_TUFF_BRICKS:TUFF_BRICKS).defaultBlockState();
            if (Math.abs(dx)==2 && Math.abs(dz)==1 && y==0)
                return (dz<0?BOOKSHELF:SPRUCE_SLAB).defaultBlockState();
            if (Math.abs(dx)<=1 && Math.abs(dz)==2 && y==3 && dx!=0)
                return TUFF_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.HALF,Half.TOP)
                        .setValue(StairBlock.FACING,dx>0?Direction.EAST:Direction.WEST);
            if (Math.abs(dx)<=2 && Math.abs(dz)==2 && y==4) return POLISHED_TUFF.defaultBlockState();
        }
        if (rank>1 && (Math.abs(a-24)<=3 && b<=3 || a<=3 && Math.abs(z-24)<=3
                || Math.abs(a-12)<=3 && Math.abs(b-12)<=3)) return null;
        // The repeated ribs count out four-block map cells. Light each turn from above.
        if (y==4 && ((x&3)==0 || (z&3)==0))
            return (((x|z)&3)==0 ? LIGHT[rank-1] : TRIM[rank-1]).defaultBlockState();
        if (y==3 && ((x&3)==0 && (z&1)==1 || (z&3)==0 && (x&1)==1)) {
            Direction out=(x&3)==0 ? ((z&3)==1?Direction.SOUTH:Direction.NORTH)
                    :((x&3)==1?Direction.EAST:Direction.WEST);
            var arch=rank==1?STONE_BRICK_STAIRS:rank==2?POLISHED_BLACKSTONE_BRICK_STAIRS:DEEPSLATE_TILE_STAIRS;
            return arch.defaultBlockState().setValue(StairBlock.HALF,Half.TOP).setValue(StairBlock.FACING,out);
        }
        return null;
    }

    static BlockState furnishing(int rank,int x,int y,int z) {
        if (x==4 && y==0 && z==-24) return BARREL.defaultBlockState();
        if (z==-28) {
            if (y==1 && Math.abs(x)<=2 && x%2==0) return POLISHED_BLACKSTONE_BUTTON.defaultBlockState()
                    .setValue(ButtonBlock.FACE,AttachFace.WALL).setValue(ButtonBlock.FACING,Direction.SOUTH);
            if (y==2 && x==0 || y==1 && (x==-26 || x==-24 || x==-22))
                return DARK_OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING,Direction.SOUTH);
        }
        if (rank>1) {
            int a=Math.abs(x),b=Math.abs(z);
            if (Math.abs(a-24)<=3 && b<=3) return gallery(rank,x-Integer.signum(x)*24,y,z);
            if (a<=3 && Math.abs(z-24)<=3) return gallery(rank,x,y,z-24);
            if (Math.abs(a-12)<=3 && Math.abs(b-12)<=3)
                return gallery(rank,x-Integer.signum(x)*12,y,z-Integer.signum(z)*12);
        }
        return AIR.defaultBlockState();
    }

    /** Keep the centre lines through every gallery walkable, including the indicated return route. */
    private static BlockState gallery(int rank,int x,int y,int z) {
        int a=Math.abs(x),b=Math.abs(z);
        if (rank==2) {
            // Paired clinker stacks, glowing hearths and a stepped lintel.
            if (z==-2 && a<=2) {
                if (a==2) return (y==0 || y==3 ? CHISELED_POLISHED_BLACKSTONE : POLISHED_BASALT).defaultBlockState();
                if (y>=3) return RED_NETHER_BRICKS.defaultBlockState();
                if (a==1) return (y==1 ? SHROOMLIGHT : POLISHED_BLACKSTONE_BRICKS).defaultBlockState();
            }
            if (z==-1 && y==2 && a>0 && a<=2) return POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState()
                    .setValue(StairBlock.FACING,Direction.NORTH).setValue(StairBlock.HALF,Half.TOP);
            if (a==2 && b==2 && z>0 && y<2) return (y==0 ? POLISHED_BASALT : SHROOMLIGHT).defaultBlockState();
        } else {
            // Opposing calcite wedges support an eight-pointed amethyst canopy.
            if (a==2 && b==2) return (y==0 || y==4 ? CALCITE : y==2 ? PEARLESCENT_FROGLIGHT
                    : AMETHYST_BLOCK).defaultBlockState();
            if (y==4 && a+b<=3 && (a==0 || b==0 || a==b)) return AMETHYST_BLOCK.defaultBlockState();
            if (y==3 && a+b==0) return PEARLESCENT_FROGLIGHT.defaultBlockState();
            if (y==3 && a==1 && b==1) return CALCITE.defaultBlockState();
        }
        return AIR.defaultBlockState();
    }

    private static Component message(String key) { return Component.translatable("delve."+MOD_ID+".layout."+key); }

    // Alcoves occupy the two spare columns behind the outermost paths. Their doors face
    // mandatory lattice nodes, so alternate entrances never subtract a route from the maze.
    static BlockState branch(DelveMaze maze,int x,int y,int z) {
        if (y<0 || y>3) return null;
        int side=(maze.salt&1)==0?1:-1;
        if (z<=-30 && z>=-31 && Math.abs(x-12*side)<=3) {
            int dx=x-12*side;
            if (z==-31 && dx==0 && y==0) return BARREL.defaultBlockState();
            if (z==-31 && Math.abs(dx)==3) return (y==2?LIGHT[maze.rank-1]:TRIM[maze.rank-1]).defaultBlockState();
            return AIR.defaultBlockState();
        }
        if (z==-29 && x==12*side && y==3) return TRIM[maze.rank-1].defaultBlockState();
        if (Math.abs(x)<30 || Math.abs(x)>31 || Math.abs(z)>3) return null;
        boolean mine=x*side>0;
        if (Math.abs(x)==31 && Math.abs(z)<=2) {
            if (mine && (y==1 || y==2) && (maze.variation(x,z+y)&1)==0)
                return (maze.rank==1?IRON_ORE:maze.rank==2?DEEPSLATE_GOLD_ORE:DEEPSLATE_REDSTONE_ORE).defaultBlockState();
            if (mine && y==0 && z==0) return (maze.rank==1?IRON_ORE:maze.rank==2?DEEPSLATE_GOLD_ORE:DEEPSLATE_REDSTONE_ORE).defaultBlockState();
            if (!mine && y==0) return (z==0?BARREL:z<0?CRAFTING_TABLE:FLETCHING_TABLE).defaultBlockState();
            if (y==3 && z==0) return LIGHT[maze.rank-1].defaultBlockState();
        }
        return AIR.defaultBlockState();
    }

    static void initialize(WorldGenLevel level,BlockPos pos,DelveSite site,int rank,int rewardStage) {
        var be=level.getBlockEntity(pos);
        if (be instanceof BarrelBlockEntity barrel) {
            if (rewardStage>0 && pos.getZ()!=site.center().getZ()-24) {
                var random=net.minecraft.util.RandomSource.create(DelveMaze.salt(site.seed(),rank)^pos.asLong());
                if (pos.getZ()==site.center().getZ()-31) {
                    barrel.setItem(0,new ItemStack(rank==1?Items.IRON_NUGGET:rank==2?Items.GOLD_NUGGET:Items.AMETHYST_SHARD,3+random.nextInt(5)));
                    barrel.setItem(1,new ItemStack(Items.EXPERIENCE_BOTTLE,1+random.nextInt(rank+1)));
                    var life=dev.theancientsouls.potential.LifeRewards.roll(rewardStage,random);
                    if (!life.isEmpty()) barrel.setItem(2,life);
                } else {
                    barrel.setItem(0,new ItemStack(Items.TORCH,4+random.nextInt(5)));
                    barrel.setItem(1,new ItemStack(Items.COOKED_BEEF,1+random.nextInt(3)));
                    barrel.setItem(2,new ItemStack(Items.STRING,rank));
                }
                barrel.setChanged();
                return;
            }
            barrel.getPersistentData().putLong(CACHE,pos.asLong());
            barrel.setChanged();
        } else if (be instanceof SignBlockEntity sign) {
            String[] lines=switch (pos.getX()-site.center().getX()) {
                case -26 -> new String[]{"floor"+rank,rank==1 ? "colors" : "upper","wings","arena"};
                case -24 -> new String[]{"colors","yellow","cyan","red"};
                case -22 -> new String[]{"arrows","return","north","supply"};
                default -> new String[]{"pattern","read","press","east"};
            };
            var text=new SignText().setColor(DyeColor.WHITE).setHasGlowingText(true);
            for (int i=0;i<4;i++) text=text.setMessage(i,message(lines[i]));
            // Initialize directly. The interactive sign setter sends updates to live server players.
            var tag=new CompoundTag();
            tag.put("front_text",SignText.DIRECT_CODEC.encodeStart(
                    level.registryAccess().createSerializationContext(NbtOps.INSTANCE),text).getOrThrow());
            tag.putBoolean("is_waxed",true);
            sign.loadCustomOnly(tag,level.registryAccess());
        }
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void press(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()
                || event.getHand()!=InteractionHand.MAIN_HAND) return;
        var level=player.serverLevel();
        var button=event.getPos();
        if (!level.hasChunkAt(button) || !level.getBlockState(button).is(POLISHED_BLACKSTONE_BUTTON)) return;
        var site=DelveStructure.find(level,button);
        if (site==null || !player.canInteractWithBlock(button,0)) return;
        var result=press(level,site,button);
        if (result!=null) player.displayClientMessage(message(result),true);
    }

    static String press(ServerLevel level,DelveSite site,BlockPos button) {
        var delta=button.subtract(site.center());
        int x=delta.getX(),rank=1+(1-delta.getY())/8;
        if (Math.abs(x)>2 || x%2!=0 || delta.getZ()!=-28 || rank<1 || rank>site.stage()
                || delta.getY()!=1-8*(rank-1)) return null;
        var state=level.getBlockState(button);
        if (!state.is(POLISHED_BLACKSTONE_BUTTON) || state.getValue(ButtonBlock.POWERED)) return null;
        var pos=site.floor(rank).offset(4,0,-24);
        if (!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)) return null;
        var tag=barrel.getPersistentData();
        if (!tag.contains(CACHE) || tag.getLong(CACHE)!=pos.asLong()) return null;
        int step=tag.getInt(STEP);
        var code=code(DelveMaze.salt(site.seed(),rank));
        if (step<0 || step>=3 || code[step]!=(x+2)/2) step=0;
        else step++;
        if (step<3) {
            tag.putInt(STEP,step);
            barrel.setChanged();
            return step==0 ? "reset" : "click";
        }
        if (!barrel.isEmpty()) return "empty";
        tag.remove(CACHE);
        tag.remove(STEP);
        barrel.setItem(0,new ItemStack(Items.BREAD,2));
        barrel.setItem(1,new ItemStack(Items.TORCH,4+rank));
        barrel.setItem(2,new ItemStack(Items.ARROW,4));
        barrel.setChanged();
        return "solved";
    }
}
