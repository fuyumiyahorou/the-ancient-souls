package dev.theancientsouls.core;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.expedition.ExpeditionOres;
import dev.theancientsouls.potential.AdvancedAllocation;
import dev.theancientsouls.potential.AllocationRequest;
import dev.theancientsouls.potential.LifeRewards;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.trauma.Trauma;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class AdvancedPotentialTests {
    private static final String BATCH = "advanced_potential";

    private static int plan(int... parts) {
        int plan = 0;
        for (int part : parts) plan = AdvancedAllocation.step(plan, part, 1);
        return plan;
    }

    private static void finishCooldown(Survivor p) {
        for (int t = 0; t < 10; t++) p.getCooldowns().tick();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void stagedMaterialsAndCrafting(GameTestHelper t) {
        var level = t.getLevel();
        var random = RandomSource.create(48522L);
        var fragment = ItemStack.EMPTY;
        var essence = ItemStack.EMPTY;
        for (int stage = 0; stage <= 5; stage++) {
            int fragments = 0, essences = 0;
            for (int i = 0; i < 256; i++) {
                var drop = LifeRewards.roll(stage,random);
                if (drop.isEmpty()) continue;
                if (drop.is(Potential.HEART_FRAGMENT.get())) {
                    fragment = drop;
                    fragments++;
                } else if (drop.is(Potential.ESSENCE.get())) {
                    essence = drop;
                    essences++;
                } else t.fail("unexpected advanced reward " + drop);
            }
            t.assertTrue((fragments>0)==(stage==5) && (essences>0)==(stage>=3), "wrong rewards at " + stage);
        }
        var gem = ExpeditionOres.CHIME_GEM.toStack();
        var air = ItemStack.EMPTY;
        var input = CraftingInput.of(3,3,List.of(air,gem,air, gem,fragment,gem, air,essence,air));
        var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,level).orElseThrow().value();
        var result = recipe.assemble(input,level.registryAccess());
        t.assertTrue(result.is(Potential.CORE.get()) && result.getCount()==1, "core recipe");
        var early = CraftingInput.of(3,3,List.of(air,gem,air, gem,Potential.CRYSTAL.toStack(),gem, air,essence,air));
        t.assertTrue(!recipe.matches(early,level), "missing late fragment");
        t.succeed();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void quotaFoodAndRelog(GameTestHelper t) {
        GameProfile profile;
        AdvancedAllocation old;
        try (var p = new Survivor(t)) {
            profile = p.getGameProfile();
            var inv = p.getInventory();
            inv.setItem(Inventory.SLOT_OFFHAND,Potential.ESSENCE.toStack(2));
            inv.setItem(14,Potential.CORE.toStack());
            int allocation = plan(0,0,3);
            int undo = AdvancedAllocation.step(allocation,0,-1);
            t.assertTrue(AdvancedAllocation.at(undo,0)==1 && AdvancedAllocation.total(undo)==2
                    && Potential.spent(p)==0, "preview mutated the ledger");
            var first = AdvancedAllocation.capture(p,3,allocation);
            t.assertTrue(first.slot()==Inventory.SLOT_OFFHAND && first.handle(p) && !first.handle(p)
                    && Potential.permanent(p,0)==2 && Potential.permanent(p,3)==1
                    && Trauma.hp(p,0)==Trauma.max(p,0) && Potential.revision(p)==first.revision()+1, "split charge");
            finishCooldown(p);
            var oversized = AdvancedAllocation.capture(p,6,plan(0,1,2,3,4,5));
            t.assertTrue(!oversized.ready(p) && !oversized.handle(p) && inv.getItem(14).getCount()==1
                    && Potential.spent(p)==3, "partial consumption despite insufficient quota");
            t.assertTrue(AdvancedAllocation.capture(p,3,plan(1,2,5)).handle(p) && p.getOffhandItem().isEmpty(),
                    "second essence failed");
            finishCooldown(p);
            for (var item : List.of(Items.APPLE,Items.BREAD,Items.CARROT,Items.BAKED_POTATO,Items.COOKED_BEEF))
                p.eatStack(t,item.getDefaultInstance());
            t.assertTrue(Potential.pending(p)==1 && Potential.spent(p)==6, "fifth food not banked");
            PlayerState.setPerk(p,"potential",1);
            t.assertTrue(Potential.spent(p)==7 && Potential.pending(p)==0, "bank not paid on unlock");
            t.assertTrue(!AdvancedAllocation.capture(p,6,oversized.plan()).handle(p)
                    && inv.getItem(14).is(Potential.CORE.get()), "new quota ignored food share");
            PlayerState.setPerk(p,"potential",2);
            old=AdvancedAllocation.capture(p,6,oversized.plan());
        }
        try (var p = new Survivor(t,profile)) {
            t.assertTrue(!old.handle(p) && Potential.spent(p)==7 && Potential.foodCount(p)==5
                    && Potential.pending(p)==0, "old session or ledger crossed login incorrectly");
            int[] prior = new int[6];
            for (int i=0; i<6; i++) prior[i]=Potential.permanent(p,i);
            t.assertTrue(AdvancedAllocation.capture(p,6,old.plan()).handle(p) && Potential.spent(p)==13,
                    "core after login");
            for (int i=0; i<6; i++) t.assertTrue(Potential.permanent(p,i)==prior[i]+1,"lost allocation "+i);
        }
        t.succeed();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void exactMaterialAndPriceTiers(GameTestHelper t) {
        try (var p = new Survivor(t)) {
            var inv = p.getInventory();
            PlayerState.setPerk(p,"potential",3);
            inv.setItem(14,Potential.CORE.toStack(2));
            inv.setItem(15,Potential.CRYSTAL.toStack(8));
            Potential.revision(p);
            var ledger = PlayerState.permanent(p).getCompound("potential");
            ledger.putIntArray("parts",new int[]{3,4,4,4,4,4});
            var before = AllocationRequest.capture(p,0,15);
            int full = plan(1,1,2,3,4,5);
            for (int invalid : new int[]{0,plan(1,1),full | (1<<18),full+1,-1})
                t.assertTrue(!AdvancedAllocation.capture(p,6,invalid).handle(p), "bad plan " + invalid);
            var core = AdvancedAllocation.capture(p,6,full);
            inv.setItem(14,Potential.ESSENCE.toStack(2));
            t.assertTrue(!core.handle(p) && Potential.spent(p)==23, "wrong material consumed");
            inv.setItem(14,Potential.CORE.toStack(2));
            PlayerState.vitals(p).putFloat("hp_chest",2);
            t.assertTrue(Potential.cost(p)==1 && core.handle(p) && Potential.spent(p)==29
                    && Potential.cost(p)==2 && Trauma.hp(p,1)==2 && !before.handle(p), "first price threshold or wound");
            finishCooldown(p);
            t.assertTrue(!core.handle(p) && AdvancedAllocation.capture(p,6,full).handle(p), "core replay");
            finishCooldown(p);
            inv.setItem(14,Potential.ESSENCE.toStack());
            t.assertTrue(Potential.spent(p)==35 && AdvancedAllocation.capture(p,3,plan(0,0,0)).handle(p)
                    && Potential.cost(p)==3 && Potential.spent(p)==38, "second threshold");
            finishCooldown(p);
            t.assertTrue(AllocationRequest.capture(p,0,15).handle(p) && inv.getItem(15).getCount()==5
                    && Potential.spent(p)==39, "ordinary crystals stopped working");
            finishCooldown(p);
            ledger.putIntArray("parts",new int[]{Potential.SAFE_PART-1,4,4,4,4,4});
            inv.setItem(14,Potential.ESSENCE.toStack());
            t.assertTrue(!AdvancedAllocation.capture(p,3,plan(0,0,1)).handle(p)
                    && !inv.getItem(14).isEmpty() && Potential.permanent(p,1)==4, "partial write at numeric guard");
        }
        t.succeed();
    }
}
