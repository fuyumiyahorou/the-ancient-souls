package dev.theancientsouls.ecology;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.ecology.EliteEffects.SILK;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public class EliteEffectsTests {
    @GameTest(template = "den_site", batch = "elite_effects", timeoutTicks = 70)
    public static void fleetingWebEscapeAndExpiry(GameTestHelper test) {
        var level = test.getLevel();
        var middle = test.absolutePos(new BlockPos(16, 3, 16));
        var pos = middle.west(middle.getX() & 15);
        var attacker = EntityType.SKELETON.create(level);
        Elites.apply(attacker, Elites.Kind.WEBBER);
        var hit = new DamageContainer(level.damageSources().mobAttack(attacker), 4);
        var cow = test.spawn(EntityType.COW, 10, 3, 10);
        cow.setPos(Vec3.atBottomCenterOf(pos));
        attacker.getRandom().setSeed(0);
        Elites.hit(new LivingDamageEvent.Post(cow, hit));
        test.assertTrue(level.getBlockState(pos).is(SILK.get()) && !cow.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)
                && level.getBlockState(pos).getDestroySpeed(level, pos) <= .1F, "missing, doubled or unbreakable web");
        test.assertTrue(level.destroyBlock(pos, true), "web could not be broken");
        EliteEffects.ensnare(attacker, cow);
        test.assertTrue(level.isEmptyBlock(pos) && !cow.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "instant re-snare");
        level.setBlock(pos, Blocks.COBWEB.defaultBlockState(), 2);

        var blocked = test.spawn(EntityType.COW, 11, 3, 11);
        blocked.setPos(Vec3.atBottomCenterOf(pos.east()));
        level.setBlock(pos.east(), Blocks.BARREL.defaultBlockState(), 2);
        EliteEffects.ensnare(attacker, blocked);
        test.assertTrue(level.getBlockState(pos.east()).is(Blocks.BARREL)
                && blocked.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "unsafe overwrite or no fallback");
        var expires = pos.east(2);
        level.setBlock(expires, Blocks.CAVE_AIR.defaultBlockState(), 2);
        var third = test.spawn(EntityType.COW, 12, 3, 12);
        third.setPos(Vec3.atBottomCenterOf(expires));
        EliteEffects.ensnare(attacker, third);
        var chunk = level.getChunkAt(expires);
        var ticks = (LevelChunkTicks<Block>)chunk.getBlockTicks();
        long now = level.getGameTime();
        var nbt = ticks.save(now + 10, block -> BuiltInRegistries.BLOCK.getKey(block).toString());
        var loaded = LevelChunkTicks.load(nbt, id -> BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)), chunk.getPos());
        loaded.unpack(now + 1000);
        test.assertTrue(loaded.getAll().anyMatch(t -> t.pos().equals(expires) && t.type() == SILK.get()
                && t.triggerTick() == now + 1030), "web lifetime lost across chunk save");

        var frenzy = EntityType.ZOMBIE.create(level);
        Elites.apply(frenzy, Elites.Kind.FRENZY);
        var restored = EntityType.ZOMBIE.create(level);
        restored.load(frenzy.saveWithoutId(new CompoundTag()));
        test.assertTrue(BuiltInRegistries.PARTICLE_TYPE.getKey(EliteEffects.FLAME.get())
                .equals(ResourceLocation.fromNamespaceAndPath(MOD_ID, "violet_flame"))
                && !restored.isOnFire() && restored.hasEffect(MobEffects.FIRE_RESISTANCE)
                && restored.getMaxHealth() == frenzy.getMaxHealth(), "flame ignited or altered its owner");
        test.runAfterDelay(42, () -> {
            test.assertTrue(level.getBlockState(expires).is(Blocks.CAVE_AIR) && level.getBlockState(pos).is(Blocks.COBWEB)
                    && level.getBlockState(pos.east()).is(Blocks.BARREL), "expiry missed silk or removed a replacement");
            test.succeed();
        });
    }
}
