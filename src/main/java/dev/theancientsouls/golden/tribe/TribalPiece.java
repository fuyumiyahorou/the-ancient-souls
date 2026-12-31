package dev.theancientsouls.golden.tribe;

import dev.theancientsouls.golden.trade.PiglinTrade.Role;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static net.minecraft.world.level.block.Blocks.*;

final class TribalPiece extends StructurePiece {
    final BlockPos seat;
    final Tribe tribe;
    final boolean outpost;

    static BoundingBox bounds(BlockPos seat,boolean outpost) {
        return outpost ? BoundingBox.fromCorners(seat.offset(-7,-6,-7),seat.offset(7,7,7))
                       : BoundingBox.fromCorners(seat.offset(-12,-6,-8),seat.offset(12,10,31));
    }

    TribalPiece(BlockPos seat,Tribe tribe,boolean outpost) {
        super(TribalSite.PIECE.get(),0,bounds(seat,outpost));
        this.seat=seat.immutable();
        this.tribe=tribe;
        this.outpost=outpost;
    }

    TribalPiece(StructurePieceSerializationContext context,CompoundTag tag) {
        super(TribalSite.PIECE.get(),tag);
        seat=BlockPos.of(tag.getLong("Seat"));
        tribe=Tribe.ALL[tag.getInt("Tribe")];
        outpost=tag.getBoolean("Outpost");
        if (!bounds(seat,outpost).equals(boundingBox)) throw new IllegalArgumentException("Invalid tribal site");
    }

    CompoundTag marker() {
        var tag=new CompoundTag();
        tag.putLong("Seat",seat.asLong());
        tag.putInt("Tribe",tribe.ordinal());
        tag.putBoolean("Outpost",outpost);
        return tag;
    }

    @Override protected void addAdditionalSaveData(StructurePieceSerializationContext context,CompoundTag tag) {
        tag.merge(marker());
    }

    @Override public void postProcess(WorldGenLevel level,StructureManager manager,ChunkGenerator generator,
                RandomSource random,BoundingBox clip,ChunkPos pos,BlockPos origin) {
        if (!(level instanceof WorldGenRegion region) || !region.getCenter().equals(pos)
                || region.getLevel().dimension()!=Level.NETHER || !clip.intersects(boundingBox)) return;
        var chunk=region.getChunk(pos.x,pos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.getExistingDataOrNull(TribalSite.SITE.get())!=null || !chunk.getBlockEntitiesPos().isEmpty()) return;
        var target=new BoundingBox(Math.max(clip.minX(),pos.getMinBlockX()),clip.minY(),Math.max(clip.minZ(),pos.getMinBlockZ()),
                Math.min(clip.maxX(),pos.getMaxBlockX()),clip.maxY(),Math.min(clip.maxZ(),pos.getMaxBlockZ()));
        if (!level.ensureCanWrite(pos.getMiddleBlockPosition(seat.getY()))) return;
        build(level,target);
        chunk.setData(TribalSite.SITE.get(),marker());
    }

    interface Plan {
        void block(int x,int y,int z,Block block);
        void station(int x,int z,Role role);
        void storage(int x,int z);
    }

    void build(WorldGenLevel level,BoundingBox clip) {
        build(new Layout(level,clip));
    }

    private final class Layout implements Plan {
        private final WorldGenLevel level;
        private final BoundingBox clip;

        Layout(WorldGenLevel level,BoundingBox clip) { this.level=level; this.clip=clip; }
        public void block(int x,int y,int z,Block block) {
            var pos=seat.offset(x,y,z);
            if (!clip.isInside(pos) || block==AIR && level.getBlockState(pos).isAir()) return;
            level.setBlock(pos,block.defaultBlockState(),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
        }
        public void station(int x,int z,Role role) {
            var pos=seat.offset(x,0,z);
            if (clip.isInside(pos)) Garrison.place(level,pos,tribe,role);
        }
        public void storage(int x,int z) {
            var pos=seat.offset(x,0,z);
            if (!clip.isInside(pos)) return;
            block(x,0,z,BARREL);
            if (level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel) {
                barrel.setItem(9,new ItemStack(Items.GOLD_NUGGET,4));
                barrel.setItem(12,new ItemStack(switch (tribe) {
                    case REDGOLD -> Items.QUARTZ;
                    case BLOODFANG -> Items.LEATHER;
                    case ASH -> Items.SPECTRAL_ARROW;
                    case BLACKROCK -> Items.BONE;
                    case FURNACE -> Items.MAGMA_CREAM;
                },6));
            }
        }
    }

