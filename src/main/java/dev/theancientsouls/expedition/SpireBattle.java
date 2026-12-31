package dev.theancientsouls.expedition;

import dev.theancientsouls.adventure.Challenge;
import dev.theancientsouls.bosses.BossRecovery;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Stray;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The chunk owns the gate sequence. Neither cloned entities nor copied barrels own a claim. */
@EventBusSubscriber(modid=MOD_ID)
public final class SpireBattle {
    private static final String HOME=MOD_ID+":spire_home", LORD=MOD_ID+":spire_lord", KIND="cinder_warden";
    private static final String LIVE="Defender", MISSING="MissingSince";
    private static final int RETREAT=100;
    static final int COOLDOWN=24000;
    private static final String REPLAY="Rekindled", READY="RekindleAt";
    private SpireBattle() {}
    private static final String FLOOR=MOD_ID+":spire_floor";

    // Keep the immutable legacy prefix and its deployed guardian under the original keys.
    static String liveKey(CompoundTag data,int floor) {
        return floor==data.getInt("Gates") ? LIVE : LIVE+floor;
    }

    private static int floor(LivingEntity mob,CompoundTag data) {
        var tag=mob.getPersistentData();
        return tag.contains(FLOOR)?tag.getInt(FLOOR):data.getInt("Gates");
    }

    static Component text(String id,Object... args) {
        return Component.translatable("spire."+MOD_ID+"."+id,args);
    }

    static boolean inside(ServerPlayer player,BlockPos base,int gate) {
        var delta=player.position().subtract(Vec3.atBottomCenterOf(base.above(1+gate*5)));
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isCreative()
                && Math.abs(delta.x)<5.5 && Math.abs(delta.z)<5.5 && delta.y>=-.65 && delta.y<3.5;
    }

    public static Challenge local(ServerPlayer player) {
        var level=player.serverLevel();
        if (level.dimension()!=Level.OVERWORLD) return Challenge.NONE;
        var at=player.chunkPosition();
        var chunk=level.getChunkSource().getChunkNow(at.x,at.z);
        var data=chunk==null?null:TrialSpire.record(chunk);
        if (data==null || !data.contains("Y") || data.getInt("Stage")<1 || data.getInt("Stage")>3)
            return Challenge.NONE;
        int gates=data.getInt("Gates");
        int count=TrialSpire.floors(data);
        if (gates<0 || gates>count) return Challenge.NONE;
        var base=TrialSpire.center(chunk);
        for (int floor=0;floor<count;floor++) {
            if (!inside(player,base,floor)) continue;
            var live=liveKey(data,floor);
            int defenders=data.hasUUID(live)
                    && level.getEntity(data.getUUID(live)) instanceof Stray mob
                    && mob.isAlive() && home(mob)==chunk ? 1 : 0;
            int mask=TrialSpire.mask(data);
            if (data.contains(REPLAY)) mask&=~(1<<(count-1));
            return new Challenge(1,floor+1,count==4?-1:-2,mask,defenders,false);
        }
        return Challenge.NONE;
    }

    static LevelChunk home(LivingEntity entity) {
        if (!(entity instanceof Stray mob) || !(mob.level() instanceof ServerLevel level)
                || level.dimension()!=Level.OVERWORLD || !mob.getPersistentData().contains(HOME)) return null;
        var base=BlockPos.of(mob.getPersistentData().getLong(HOME));
        var chunk=level.getChunkSource().getChunkNow(base.getX()>>4,base.getZ()>>4);
        if (chunk==null || level.getEntity(mob.getUUID())!=mob || !base.equals(TrialSpire.center(chunk))) return null;
        var data=TrialSpire.record(chunk);
        int gate=floor(mob,data);
        if (gate<0 || gate>=TrialSpire.floors(data)
                || TrialSpire.cleared(chunk,gate) && !replay(data,gate)) return null;
        String live=liveKey(data,gate);
        return data.hasUUID(live) && mob.getUUID().equals(data.getUUID(live)) ? chunk : null;
    }

    static boolean isLord(LivingEntity entity) {
        if (!(entity instanceof Stray) || !KIND.equals(entity.getPersistentData().getString(LORD))) return false;
        var chunk=home(entity);
        return chunk!=null && floor(entity,TrialSpire.record(chunk))==TrialSpire.floors(chunk)-1;
    }

    private static boolean replay(CompoundTag data,int gate) {
        return gate==TrialSpire.floors(data)-1 && data.contains(REPLAY);
    }

    static int combatStage(CompoundTag data,int gate) {
        return replay(data,gate)?Math.clamp(data.getInt(REPLAY)+1,2,6):data.getInt("Stage");
    }

