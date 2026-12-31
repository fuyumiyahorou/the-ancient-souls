package dev.theancientsouls.events;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.events.EventTestsFixture.Participant;
import dev.theancientsouls.survival.Survival;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class SnowMeltTests {
    private static void use(Participant p,BlockPos pos) {
        p.gameMode.useItemOn(p,p.serverLevel(),p.getMainHandItem(),InteractionHand.MAIN_HAND,
                new BlockHitResult(pos.getCenter().add(0,-.06,0),Direction.UP,pos,false));
    }

    @GameTest(template="empty",batch="snow_melt")
    public static void meltAndFill(GameTestHelper t) {
        try(var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"SnowMelt")) {
            var fire=f.pos.east(2);
            f.block(fire,Blocks.CAMPFIRE);
            var vitals=PlayerState.vitals(p);
            vitals.putFloat("water",0);
            int amount=Rules.forPlayer(p).waterPerDrink();
            p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.SNOWBALL,3));
            var denied = new PlayerInteractEvent.RightClickBlock(p,InteractionHand.MAIN_HAND,fire,
                    new BlockHitResult(fire.getCenter(),Direction.UP,fire,false));
            denied.setUseBlock(TriState.FALSE);
            Survival.melt(denied);
            denied.setUseBlock(TriState.DEFAULT);
            denied.setUseItem(TriState.FALSE);
            Survival.melt(denied);
            t.assertTrue(Survival.water(p)==0 && p.getMainHandItem().getCount()==3 && !denied.isCanceled(),
                    "overrode protection");
            use(p,fire);
            use(p,fire);
            t.assertTrue(Survival.water(p)==(amount+1)/2 && p.getMainHandItem().getCount()==2
                    && vitals.getLong("nextSip")==f.now()+40,"snowball sip or duplicate");
            vitals.remove("nextSip");
            vitals.putFloat("water",0);
            p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.SNOW_BLOCK));
            use(p,fire);
            t.assertTrue(Survival.water(p)==amount && p.getMainHandItem().isEmpty(),"solid snow sip");
            vitals.remove("nextSip");
            var empty=BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,"flask"));
            var clean=BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,"clean_water"));
            p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(empty));
            p.getInventory().setItem(10,new ItemStack(Items.SNOWBALL,3));
            use(p,fire);
            t.assertTrue(p.getMainHandItem().is(empty) && p.getInventory().countItem(Items.SNOWBALL)==3,"short payment");
            p.getInventory().setItem(11,new ItemStack(Items.SNOWBALL,2));
            f.world.setBlock(fire,Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT,false),2);
            use(p,fire);
            f.block(fire,Blocks.CAMPFIRE);
            p.setPos(f.pos.west(9).getBottomCenter());
            use(p,fire);
            Participant.moveToSite(p,f);
            f.block(f.pos.east().above(),Blocks.STONE);
            use(p,fire);
            t.assertTrue(p.getMainHandItem().is(empty) && p.getInventory().countItem(Items.SNOWBALL)==5,
                    "unlit, remote or obstructed campfire");
            f.block(f.pos.east().above(),Blocks.AIR);
            use(p,fire);
            t.assertTrue(p.getMainHandItem().is(clean) && p.getInventory().countItem(Items.SNOWBALL)==1
                    && Survival.water(p)==amount && vitals.getInt("parasites")==0,"flask transaction");
        }
        t.succeed();
    }
}
