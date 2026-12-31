package dev.theancientsouls.golden.tribe;

import dev.theancientsouls.golden.trade.PiglinTrade;
import dev.theancientsouls.golden.trade.PiglinTrade.Role;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class Garrison {
    private static final String POST=MOD_ID+":tribal_post";
    private Garrison() {}

    public static void post(Piglin pig,BlockPos post) {
        pig.getPersistentData().putLong(POST,post.asLong());
    }

    static void place(WorldGenLevel level,BlockPos pos,Tribe tribe,Role role) {
        var pig=EntityType.PIGLIN.create(level.getLevel());
        if (pig==null) return;
        pig.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
        EventHooks.finalizeMobSpawn(pig,level,level.getCurrentDifficultyAt(pos),MobSpawnType.STRUCTURE,null);
        if (pig.isSpawnCancelled()) return;
        station(pig,pos,tribe,role);
        level.addFreshEntityWithPassengers(pig);
    }

    static void station(Piglin pig,BlockPos post,Tribe tribe,Role role) {
        pig.setBaby(false);
        pig.setCanPickUpLoot(false);
        pig.setPersistenceRequired();
        PiglinTrade.assign(pig,role,tribe.ordinal());
        post(pig,post);
        for (var slot:EquipmentSlot.values()) {
            if (slot==EquipmentSlot.BODY) continue;
            pig.setItemSlot(slot,switch (slot) {
                case MAINHAND -> role.merchant() ? new ItemStack(tribe.roof) : tribe.weapon(false);
                case OFFHAND -> role==Role.ELITE ? new ItemStack(tribe.post) : ItemStack.EMPTY;
                case CHEST -> Tribe.kit(tribe.armor+"_chestplate");
                case HEAD -> role==Role.ELITE ? Tribe.kit("golden_helmet") : ItemStack.EMPTY;
                default -> ItemStack.EMPTY;
            });
            pig.setDropChance(slot,0);
        }
    }

    @SubscribeEvent public static void march(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Piglin pig) || (pig.getId()+pig.tickCount)%60!=0
                || !(pig.level() instanceof ServerLevel level) || level.dimension()!=Level.NETHER
                || pig.isNoAi() || !pig.isAlive() || !pig.getPersistentData().contains(POST)
                || pig.getTarget()!=null || pig.isAggressive()) return;
        var role=PiglinTrade.role(pig);
        if (role.merchant() && ((dev.theancientsouls.golden.trade.PiglinMerchant)pig).getTradingPlayer()!=null) return;
        var post=BlockPos.of(pig.getPersistentData().getLong(POST));
        // Synchronized patrol laps keep caravans moving even in a foreign biome. No chunk tickets.
        int reach=switch (role) {
            case CARAVAN, ESCORT -> 8;
            case PATROL -> 16;
            default -> 0;
        };
        var target=post;
        if (reach>0 && post.closerToCenterThan(pig.position(),reach+6)) {
            long phase=(level.getGameTime()/220)%4;
            int dx=phase==1?reach:phase==3?-reach:0;
            var next=post.offset(dx,0,0);
            if (level.getChunkSource().getChunkNow(next.getX()>>4,next.getZ()>>4)!=null) {
                for (int h:new int[]{0,1,-1,2,-2}) {
                    var p=next.above(h);
                    if (level.getBlockState(p.below()).isSolid() && level.isEmptyBlock(p)
                            && level.isEmptyBlock(p.above())) { target=p; break; }
                }
            }
        }
        if (!target.closerToCenterThan(pig.position(),2.5)
                && level.getChunkSource().getChunkNow(target.getX()>>4,target.getZ()>>4)!=null)
            pig.getBrain().setMemory(MemoryModuleType.WALK_TARGET,new WalkTarget(target,.7f,1));
    }
}
