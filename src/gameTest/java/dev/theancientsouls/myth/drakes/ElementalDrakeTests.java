package dev.theancientsouls.myth.drakes;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.myth.drakes.ElementalDrakes.*;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.enchant.RuneTiers;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.SoulSeals;
import dev.theancientsouls.myth.mount.FlightMount;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class ElementalDrakeTests {
    private static final String BATCH="elemental_drakes";

    @GameTest(template="site",batch="elder_recovery")
    public static void elderReturnAndHitRestartRest(GameTestHelper t) {
        var level=t.getLevel();
        var home=t.absolutePos(new BlockPos(8,5,8));
        for (int i=0;i<3;i++) {
            var boss=wild(i,true).create(level);
            boss.bind(home);
            boss.tickCount=1;
            boss.setPos(home.east(35).getBottomCenter());
            boss.setHealth(100);
            for (int tick=0;tick<259;tick++) boss.customServerAiStep();
            t.assertTrue(boss.getHealth()==100,"return home or short lapse restored an elder");
            boss.customServerAiStep();
            t.assertTrue(Math.abs(boss.getHealth()-104.8f)<.001,"expected 2% at 13 seconds");
            for (int tick=0;tick<19;tick++) boss.customServerAiStep();
            t.assertTrue(boss.hurt(level.damageSources().generic(),8),"interruption hit failed");
            float wounded=boss.getHealth();
            for (int tick=0;tick<259;tick++) boss.customServerAiStep();
            t.assertTrue(boss.getHealth()==wounded,"hit failed to reset recovery");
            boss.customServerAiStep();
            t.assertTrue(boss.getHealth()>wounded,"recovery never resumed");
        }
        t.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void drakeClutchReloadAndSingleOwner(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(new BlockPos(7,4,7));
        UUID owner=UUID.randomUUID(),bystander=UUID.randomUUID();
        for (int i=0;i<3;i++) {
            var egg=DrakeEgg.block(i);
            level.setBlock(pos,egg.defaultBlockState(),3);
            var original=(DrakeEgg.Clutch)level.getBlockEntity(pos);
            original.start(level,owner);
            original.start(level,bystander);
            var reserved=original.child();
            t.assertTrue(original.advance(level,i) && original.remaining()==DrakeEgg.DURATION-20,"clock not started");
            var tag=original.saveWithFullMetadata(level.registryAccess());
            level.removeBlock(pos,false);
            level.setBlock(pos,egg.defaultBlockState(),3);
            var clutch=(DrakeEgg.Clutch)level.getBlockEntity(pos);
            clutch.loadWithComponents(tag,level.registryAccess());
            t.assertTrue(owner.equals(clutch.owner()) && reserved.equals(clutch.child())
                    && clutch.remaining()==DrakeEgg.DURATION-20,"owner/timer lost");
            level.setBlock(pos.above(),Blocks.STONE.defaultBlockState(),3);
            for (int tick=20;tick<DrakeEgg.DURATION;tick+=20)
                t.assertTrue(clutch.advance(level,i) && level.getEntity(reserved)==null,"hatched into obstruction");
            level.removeBlock(pos.above(),false);
            t.assertTrue(!clutch.advance(level,i) && !clutch.advance(level,i) && !original.advance(level,i)
                    && level.isEmptyBlock(pos),"stale clutch");
            var found=level.getEntitiesOfClass(FlightMount.class,new AABB(pos).inflate(4));
            t.assertTrue(found.size()==1 && level.getEntity(reserved)==found.getFirst(),"duplicate hatchling");
            var mount=found.getFirst();
            t.assertTrue(mount.isBaby() && !mount.saddled() && mount.species().equals(SPECIES.get(i))
                    && owner.equals(mount.ownerId()) && breedingSpecies(mount)<0
                    && BossIdentities.of(mount)==null,"wrong baby or owner");
            mount.discard();
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void wildDrakeEggSources(GameTestHelper t) {
        var level=t.getLevel();
        for (int i=0;i<3;i++) {
            Mob mob=i==0?RedcragDrake.TYPE.get().create(level):wild(i,false).create(level);
            mob.setUUID(new UUID(123,2));
            mob.setBaby(true);
            var e=new LivingDropsEvent(mob,level.damageSources().generic(),new ArrayList<>(),true);
            DrakeEgg.drops(e);
            t.assertTrue(e.getDrops().isEmpty(),"wild infant laid egg");
            mob.setBaby(false);
            t.assertTrue(BossIdentities.of(mob)==null && Affinity.MYTH.matches(mob),"wild became elder or lost affinity");
            mob.setUUID(new UUID(123,1));
            DrakeEgg.drops(e);
            t.assertTrue(e.getDrops().isEmpty(),"male laid egg");
            mob.setUUID(new UUID(123,2));
            DrakeEgg.drops(e);
            DrakeEgg.drops(e);
            t.assertTrue(e.getDrops().size()==1 && e.getDrops().iterator().next().getItem().is(DrakeEgg.item(i)),"wrong clutch");
            var copy=(Mob)mob.getType().create(level);
            copy.load(mob.saveWithoutId(new CompoundTag()));
            var replay=new LivingDropsEvent(copy,level.damageSources().generic(),new ArrayList<>(),true);
            DrakeEgg.drops(replay);
            t.assertTrue(replay.getDrops().isEmpty() && DrakeEgg.female(copy),"clutch replay");
        }
        t.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void elderDrakeIdentitiesAndTreasures(GameTestHelper t) {
        var level=t.getLevel();
        var at=t.absolutePos(new BlockPos(7,5,7));
        // Otherwise the safety search may choose the top of the test enclosure above the query volume.
        level.setBlock(at.below(),Blocks.STONE.defaultBlockState(),3);
        t.assertTrue(dev.theancientsouls.travel.Travel.clear(level,at),"no safe spot in fixture");
        var registry=level.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        for (int i=0;i<3;i++) {
            var boss=wild(i,true).create(level);
            boss.bind(at);
            boss.setPos(at.getBottomCenter());
            boss.setBaby(true);
            var entry=BossIdentities.of(boss);
            t.assertTrue(entry!=null && entry.id().equals(ELDERS.get(i)) && entry.weight()==4 && !entry.apex()
                    && !boss.isBaby() && breedingSpecies(boss)<0 && Affinity.MYTH.matches(boss),"invalid elder");
            var ward=registry.getHolderOrThrow(ElderTreasures.RUNES.get(i));
            var next=registry.getHolderOrThrow(ElderTreasures.RUNES.get((i+1)%3));
            t.assertTrue(!Enchantment.areCompatible(ward,next) && RuneTiers.tier(ward).equals(RuneTiers.PINNACLE),"ward exclusivity");
            t.assertTrue(level.getRecipeManager().byKey(id("expedition/"+ElderTreasures.NAMES.get(i)+"_sigil")).isPresent(),"sigil recipe");
            boss.setHealth(0);
            ElderTreasures.reward(boss,3);
            var drops=level.getEntitiesOfClass(ItemEntity.class,new AABB(at).inflate(8));
            var material=ElderTreasures.HEARTS.get(i).get();
            long marked=drops.stream().filter(e->e.getItem().is(material)).count();
            t.assertTrue(marked==1 && drops.stream().noneMatch(e->e.getItem().is(SoulSeals.forDimension(Level.OVERWORLD))),
                    "elder "+i+" reward count="+marked+" observed="+drops.stream().map(ItemEntity::getItem).toList());
            drops.forEach(ItemEntity::discard);
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch="myth_altars")
    public static void elementalCrestsAndHatcheries(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(new BlockPos(16,4,16)).atY(130);
        var c=pos.offset(8-(pos.getX()&15),0,8-(pos.getZ()&15));
        var clutch=c.offset(4,0,-3);
        var crests=java.util.List.of(Blocks.MAGMA_BLOCK,Blocks.SNOW_BLOCK,Blocks.LIGHTNING_ROD);
        for (int i=0;i<3;i++) {
            try {
                for (var p:BlockPos.betweenClosed(c.offset(-5,-1,-5),c.offset(5,-1,5)))
                    level.setBlock(p,Blocks.STONE.defaultBlockState(),2);
                t.assertTrue(ElementalRoost.valid(level,c,i==0),"invalid roost fixture");
                ElementalRoost.draw(level,c,i,true);
                t.assertTrue(level.getBlockState(c.offset(5,i==2?7:6,-4)).is(crests.get(i)),"missing crest "+i);
                for (int d=-5;d<=5;d++) for (int y=0;y<3;y++)
                    t.assertTrue(level.isEmptyBlock(c.offset(d,y,0)) && level.isEmptyBlock(c.offset(0,y,d)),
                            "closed passage "+i);
                for (int d=0;d<4;d++) for (int y=0;y<2;y++)
                    t.assertTrue(level.isEmptyBlock(c.offset(d,y,-3)),"blocked incubation shelf "+i);
                t.assertTrue(level.getBlockEntity(clutch) instanceof net.minecraft.world.level.block.entity.BarrelBlockEntity barrel
                        && barrel.getItem(13).is(DrakeEgg.item(i)),"incorrect clutch "+i);
            } finally {
                if (level.getBlockEntity(clutch) instanceof net.minecraft.world.Container container) container.clearContent();
                for (var p:BlockPos.betweenClosed(c.offset(-5,-4,-5),c.offset(5,7,5)))
                    level.setBlock(p,Blocks.AIR.defaultBlockState(),2);
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void elderDrakePatternsAndProgress(GameTestHelper t) {
        for (int stage=0;stage<=5;stage++) t.assertTrue(ElementalRoost.elderAllowed(stage)==(stage>=3),"age gate");
        t.assertTrue(!ElementalDrake.affected(0,Vec3.ZERO,true) && ElementalDrake.affected(0,new Vec3(4,0,0),true),"fire eye");
        t.assertTrue(!ElementalDrake.affected(1,new Vec3(3,0,3),true) && ElementalDrake.affected(1,new Vec3(0,0,6),true),"ice cross");
        t.assertTrue(!ElementalDrake.affected(2,new Vec3(4,0,0),true) && ElementalDrake.affected(2,new Vec3(3,0,-3),true),"thunder gap");
        t.succeed();
    }
}