    void build(Plan plan) {
        int width=outpost?7:12,back=outpost?-7:-8,front=outpost?7:31;
        for (int z=back;z<=front;z++) for (int x=-width;x<=width;x++) {
            int margin=Math.min(z-back,front-z);
            int radius=width-Math.max(0,(outpost?2:4)-margin);
            if (!outpost && z>5 && z<10) radius-=2;
            if (Math.abs(x)>radius) continue;
            boolean edge=Math.abs(x)==radius || margin==0;
            int height=outpost?7:z<=8?10:7;
            for (int h=0;h<=height;h++) plan.block(x,h,z,AIR);
            plan.block(x,-1,z,edge || Math.abs(x)==2 ? tribe.roof
                    : Math.abs(x)<2 ? POLISHED_BLACKSTONE : POLISHED_BLACKSTONE_BRICKS);
            plan.block(x,-2,z,BLACKSTONE);
            if ((x+width)%6==0 && (z-back)%6==0 || edge && (z-back)%4==0)
                for (int h=-6;h<-2;h++) plan.block(x,h,z,h==-4?tribe.post:BASALT);
            if (edge && (Math.abs(x)>1 || z!=front)) {
                plan.block(x,0,z,POLISHED_BLACKSTONE_BRICK_WALL);
                if (Math.abs(x)==radius && (z-back)%6==0) {
                    plan.block(x,0,z,tribe.post);
                    plan.block(x,1,z,CHISELED_POLISHED_BLACKSTONE);
                    plan.block(x,2,z,SHROOMLIGHT);
                }
            }
        }
        entrance(plan,front);
        if (outpost) {
            canopy(plan,-3,-2,2,3,4);
            canopy(plan,4,-3,2,2,3);
            for (int i=-3;i<=-1;i++) {
                plan.block(-4,0,i,CRIMSON_SLAB);
                plan.block(-5,1,i,tribe.roof);
            }
            plan.block(4,0,-4,CRAFTING_TABLE);
            plan.block(3,0,-4,tribe.post);
            plan.storage(5,-4);
            plan.station(-3,-2,Role.CARAVAN);
            plan.station(3,0,Role.ESCORT);
            plan.station(0,4,Role.PATROL);
            return;
        }
        canopy(plan,0,0,7,6,7);
        for (int x=-2;x<=2;x++) for (int h=0;h<=(3-Math.abs(x));h++)
            plan.block(x,h,-5,x==0?GILDED_BLACKSTONE:tribe.post);
        for (int side:new int[]{-1,1}) {
            // Private guards' gallery, then two open shops on the public market road.
            for (int z=-4;z<=4;z++) {
                plan.block(side*7,0,z,POLISHED_BLACKSTONE_BRICKS);
                if (z%4==0) for (int y=1;y<=6;y++)
                    plan.block(side*7,y,z,y==4?SHROOMLIGHT:tribe.post);
                else {
                    plan.block(side*7,1,z,tribe.roof);
                    plan.block(side*7,5,z,tribe.roof);
                }
            }
            for (int y=0;y<=8;y++) plan.block(side*3,y,-5,y%4==3?GILDED_BLACKSTONE:tribe.post);
            plan.block(side*3,9,-5,SHROOMLIGHT);
            canopy(plan,side*7,13,3,3,4);
            canopy(plan,side*7,25,3,4,4);
            // Face the lane with a continuous counter. Enter each booth around its south end.
            for (int z=22;z<27;z++) plan.block(side*5,0,z,tribe.roof);
            for (int i=-2;i<=2;i++) {
                plan.block(side*9,0,13+i,CRIMSON_PLANKS);
                plan.block(side*9,1,13+i,i==0?CRAFTING_TABLE:CRIMSON_SLAB);
                plan.block(side*10,1,25+i,tribe.roof);
                plan.block(side*10,2,25+i,i==0?SHROOMLIGHT:tribe.post);
            }
            plan.block(side*8,0,26,tribe.post);
            plan.block(side*8,1,26,switch (tribe) {
                case REDGOLD -> DAMAGED_ANVIL;
                case BLOODFANG -> RED_MUSHROOM_BLOCK;
                case ASH -> TARGET;
                case BLACKROCK -> SOUL_LANTERN;
                case FURNACE -> CAULDRON;
            });
            plan.storage(side*8,12);
            plan.block(side*8,0,24,switch (tribe) {
                case REDGOLD -> SMITHING_TABLE;
                case BLOODFANG -> SMOKER;
                case ASH -> FLETCHING_TABLE;
                case BLACKROCK -> STONECUTTER;
                case FURNACE -> BLAST_FURNACE;
            });
            plan.station(side*5,2,Role.ELITE);
            plan.station(side*7,14,Role.SOLDIER);
            plan.station(side*7,25,side<0?Role.TRADER:Role.ORDINARY);
            plan.station(side*3,29,Role.PATROL);
        }
    }