    @SubscribeEvent
    public static void altar(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand()!=InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)
                || !event.getItemStack().isEmpty() || player.level().dimension()!=Level.OVERWORLD
                || !player.canInteractWithBlock(event.getPos(),0)) return;
        var level=player.serverLevel();
        var pos=event.getPos();
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        var data=chunk==null?null:TrialSpire.record(chunk);
        if (data==null) return;
        int roof=TrialSpire.floors(data)-1;
        var base=TrialSpire.center(chunk);
        if (!base.above(roof*5).equals(pos) || !level.getBlockState(pos).is(SpireMasonry.ALTAR)
                || !TrialSpire.cleared(chunk,roof) || !inside(player,base,roof) || data.contains(REPLAY)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        long left=data.getLong(READY)-level.getGameTime();
        if (left>0) player.displayClientMessage(text("cooldown",(left+19)/20),true);
        else if (!player.isShiftKeyDown()) player.displayClientMessage(text("rematch"),true);
        else player.displayClientMessage(text(rekindle(player,chunk)?"rekindled":"blocked"),true);
    }

    // This never clears a first-win bit. The copper already exists under the old four-floor boss.
    static boolean rekindle(ServerPlayer player,LevelChunk chunk) {
        var level=player.serverLevel();
        var data=TrialSpire.record(chunk);
        if (data==null || chunk.getLevel()!=level || level.dimension()!=Level.OVERWORLD
                || level.getDifficulty()==Difficulty.PEACEFUL || data.contains(REPLAY)
                || level.getGameTime()<data.getLong(READY)) return false;
        int roof=TrialSpire.floors(data)-1;
        var base=TrialSpire.center(chunk);
        if (!inside(player,base,roof) || !TrialSpire.cleared(chunk,roof)
                || !level.getBlockState(base.above(roof*5)).is(SpireMasonry.ALTAR)
                || data.hasUUID(liveKey(data,roof))) return false;
        data.putInt(REPLAY,Math.clamp(Math.max(data.getInt("Stage"),WorldPressure.stage(level)),1,5));
        enter(player,chunk);
        if (data.hasUUID(liveKey(data,roof))) return true;
        data.remove(REPLAY);
        return false;
    }

    @SubscribeEvent
    public static void enter(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount%10!=0
                || player.level().dimension()!=Level.OVERWORLD) return;
        var pos=player.chunkPosition();
        var chunk=player.serverLevel().getChunkSource().getChunkNow(pos.x,pos.z);
        if (chunk!=null && TrialSpire.record(chunk)!=null) enter(player,chunk);
    }

    static void enter(ServerPlayer player,LevelChunk chunk) {
        var level=player.serverLevel();
        var data=TrialSpire.record(chunk);
        if (level.getDifficulty()==Difficulty.PEACEFUL || data==null || chunk.getLevel()!=level) return;
        var base=TrialSpire.center(chunk);
        int gate=0,count=TrialSpire.floors(data);
        while (gate<count && !inside(player,base,gate)) gate++;
        if (gate==count || data.getInt("Stage")<1 || data.getInt("Stage")>3) return;
        if (TrialSpire.cleared(chunk,gate) && !replay(data,gate)) {
            if (gate==count-1 && player.tickCount%100==0 && level.getGameTime()>=data.getLong(READY))
                player.displayClientMessage(text("rematch"),true);
            return;
        }
        String live=liveKey(data,gate);
        String missing=gate==data.getInt("Gates")?MISSING:MISSING+gate;
        if (data.hasUUID(live)) {
            if (level.getEntity(data.getUUID(live))!=null) {
                data.remove(missing);
                return;
            }
            // Entity sections load separately. Do not create a second defender during that interval.
            if (!data.contains(missing)) data.putLong(missing,level.getGameTime());
            if (level.getGameTime()-data.getLong(missing)<RETREAT) return;
        }
        var mob=EntityType.STRAY.create(level);
        if (mob==null) return;
        int stage=combatStage(data,gate);
        boolean lord=gate==count-1;
        var origin=base.above(gate*5+1);
        boolean placed=false;
        for (var point : List.of(origin,origin.north(2),origin.south(2),origin.east(2),origin.west(2))) {
            mob.moveTo(Vec3.atBottomCenterOf(point));
            if (level.noCollision(mob) && !level.containsAnyLiquid(mob.getBoundingBox())
                    && level.getBlockState(point.below()).isSolid() && mob.distanceToSqr(player)>2) {
                placed=true;
                break;
            }
        }
        if (!placed) return;
        mob.getPersistentData().putLong(HOME,base.asLong());
        mob.getPersistentData().putInt(FLOOR,gate);
        mob.getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        if (lord) mob.getPersistentData().putString(LORD,KIND);
        mob.setCustomName((lord ? text(KIND) : text("guard",gate+1)).copy()
                .withStyle(lord ? ChatFormatting.GOLD : ChatFormatting.AQUA));
        mob.setCustomNameVisible(true);
        mob.setPersistenceRequired();
        mob.setCanPickUpLoot(false);
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(lord ? 56+16*stage : 16+stage*4+gate*3);
        mob.setHealth(mob.getMaxHealth());
        mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(lord ? .7 : .25);
        mob.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(lord ? .26 : .23);
        var helmet=Fittings.assemble(List.of(Fittings.core(lord ? "golden_helmet" : "chainmail_helmet"),
                new ItemStack(Items.STICK),new ItemStack(Items.STRING)));
        helmet.set(DataComponents.UNBREAKABLE,new Unbreakable(false));
        var art=SpireDrill.of(gate,data.getInt("Workshop"));
        var weapon=lord ? Equipment.create("axe","ember_steel") : art.weapon(gate);
        // GearPolicy salvages issued gear even when Looting changes nominal drop chances.
        for (var stack : List.of(helmet,weapon)) CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->{
            tag.putBoolean(MOD_ID+":spawned",true);
            tag.putFloat(MOD_ID+":part_chance",lord ? .35F : .10F);
        });
        mob.setItemSlot(EquipmentSlot.HEAD,helmet);
        mob.setItemSlot(EquipmentSlot.MAINHAND,weapon);
        mob.setDropChance(EquipmentSlot.HEAD,0);
        mob.setDropChance(EquipmentSlot.MAINHAND,0);
        mob.setTarget(player);
        data.putUUID(live,mob.getUUID());
        data.remove(missing);
        chunk.setUnsaved(true);
        if (!level.addFreshEntity(mob)) data.remove(live);
    }

    @SubscribeEvent
    public static void portal(EntityTravelToDimensionEvent event) {
        if (event.getEntity() instanceof Stray mob && mob.getPersistentData().contains(HOME)) event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void restrict(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof Stray guard && guard.getPersistentData().contains(HOME)) {
            var chunk=home(guard);
            if (chunk==null || !(event.getSource().getEntity() instanceof ServerPlayer player)
                    || !inside(player,TrialSpire.center(chunk),floor(guard,TrialSpire.record(chunk)))) event.setCanceled(true);
        } else if (event.getSource().getEntity() instanceof Stray guard && guard.getPersistentData().contains(HOME)) {
            var chunk=home(guard);
            if (chunk==null || !(event.getEntity() instanceof ServerPlayer player)
                    || !inside(player,TrialSpire.center(chunk),floor(guard,TrialSpire.record(chunk)))) event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void fight(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Stray mob) || !(mob.level() instanceof ServerLevel level)
                || !mob.getPersistentData().contains(HOME) || !mob.isAlive()) return;
        var chunk=home(mob);
        if (chunk==null) { mob.discard(); return; }
        var data=TrialSpire.record(chunk);
        var base=TrialSpire.center(chunk);
        int gate=floor(mob,data);
        var center=Vec3.atBottomCenterOf(base.above(1+gate*5));
        var delta=mob.position().subtract(center);
        boolean escaped=Math.abs(delta.x)>6 || Math.abs(delta.z)>6 || delta.y< -1.25 || delta.y>4;
        var p=mob.getPersistentData();
        ServerPlayer nearest=null;
        for (var player : level.players()) if (inside(player,base,gate)
                && (nearest==null || mob.distanceToSqr(player)<mob.distanceToSqr(nearest))) nearest=player;
        if (escaped || nearest==null) {
            mob.setTarget(null);
            mob.getNavigation().stop();
            mob.setNoAi(true);
            int idle=p.getInt("Idle")+1;
            p.putInt("Idle",idle);
            boolean boss=gate==TrialSpire.floors(data)-1;
            if (escaped || (boss?BossRecovery.rest(mob):idle>=RETREAT)) {
                data.remove(liveKey(data,gate));
                if (boss) data.remove(REPLAY);
                chunk.setUnsaved(true);
                mob.discard();
            }
            return;
        }
        if (p.getInt("Idle")>0) {
            if (gate==TrialSpire.floors(data)-1) BossRecovery.interrupt(mob);
            p.remove("Idle");
            p.remove("Wheel");
            p.remove("Drill");
            mob.setNoAi(false);
        }
        if (mob.getTarget()!=nearest) mob.setTarget(nearest);
        if (gate==TrialSpire.floors(data)-1) CinderWheel.tick(level,mob,base,center,combatStage(data,gate));
        else if (TrialSpire.floors(data)==TrialSpire.FLOORS)
            SpireDrill.of(gate,data.getInt("Workshop")).tick(level,mob,nearest,base,center,gate,data.getInt("Stage"));
    }

    @SubscribeEvent(priority=EventPriority.LOWEST,receiveCanceled=true)
    public static void reward(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Stray mob) || !mob.isDeadOrDying() || !(mob.level() instanceof ServerLevel level)) return;
        var chunk=home(mob);
        if (chunk==null) return;
        var data=TrialSpire.record(chunk);
        var base=TrialSpire.center(chunk);
        int gate=floor(mob,data),stage=data.getInt("Stage");
        if (!(event.getSource().getEntity() instanceof ServerPlayer player) || !inside(player,base,gate)) return;
        boolean roof=gate==TrialSpire.floors(data)-1;
        int rematch=roof?data.getInt(REPLAY):0;
        if (roof) {
            data.putLong(READY,level.getGameTime()+COOLDOWN);
            data.remove(REPLAY);
        }
        data.remove(liveKey(data,gate));
        data.remove(gate==data.getInt("Gates")?MISSING:MISSING+gate);
        data.putInt("Cleared",TrialSpire.mask(data)|(1<<gate));
        chunk.setUnsaved(true);
        if (gate==1) SpireMasonry.unlock(level,base);
        // NeoForge still fires LivingDropsEvent with doMobLoot disabled. Gate progression is independent.
        boolean loot=!event.isCanceled() && level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT);
        boolean stored=false;
        if (loot && roof) {
            drop(event,level,mob,new ItemStack(ExpeditionItems.SPIRE_SEAL.get()));
            if (rematch>0) drop(event,level,mob,gem(rematch));
            else {
                drop(event,level,mob,new ItemStack(Items.DIAMOND,stage));
                drop(event,level,mob,new ItemStack(Materials.FROST_IRON_INGOT.get(),stage));
            }
        } else if (loot) {
            var prize=spoils(gate,stage);
            if (level.getBlockEntity(SpireMasonry.cache(base,gate)) instanceof BarrelBlockEntity barrel
                    && barrel.getPersistentData().contains(SpireMasonry.CACHE)
                    && barrel.getPersistentData().getLong(SpireMasonry.CACHE)==base.asLong()
                    && barrel.getLootTable()==null && barrel.isEmpty()) {
                barrel.getPersistentData().remove(SpireMasonry.CACHE);
                for (int i=0;i<prize.size();i++) barrel.setItem(i,prize.get(i));
                barrel.setChanged();
                stored=true;
            } else for (var stack:prize) drop(event,level,mob,stack);
        }
        for (var observer : level.players()) if (inside(observer,base,gate))
            observer.displayClientMessage(roof ? text("won") : text(stored?"cache":"next",gate+1),true);
    }

    private static ItemStack gem(int stage) {
        return (stage==1?ExpeditionOres.RIME_GEM:stage==2?ExpeditionOres.PYRE_GEM:ExpeditionOres.CHIME_GEM).toStack();
    }

    static List<ItemStack> spoils(int gate,int stage) {
        return switch (gate) {
            case 0 -> List.of(new ItemStack(Items.COOKED_BEEF,3+stage),new ItemStack(Items.TORCH,8+4*stage));
            case 1 -> List.of(new ItemStack(Items.IRON_INGOT,stage+2),new ItemStack(Items.ARROW,8+4*stage));
            case 2 -> List.of(new ItemStack(Items.GOLD_INGOT,stage+2),new ItemStack(Items.LEATHER,2+stage));
            case 3 -> List.of(new ItemStack(Items.EMERALD,2+stage),new ItemStack(Items.ENDER_PEARL,1+stage));
            case 4 -> List.of(new ItemStack(Items.EXPERIENCE_BOTTLE,3+stage),new ItemStack(Items.LAPIS_LAZULI,6+2*stage),
                    new ItemStack(Items.BOOK,2));
            case 5 -> List.of(new ItemStack(Items.GOLDEN_APPLE),gem(stage));
            case 6 -> List.of(new ItemStack(Items.DIAMOND,1+stage/3),new ItemStack(Materials.STEEL_INGOT.get(),1+stage));
            default -> throw new IllegalArgumentException("No store on floor "+gate);
        };
    }

    private static void drop(LivingDropsEvent event,ServerLevel level,Mob mob,ItemStack stack) {
        var pos=mob.position();
        var drop=new ItemEntity(level,pos.x,pos.y+.25,pos.z,stack);
        drop.setDefaultPickUpDelay();
        event.getDrops().add(drop);
    }
}
