package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class EncounterTests {
    @GameTest(template = "site", batch = "harvest_types")
    public static void harvestRefuge(GameTestHelper test) {
        var level=test.getLevel();
        var spawn=level.getLevelData().getSpawnPos();
        var player=test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(spawn.east(24).getBottomCenter());
        test.assertTrue(Ecology.protectedHarvest(level,spawn.east(25),player),"picker inside refuge");
        player.setPos(spawn.east(25).getBottomCenter());
        test.assertTrue(Ecology.protectedHarvest(level,spawn.east(24),player)
                && !Ecology.protectedHarvest(level,spawn.east(26),player),"harvest boundary");
        var pos=test.absolutePos(new BlockPos(10,6,10));
        var area=new AABB(pos).inflate(4);
        for (var cell:BlockPos.betweenClosed(pos.offset(-2,-1,-2),pos.offset(2,3,2)))
            level.setBlock(cell,(cell.getY()<pos.getY()?Blocks.STONE:Blocks.AIR).defaultBlockState(),2);
        test.assertTrue(!SpawnRefuge.protects(level,pos),"fixture must be outside refuge");
        player.setPos(spawn.getBottomCenter());
        for (var kind:java.util.List.of(Ecology.Encounter.TREE,Ecology.Encounter.CROP,Ecology.Encounter.ORE))
            Ecology.disturb(level,pos,player,kind);
        test.assertTrue(Veinborer.disturb(level,pos,player)==0
                && level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class,area).isEmpty(),
                "protected chain harvest triggered a threat");
        player.setPos(pos.east(4).getBottomCenter());
        Ecology.disturb(level,pos,player,Ecology.Encounter.CROP);
        test.assertTrue(level.getEntitiesOfClass(Grainweaver.class,area).size()==1,"unprotected control");
        level.getEntitiesOfClass(Grainweaver.class,area).forEach(Grainweaver::discard);
        test.succeed();
    }

    @GameTest(template = "site", batch = "harvest_types")
    public static void harvestSpecies(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(10, 6, 10));
        var harvester = test.makeMockPlayer(GameType.SURVIVAL);
        harvester.setPos(pos.east(4).getBottomCenter());
        for (var p : BlockPos.betweenClosed(pos.offset(-2,-1,-2),pos.offset(2,3,2)))
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState(), 2);
        var area = new AABB(pos).inflate(4);
        Ecology.disturb(level, pos, harvester, Ecology.Encounter.CROP);
        Ecology.disturb(level, pos, harvester, Ecology.Encounter.CROP);
        var spiders = level.getEntitiesOfClass(Grainweaver.class, area);
        test.assertTrue(spiders.size()==1 && spiders.getFirst().getTarget()==harvester
                && !spiders.getFirst().hasCustomName(), "harvest target, density or native name lost");
        spiders.getFirst().discard();
        level.setBlock(pos.below(), Blocks.DIRT.defaultBlockState(), 2);
        level.setBlock(pos.above(2), Blocks.OAK_LOG.defaultBlockState(), 2);
        test.assertTrue(!Ecology.spawnNearby(level,pos,harvester,GnarledTreant.TYPE.get()),"treant inside trunk");
        level.setBlock(pos.above(2), Blocks.AIR.defaultBlockState(), 2);
        test.assertTrue(Ecology.spawnNearby(level,pos,harvester,GnarledTreant.TYPE.get()),"tree disturbance");
        var tree = level.getEntitiesOfClass(GnarledTreant.class,area).getFirst();
        test.assertTrue(tree.getTarget()==harvester && !tree.hasCustomName(),"tree mislabelled as a husk");
        tree.discard();
        test.succeed();
    }

    @GameTest(template = "site", batch = "harvest_types")
    public static void eliteIdentity(GameTestHelper test) {
        var counts = new int[Elites.Kind.values().length];
        for (int i=0;i<1000;i++) counts[Elites.classify(i).ordinal()]++;
        test.assertTrue(java.util.Arrays.equals(counts, new int[]{960,10,10,5,5,0,10}), "elite roll overlap");
        var level = test.getLevel();
        for (var kind : Elites.Kind.values()) {
            var mob = EntityType.SKELETON.create(level);
            Elites.apply(mob,kind);
            var snapshot = mob.saveWithoutId(new CompoundTag());
            var copy = EntityType.SKELETON.create(level);
            copy.load(snapshot);
            Elites.apply(copy, Elites.Kind.FRENZY);
            test.assertTrue(copy.getMaxHealth() == mob.getMaxHealth() && copy.getName().equals(mob.getName()),
                    "identity changed on reload " + kind);
            if (kind == Elites.Kind.NORMAL) {
                test.assertTrue(!copy.hasCustomName(), "ordinary skeleton rerolled");
                continue;
            }
            test.assertTrue(copy.getCustomName().getContents() instanceof TranslatableContents title &&
                    title.getKey().equals("elite.the_ancient_souls." + kind.name().toLowerCase(java.util.Locale.ROOT)),
                    "literal or wrong title " + kind);
            if (kind != Elites.Kind.CHAMPION) continue;
            var at = test.absolutePos(new BlockPos(8,6,8));
            copy.getPersistentData().putInt("the_ancient_souls:stars",5);
            copy.setPos(at.getBottomCenter());
            test.assertTrue(level.addFreshEntity(copy),"champion refused");
            copy.hurt(level.damageSources().playerAttack(test.makeMockPlayer(GameType.SURVIVAL)), 1000);
            var books = level.getEntitiesOfClass(ItemEntity.class,new AABB(at).inflate(2),
                e -> e.getItem().is(Items.ENCHANTED_BOOK));
            test.assertTrue(books.size()==1 && books.getFirst().getItem().get(DataComponents.STORED_ENCHANTMENTS)
                    .size()==1, "champion reward is not a single readable book");
        }
        test.succeed();
    }
}
