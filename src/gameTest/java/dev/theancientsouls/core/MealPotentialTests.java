package dev.theancientsouls.core;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.food.harvest.HarvestTable;
import dev.theancientsouls.potential.AdvancedAllocation;
import dev.theancientsouls.potential.AllocationRequest;
import dev.theancientsouls.potential.Potential;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class MealPotentialTests {
    private static final String BATCH="meal_potential";

    private static void tasteFour(GameTestHelper t,Survivor p) {
        for (var food:List.of(Items.CARROT,Items.APPLE,Items.BAKED_POTATO,Items.BREAD))
            p.eatStack(t,food.getDefaultInstance());
    }

    private static void cooldown(Survivor p) {
        for (int i=0;i<10;i++) p.getCooldowns().tick();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void heartPieAndFifthTasteAreIndependent(GameTestHelper t) {
        GameProfile profile;
        AllocationRequest stale;
        try (var p=new Survivor(t)) {
            profile=p.getGameProfile();
            tasteFour(t,p);
            p.setItemInHand(InteractionHand.MAIN_HAND,HarvestTable.HEART_PIE.toStack(2));
            p.startUsingItem(InteractionHand.MAIN_HAND);
            t.assertTrue(p.isUsingItem(),"pie did not start");
            p.stopUsingItem();
            t.assertTrue(Potential.foodCount(p)==4 && Potential.mealPoints(p)==0 && p.getMainHandItem().getCount()==2,
                    "interrupted meal awarded credit");
            p.eatStack(t,p.getMainHandItem());
            t.assertTrue(Potential.foodCount(p)==5 && Potential.pending(p)==0 && Potential.spent(p)==1
                    && Potential.mealPoints(p)==1 && p.getMainHandItem().getCount()==1,
                    "first taste or manual point missing");
            stale=AllocationRequest.capture(p,4,Potential.slot(p));
            var renamed=p.getMainHandItem();
            renamed.set(DataComponents.CUSTOM_NAME,Component.literal("2"));
            p.eatStack(t,renamed);
            t.assertTrue(Potential.foodCount(p)==5 && Potential.spent(p)==1 && Potential.mealPoints(p)==2
                    && p.getMainHandItem().isEmpty() && !stale.handle(p),"repeat meal duplicated taste or lost its own credit");
            t.assertTrue(PlayerState.snapshot(p).getCompound("potential").getInt("mealPoints")==2,"owner snapshot");
        }
        try (var p=new Survivor(t,profile)) {
            t.assertTrue(Potential.mealPoints(p)==2 && !stale.handle(p),"reserved credit did not survive login");
            int prior=Potential.permanent(p,4);
            var credit=AllocationRequest.capture(p,4,Potential.slot(p));
            var fake=new AllocationRequest(4,credit.slot(),1,credit.life(),credit.revision(),0);
            t.assertTrue(credit.cost()==0 && !fake.handle(p) && credit.handle(p) && !credit.handle(p)
                    && Potential.mealPoints(p)==1 && Potential.permanent(p,4)==prior+1,"bad credit quote");
            cooldown(p);
            p.getInventory().setItem(15,Potential.CRYSTAL.toStack(3));
            t.assertTrue(!AllocationRequest.capture(p,5,15).handle(p)
                    && AllocationRequest.capture(p,5,Potential.slot(p)).handle(p)
                    && p.getInventory().getItem(15).getCount()==3 && Potential.mealPoints(p)==0,"charged crystal with credit");
            cooldown(p);
            var forged=new AllocationRequest(0,credit.slot(),1,credit.life(),Potential.revision(p),0);
            t.assertTrue(!forged.handle(p) && AllocationRequest.capture(p,2,15).handle(p)
                    && p.getInventory().getItem(15).getCount()==2 && Potential.spent(p)==4,"forgery or crystal fallback");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void lastQuotaIsHeldForPieAndFirstTasteWaits(GameTestHelper t) {
        try (var p=new Survivor(t)) {
            tasteFour(t,p);
            var inv=p.getInventory();
            inv.setItem(12,Potential.CRYSTAL.toStack(5));
            inv.setItem(13,Potential.ESSENCE.toStack());
            for (int i=0;i<5;i++) {
                t.assertTrue(AllocationRequest.capture(p,i,12).handle(p),"setup allocation "+i);
                cooldown(p);
            }
            p.eatStack(t,HarvestTable.HEART_PIE.toStack(2));
            t.assertTrue(Potential.foodCount(p)==5 && Potential.pending(p)==1 && Potential.spent(p)==5
                    && Potential.mealPoints(p)==1 && !Potential.canEatHeartPie(p),"fifth taste took last quota");
            p.startUsingItem(InteractionHand.MAIN_HAND);
            t.assertTrue(!p.isUsingItem() && p.getMainHandItem().getCount()==1,"cannot begin another pie at cap");
            var pie=p.getMainHandItem();
            t.assertTrue(pie.finishUsingItem(p.level(),p)==pie && pie.getCount()==1,"late quota check consumed pie");
            t.assertTrue(AllocationRequest.capture(p,5,Potential.slot(p)).handle(p)
                    && Potential.spent(p)==6 && Potential.pending(p)==1,"held quota not allocatable");
            cooldown(p);
            PlayerState.setPerk(p,"potential",1);
            t.assertTrue(Potential.pending(p)==0 && Potential.spent(p)==7,"fifth taste not redeemed");
            p.eatStack(t,pie);
            p.eatStack(t,HarvestTable.HEART_PIE.toStack());
            p.eatStack(t,HarvestTable.HEART_PIE.toStack());
            int plan=AdvancedAllocation.step(0,1,1);
            plan=AdvancedAllocation.step(AdvancedAllocation.step(plan,1,1),1,1);
            t.assertTrue(Potential.mealPoints(p)==3 && !AdvancedAllocation.capture(p,3,plan).handle(p)
                    && inv.getItem(13).getCount()==1,"advanced material spent reserved quota");
        }
        t.succeed();
    }
}
