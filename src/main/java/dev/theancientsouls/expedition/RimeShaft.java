package dev.theancientsouls.expedition;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class RimeShaft {
    private static final ResourceLocation SHAFT = ResourceLocation.fromNamespaceAndPath(MOD_ID, "rime_long_shaft");
    private static final String READY = MOD_ID + ":rime_drive_ready";

    private RimeShaft() {}

    private static boolean inlaid(ItemStack stack) {
        return SHAFT.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private static boolean active(ItemStack weapon) {
        if (!Equipment.isSpear(weapon) || Equipment.broken(weapon)) return false;
        return inlaid(EquipmentEvents.installedParts(weapon).getStackInSlot(1));
    }

    /** Combat supplies the actual striking hand only after a successful heavy thrust. */
    public static void drive(ServerPlayer p, LivingEntity target, ItemStack weapon) {
        if (!active(weapon) || !p.isAlive() || !target.isAlive() || !target.canFreeze() || target.isFullyFrozen()
                || !target.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) || p.isAlliedTo(target) || target.isAlliedTo(p)
                || target instanceof OwnableEntity pet && p.getUUID().equals(pet.getOwnerUUID())
                || target instanceof Player victim && !p.canHarmPlayer(victim)) return;
        long now = p.serverLevel().getGameTime();
        var player = PlayerState.permanent(p);
        var victim = target.getPersistentData();
        if (player.getLong(READY) > now || victim.getLong(READY) > now) return;
        player.putLong(READY, now + 160);
        victim.putLong(READY, now + 160);
        // Vanilla thaws two ticks per tick outside powder snow, giving 1.5s of full freeze.
        target.setTicksFrozen(target.getTicksRequiredToFreeze() + 60);
        p.serverLevel().sendParticles(ParticleTypes.SNOWFLAKE, target.getX(), target.getY(.6), target.getZ(),
                20, .4, .4, .4, .05);
    }

    @SubscribeEvent
    public static void tooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        if (active(stack) || inlaid(stack) && !Equipment.inactive(stack))
            event.getToolTip().add(Component.translatable("tooltip." + MOD_ID + ".rime_drive").withStyle(ChatFormatting.AQUA));
    }
}
