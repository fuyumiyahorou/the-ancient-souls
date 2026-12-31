package dev.theancientsouls.curse.retinue;

import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentEvents;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** All passive summons share the player's two slots and one cooldown, even in unloaded dimensions. */
@EventBusSubscriber(modid=MOD_ID)
public final class Retinue {
    static final int LIMIT=2, LIFE=600, DELAY=240, CHANCE=30;
    static final String READY="retinue_ready", SLOT="retinue_guard_", END="retinue_until_";
    private static final String ROLLED=MOD_ID+":retinue_rolled";
    private static final ResourceLocation BLADE=ResourceLocation.fromNamespaceAndPath(MOD_ID,"sepulchral_sword_blade");
    private static final ResourceLocation SWORD=ResourceLocation.fromNamespaceAndPath(MOD_ID,"modular_sword");
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    public static final Supplier<EntityType<GraveGuard>> GUARD=TYPES.register("grave_guard",id->
            EntityType.Builder.<GraveGuard>of(GraveGuard::new,MobCategory.MISC)
                    .sized(.6f,1.99f).eyeHeight(1.74f).clientTrackingRange(8).updateInterval(2)
                    .build(id.toString()));

    private Retinue() {}

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent e)->e.put(GUARD.get(),Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH,22).add(Attributes.ARMOR,5).add(Attributes.MOVEMENT_SPEED,.32)
                .add(Attributes.FOLLOW_RANGE,20).add(Attributes.ATTACK_DAMAGE,2).build()));
    }

    public static boolean blade(ItemStack stack) {
        if (stack.isEmpty() || !SWORD.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) return false;
        var parts=EquipmentEvents.installedParts(stack);
        return (parts.getSlots()==3 || parts.getSlots()==4)
                && BLADE.equals(BuiltInRegistries.ITEM.getKey(parts.getStackInSlot(0).getItem()));
    }

    @SubscribeEvent public static void tooltip(ItemTooltipEvent event) {
        var stack=event.getItemStack();
        if (blade(stack) || BLADE.equals(BuiltInRegistries.ITEM.getKey(stack.getItem())))
            event.getToolTip().add(Component.translatable("tooltip."+MOD_ID+".retinue",
                    CHANCE,LIFE/20,DELAY/20,LIMIT).withStyle(ChatFormatting.DARK_AQUA));
    }

    // LivingDropsEvent follows the death cancellation and duplicate death checks, even with doMobLoot off.
    @SubscribeEvent(priority=EventPriority.LOWEST,receiveCanceled=true)
    public static void kill(LivingDropsEvent event) {
        var source=event.getSource();
        if (!source.is(DamageTypes.PLAYER_ATTACK) || !(source.getDirectEntity() instanceof ServerPlayer p)
                || source.getEntity()!=p || p instanceof FakePlayer || p.isSpectator() || p.isCreative() || !p.isAlive()
                || p.serverLevel().getServer().getPlayerList().getPlayer(p.getUUID())!=p
                || !(event.getEntity() instanceof Mob victim) || !(victim instanceof Enemy || victim.getTarget()==p)
                || victim.level()!=p.level() || !victim.isAddedToLevel() || victim.isRemoved()
                || !victim.isDeadOrDying() || p.isAlliedTo(victim) || victim.isAlliedTo(p)) return;
        var item=Combat.effectWeapon(p);
        if (!blade(item) || Equipment.broken(item) || Equipment.parts(item).isEmpty()) return;
        var tag=victim.getPersistentData();
        if (tag.getBoolean(ROLLED)) return;
        tag.putBoolean(ROLLED,true);
        // An entity's randomly assigned UUID gives it a stable roll across unloads and repeats.
        if (Math.floorMod(victim.getUUID().hashCode(),100)<CHANCE) summon(p);
    }

    static long now(ServerLevel level) { return level.getServer().overworld().getGameTime(); }

    private static void summon(ServerPlayer p) {
        var level=p.serverLevel();
        long time=now(level);
        var state=PlayerState.permanent(p);
        if (state.getLong(READY)>time) return;
        int slot=0;
        while (slot<LIMIT && state.getLong(END+slot)>time) slot++;
        if (slot==LIMIT) return;
        var guard=GUARD.get().create(level);
        if (guard==null) return;
        for (var pos : BlockPos.withinManhattan(p.blockPosition(),2,1,2)) {
            if (!level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP)
                    || !level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.above()).isEmpty()) continue;
            guard.moveTo(pos,p.getYRot(),0);
            if (!level.noCollision(guard)) continue;
            guard.bind(p,slot,time+LIFE);
            if (!level.addFreshEntity(guard)) return;
            state.putUUID(SLOT+slot,guard.getUUID());
            state.putLong(END+slot,time+LIFE);
            state.putLong(READY,time+DELAY);
            level.sendParticles(ParticleTypes.SOUL,guard.getX(),guard.getY(.4),guard.getZ(),12,.28,.5,.28,.025);
            return;
        }
    }
}
