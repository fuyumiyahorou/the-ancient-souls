package dev.theancientsouls.accessories;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.trauma.Care;
import dev.theancientsouls.trauma.CareSession;
import dev.theancientsouls.trauma.FieldMedicine;
import dev.theancientsouls.trauma.MedicalSupplies;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.accessories.Accessories.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class MedicalBeltTests {
    @GameTest(template="empty",batch="medical_belt")
    public static void preUpgradeInventory(GameTestHelper t) {
        var p=CareSession.join(t);
        try {
            var belt=POUCH_BELT.toStack();
            for (var item : List.of(FieldMedicine.DRESSING, FieldMedicine.PAIN_PATCH, FieldMedicine.SPLINT)) {
                var tag=new CompoundTag();
                tag.putString("id",BuiltInRegistries.ITEM.getKey(item.get()).toString());
                tag.putInt("count",16);
                var stack=ItemStack.parse(p.registryAccess(),tag).orElseThrow();
                t.assertTrue(stack.getCount()==16 && stack.getMaxStackSize()==16 && accepts(stack)
                        && stack.save(p.registryAccess()).equals(tag),"legacy item lost "+item.get());
                AccessoriesMenu.store(belt,List.of(stack));
                var record=encode(p,List.of(ItemStack.EMPTY,belt,ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY));
                var slots=decode(p,record);
                t.assertTrue(slots!=null && contents(slots.get(1)).getStackInSlot(0).getCount()==16,"legacy belt lost");
                if (item==FieldMedicine.DRESSING) {
                    p.getInventory().setItem(10,stack);
                    PlayerState.vitals(p).putFloat("hp_left_arm",0);
                    t.assertTrue(Care.apply(p,2,10) && stack.getCount()==1 && stack.getMaxStackSize()==1
                            && MedicalSupplies.usesLeft(stack)==47,"legacy pack conversion");
                    t.assertTrue(MedicalSupplies.usesLeft(ItemStack.parse(p.registryAccess(),
                            stack.save(p.registryAccess())).orElseThrow())==47,"lost migrated uses on reload");
                }
            }
        } finally { CareSession.leave(p); }
        t.succeed();
    }

    @GameTest(template="empty",batch="medical_belt")
    public static void beltCompletion(GameTestHelper t) {
        for (var item : List.of(FieldMedicine.DRESSING,FieldMedicine.ADVANCED_BANDAGE,FieldMedicine.EMERGENCY_BANDAGE)) {
            var p=CareSession.join(t);
            try {
                var belt=POUCH_BELT.toStack();
                var stack=item.toStack();
                if (item==FieldMedicine.EMERGENCY_BANDAGE) stack.setDamageValue(stack.getMaxDamage()-1);
                int uses=MedicalSupplies.usesLeft(stack);
                AccessoriesMenu.store(belt,List.of(stack));
                replace(p,encode(p,List.of(ItemStack.EMPTY,belt,ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY)));
                refresh(p);
                p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.FLINT));
                PlayerState.vitals(p).putFloat("hp_left_arm",0);
                var snap=BeltUse.quote(p,1);
                t.assertTrue(snap!=null && BeltUse.choose(p,snap.ticket(),0) && p.isUsingItem(),"belt failed to start");
                for (int i=1;i<=31;i++) { p.tickCount=i; p.doTick(); }
                t.assertTrue(Care.remaining(p,2)==0 && MedicalSupplies.usesLeft(p.getOffhandItem())==uses,"early payment");
                p.tickCount=32;
                p.doTick();
                var storage=contents(equipped(p,1));
                var after=storage.getSlots()==0 ? ItemStack.EMPTY : storage.getStackInSlot(0);
                t.assertTrue(Care.remaining(p,2)==6 && p.getOffhandItem().is(Items.FLINT)
                        && MedicalSupplies.usesLeft(after)==uses-1 && (uses>1 || after.isEmpty()),"belt return "+item.get());
            } finally { CareSession.leave(p); }
        }
        t.succeed();
    }
}
