package dev.theancientsouls.trauma;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import net.minecraft.advancements.critereon.InventoryChangeTrigger;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.trauma.FieldMedicine.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class MedicalSupplyTests {
    private static void chest(ServerPlayer p, int bonus) {
        var ledger = new CompoundTag();
        ledger.putIntArray("parts", new int[]{0,bonus,0,0,0,0});
        PlayerState.permanent(p).put("potential",ledger);
        Trauma.reconcile(p);
        PlayerState.vitals(p).putFloat("water",1);
        PlayerState.vitals(p).putFloat("hp_chest",1);
    }

    private static void ticks(ServerPlayer p, int count) {
        for (int n = 0; n < count; n++) {
            p.tickCount++;
            p.doTick();
        }
    }

    @GameTest(template="empty",batch="new_medical_supplies")
    public static void chargedCoursesAndLastUse(GameTestHelper t) {
        int[] totals = {14,22,29,42};
        var items = List.of(Trauma.BANDAGE.get(), DRESSING.get(), ADVANCED_BANDAGE.get(), EMERGENCY_BANDAGE.get());
        for (int i = 0; i < items.size(); i++) {
            var p = CareSession.join(t);
            try {
                chest(p,88);
                t.assertTrue(Trauma.max(p,1)==100,"wrong part max");
                var stack = items.get(i).getDefaultInstance();
                if (i>0) stack.setDamageValue(stack.getMaxDamage()-1);
                var hand = InteractionHand.MAIN_HAND;
                p.setItemInHand(hand, stack);
                for (int pass = 0; pass < 2; pass++) {
                    p.gameMode.useItem(p,p.level(),stack,hand);
                    t.assertTrue(p.isUsingItem() && p.getUseItemRemainingTicks()==32,"no charge "+i);
                    ticks(p,31);
                    t.assertTrue(Care.remaining(p,1)==0 && MedicalSupplies.usesLeft(stack)==1,"early dose "+i);
                    if (pass==0) p.releaseUsingItem();
                    else ticks(p,1);
                }
                t.assertTrue(p.getMainHandItem().isEmpty() && Care.remaining(p,1)==totals[i],"last use "+i);
                for (int n = 1; n <= 8; n++) {
                    p.tickCount=100+n*20;
                    Trauma.recover(new PlayerTickEvent.Post(p));
                }
                var data=PlayerState.vitals(p);
                t.assertTrue(Trauma.hp(p,1)==1+totals[i] && !data.contains("care_1")
                        && !data.contains("care_step_1") && !data.contains("care_total_1"),"wrong total "+i);
            } finally { CareSession.leave(p); }
        }
        t.succeed();
    }

    private static CareRequest request(ServerPlayer p, int serial) {
        var q=CareRequest.capture(p,1,14);
        return new CareRequest(q.part(), q.slot(), q.supply(), q.life(), q.revision(), serial);
    }

    @GameTest(template="empty",batch="new_medical_supplies")
    public static void panelBindsExactSupply(GameTestHelper t) {
        var p=CareSession.join(t);
        try {
            chest(p,988);
            var inv=p.getInventory();
            inv.setItem(14,ADVANCED_BANDAGE.toStack());
            var wrong=request(p,1);
            var pack=EMERGENCY_BANDAGE.toStack();
            inv.setItem(14,pack);
            BandageCharge.panel(p,wrong);
            t.assertTrue(!BandageCharge.active(p),"swapped pack accepted");
            var tick=new PlayerTickEvent.Post(p);
            var cancel=request(p,2);
            BandageCharge.panel(p,cancel);
            BandageCharge.panel(p,new CareRequest(-1,-1,0,0,0,2));
            BandageCharge.panel(p,cancel);
            t.assertTrue(!BandageCharge.active(p),"replay restarted hold");
            BandageCharge.panel(p,request(p,3));
            pack.setDamageValue(1);
            p.tickCount+=32;
            BandageCharge.tick(tick);
            t.assertTrue(Care.remaining(p,1)==0 && pack.getDamageValue()==1,"changed dose spent");
            t.assertTrue(Care.find(p)==14,"panel could not use emergency pack");
            BandageCharge.panel(p,request(p,4));
            p.tickCount+=32;
            BandageCharge.tick(tick);
            t.assertTrue(Care.remaining(p,1)==312 && pack.getDamageValue()==2,"panel dose or wear");
            for (int i=1;i<=8;i++) {
                p.tickCount=200+i*20;
                Trauma.recover(tick);
                t.assertTrue(Trauma.hp(p,1)==1+39*i,"wrong high-HP rate");
            }
        } finally { CareSession.leave(p); }
        t.succeed();
    }

    private static void recipe(GameTestHelper t, Item output, int uses, Item... ingredients) {
        var level=t.getLevel();
        var grid=java.util.Arrays.stream(ingredients).map(Item::getDefaultInstance).toList();
        var input=CraftingInput.of(ingredients.length==4?2:3,ingredients.length==4?2:ingredients.length/3,grid);
        var matches=level.getRecipeManager().getRecipesFor(RecipeType.CRAFTING,input,level);
        t.assertTrue(matches.size()==1,"ambiguous recipe "+output+" "+matches.size());
        var item=matches.getFirst().value().assemble(input,level.registryAccess());
        t.assertTrue(item.is(output) && item.getCount()==1 && item.getMaxStackSize()==1
                && item.getMaxDamage()==uses && !item.isEnchantable(),"invalid pack "+output);
        grid.getFirst().set(DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("reserved"));
        t.assertTrue(!matches.getFirst().value().matches(input,level),"named ingredient consumed "+output);
    }

    @GameTest(template="empty",batch="new_medical_supplies")
    public static void medicalRecipes(GameTestHelper t) {
        Item b=Trauma.BANDAGE.get(), y=YARROW.get(), h=Items.HONEYCOMB, f=Materials.PLANT_FIBER.get();
        recipe(t,DRESSING.get(),3,b,y,y,y);
        recipe(t,SPLINT.get(),3,Items.STICK,Items.STICK,f,f);
        recipe(t,PAIN_PATCH.get(),3,b,y,y,h);
        recipe(t,ADVANCED_BANDAGE.get(),6,b,b,y,y,h,Items.STRING);
        recipe(t,EMERGENCY_BANDAGE.get(),10,b,b,b,y,y,h,h,Items.LEATHER,Items.GOLDEN_CARROT);
        t.succeed();
    }

    @GameTest(template="empty",batch="new_medical_supplies")
    public static void renewableBandages(GameTestHelper t) {
        var level=t.getLevel();
        var b=Trauma.BANDAGE.get();
        var h=Items.HONEYCOMB;
        var y=YARROW.get();
        for (var flower:List.of(Items.DANDELION,Items.POPPY,y)) {
            for (var sweetener:List.of(Items.SUGAR,y)) {
                // Reverse the order between the two grids. Both positions may accept the same yarrow.
                recipe(t,ADVANCED_BANDAGE.get(),6,flower,b,Items.STRING,h,sweetener,b);
                recipe(t,EMERGENCY_BANDAGE.get(),10,sweetener,b,h,b,Items.LEATHER,flower,b,h,Items.GOLDEN_CARROT);
            }
        }
        for (var pack:List.of(ADVANCED_BANDAGE,EMERGENCY_BANDAGE)) {
            var id=pack.getId();
            var award=level.getServer().getAdvancements().get(id.withPrefix("recipes/survival/"));
            t.assertTrue(award!=null && award.value().rewards().recipes().equals(List.of(id)),"missing unlock "+id);
            for (var material:List.of(b,h,y)) {
                var trigger=award.value().criteria().get("obtained");
                t.assertTrue(trigger!=null && trigger.triggerInstance() instanceof InventoryChangeTrigger.TriggerInstance change
                        && change.items().size()==1 && change.items().getFirst().test(new ItemStack(material)),
                        "cannot discover "+id+" from "+material);
            }
            var grid=new java.util.ArrayList<ItemStack>();
            for (var material:List.of(b,b,h,Items.POPPY,Items.SUGAR)) grid.add(new ItemStack(material));
            if (pack==ADVANCED_BANDAGE) grid.add(new ItemStack(Items.STRING));
            else for (var material:List.of(b,h,Items.LEATHER,Items.GOLDEN_CARROT)) grid.add(new ItemStack(material));
            var input=CraftingInput.of(3,grid.size()/3,grid);
            var candidate=level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,level).orElseThrow();
            var recipe=candidate.value();
            t.assertTrue(candidate.id().equals(id) && recipe.getRemainingItems(input).stream().allMatch(ItemStack::isEmpty)
                    && recipe.assemble(input,level.registryAccess()).getDamageValue()==0,"changed ID, uses or cost "+id);
            for (int slot=0;slot<grid.size();slot++) {
                var original=grid.set(slot,ItemStack.EMPTY);
                t.assertTrue(!recipe.matches(CraftingInput.of(3,grid.size()/3,grid),level),"optional cost "+id+" slot "+slot);
                grid.set(slot,original);
            }
            for (var used:List.of(DRESSING,ADVANCED_BANDAGE,EMERGENCY_BANDAGE)) {
                var spent=used.toStack();
                spent.setDamageValue(spent.getMaxDamage()-1);
                grid.set(0,spent);
                t.assertTrue(!recipe.matches(CraftingInput.of(3,grid.size()/3,grid),level),"refilled "+used.getId()+" as "+id);
            }
            grid.set(0,new ItemStack(b));
            grid.set(3,new ItemStack(Items.SUGAR));
            t.assertTrue(!recipe.matches(CraftingInput.of(3,grid.size()/3,grid),level),"two sugars replaced flower "+id);
            grid.set(3,new ItemStack(Items.DANDELION));
            grid.set(4,new ItemStack(Items.POPPY));
            t.assertTrue(!recipe.matches(CraftingInput.of(3,grid.size()/3,grid),level),"two flowers replaced sugar "+id);
        }
        t.succeed();
    }
}
