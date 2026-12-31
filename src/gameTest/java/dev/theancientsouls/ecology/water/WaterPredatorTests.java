package dev.theancientsouls.ecology.water;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.ecology.Siltjaw;
import dev.theancientsouls.ecology.Tidecoil;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingBreatheEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WaterPredatorTests {
    private static BlockPos pool(GameTestHelper t) {
        var pos=t.absolutePos(new BlockPos(7,6,9));
        for (int x=-4;x<=12;x++) for (int z=-3;z<=3;z++) for (int y=-3;y<=6;y++) {
            boolean edge=x==-4 || x==12 || Math.abs(z)==3 || y==-3;
            var block=y>=4?Blocks.AIR:edge?Blocks.STONE:Blocks.WATER;
            t.getLevel().setBlock(pos.offset(x,y,z),block.defaultBlockState(),2);
        }
        return pos;
    }

    private static Predator fish(GameTestHelper t,BlockPos pos,boolean shark) {
        var mob=(shark?WaterPredators.SHARK:WaterPredators.PIRANHA).get().create(t.getLevel());
        mob.setPos(pos.getBottomCenter());
        t.assertTrue(mob.canBreatheUnderwater() && Affinity.of(mob).equals(Set.of(Affinity.AQUATIC)),
                "species affinity or breathing "+mob);
        return mob;
    }

    private static void step(Predator predator,Player p) {
        predator.hunt((net.minecraft.server.level.ServerLevel)p.level(),p);
        predator.travel(Vec3.ZERO);
    }

    @GameTest(template="site",batch="reef_boats")
    public static void warnBeforeAttackingOnlyOccupiedBoats(GameTestHelper t) {
        var level=t.getLevel();
        var pos=pool(t).above(3);
        var shark=fish(t,pos,true);
        var boat=EntityType.BOAT.create(level);
        boat.setPos(pos.east(5).getBottomCenter().add(0,.9,0));
        t.assertTrue(level.addFreshEntity(boat),"boat join");
        for (int i=0;i<25;i++) shark.customServerAiStep();
        t.assertTrue(shark.getTarget()==null && boat.getDamage()==0,"empty boat target");
        var p=t.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(boat.position().add(0,.3,0));
        t.assertTrue(p.startRiding(boat,true) && shark.canAttack(p) && !fish(t,pos,false).canAttack(p),
                "occupied boat not distinguished");
        for (int i=0;i<23;i++) step(shark,p);
        t.assertTrue(!shark.lunging() && boat.getDamage()==0,"no turning window");
        step(shark,p);
        t.assertTrue(shark.lunging(),"no launch");
        p.stopRiding();
        step(shark,p);
        t.assertTrue(!shark.lunging() && boat.getDamage()==0,"hit empty boat");
        p.setPos(boat.position().add(0,.3,0));
        t.assertTrue(p.startRiding(boat,true),"cannot reboard");
        var attacker=fish(t,pos,true);
        float hp=p.getHealth();
        for (int i=0;i<44;i++) {
            boat.tick();
            step(attacker,p);
        }
        t.assertTrue(boat.getDamage()>0 && boat.isAlive() && p.getHealth()==hp,
                "boat bite "+boat.getDamage()+" player "+p.getHealth()+" pos "+attacker.position());
        for (int i=0;i<26 && boat.isAlive();i++) {
            boat.tick();
            step(attacker,p);
        }
        t.assertTrue(!boat.isAlive() && p.getHealth()==hp,"stationary boat escaped both passes "+boat.getDamage());
        t.assertTrue(level.getBlockState(pos.south(3)).is(Blocks.STONE),"damaged bank");
        t.succeed();
    }

    @GameTest(template="site",batch="reef_schools")
    public static void habitatSchoolLimitsAndOpenWater(GameTestHelper t) {
        var level=t.getLevel();
        var at=pool(t);
        var registry=level.registryAccess().registryOrThrow(Registries.BIOME);
        for (var biome:List.of(Biomes.RIVER,Biomes.OCEAN,Biomes.DEEP_OCEAN,Biomes.PLAINS)) {
            var entries=registry.getOrThrow(biome).getMobSettings().getMobs(MobCategory.MONSTER).unwrap();
            t.assertTrue(entries.stream().anyMatch(s->s.type==WaterPredators.PIRANHA.get() && s.minCount==3 && s.maxCount==5)
                    ==(biome==Biomes.RIVER),"school "+biome);
            t.assertTrue(entries.stream().anyMatch(s->s.type==WaterPredators.SHARK.get())
                    ==(biome==Biomes.OCEAN || biome==Biomes.DEEP_OCEAN),"patrol "+biome);
        }
        int sea=at.getY()+4;
        t.assertTrue(WaterPredators.column(level,at,sea,true) && WaterPredators.column(level,at,sea,false),"open water");
        level.setBlock(at.above(4),Blocks.OAK_PLANKS.defaultBlockState(),2);
        t.assertFalse(WaterPredators.column(level,at,sea,true),"under dock");
        for (int i=0;i<5;i++) {
            t.assertTrue(WaterPredators.room(level,at,false,false),"school cap "+i);
            level.addFreshEntity(fish(t,at.east(i),false));
        }
        t.assertFalse(WaterPredators.room(level,at,false,false),"sixth piranha");
        level.addFreshEntity(fish(t,at.west(2),true));
        t.assertTrue(!WaterPredators.room(level,at,true,false) && WaterPredators.room(level,at,true,true),"coastal limit");
        level.addFreshEntity(fish(t,at.east(8),true));
        t.assertFalse(WaterPredators.room(level,at,true,true),"deep limit");
        t.succeed();
    }

    @GameTest(template="site",batch="reef_turn")
    public static void turnAfterFirstBiteEvadesSecondPass(GameTestHelper t) {
        var level=t.getLevel();
        var surface=pool(t).above(3);
        var shark=fish(t,surface.below(2),true);
        var boat=EntityType.BOAT.create(level);
        boat.setPos(surface.east(5).getBottomCenter().add(0,.9,0));
        var p=t.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(boat.position().add(0,.3,0));
        t.assertTrue(level.addFreshEntity(boat) && p.startRiding(boat,true),"turn fixture");
        for (int i=0;i<42 && boat.getDamage()==0;i++) {
            boat.tick();
            step(shark,p);
        }
        t.assertTrue(boat.isAlive() && boat.getDamage()>0,"first bite from below "+shark.position());
        for (int i=0;i<40;i++) {
            // Steer away once the shark has committed: 2.1 blocks sideways over seven ticks.
            if (i>=12 && i<19) {
                boat.setPos(boat.position().add(0,0,.30));
                p.setPos(boat.position().add(0,.3,0));
            }
            boat.tick();
            step(shark,p);
            t.assertTrue(boat.isAlive() && p.getVehicle()==boat,"turn failed tick "+i);
            if (i==23) t.assertTrue(shark.lunging(),"follow-up was not launched");
        }
        t.assertTrue(boat.getDamage()==0,"second bite followed the turn");
        boat.discard();
        t.succeed();
    }

    @GameTest(template="site",batch="reef_bank")
    public static void siltjawHearsSipAndAllowsRetreat(GameTestHelper t) {
        var level=t.getLevel();
        var bank=pool(t).above(3);
        var jaw=Siltjaw.TYPE.get().create(level);
        jaw.setPos(bank.south().getBottomCenter());
        t.assertTrue(level.addFreshEntity(jaw) && Affinity.of(jaw).equals(Set.of(Affinity.NATURE,Affinity.AQUATIC)),
                "croc species");
        var p=t.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(bank.south(3).above().getBottomCenter());
        var now=level.getGameTime();
        float hp=p.getHealth();
        p.gameEvent(GameEvent.DRINK);
        WaterPredators.resolve(jaw,level,p,now+12);
        t.assertTrue(hp==p.getHealth(),"bottled drink");
        PlayerState.vitals(p).putLong("nextSip",now+16);
        p.gameEvent(GameEvent.DRINK);
        WaterPredators.resolve(jaw,level,p,now+11);
        t.assertTrue(hp==p.getHealth(),"early bite");
        WaterPredators.resolve(jaw,level,p,now+12);
        t.assertTrue(hp>p.getHealth(),"no bite on exposed bank");
        p.setPos(bank.south(7).above().getBottomCenter());
        t.assertFalse(WaterPredators.canBite(jaw,p,3.25),"pursued inland");
        t.succeed();
    }

    @GameTest(template="site",batch="reef_diver")
    public static void swimmerPursuitAndDepthCost(GameTestHelper t) {
        var level=t.getLevel();
        var at=pool(t);
        var p=t.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(at.east(4).getBottomCenter());
        var school=fish(t,at,false);
        float hp=p.getHealth();
        for (int i=0;i<38;i++) step(school,p);
        t.assertTrue(p.getHealth()<hp,"no school bite");
        p.setPos(at.south(3).above(4).getBottomCenter());
        t.assertFalse(school.canAttack(p),"dry pursuit");
        var shark=fish(t,at,true);
        p.setPos(at.east(4).getBottomCenter());
        for (int y=-2;y<=3;y++) level.setBlock(at.east(2).above(y),Blocks.STONE.defaultBlockState(),2);
        for (int i=0;i<45;i++) step(shark,p);
        t.assertTrue(!shark.lunging() && level.getBlockState(at.east(2)).is(Blocks.STONE),"bit through wall");
        var breath=new LivingBreatheEvent(p,false,1,0);
        WaterPredators.applyDepth(breath,15,true);
        WaterPredators.applyDepth(breath,20,false);
        t.assertTrue(breath.getConsumeAirAmount()==1,"shallow pressure");
        WaterPredators.applyDepth(breath,20,true);
        t.assertTrue(breath.getConsumeAirAmount()==2,"deep pressure");
        var ward=new LivingBreatheEvent(p,true,1,0);
        WaterPredators.applyDepth(ward,30,true);
        t.assertTrue(ward.getConsumeAirAmount()==1 && Affinity.of(Tidecoil.TYPE.get().create(level))
                .equals(Set.of(Affinity.MYTH,Affinity.AQUATIC)),"ward or sea serpent affinity");
        t.succeed();
    }

    @GameTest(template="site",batch="reef_flask")
    public static void flaskAtDryBankDrawsAmbush(GameTestHelper t) {
        var level=t.getLevel();
        var bank=pool(t).above(3);
        var jaw=Siltjaw.TYPE.get().create(level);
        jaw.setPos(bank.south().getBottomCenter());
        t.assertTrue(level.addFreshEntity(jaw),"siltjaw join");
        var p=t.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(bank.south(3).above().getBottomCenter());
        p.setYRot(180);
        p.setXRot(50);
        var flask=new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,"flask")));
        p.setItemInHand(InteractionHand.MAIN_HAND,flask);
        float hp=p.getHealth();
        var result=flask.use(level,p,InteractionHand.MAIN_HAND);
        t.assertTrue(result.getResult().consumesAction() && hp==p.getHealth(),"no flask fill or instant hit");
        WaterPredators.resolve(jaw,level,p,level.getGameTime()+12);
        t.assertTrue(hp>p.getHealth(),"no ambush for a real flask fill");
        t.succeed();
    }
}