    private void entrance(Plan plan,int z) {
        int top=outpost?4:6;
        for (int side:new int[]{-1,1}) {
            for (int y=0;y<=top;y++) plan.block(2*side,y,z,y==top-1?SHROOMLIGHT:tribe.post);
            for (int y=0;y<top-2;y++) plan.block(3*side,y,z,y==0?BLACKSTONE:tribe.roof);
            plan.block(side,top-2,z,tribe.post);
            plan.block(side,top-1,z,tribe.roof);
        }
        plan.block(0,top-1,z,GILDED_BLACKSTONE);
        plan.block(0,top,z,tribe.post);
        plan.block(0,top+1,z,SHROOMLIGHT);
    }

    private void canopy(Plan plan,int cx,int cz,int w,int d,int height) {
        for (int x=-w;x<=w;x++) for (int z=-d;z<=d;z++) {
            boolean border=Math.abs(x)==w || Math.abs(z)==d;
            if (Math.abs(x)==w && Math.abs(z)==d) {
                for (int h=0;h<height;h++) plan.block(cx+x,h,cz+z,h==height-1?SHROOMLIGHT:tribe.post);
                plan.block(cx+x,height+1,cz+z,tribe.post);
            }
            int inset=Math.min(w-Math.abs(x),d-Math.abs(z));
            int rise=switch (tribe) {
                case REDGOLD -> Math.min(3,inset);
                case BLOODFANG -> Math.min(3,(w-Math.abs(x)+1)/2);
                case ASH -> Math.min(2,(d-Math.abs(z)+1)/2);
                case BLACKROCK -> Math.min(3,(inset+1)/2+(x==0?1:0));
                case FURNACE -> Math.min(2,inset);
            };
            int top=height+rise;
            plan.block(cx+x,top,cz+z,border || x==0 || z==0 ?tribe.post:tribe.roof);
            if (rise>0) plan.block(cx+x,top-1,cz+z,tribe.roof);
            if (Math.abs(x)==w && Math.abs(z)==d-1) plan.block(cx+x,height-1,cz+z,tribe.post);
            if (Math.abs(x)==w-1 && Math.abs(z)==d) plan.block(cx+x,height-1,cz+z,tribe.post);
        }
        if (tribe==Tribe.FURNACE) for (int s:new int[]{-1,1}) for (int k=0;k<=3;k++)
            plan.block(cx+s*(w-1),height+k,cz-d+1,k==3?MAGMA_BLOCK:POLISHED_BASALT);
        plan.block(cx,height+1,cz+d,GILDED_BLACKSTONE);
        plan.block(cx,height+2,cz+d,tribe.post);
    }
}
