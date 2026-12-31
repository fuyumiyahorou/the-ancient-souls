package dev.theancientsouls.ecology.water;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.ecology.Siltjaw;
import java.util.Comparator;
import java.util.function.Supplier;
import dev.theancientsouls.ecology.SpawnRefuge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.VanillaGameEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.event.entity.living.LivingBreatheEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class WaterPredators {
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    public static final Supplier<EntityType<Predator>> PIRANHA=fish("river_piranha",false);
    public static final Supplier<EntityType<Predator>> SHARK=fish("reef_shark",true);
    private static final String AMBUSH=MOD_ID+":bank_ambush";
    private static final ResourceKey<Item> FLASK=ResourceKey.create(Registries.ITEM,ResourceLocation.fromNamespaceAndPath(MOD_ID,"flask"));
    private WaterPredators() {}

    private static Supplier<EntityType<Predator>> fish(String name,boolean shark) {
        return TYPES.register(name,id->EntityType.Builder.<Predator>of((type,level)->new Predator(type,level,shark),MobCategory.MONSTER)
                .sized(shark?1.55f:.5f,shark?.875f:.5f).eyeHeight(shark?.59f:.3f)
                .clientTrackingRange(7).updateInterval(2).build(id.toString()));
    }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent e)->{
            e.put(PIRANHA.get(),Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH,6)
                    .add(Attributes.MOVEMENT_SPEED,.18).add(Attributes.ATTACK_DAMAGE,2)
                    .add(Attributes.FOLLOW_RANGE,10).build());
            e.put(SHARK.get(),Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH,32)
                    .add(Attributes.MOVEMENT_SPEED,.24).add(Attributes.ATTACK_DAMAGE,6)
                    .add(Attributes.FOLLOW_RANGE,24).add(Attributes.KNOCKBACK_RESISTANCE,.25).build());
        });
        bus.addListener((RegisterSpawnPlacementsEvent e)->{
            for (var type:java.util.List.of(PIRANHA,SHARK))
                e.register(type.get(),SpawnPlacementTypes.IN_WATER,Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        (kind,world,reason,pos,random)->site(world.getLevel(),pos,kind==SHARK.get()),
                        RegisterSpawnPlacementsEvent.Operation.REPLACE);
        });
    }

    static boolean site(ServerLevel level,BlockPos at,boolean shark) {
        if (level.dimension()!=Level.OVERWORLD || level.getDifficulty()==Difficulty.PEACEFUL
                || shark && SpawnRefuge.protects(level,at)
                || !level.getWorldBorder().isWithinBounds(at) || !column(level,at,level.getSeaLevel(),shark)) return false;
        var biome=level.getBiome(at);
        return biome.is(shark?BiomeTags.IS_OCEAN:BiomeTags.IS_RIVER)
                && room(level,at,shark,biome.is(BiomeTags.IS_DEEP_OCEAN));
    }

    static boolean column(ServerLevel level,BlockPos at,int sea,boolean shark) {
        int depth=sea-at.getY();
        if (depth<(shark?2:1) || depth>(shark?23:7)) return false;
        var chunk=level.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4);
        if (chunk==null || !chunk.getBlockState(at.atY(sea)).isAir() || !level.canSeeSky(at.atY(sea))) return false;
        for (int y=at.getY()-(shark?2:1);y<sea;y++) {
            var state=chunk.getBlockState(at.atY(y));
            if (!state.is(Blocks.WATER) || !state.getFluidState().isSource()) return false;
        }
        return !shark || Predator.waterBox(level,SHARK.get().getSpawnAABB(at.getX()+.5,at.getY(),at.getZ()+.5));
    }

    static boolean room(ServerLevel level,BlockPos pos,boolean shark,boolean deep) {
        int radius=shark?32:16,limit=shark?(deep?2:1):5;
        return level.getEntitiesOfClass(Predator.class,new AABB(pos).inflate(radius),
                p->p.shark()==shark && p.isAlive()).size()<limit;
    }

    // Work with the remaining vanilla breath cost, including Respiration and other mods' reductions.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void pressure(LivingBreatheEvent e) {
        if (e.canBreathe() || e.getConsumeAirAmount()<=0 || !(e.getEntity() instanceof Player p)
                || !(p.level() instanceof ServerLevel level) || level.dimension()!=Level.OVERWORLD
                || p.tickCount%4!=0 || !eligible(p) || !p.isEyeInFluid(FluidTags.WATER)
                || level.getDifficulty()==Difficulty.PEACEFUL || p.getAirSupply()<=0) return;
        var eyes=BlockPos.containing(p.getEyePosition());
        int depth=level.getSeaLevel()-eyes.getY();
        if (depth>=16) applyDepth(e,depth,level.getBiome(eyes).is(BiomeTags.IS_DEEP_OCEAN)
                && level.canSeeSkyFromBelowWater(eyes));
    }

    static void applyDepth(LivingBreatheEvent e,int depth,boolean deepOcean) {
        if (!e.canBreathe() && e.getConsumeAirAmount()>0 && depth>=16 && deepOcean)
            e.setConsumeAirAmount(e.getConsumeAirAmount()+1);
    }

    static boolean eligible(Player p) {
        return p.isAlive() && !p.isRemoved() && !p.isCreative() && !p.isSpectator() && !p.getAbilities().invulnerable;
    }

    // The existing siltjaw still only hunts waders on its own. A verified sip or water collection
    // gives a nearby animal one telegraphed bite at the bank, never a persistent dry-land target.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void disturbed(VanillaGameEvent e) {
        var kind=e.getVanillaEvent();
        if (!kind.is(GameEvent.DRINK) && !kind.is(GameEvent.FLUID_PICKUP)) return;
        if (!(e.getCause() instanceof Player p) || !(e.getLevel() instanceof ServerLevel level)
                || level.dimension()!=Level.OVERWORLD || !eligible(p) || p.isPassenger()
                || level.getDifficulty()==Difficulty.PEACEFUL) return;
        if (kind.is(GameEvent.DRINK) && PlayerState.vitals(p).getLong("nextSip")!=level.getGameTime()+16) return;
        if (kind.is(GameEvent.FLUID_PICKUP) && !collected(level,p,BlockPos.containing(e.getEventPosition()))) return;
        level.getEntitiesOfClass(Siltjaw.class,p.getBoundingBox().inflate(4,2,4),jaw->canBite(jaw,p,4)
                && jaw.getPersistentData().getLong(AMBUSH)<=level.getGameTime()).stream()
                .min(Comparator.comparingDouble(p::distanceToSqr)).ifPresent(jaw->signal(jaw,p,level));
    }

    private static boolean collected(ServerLevel level,Player p,BlockPos at) {
        // Flasks emit at the player's feet before swapping stacks. Buckets already removed
        // the source when vanilla signals pickup, so check the surrounding water instead.
        if (at.equals(p.blockPosition()) && p.isHolding(stack->stack.getItemHolder().is(FLASK))) return true;
        if (!level.isLoaded(at)) return false;
        if (level.getFluidState(at).is(FluidTags.WATER)) return true;
        if (!p.isHolding(Items.BUCKET)) return false;
        for (var dir:Direction.values()) {
            var next=at.relative(dir);
            if (level.isLoaded(next) && level.getFluidState(next).is(FluidTags.WATER)) return true;
        }
        return false;
    }

    static boolean canBite(Siltjaw jaw,Player p,double range) {
        return jaw.level()==p.level() && eligible(p) && !p.isPassenger() && jaw.isAlive() && !jaw.isNoAi()
                && !jaw.isAlliedTo(p) && jaw.distanceToSqr(p)<=range*range && Math.abs(jaw.getY()-p.getY())<=1.45
                && jaw.level().getFluidState(jaw.blockPosition()).is(FluidTags.WATER) && jaw.hasLineOfSight(p);
    }

    private static void signal(Siltjaw jaw,Player p,ServerLevel level) {
        var data=jaw.getPersistentData();
        long now=level.getGameTime();
        data.putLong(AMBUSH,now+100);
        data.putUUID(AMBUSH+"_target",p.getUUID());
        jaw.playSound(SoundEvents.PLAYER_SPLASH,1,.75f);
        level.sendParticles(ParticleTypes.SPLASH,jaw.getX(),jaw.getEyeY(),jaw.getZ(),12,.35,.12,.35,.1);
    }

    @SubscribeEvent public static void bank(EntityTickEvent.Post e) {
        if (!(e.getEntity() instanceof Siltjaw jaw) || !(jaw.level() instanceof ServerLevel level)) return;
        var data=jaw.getPersistentData();
        if (!data.hasUUID(AMBUSH+"_target")) return;
        if (level.getGameTime()<data.getLong(AMBUSH)-88) return;
        resolve(jaw,level,level.getPlayerByUUID(data.getUUID(AMBUSH+"_target")),level.getGameTime());
    }

    static void resolve(Siltjaw jaw,ServerLevel level,Player p,long now) {
        var data=jaw.getPersistentData();
        if (!data.hasUUID(AMBUSH+"_target")) return;
        long left=data.getLong(AMBUSH)-now;
        if (left>88 && left<=100) return;
        var id=data.getUUID(AMBUSH+"_target");
        data.remove(AMBUSH+"_target");
        if (left<87 || left>88 || p==null || !p.getUUID().equals(id)
                || level.getDifficulty()==Difficulty.PEACEFUL || !canBite(jaw,p,3.25)) return;
        jaw.lookAt(p,70,30);
        jaw.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        p.hurt(jaw.damageSources().mobAttack(jaw),(float)jaw.getAttributeValue(Attributes.ATTACK_DAMAGE));
    }
}
