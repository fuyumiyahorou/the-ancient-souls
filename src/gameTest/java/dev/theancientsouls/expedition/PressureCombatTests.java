package dev.theancientsouls.expedition;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.souls.SoulCatchUp;
import dev.theancientsouls.souls.SoulOrb;
import dev.theancientsouls.souls.Souls;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class PressureCombatTests {
    private static final String BATCH = "pressure_combat";

    private static void install(ServerLevel level, PressureData data) {
        level.getServer().overworld().getDataStorage().set(WorldPressure.KEY, data);
        WorldPressure.refresh(level);
    }

    private static double progress(ServerLevel level) {
        var ledger = new PressureData();
        ledger.visit(Level.NETHER);
        ledger.visit(Level.END);
        ledger.record("boss", "dragon", 3);
        ledger.record("boss", "wither", 3);
        install(level, ledger);
        double p = Math.floor(WorldPressure.points(level) * 10) / 1000;
        return p * p;
    }

    private static void near(GameTestHelper test, double actual, double expected, String detail) {
        test.assertTrue(Math.abs(actual - expected) < .0001, detail + " " + actual + " != " + expected);
    }

    private static float incoming(ServerPlayer player, DamageSource source) {
        var hit = new LivingIncomingDamageEvent(player, new DamageContainer(source, 10));
        PressureCombat.incoming(hit);
        return hit.getAmount();
    }

    private static void collect(GameTestHelper test, ServerPlayer player, int points) {
        SoulOrb.drop(test.getLevel(), player.position().add(0, .8, 0), points);
        var orb = test.findOneEntity(Souls.ORB.get());
        orb.tick();
        test.assertTrue(orb.isRemoved(), "orb was not collected");
    }

    @GameTest(template = "site", batch = "late_join")
    public static void catchUpBudgetAndPersonalPressure(GameTestHelper test) {
        var level = test.getLevel();
        var original = WorldPressure.data(level);
        install(level, new PressureData());
        try (var settler = new Visitor(level, "early-hunter")) {
            double bonus = progress(level);
            var center = test.absolutePos(new BlockPos(8, 4, 8));
            settler.move(level, center.east(5));
            SoulCatchUp.login(new PlayerEvent.PlayerLoggedInEvent(settler.p));
            try (var guest = new Visitor(level, "late-hunter")) {
                var player = guest.p;
                guest.move(level, center);
                var skeleton = EntityType.SKELETON.create(level);
                var wither = EntityType.WITHER.create(level);
                var sources = level.damageSources();
                var melee = sources.mobAttack(skeleton);
                double full = 10 * (1 + .6 * bonus);
                near(test, incoming(settler.p, melee), full, "settler or teammate gained relief");
                near(test, incoming(player, melee), 10 * (1 + .15 * bonus), "personal relief missing");
                var arrow = new Arrow(level, skeleton, new ItemStack(Items.ARROW), null);
                near(test, incoming(player, sources.arrow(arrow, skeleton)), 10 * (1 + .15 * bonus), "arrow");
                near(test, incoming(player, sources.mobAttack(wither)), full, "boss damage lowered");
                var mount = dev.theancientsouls.infernal.command.BoneMarshal.WYRM.get().create(level);
                near(test, incoming(player, sources.mobAttack(mount)), full, "mounted phase damage lowered");
                skeleton.getPersistentData().putBoolean(MOD_ID + ":elite", true);
                near(test, incoming(player, melee), full, "elite damage lowered");
                skeleton.getPersistentData().remove(MOD_ID + ":elite");
                int cap = 80 * WorldPressure.stage(level);
                collect(test, player, 1);
                SoulCatchUp.login(new PlayerEvent.PlayerLoggedInEvent(player));
                collect(test, player, cap - 1);
                test.assertTrue(PlayerState.souls(player) == cap + cap / 2, "split pickup lost odd points");
                near(test, SoulCatchUp.relief(player), .375, "relief failed to taper");
                PlayerState.setSouls(player, 0);
                SoulCatchUp.login(new PlayerEvent.PlayerLoggedInEvent(player));
                collect(test, player, 2 * cap);
                test.assertTrue(PlayerState.souls(player) == 2 * cap + cap / 2, "relogin reset the allowance");
                near(test, incoming(player, melee), full, "depleted allowance still lowered damage");
            }
            try (var guest = new Visitor(level, "patient-hunter")) {
                guest.p.getStats().setValue(guest.p, Stats.CUSTOM.get(Stats.PLAY_TIME), 144000);
                near(test, SoulCatchUp.relief(guest.p), 0, "avoiding orbs kept permanent protection");
                PlayerState.permanent(guest.p).remove("catch_up_limit");
                SoulCatchUp.login(new PlayerEvent.PlayerLoggedInEvent(guest.p));
                test.assertTrue(PlayerState.permanent(guest.p).getInt("catch_up_limit") == 0,
                        "legacy player received a new allowance");
            }
        } finally { install(level, original); }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void oldMobAndBossKeepWoundsAfterReload(GameTestHelper test) {
        var level = test.getLevel();
        var original = WorldPressure.data(level);
        try {
            install(level, new PressureData());
            var zombie = test.spawn(EntityType.ZOMBIE, 2, 1, 2);
            test.assertTrue(zombie.getMaxHealth() <= 20.21, "severe scaling before any milestone");
            zombie.setHealth(zombie.getMaxHealth() * .9f);
            var ratio = 1 + progress(level);
            zombie.tickCount = Math.floorMod(-zombie.getId(), 100);
            PressureCombat.tick(new EntityTickEvent.Post(zombie));
            near(test, zombie.getMaxHealth(), 20 * ratio, "loaded enemy did not grow");
            near(test, zombie.getHealth(), 18 * ratio, "wound fraction changed");
            var loaded = EntityType.ZOMBIE.create(level);
            loaded.load(zombie.saveWithoutId(new CompoundTag()));
            for (int i = 0; i < 3; i++) PressureCombat.join(new EntityJoinLevelEvent(loaded, level, true));
            near(test, loaded.getHealth(), 18 * ratio, "reload clipped health or healed the enemy");
            near(test, loaded.getMaxHealth(), 20 * ratio, "reload stacked growth");
            for (var type : List.of(EntityType.WITHER, EntityType.ENDER_DRAGON, EntityType.WARDEN)) {
                var boss = type.create(level);
                float base = boss.getMaxHealth();
                boss.setHealth(base / 2);
                PressureCombat.join(new EntityJoinLevelEvent(boss, level));
                near(test, boss.getMaxHealth(), base * ratio, "unscaled boss " + type);
                near(test, boss.getHealth(), base * ratio / 2, "boss healed " + type);
            }
            var cow = test.spawn(EntityType.COW, 1, 1, 1);
            near(test, cow.getMaxHealth(), 10, "passive mob scaled");
            install(level, new PressureData());
            PressureCombat.join(new EntityJoinLevelEvent(loaded, level, true));
            near(test, loaded.getHealth() / loaded.getMaxHealth(), .9, "rollback changed wound fraction");
            zombie.discard();
        } finally { install(level, original); }
        test.succeed();
    }

    private static float damage(ServerLevel level, DamageSource source) {
        var target = EntityType.COW.create(level);
        target.hurt(source, 4);
        return target.getMaxHealth() - target.getHealth();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void singleMultiplierBeforeDefences(GameTestHelper test) {
        var level = test.getLevel();
        var original = WorldPressure.data(level);
        try {
            var skeleton = EntityType.SKELETON.create(level);
            var sources = level.damageSources();
            var melee = sources.mobAttack(skeleton);
            install(level, new PressureData());
            test.assertTrue(damage(level, melee) < 4.03, "initial damage spike");
            double expected = 4 * (1 + .6 * progress(level));
            var arrow = new Arrow(level, skeleton, new ItemStack(Items.ARROW), null);
            near(test, damage(level, melee), expected, "melee");
            near(test, damage(level, sources.arrow(arrow, skeleton)), expected, "projectile counted twice");
            near(test, damage(level, sources.sonicBoom(EntityType.WARDEN.create(level))), expected, "sonic boom");
            near(test, damage(level, sources.fall()), 4, "environment amplified");
            near(test, damage(level, sources.mobAttack(EntityType.COW.create(level))), 4, "animal amplified");
            var armoured = EntityType.COW.create(level);
            armoured.getAttribute(Attributes.ARMOR).setBaseValue(16);
            armoured.hurt(melee, 4);
            float mitigated = armoured.getMaxHealth() - armoured.getHealth();
            test.assertTrue(mitigated > 0 && mitigated < expected, "armour bypassed");
        } finally { install(level, original); }
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void monsterBlastsStillHurtAndPlayerTntStillMines(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(8, 4, 8));
        var center = pos.getCenter();
        var victim = test.spawn(EntityType.COW, 9, 4, 8);
        victim.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        victim.setHealth(100);
        level.setBlock(pos.west(), Blocks.GLASS.defaultBlockState(), 3);
        var creeper = EntityType.CREEPER.create(level);
        level.explode(creeper, center.x, center.y, center.z, 2.5f, Level.ExplosionInteraction.MOB);
        test.assertTrue(victim.getHealth() < 100 && level.getBlockState(pos.west()).is(Blocks.GLASS),
            "creeper destroyed shelter or lost explosion damage");
        victim.discard();
        var skull = EntityType.WITHER_SKULL.create(level);
        skull.setOwner(EntityType.WITHER.create(level));
        level.explode(skull, center.x, center.y, center.z, 2.5f, true, Level.ExplosionInteraction.BLOCK);
        test.assertTrue(level.getBlockState(pos.west()).is(Blocks.GLASS), "indirect explosion removed blocks");
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var tnt = new PrimedTnt(level, center.x, center.y, center.z, player);
        level.explode(tnt, center.x, center.y, center.z, 2.5f, Level.ExplosionInteraction.TNT);
        test.assertTrue(level.isEmptyBlock(pos.west()), "player TNT disabled");
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void wallFireAndFarmProtection(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(8, 4, 8));
        level.setBlock(pos, Blocks.OAK_PLANKS.defaultBlockState(), 3);
        for (var type : List.of(EntityType.ENDERMAN, EntityType.ENDER_DRAGON, EntityType.WITHER,
                EntityType.ZOMBIE, EntityType.SILVERFISH, EntityType.RAVAGER)) {
            var mob = type.create(level);
            test.assertTrue(!EventHooks.canEntityGrief(level, mob)
                && !CommonHooks.canEntityDestroy(level, pos, mob), "griefing allowed " + type);
        }
        var shot = new SmallFireball(level, EntityType.BLAZE.create(level), new Vec3(1, 0, 0));
        shot.setPos(pos.west().getCenter());
        shot.setDeltaMovement(1, 0, 0);
        level.addFreshEntity(shot);
        shot.tick();
        test.assertTrue(shot.isRemoved() && level.isEmptyBlock(pos.west()), "blaze ignited the wall");
        var beast = EntityType.RAVAGER.create(level);
        level.setBlock(pos, Blocks.FARMLAND.defaultBlockState(), 3);
        level.setBlock(pos.above(), Blocks.WHEAT.defaultBlockState(), 3);
        level.getBlockState(pos.above()).entityInside(level, pos.above(), beast);
        Blocks.FARMLAND.fallOn(level, level.getBlockState(pos), pos, beast, 2);
        test.assertTrue(level.getBlockState(pos).is(Blocks.FARMLAND)
            && level.getBlockState(pos.above()).is(Blocks.WHEAT), "ravager trampled crops");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lostShooterAndDeflectedShot(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(3, 2, 2));
        var skeleton = EntityType.SKELETON.create(level);
        var arrow = new Arrow(level, skeleton, new ItemStack(Items.ARROW), null);
        arrow.setPos(pos.west().getCenter());
        arrow.setDeltaMovement(1, 0, 0);
        arrow.igniteForSeconds(10);
        level.addFreshEntity(arrow);
        var saved = arrow.saveWithoutId(new CompoundTag());
        arrow.discard();
        skeleton.discard();
        var orphan = EntityType.ARROW.create(level);
        orphan.load(saved);
        level.setBlock(pos, Blocks.TNT.defaultBlockState(), 3);
        test.assertTrue(orphan.getOwner() == null && !orphan.mayInteract(level, pos), "orphaned arrow lost origin");
        orphan.tick();
        test.assertTrue(level.getBlockState(pos).is(Blocks.TNT), "burning arrow primed TNT after reload");

        var reflected = EntityType.FIREBALL.create(level);
        reflected.setOwner(EntityType.GHAST.create(level));
        reflected.setPos(pos.west().getCenter());
        level.addFreshEntity(reflected);
        test.assertTrue(PressureCombat.hostile(reflected), "ghast fireball missing source");
        reflected.setOwner(test.makeMockPlayer(GameType.SURVIVAL));
        var restored = EntityType.FIREBALL.create(level);
        restored.load(reflected.saveWithoutId(new CompoundTag()));
        test.assertTrue(!PressureCombat.hostile(restored), "deflected fireball retained enemy ownership");
        reflected.discard();
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lootingAndTradingStillWork(GameTestHelper test) {
        var level = test.getLevel();
        var piglin = EntityType.PIGLIN.create(level);
        piglin.setCanPickUpLoot(true);
        test.assertTrue(!piglin.wantsToPickUp(new ItemStack(Items.GOLD_INGOT))
                && dev.theancientsouls.golden.trade.PiglinTrade.role(piglin).sells()
                && !EventHooks.canEntityGrief(level, piglin), "bartering, merchant role or grief restriction changed");
        test.assertTrue(EventHooks.canEntityGrief(level, EntityType.VILLAGER.create(level))
                && EventHooks.canEntityGrief(level, EntityType.SHEEP.create(level)), "farming or grazing disabled");
        var zombie = test.spawn(EntityType.ZOMBIE, 2, 1, 2);
        zombie.setNoAi(true);
        zombie.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        zombie.setCanPickUpLoot(true);
        var drop = new ItemEntity(level, zombie.getX(), zombie.getY(), zombie.getZ(), new ItemStack(Items.STICK));
        drop.setNoPickUpDelay();
        level.addFreshEntity(drop);
        zombie.aiStep();
        test.assertTrue(drop.isRemoved() && zombie.getMainHandItem().is(Items.STICK)
            && !EventHooks.canEntityGrief(level, zombie), "pickup disabled or grief restriction leaked");
        test.succeed();
    }
}
