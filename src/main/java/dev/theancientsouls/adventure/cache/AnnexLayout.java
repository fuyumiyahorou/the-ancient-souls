package dev.theancientsouls.adventure.cache;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.illager.army.IllagerArmy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.event.EventHooks;
import static net.minecraft.world.level.block.Blocks.*;

final class AnnexLayout {
    private final WorldGenLevel level;
    private final AnnexPiece site;
    private final AnnexKind kind;
    private final Block fluid;
    private final int mirror;

    AnnexLayout(WorldGenLevel level, AnnexPiece site) {
        this.level=level;
        this.site=site;
        kind=site.kind;
        fluid=site.wet ? WATER : AIR;
        mirror=(site.seed&1)==0 ? 1 : -1;
    }

    private BlockPos at(int x,int y,int z) {
        return (site.seed&2)==0 ? site.at.offset(x*mirror,y,z) : site.at.offset(z,y,x*mirror);
    }

    private void put(int x,int y,int z,Block block) {
        var pos=at(x,y,z);
        if(!site.getBoundingBox().isInside(pos))throw new IllegalStateException("Annex outside "+kind+" at "+pos);
        var old=level.getBlockState(pos);
        if(old.is(block))return;
        var state=block.defaultBlockState();
        if(block==BUBBLE_COLUMN)state=state.setValue(net.minecraft.world.level.block.BubbleColumnBlock.DRAG_DOWN,false);
        if(site.wet && state.hasProperty(BlockStateProperties.WATERLOGGED))state=state.setValue(BlockStateProperties.WATERLOGGED,true);
        if(state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            // Workstations face the aisle after both the mirror and the transposition.
            var facing=x*mirror>0?Direction.WEST:Direction.EAST;
            if((site.seed&2)!=0)facing=x*mirror>0?Direction.NORTH:Direction.SOUTH;
            state=state.setValue(BlockStateProperties.HORIZONTAL_FACING,facing);
        }
        level.setBlock(pos,state,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
    }

    private void pier(int x,int z,int h,Block block) {
        for(int y=0;y<=h;y++)put(x,y,z,block);
    }

    void build() {
        // Keep the surveyed ground under the slab where possible. Terrace just
        // the approaches, rounding the corners and tapering wrecks to the prow.
        for(int x=-6;x<=6;x++)for(int z=-6;z<=6;z++) {
            int a=Math.abs(x), b=Math.abs(z), edge=Math.max(a,b);
            if(edge==6 && Math.min(a,b)>1 || edge==5 && a+b>8)continue;
            if(kind.wreck() && b>=3 && a>6-b && b<6)continue;
            int floor=kind.dig() && edge<=4?Math.max(-3,edge-5):-1;
            for(int y=-3;y<floor;y++) {
                var old=level.getBlockState(at(x,y,z));
                if(old.isAir() || !old.getFluidState().isEmpty() || old.canBeReplaced())
                    put(x,y,z,kind.wreck() || kind==AnnexKind.COVEN?kind.post:kind.floor);
            }
            put(x,floor,z,kind.dig() && edge==4?kind.post:kind.floor);
            for(int y=floor+1;y<=1;y++)put(x,y,z,fluid);
        }
        switch(kind) {
            case GUILD,LODGE,COVEN,MINT -> hall();
            case YARD -> range();
            case ICE -> igloo();
            case MINE,DRILL,DIG -> pit();
            case QUAY,HULK -> ship();
            case RIFT,DROWNED_RIFT,ASH -> breach();
            case DIVE,TIDE -> pool();
            case BONES -> ribs();
            case SUN,VINE -> temple();
        }
        int y=kind.dig()?-1:0;
        stock(-3,y,-2,true);
        stock(3,y,2,false);
        guard(-2,kind.dig()?-2:0,0);
        if(site.stage>=3 && kind!=AnnexKind.GUILD && kind!=AnnexKind.ICE)
            guard(2,kind.dig()?-2:0,0);
    }

    // Two separate covered bays flank a public crossing. Low counters divide
    // the workshops from the recessed stock rooms without blocking the barrels.
    private void hall() {
        var roof=switch(kind) {
            case MINT -> POLISHED_BLACKSTONE_BRICK_SLAB;
            case LODGE -> DARK_OAK_SLAB;
            case COVEN -> MANGROVE_SLAB;
            default -> OAK_SLAB;
        };
        for(int s:new int[]{-1,1}) {
            for(int z=-4;z<=4;z++) {
                int b=Math.abs(z);
                if(b>=2) {
                    pier(4*s,z,2,b==4?kind.post:kind.floor);
                    if(b==3)put(4*s,1,z,kind==AnnexKind.MINT?IRON_BARS:GLASS);
                    put(3*s,0,4*Integer.signum(z),kind.floor);
                }
                for(int d=1;d<=5;d++) {
                    int h=5-Math.abs(d-3);
                    if(kind==AnnexKind.MINT)h=d==1 || d==5?3:4;
                    if(kind==AnnexKind.COVEN)h=d<=2?4:3;
                    put(s*d,h,z,d==3 || h==4 && b==4?kind.post:roof);
                    if(b==4 && d>1 && d<5)for(int y=2;y<h;y++)put(s*d,y,z,kind.floor);
                }
            }
            for(int z:new int[]{-3,3}) {
                pier(s*2,z,3,kind.post);
                put(s*4,3,z,kind.post);
            }
            put(s*3,0,-s,kind.floor);
            put(s*3,1,-s,kind.nether()?SOUL_LANTERN:LANTERN);
        }
        if(kind!=AnnexKind.COVEN)for(int z=-1;z<=1;z++)put(0,3,z,roof);
        switch(kind) {
            case GUILD -> {
                pier(-4,2,5,BRICKS);
                put(-3,0,2,BLAST_FURNACE);
                put(-3,0,3,SMITHING_TABLE);
                put(3,0,-2,GRINDSTONE);
                put(3,0,-3,CRAFTING_TABLE);
            }
            case COVEN -> {
                put(-3,0,2,CAULDRON);
                put(-3,0,3,BREWING_STAND);
                put(3,0,-2,MANGROVE_PLANKS);
                put(3,1,-2,POTTED_BROWN_MUSHROOM);
                put(3,0,-3,RED_MUSHROOM_BLOCK);
                pier(4,-3,4,MANGROVE_LOG);
                put(4,5,-3,RED_MUSHROOM_BLOCK);
            }
            case LODGE -> {
                for(int h=0;h<=2;h++) {
                    put(-3,h,3,BOOKSHELF);
                    put(3,h,-3,BOOKSHELF);
                }
                put(-3,0,2,CARTOGRAPHY_TABLE);
                put(3,0,-2,LECTERN);
                for(int z=-3;z<=3;z++)put(0,-1,z,RED_WOOL);
            }
            case MINT -> {
                for(int s:new int[]{-1,1}) {
                    put(3*s,0,-2*s,s>0?SMITHING_TABLE:GILDED_BLACKSTONE);
                    pier(3*s,-3*s,2,IRON_BARS);
                    put(3*s,5,-3*s,CHISELED_POLISHED_BLACKSTONE);
                }
            }
            default -> throw new IllegalStateException();
        }
    }

    private void range() {
        // Open sight lines from the two firing stalls to staggered practice targets.
        for(int s:new int[]{-1,1}) {
            for(int d=2;d<=4;d++) {
                pier(d*s,-4,d==3?1:2,kind.post);
                put(d*s,3,3,DARK_OAK_SLAB);
                put(d*s,3,4,DARK_OAK_SLAB);
            }
            put(3*s,2,-4,TARGET);
            pier(2*s,4,2,kind.post);
            pier(4*s,4,2,kind.post);
            put(3*s,0,4,s<0?FLETCHING_TABLE:HAY_BLOCK);
            for(int z=-2;z<=2;z++)put(4*s,0,z,DARK_OAK_FENCE);
        }
    }

    private void igloo() {
        // Stepped hollow shell, two low windbreaks and a blue oculus.
        for(int y=0;y<=4;y++) {
            int r=y<2?4:5-y;
            for(int x=-r;x<=r;x++)for(int z=-r;z<=r;z++) {
                int a=Math.abs(x),b=Math.abs(z);
                if(Math.max(a,b)!=r || y<2 && Math.min(a,b)<=1)continue;
                if(a==r && b==r && y<3)continue;
                put(x,y,z,y==1 && a==3?PACKED_ICE:SNOW_BLOCK);
            }
        }
        put(0,4,0,BLUE_ICE);
        for(int s:new int[]{-1,1}) {
            pier(2*s,5,1,PACKED_ICE);
            put(3*s,0,-2*s,s<0?CRAFTING_TABLE:BLUE_ICE);
        }
    }

    private void pit() {
        var beam=kind==AnnexKind.DRILL?CUT_COPPER:kind==AnnexKind.DIG?MUD_BRICKS:OAK_LOG;
        for(int s:new int[]{-1,1}) {
            for(int z:new int[]{-3,3})pier(4*s,z,3,kind.post);
            for(int d=-3;d<=3;d++)put(d,3,3*s,beam);
            put(3*s,-1,-2*s,kind.prop);
        }
        if(kind==AnnexKind.MINE) {
            for(int z=-3;z<=3;z++)put(-4,3,z,beam);
            for(int z=-1;z<=1;z++)put(-3,-2,z,IRON_ORE);
            for(int x=-3;x<=1;x++)put(x,3,-1,beam);
            for(int y=0;y<=2;y++)put(1,y,-1,CHAIN);
            put(1,-1,-1,COBBLESTONE);
        } else if(kind==AnnexKind.DRILL) {
            for(int s:new int[]{-1,1}) {
                put(0,-3,s*2,SLIME_BLOCK);
                for(int z=-2;z<=2;z++)put(s*4,3,z,CUT_COPPER_SLAB);
                put(s*4,4,-3*s,LIGHTNING_ROD);
                put(s*4,4,3*s,COPPER_BULB);
            }
        } else {
            for(int x=-2;x<=2;x++)for(int z=-2;z<=2;z++)
                if(Math.abs(x)==Math.abs(z))put(x,-3,z,x==0?CYAN_GLAZED_TERRACOTTA:RED_TERRACOTTA);
            for(int x=2;x<=4;x++)for(int z=-2;z<=2;z++)
                put(x,3,z,(z&1)==0?YELLOW_WOOL:WHITE_WOOL);
            put(4,0,1,BRICKS);
            put(4,1,1,DECORATED_POT);
        }
    }

    private void ship() {
        for(int s:new int[]{-1,1}) {
            for(int z=-4;z<=4;z++) {
                int x=Math.min(4,6-Math.abs(z))*s;
                if(Math.abs(z)>1)put(x,0,z,kind.post);
                if(Math.abs(z)==3)put(x,1,z,kind.post);
            }
            put(s,0,5,kind.post);
            put(s,0,-5,kind.post);
            put(2*s,0,4,site.wet?PRISMARINE_SLAB:SPRUCE_SLAB);
        }
        pier(-1,-2,5,kind.post);
        for(int x=-3;x<=2;x++)put(x,4,-2,kind.post);
        if(kind==AnnexKind.HULK) {
            for(int x=-2;x<=1;x++)if(x!=-1)put(x,3,-2,WHITE_WOOL);
            put(1,2,-2,WHITE_WOOL);
            for(int z=1;z<=3;z++) {
                put(-2,2,z,DARK_OAK_SLAB);
                put(-1,2,z,DARK_OAK_SLAB);
            }
            pier(-2,3,1,kind.post);
            pier(-2,1,1,kind.post);
            put(3,0,-2,PRISMARINE);
        } else {
            for(int h=1;h<4;h++)put(2,h,-2,CHAIN);
            put(2,0,-2,HAY_BLOCK);
            put(3,0,-2,CARTOGRAPHY_TABLE);
            pier(-4,2,2,kind.post);
            put(-4,3,2,site.wet?SEA_LANTERN:LANTERN);
        }
        put(-3,0,2,CRAFTING_TABLE);
    }

    private void breach() {
        for(int x=-4;x<=4;x++) {
            put(x,-1,-3,kind.floor);
            if(x>=-2 && x<=2)put(x,-1,-3,kind.prop);
        }
        int high=kind==AnnexKind.ASH?3:-3;
        pier(high,-3,4,OBSIDIAN);
        pier(-high,-3,2,OBSIDIAN);
        put(-high,3,-3,CRYING_OBSIDIAN);
        int sign=Integer.signum(high);
        for(int x=0;x<=3;x++)put(sign*x,4,-3,x==0?CRYING_OBSIDIAN:OBSIDIAN);
        for(int i=1;i<=3;i++) {
            put(sign*i,-1,i,kind==AnnexKind.ASH?MAGMA_BLOCK:kind.post);
            put(-sign*4,0,i,kind.post);
        }
        if(kind==AnnexKind.DROWNED_RIFT) {
            put(-4,-1,3,SOUL_SAND);
            for(int y=0;y<=3;y++)put(-4,y,3,BUBBLE_COLUMN);
        } else {
            pier(sign*4,3,1,kind.post);
            put(sign*4,2,3,kind==AnnexKind.ASH?SHROOMLIGHT:LANTERN);
        }
    }

    private void pool() {
        // The open shaft lifts swimmers past the lit rim; both low bays open onto the shaft.
        for(int s:new int[]{-1,1}) {
            for(int z:new int[]{-3,3}) {
                pier(s*4,z,3,kind.post);
                put(s*4,4,z,SEA_LANTERN);
                for(int x=2;x<=3;x++)put(s*x,3,z,kind.floor);
            }
            for(int z=-2;z<=2;z++) {
                put(s*4,3,z,PRISMARINE_BRICK_SLAB);
                if(Math.abs(z)==2)put(s*4,0,z,kind.floor);
            }
        }
        if(kind==AnnexKind.TIDE) {
            for(int d=-2;d<=2;d++) {
                put(-2,4,d,DARK_PRISMARINE);
                put(2,4,d,DARK_PRISMARINE);
                put(d,4,-2,DARK_PRISMARINE);
                put(d,4,2,DARK_PRISMARINE);
            }
            for(int s:new int[]{-1,1})put(s*2,5,2*s,SEA_LANTERN);
        } else {
            pier(3,-1,2,PRISMARINE);
            put(3,3,-1,SEA_LANTERN);
            for(int x=1;x<4;x++)put(x,2,-1,PRISMARINE_SLAB);
        }
        put(-3,-1,2,SOUL_SAND);
        for(int y=0;y<5;y++)put(-3,y,2,BUBBLE_COLUMN);
    }

    private void ribs() {
        for(int z=-4;z<=4;z++) {
            put(1,-1,z,BONE_BLOCK);
            if((z&1)!=0)continue;
            for(int s:new int[]{-1,1}) {
                int h=4-Math.abs(z)/2;
                pier(4*s,z,h-2,BONE_BLOCK);
                put(3*s,h-1,z,BONE_BLOCK);
                if(s>0 || z!=-2)put(2*s,h,z,BONE_BLOCK);
            }
        }
        put(3,0,-2,CHISELED_NETHER_BRICKS);
        put(-3,0,2,SOUL_FIRE);
    }

    private void temple() {
        boolean sun=kind==AnnexKind.SUN;
        var cap=sun?CUT_SANDSTONE_SLAB:MOSSY_STONE_BRICK_SLAB;
        for(int s:new int[]{-1,1}) {
            for(int z:new int[]{-4,3}) {
                int h=z<0?4:2;
                pier(s*3,z,h,kind.post);
                put(s*3,h+1,z,cap);
                put(s*4,0,z,kind.floor);
                put(s*2,0,z,kind.floor);
            }
            for(int z=-3;z<=2;z++)if(Math.abs(z)>1)
                put(4*s,0,z,cap);
            for(int x=1;x<=3;x++)put(s*x,-1,-1,x==2?kind.prop:kind.post);
            put(s*3,0,-2*s,kind.prop);
        }
        for(int x=-2;x<=2;x++)put(x,4,-4,x==0?kind.prop:kind.floor);
        if(sun) {
            put(0,5,-4,CHISELED_SANDSTONE);
            for(int x=-2;x<=2;x++)put(x,-1,2,x==0?ORANGE_TERRACOTTA:CUT_SANDSTONE);
        } else {
            for(int x=-3;x<=-1;x++)put(x,3,3,MOSS_BLOCK);
            for(int z=-3;z<=2;z++)put(-3,4,z,cap);
            put(-3,3,2,MOSS_BLOCK);
            put(3,1,-2,MOSSY_COBBLESTONE);
        }
    }

    private void stock(int x,int y,int z,boolean local) {
        var pos=at(x,y,z);
        var barrel=CachePlacement.create(level,pos,Direction.UP);
        if (barrel==null) return;
        // Resolve contents now. No loot-table lookup or world-stage query when a player visits.
        var rng=RandomSource.create(site.seed^pos.asLong());
        int count=kind==AnnexKind.ICE || kind==AnnexKind.TIDE ? 1 : 2+rng.nextInt(3);
        barrel.setItem(0,local ? new ItemStack(kind.prize,count) :
                new ItemStack(site.wet ? Items.DRIED_KELP : kind.nether() ? Items.GOLD_NUGGET : Items.BREAD,2+rng.nextInt(4)));
        barrel.setItem(1,new ItemStack(local ? Items.IRON_NUGGET : Items.STRING,site.stage+rng.nextInt(4)));
        if (!local && site.stage>=3) barrel.setItem(2,new ItemStack(Items.AMETHYST_SHARD,1+rng.nextInt(3)));
        barrel.setChanged();
    }

    private void guard(int x,int y,int z) {
        var pos=at(x,y,z);
        if (kind==AnnexKind.YARD || kind==AnnexKind.LODGE) {
            var unit=IllagerArmy.create(level,pos,kind==AnnexKind.YARD ? IllagerArmy.Unit.BOWMAN : IllagerArmy.Unit.AXEMAN);
            if (unit!=null) level.addFreshEntityWithPassengers(unit);
            return;
        }
        var type=site.wet && kind==AnnexKind.QUAY ? net.minecraft.world.entity.EntityType.DROWNED : kind.resident;
        var mob=type.create(level.getLevel());
        if (mob==null) return;
        mob.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
        EventHooks.finalizeMobSpawn(mob,level,level.getCurrentDifficultyAt(pos),MobSpawnType.STRUCTURE,null);
        if (mob.isSpawnCancelled()) return;
        if (mob instanceof Slime slime) slime.setSize(2,true);
        // First entry from a protochunk counts as a disk load and skips GearPolicy.outfit.
        for (var slot:EquipmentSlot.values()) if (GearPolicy.disabled(mob.getItemBySlot(slot))) {
            mob.setItemSlot(slot,slot==EquipmentSlot.MAINHAND ? Equipment.create("axe","iron") : ItemStack.EMPTY);
            mob.setDropChance(slot,0);
        }
        mob.setPersistenceRequired();
        mob.setCanPickUpLoot(false);
        level.addFreshEntityWithPassengers(mob);
    }
}
