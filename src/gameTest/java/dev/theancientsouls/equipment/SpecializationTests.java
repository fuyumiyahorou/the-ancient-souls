package dev.theancientsouls.equipment;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.materials.AssemblyInputs;
import dev.theancientsouls.traits.RangedTraits;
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
    public static void bowAndCrossbowDamagePaths(GameTestHelper t) {
        var p=AssemblyInputs.artisan(t,"tas-limbs");
        for (var id : new String[]{"bow","crossbow","dark_steel_bow","dark_gold_crossbow"}) {
            int base=id.startsWith("dark_gold") ? 145 : id.startsWith("dark_steel") ? 130 : 100;
            var core=Fittings.core(id);
            core.setDamageValue(19);
            int max=core.getMaxDamage();
            for (int rank=1;rank<=5;rank++) {
                var upgrade=Honing.preview(core,Honing.Improvement.REINFORCE);
                t.assertTrue(upgrade!=null && upgrade.cost()==rank && Honing.rank(core)==rank-1,
                        "rank price or mutated input "+id);
                core=upgrade.result();
                t.assertTrue(core.getMaxDamage()==max && core.getDamageValue()==19
                        && RangedTraits.damagePercent(assemble(core))==base+rank*5,"wrong arrow rank "+id+" "+rank);
            }
            t.assertTrue(Honing.preview(core,Honing.Improvement.REINFORCE)==null,"sixth reinforcement");
            for (int i=1;i<=3;i++) {
                for (int use=0;use<20*i;use++) Honing.practice(core,p);
                if (i==1) {
                    var quick=Honing.preview(core,Honing.Improvement.SPECIALIZE).result();
                    var safe=Honing.preview(core,Honing.Improvement.RESILIENT).result();
                    t.assertTrue(Honing.protection(safe)==10 && Honing.power(safe)==25
                            && RangedTraits.damagePercent(assemble(quick))==base+25
                            && Math.abs(Specialization.velocity(assemble(quick))-1.04)<.0001,"other choice "+id);
                }
                core=Honing.preview(core,Honing.Improvement.KEEN).result();
                t.assertTrue(core.getMaxDamage()==max && core.getDamageValue()==19
                        && RangedTraits.damagePercent(assemble(core))==base+25+i*8,"wrong trained damage "+id);
            }
            var broken=assemble(core);
            broken.setDamageValue(broken.getMaxDamage()-1);
            t.assertTrue(RangedTraits.damagePercent(broken)==100 && Honing.preview(core,Honing.Improvement.KEEN)==null,
                    "broken bonus or fourth choice "+id);
        }
        t.succeed();
    }

    @GameTest(template="empty")
    public static void oldLimbKeepsWearAndRanks(GameTestHelper t) {
        for (var id : new String[]{"steel_bow","steel_crossbow"}) {
            var core=Fittings.core(id);
            int oldMax=Math.round(core.getMaxDamage()*1.15f); // Old +3, one durability choice, no specialty key.
            core.set(DataComponents.MAX_DAMAGE,oldMax);
            core.setDamageValue(oldMax-2);
            CustomData.update(DataComponents.CUSTOM_DATA,core,data->{
                var old=new net.minecraft.nbt.CompoundTag();
                old.putInt("reinforcement",3);
                old.putInt("keen",1);
                data.put(TheAncientSouls.MOD_ID+":honing",old);
            });
            var access=t.getLevel().registryAccess();
            var saved=ItemStack.parse(access,assemble(core).save(access)).orElseThrow();
            t.assertTrue(RangedTraits.damagePercent(saved)==138,"old damage rank "+id);
            var parts=Equipment.parts(saved);
            parts.set(0,Honing.preview(parts.getFirst(),Honing.Improvement.REINFORCE).result());
            var rebuilt=Equipment.withParts(saved,parts);
            var recovered=Equipment.parts(rebuilt).getFirst();
            t.assertTrue(recovered.getDamageValue()==oldMax-2 && recovered.getMaxDamage()==oldMax
                    && RangedTraits.damagePercent(rebuilt)==143,"legacy wear or growth lost "+id);
        }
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
