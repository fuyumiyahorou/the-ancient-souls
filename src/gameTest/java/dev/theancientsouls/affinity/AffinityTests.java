package dev.theancientsouls.affinity;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.affinity.Affinity.*;

import dev.theancientsouls.delve.DelveBoss;
import dev.theancientsouls.ecology.*;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class AffinityTests {
    private AffinityTests() {}

    private static void expect(GameTestHelper t,LivingEntity entity,Affinity... expected) {
        var actual=Affinity.of(entity);
        var wanted=Set.of(expected);
        t.assertTrue(actual.equals(wanted),entity.getType()+" expected "+wanted+" got "+actual);
        for (var a:Affinity.values()) t.assertTrue(a.matches(entity)==wanted.contains(a),"matches disagrees "+a);
    }

    private static void kind(GameTestHelper t,EntityType<? extends LivingEntity> type,Affinity... expected) {
        expect(t,type.create(t.getLevel()),expected);
    }

    @GameTest(template="empty")
    public static void boundTagsAndCombinations(GameTestHelper t) {
        for (var type:BuiltInRegistries.ENTITY_TYPE) {
            int mask=Affinity.base(type);
            t.assertTrue(Integer.bitCount(mask)<=2,"triple in loaded tags "+type);
            var result=Affinity.checked(mask);
            if (type.is(EntityTypeTags.SENSITIVE_TO_SMITE)) t.assertTrue(result.contains(CURSE),"missing smite "+type);
            if (type.is(EntityTypeTags.SENSITIVE_TO_BANE_OF_ARTHROPODS))
                t.assertTrue(result.contains(NATURE),"missing arthropod "+type);
        }
        int curse=1<<CURSE.ordinal(), aquatic=1<<AQUATIC.ordinal(), gold=1<<GOLD.ordinal();
        t.assertTrue(Affinity.checked(curse|aquatic|curse).equals(Set.of(CURSE,AQUATIC)),"deduplication");
        t.assertTrue(Affinity.checked(curse|aquatic|gold).isEmpty(),"triple must not choose arbitrary winners");
        kind(t,EntityType.PILLAGER,ILLAGER);
        kind(t,EntityType.WITCH,ILLAGER);
        kind(t,EntityType.RAVAGER,ILLAGER);
        kind(t,EntityType.GHAST,CURSE);
        kind(t,EntityType.WITHER,CURSE);
        kind(t,EntityType.WARDEN,CURSE);
        kind(t,EntityType.ENDER_DRAGON,MYTH,ENDER);
        kind(t,EntityType.CREEPER,NATURE);
        kind(t,EntityType.COW,NATURE);
        kind(t,EntityType.ENDERMITE,NATURE,ENDER);
        kind(t,EntityType.SHULKER,ENDER);
        kind(t,EntityType.PIGLIN,GOLD);
        kind(t,EntityType.PIGLIN_BRUTE,GOLD);
        kind(t,EntityType.ZOMBIFIED_PIGLIN,GOLD,CURSE);
        kind(t,EntityType.ZOMBIE,CURSE);
        kind(t,EntityType.DROWNED,CURSE,AQUATIC);
        kind(t,EntityType.FROG,NATURE,AQUATIC);
        kind(t,EntityType.TURTLE,NATURE,AQUATIC);
        kind(t,EntityType.COD,AQUATIC);
        kind(t,EntityType.ELDER_GUARDIAN,AQUATIC);
        kind(t,EntityType.VILLAGER);
        for (var dim:java.util.List.of(Level.OVERWORLD,Level.NETHER,Level.END)) {
            var level=t.getLevel().getServer().getLevel(dim);
            expect(t,EntityType.ENDERMAN.create(level),ENDER);
            expect(t,EntityType.COW.create(level),NATURE);
        }
        t.succeed();
    }

    @GameTest(template="empty")
    public static void originalSpeciesAndGuardians(GameTestHelper t) {
        kind(t,RedcragDrake.TYPE.get(),MYTH);
        kind(t,Mistkirin.TYPE.get(),MYTH);
        kind(t,Tidecoil.TYPE.get(),MYTH,AQUATIC);
        kind(t,Cairnguard.TYPE.get(),CURSE);
        kind(t,Chimeskate.TYPE.get(),ENDER,NATURE);
        kind(t,Siltjaw.TYPE.get(),NATURE,AQUATIC);
        for (var type:java.util.List.of(Cinderback.TYPE.get(),Cragplume.TYPE.get(),GnarledTreant.TYPE.get(),
                Grainweaver.TYPE.get(),Mosslight.TYPE.get(),RimeLurker.TYPE.get(),RockBeast.TYPE.get(),
                Thornhorn.TYPE.get(),Veinborer.TYPE.get())) kind(t,type,NATURE);
        kind(t,DelveBoss.STONE.get(),CURSE);
        kind(t,DelveBoss.FURNACE.get(),CURSE);
        kind(t,DelveBoss.STAR.get(),ENDER);
        kind(t,DelveBoss.TIDE.get(),NATURE,AQUATIC);
        kind(t,DelveBoss.FORGE.get(),GOLD);
        kind(t,DelveBoss.VEIL.get(),ENDER);
        var phantom=EntityType.PHANTOM.create(t.getLevel());
        expect(t,phantom,CURSE);
        phantom.addTag(MOD_ID+":boss");
        expect(t,phantom,CURSE,ENDER);
        t.succeed();
    }

    @GameTest(template="empty")
    public static void factionsAndSummonerSurviveReload(GameTestHelper t) {
        var level=t.getLevel();
        var wolf=EntityType.WOLF.create(level);
        expect(t,wolf,NATURE);
        t.assertTrue(markFaction(wolf,ILLAGER),"illager wolf");
        expect(t,wolf,ILLAGER);
        wolf.setTame(true,false);
        expect(t,wolf,NATURE);
        t.assertTrue(!markFaction(wolf,ILLAGER),"tame wolf cannot be enlisted");
        var hog=EntityType.HOGLIN.create(level);
        expect(t,hog,NATURE);
        t.assertTrue(markFaction(hog,GOLD) && markFaction(hog,GOLD),"piglin beast");
        var restored=EntityType.HOGLIN.create(level);
        restored.load(hog.saveWithoutId(new CompoundTag()));
        expect(t,restored,GOLD);
        t.assertTrue(markFaction(restored,ILLAGER),"replace faction");
        expect(t,restored,ILLAGER);
        t.assertTrue(!markFaction(restored,MYTH),"invalid faction");
        var vex=EntityType.VEX.create(level);
        vex.setOwner(EntityType.EVOKER.create(level));
        vex.setPos(t.absolutePos(new BlockPos(1,2,1)).getCenter());
        t.assertTrue(level.addFreshEntity(vex),"vex join");
        try {
            vex.setOwner(null);
            expect(t,vex,ILLAGER);
            var reloaded=EntityType.VEX.create(level);
            reloaded.load(vex.saveWithoutId(new CompoundTag()));
            expect(t,reloaded,ILLAGER);
            var other=EntityType.VEX.create(level);
            other.setOwner(EntityType.VILLAGER.create(level));
            expect(t,other);
            kind(t,EntityType.VEX);
        } finally { vex.discard(); }
        t.succeed();
    }
}
