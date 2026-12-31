package dev.theancientsouls.equipment;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.materials.AssemblyInputs;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SpecializationTests {
    private static ItemStack specialize(ServerPlayer player,ItemStack part) {
        for (int i=0;i<20;i++) Honing.practice(part,player);
        return Honing.preview(part,Honing.Improvement.SPECIALIZE).result();
    }

    private static ItemStack assemble(ItemStack head) {
        return Equipment.assemble(head,new ItemStack(Items.STICK),new ItemStack(Items.STRING));
    }

    @GameTest(template="empty")
    public static void threeChoicesAndLegacyTransfer(GameTestHelper t) {
        var p=AssemblyInputs.artisan(t,"tas-mastery");
        var blade=Equipment.head("axe","iron");
        blade.setDamageValue(12);
        // Old components have no specialty key. The first two choices remain in place.
        CustomData.update(DataComponents.CUSTOM_DATA,blade,data->{
            var old=new net.minecraft.nbt.CompoundTag();
            old.putInt("keen",1);
            old.putInt("resilient",1);
            old.putInt("practice",59);
            data.put(TheAncientSouls.MOD_ID+":honing",old);
        });
        t.assertTrue(Honing.preview(blade,Honing.Improvement.SPECIALIZE)==null,"early third choice");
        var before=assemble(blade);
        Honing.practice(blade,p);
        var finished=Honing.preview(blade,Honing.Improvement.SPECIALIZE).result();
        t.assertTrue(Honing.read(finished).equals(new HoningProgress(0,1,1,0,1))
                && finished.getDamageValue()==12 && Honing.read(blade).ready(),"lost legacy or mutated input");
        for(int i=0;i<80;i++) Honing.practice(finished,p);
        t.assertTrue(Honing.preview(finished,Honing.Improvement.KEEN)==null
                && Honing.preview(finished,Honing.Improvement.SPECIALIZE)==null,"fourth choice");
        var after=assemble(finished);
        var replaced=Equipment.parts(after);
        var saved=replaced.set(0,Equipment.head("axe","iron"));
        var fresh=Equipment.withParts(after,replaced);
        t.assertTrue(!after.isEmpty() && !before.get(DataComponents.ATTRIBUTE_MODIFIERS).equals(after.get(DataComponents.ATTRIBUTE_MODIFIERS))
                && Honing.specialty(saved)==1 && Honing.specialty(Equipment.parts(fresh).getFirst())==0,"wrong blade transfer");
        for(int i=0;i<5;i++) finished=Honing.preview(finished,Honing.Improvement.REINFORCE).result();
        t.assertTrue(Honing.specialty(finished)==1 && Honing.rank(finished)==5
                && Honing.preview(finished,Honing.Improvement.REINFORCE)==null,"reinforcement changed training");
        t.succeed();
    }

    @GameTest(template="empty")
    public static void armorGuardAndFittingRepair(GameTestHelper t) {
        var p=AssemblyInputs.artisan(t,"tas-special");
        var plate=Fittings.core("iron_chestplate");
        float old=LocalArmor.describe(null,assemble(plate),EquipmentSlot.CHEST).toughness();
        var chest=assemble(specialize(p,plate));
        t.assertTrue(LocalArmor.describe(null,chest,EquipmentSlot.CHEST).toughness()==old+.5f,"armor toughness");
        var shield=assemble(specialize(p,Fittings.core("shield")));
        t.assertTrue(Math.abs(Specialization.guard(shield)-.92)<.0001,"shield difference");
        var grip=specialize(p,Equipment.parts(chest).get(1));
        grip.setDamageValue(grip.getMaxDamage());
        var quote=AnvilRepairs.options(grip,new ItemStack(Items.STICK)).getFirst();
        t.assertTrue(quote.current(null) && quote.percent()==58 && quote.after()==Math.ceilDiv(grip.getMaxDamage()*58,100),
                "broken fitting did not retain repair rate");
        t.succeed();
    }

    @GameTest(template="empty")
    public static void miningAndProjectileSpecialties(GameTestHelper t) {
        var p=AssemblyInputs.artisan(t,"tas-velocity");
        var pick=assemble(specialize(p,Equipment.head("pickaxe","iron")));
        t.assertTrue(Math.abs(Specialization.mining(pick)-1.08)<.0001 && Specialization.velocity(pick)==1,"mining path");
        var bow=assemble(specialize(p,Fittings.core("bow")));
        dev.theancientsouls.core.PlayerState.setSkill(p,"agility",Equipment.level(bow));
        var arrow=new Arrow(t.getLevel(),p,new ItemStack(Items.ARROW),bow);
        arrow.setDeltaMovement(2,0,0);
        try {
            t.assertTrue(t.getLevel().addFreshEntity(arrow) && Math.abs(arrow.getDeltaMovement().x-2.08)<.0001,"wrong launch velocity");
            Honing.launch(new net.neoforged.neoforge.event.entity.EntityJoinLevelEvent(arrow,t.getLevel()));
            t.assertTrue(Math.abs(arrow.getDeltaMovement().x-2.08)<.0001,"launch applied twice");
        } finally { arrow.discard(); }
        t.succeed();
    }
}
