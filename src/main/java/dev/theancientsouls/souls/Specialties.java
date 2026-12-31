package dev.theancientsouls.souls;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.ecology.Ecology;
import dev.theancientsouls.equipment.Equipment;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Combat, repairs, crop seed saving and wound recovery are applied by their owning modules. */
@EventBusSubscriber(modid = MOD_ID)
public final class Specialties {
    private static final String LAUNCH_GAP = MOD_ID + ":launch_skill_gap";

    private Specialties() {}

    // After the weapon's slayer enchantment, before local armour and wound distribution.
    @SubscribeEvent
    public static void slayer(LivingIncomingDamageEvent event) {
        SlayerSkills.apply(event);
    }

    // Capture once, before material and specialization callbacks inspect the shot.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void aim(EntityJoinLevelEvent e) {
        if (e.loadedFromDisk() || e.getLevel().isClientSide() || !(e.getEntity() instanceof AbstractArrow arrow)
                || arrow.tickCount != 0 || !(arrow.getOwner() instanceof ServerPlayer p)) return;
        ItemStack weapon = arrow.getWeaponItem();
        boolean trident = arrow instanceof ThrownTrident;
        if (weapon == null || !(trident ? Equipment.isEquipment(weapon)
                : weapon.getItem() instanceof BowItem || weapon.getItem() instanceof CrossbowItem)) return;
        // A zero-tick projectile can be re-added after a transfer. Apply aim and damage once.
        var data = arrow.getPersistentData();
        if (data.contains(LAUNCH_GAP)) return;
        int deficit = Equipment.deficit(p, weapon);
        data.putInt(LAUNCH_GAP, deficit);
        if (trident) return;
        if (deficit > 0) arrow.setBaseDamage(arrow.getBaseDamage() * (SkillEffects.damage(deficit) / 100.0));
        int level = Math.min(10, PlayerState.perk(p, "agility"));
        if (level <= 0) return;
        // Preserve speed, arc and intentionally angled multishot arrows.
        var shot = arrow.getDeltaMovement();
        var aim = p.getLookAngle();
        if (shot.normalize().dot(aim) < 0.99) return;
        arrow.setDeltaMovement(shot.normalize().lerp(aim, level * 0.07).normalize().scale(shot.length()));
    }

    // Crossbow rockets have no getWeaponItem(). The launch hook still has the actual crossbow.
    public static void rocketLaunch(FireworkRocketEntity rocket, ServerPlayer shooter, ItemStack weapon) {
        var data = rocket.getPersistentData();
        if (!data.contains(LAUNCH_GAP)) data.putInt(LAUNCH_GAP, Equipment.deficit(shooter, weapon));
    }

    public static boolean restricted(Projectile shot) {
        return shot.getPersistentData().getInt(LAUNCH_GAP) > 0;
    }

    /** Undo the launch preview only for vanilla's local impact calculation. The projectile
     * keeps its scaled base damage through piercing, transfers and saves. */
    public static double impactBase(AbstractArrow arrow, double base) {
        int gap = arrow.getPersistentData().getInt(LAUNCH_GAP);
        int percent = SkillEffects.damage(gap);
        return base / (percent / 100.0);
    }

    // Apply once to the full hit including OfficerMarks and all slayer effects.
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void projectileHit(LivingIncomingDamageEvent event) {
        var source = event.getSource();
        if (!(source.getDirectEntity() instanceof Projectile shot) || shot.level().isClientSide()) return;
        if (!(shot instanceof AbstractArrow && source.is(DamageTypes.ARROW)
                || shot instanceof ThrownTrident && source.is(DamageTypes.TRIDENT)
                || shot instanceof FireworkRocketEntity && source.is(DamageTypes.FIREWORKS))) return;
        int deficit = shot.getPersistentData().getInt(LAUNCH_GAP);
        if (deficit > 0) event.setAmount(event.getAmount() * (SkillEffects.damage(deficit) / 100f));
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void prospect(BlockDropsEvent e) {
        // Check placement before Ecology clears its tracking bit at LOWEST.
        if (!(e.getBreaker() instanceof ServerPlayer p) || p.isCreative() || p.isSpectator()) return;
        int tier = Math.min(10, PlayerState.perk(p, "mining"));
        if (tier == 0 || !Ecology.isOre(e.getState()) || Ecology.isPlaced(e.getLevel(), e.getPos())) return;
        if (e.getLevel().random.nextInt(100) >= tier * 4) return;
        ItemEntity extra = null;
        for (ItemEntity drop : e.getDrops()) {
            ItemStack stack = drop.getItem();
            if (stack.isEmpty() || stack.is(e.getState().getBlock().asItem())
                    || Ecology.isOre(Block.byItem(stack.getItem()).defaultBlockState())) continue;
            extra = new ItemEntity(e.getLevel(), drop.getX(), drop.getY(), drop.getZ(), stack.copyWithCount(1));
            break;
        }
        if (extra != null) e.getDrops().add(extra);
    }

    @SubscribeEvent
    public static void skin(LivingDropsEvent e) {
        if (!(e.getSource().getEntity() instanceof ServerPlayer p) || !(e.getEntity() instanceof Animal animal)
                || animal.isBaby() || p.isCreative() || p.isSpectator()) return;
        int chance = SkillEffects.skinChance(PlayerState.skill(p, "gathering"), PlayerState.perk(p, "gathering"));
        if (chance == 0 || p.getRandom().nextInt(100) >= chance) return;
        if (e.getDrops().stream().anyMatch(drop -> drop.getItem().is(Items.LEATHER))) {
            e.getDrops().add(new ItemEntity(animal.level(), animal.getX(), animal.getY(), animal.getZ(),
                    new ItemStack(Items.LEATHER)));
        }
    }

    private record Acceleration(long tick, int amount) {}
    private static final Map<BrewingStandBlockEntity, Acceleration> BREWED = new WeakHashMap<>();

    @SubscribeEvent
    public static void brew(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !(p.containerMenu instanceof BrewingStandMenu menu)
                || p.isSpectator() || p.level().getGameTime() % 20 != 0 || !menu.stillValid(p)
                || !(menu.getSlot(0).container instanceof BrewingStandBlockEntity stand)) return;
        int bonus = SkillEffects.brewTicks(PlayerState.skill(p, "enchanting"), PlayerState.perk(p, "enchanting"));
        long now = p.level().getGameTime();
        Acceleration last = BREWED.get(stand);
        int applied = last != null && last.tick() == now ? last.amount() : 0;
        if (bonus <= applied || menu.getBrewingTicks() <= 1) return;
        // Multiple viewers grant only the strongest bonus. Vanilla still completes and consumes ingredients.
        menu.setData(0, Math.max(1, menu.getBrewingTicks() - bonus + applied));
        stand.setChanged();
        BREWED.put(stand, new Acceleration(now, bonus));
    }
}
