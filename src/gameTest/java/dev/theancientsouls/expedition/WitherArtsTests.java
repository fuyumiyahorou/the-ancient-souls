package dev.theancientsouls.expedition;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.entity.projectile.WitherSkull;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WitherArtsTests {
    @GameTest(template="empty",batch="wither_arts")
    public static void distinctMaterialsBooksAndRecipes(GameTestHelper t) {
        var level=t.getLevel();
        var registry=level.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var expected=List.of(Potions.STRONG_STRENGTH,Potions.LONG_FIRE_RESISTANCE,Potions.LONG_SLOW_FALLING);
        var books=List.of("advanced_curse_slayer","pinnacle_curse_slayer","pinnacle_ender_slayer");
        var sources=new HashSet<String>();
        for (var prize:WitherSpoils.Prize.values()) {
            var stack=new ItemStack(prize.item.get(),3);
            sources.add(WitherSpoils.source(stack));
            sources.add(WitherSpoils.source(stack.copyWithCount(1)));
            var id=ResourceLocation.fromNamespaceAndPath(MOD_ID,books.get(prize.ordinal()));
            var book=prize.book(level);
            t.assertTrue(book.is(Items.ENCHANTED_BOOK) && book.get(DataComponents.STORED_ENCHANTMENTS)
                    .getLevel(registry.getHolderOrThrow(ResourceKey.create(Registries.ENCHANTMENT,id)))==1,"missing "+id);
            var path="expedition/"+prize.item.getId().getPath()+"_draught";
            var recipe=(ShapelessRecipe)level.getRecipeManager().byKey(ResourceLocation.fromNamespaceAndPath(MOD_ID,path))
                    .orElseThrow().value();
            var grid=CraftingInput.of(3,1,List.of(stack,new ItemStack(Items.GLASS_BOTTLE),new ItemStack(Items.NETHER_WART)));
            var out=recipe.assemble(grid,level.registryAccess());
            t.assertTrue(recipe.matches(grid,level) && out.is(Items.POTION)
                    && out.get(DataComponents.POTION_CONTENTS).is(expected.get(prize.ordinal())),"wrong draught "+path);
        }
        t.assertTrue(sources.equals(java.util.Set.of("wither","wither_nether","wither_end"))
                && WitherSpoils.source(new ItemStack(Items.NETHER_STAR))==null,"source collision");
        t.succeed();
    }

    @GameTest(template="site",batch="wither_arts")
    public static void spreadDelayedImpactAndBlockSafety(GameTestHelper t) {
        var level=t.getLevel();
        var boss=t.spawn(EntityType.WITHER,3,2,7);
        var from=boss.getEyePosition();
        var aim=from.add(9,0,0);
        var box=new AABB(from,aim).inflate(2);
        WitherArts.launch(level,boss,Level.OVERWORLD,aim);
        var pair=level.getEntitiesOfClass(WitherSkull.class,box);
        t.assertTrue(pair.size()==2 && pair.stream().noneMatch(WitherSkull::isDangerous),"ordinary pair");
        pair.forEach(WitherSkull::discard);
        WitherArts.launch(level,boss,Level.NETHER,aim);
        var fan=level.getEntitiesOfClass(SmallFireball.class,box);
        t.assertTrue(fan.size()==5,"fan size");
        for (var fire:fan) for (var other:fan) if (fire!=other)
            t.assertTrue(fire.getDeltaMovement().normalize().distanceTo(other.getDeltaMovement().normalize())>.30,
                    "fan paths do not separate");
        fan.forEach(SmallFireball::discard);
        WitherArts.launch(level,boss,Level.END,aim);
        var skull=level.getEntitiesOfClass(WitherSkull.class,box).getFirst();
        t.assertTrue(skull.isDangerous(),"missing void skull");
        var wall=BlockPos.containing(aim).west(2);
        level.setBlock(wall,Blocks.OAK_PLANKS.defaultBlockState(),3);
        skull.setPos(wall.west().getCenter());
        skull.setDeltaMovement(1,0,0);
        long now=level.getGameTime();
        skull.tick();
        t.assertTrue(!skull.isRemoved() && skull.getDeltaMovement().lengthSqr()<.001,"vanilla impact not delayed");
        var saved=skull.saveWithoutId(new CompoundTag());
        skull.discard();
        var loaded=EntityType.WITHER_SKULL.create(level);
        loaded.load(saved);
        t.assertTrue(level.addFreshEntity(loaded),"reload");
        WitherArts.flight(level,loaded,now+15);
        t.assertTrue(!loaded.isRemoved(),"early detonation");
        WitherArts.flight(level,loaded,now+16);
        t.assertTrue(loaded.isRemoved() && level.getBlockState(wall).is(Blocks.OAK_PLANKS),"late or destructive blast");
        boss.discard();
        t.succeed();
    }
}
