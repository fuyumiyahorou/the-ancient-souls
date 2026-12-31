package dev.theancientsouls.materials;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.AnvilRepairs;
import dev.theancientsouls.equipment.Honing;
import dev.theancientsouls.equipment.PartGrades;
import dev.theancientsouls.enchant.EnchantmentGrid;
import dev.theancientsouls.combat.ShieldGuard;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopRules;
import dev.theancientsouls.workshop.WorkshopFixture;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.materials.AssemblyMenu.*;
import static dev.theancientsouls.equipment.EquipmentTemplate.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ShieldPackTests {
    private static ItemStack shield(EquipmentTemplate type,ItemStack head) {
        return type.assemble(List.of(head,new ItemStack(Items.STICK),new ItemStack(Items.STRING)));
    }

    @GameTest(template="empty")
    public static void ironShieldUsesIronGradeAndRetainsRuneBoard(GameTestHelper t) {
        var face=Fittings.core("shield");
        t.assertTrue(face.getMaxDamage()==336 && PartGrades.grade(face)==8 &&
                EnchantmentGrid.width(face)==4 && EnchantmentGrid.height(face)==4,"legacy iron shield face");
        var upgrade=Honing.preview(face,Honing.Improvement.REINFORCE);
        t.assertTrue(upgrade!=null && upgrade.material()==Items.IRON_INGOT && upgrade.cost()>0,"iron reinforcement");
        var damaged=face.copy();
        damaged.setDamageValue(120);
        var options=AnvilRepairs.options(damaged,new ItemStack(Items.IRON_INGOT));
        var hints=AnvilRepairs.options(damaged,ItemStack.EMPTY);
        t.assertTrue(hints.size()==1 && hints.getFirst().material().is(Items.IRON_INGOT),"iron repair hint");
        t.assertTrue(options.size()==1 && options.getFirst().units()==1 &&
                !options.getFirst().result().isDamaged() && damaged.getDamageValue()==120,"iron repair");
        // Copper is a universal repair ingredient. Reject an unrelated input instead.
        t.assertTrue(AnvilRepairs.options(damaged,new ItemStack(Items.DIRT)).isEmpty(),"invalid repair material");
        var current=Workshop.current();
        var materials=new java.util.HashMap<>(current.materials());
        materials.put("iron",new WorkshopRules.Material(16,3,5));
        materials.put("shield",new WorkshopRules.Material(4,5,4));
        var rules=new WorkshopRules(materials,current.weights(),current.runes());
        for (var type:List.of(ROUND_SHIELD,SHIELD,TOWER_SHIELD)) {
            var stack=shield(type,face);
            t.assertTrue(Equipment.requirement(stack,"defense")==6 && ShieldGuard.materialCost(stack)==1,"baseline "+type);
            WorkshopFixture.run(rules,()->{
                t.assertTrue(PartGrades.grade(face)==16 && EnchantmentGrid.width(face)==5 &&
                        EnchantmentGrid.height(face)==4 && Equipment.requirement(stack,"defense")==12 &&
                        Math.abs(ShieldGuard.materialCost(stack)-.888f)<.0001,"iron override "+type);
            });
        }
        t.succeed();
    }

    @GameTest(template="empty")
    public static void shieldFormsPersistThroughRepairAndReplacement(GameTestHelper t) {
        var buttons=new HashSet<Integer>();
        for (var template:EquipmentTemplate.values()) {
            int id=templateButton(template);
            t.assertTrue(buttons.add(id) && (id<40 || id>68),"overlapping action "+template);
        }
        var registry=t.getLevel().registryAccess();
        var old=Equipment.assemble(Fittings.core("shield"),new ItemStack(Items.STICK),new ItemStack(Items.STRING));
        t.assertTrue(forStack(old)==SHIELD && ItemStack.matches(old,shield(SHIELD,Fittings.core("shield"))),"legacy kite");
        for (var type:List.of(ROUND_SHIELD,SHIELD,TOWER_SHIELD)) {
            t.assertTrue(type.options(0).size()==Equipment.materials().size(),"shield face count");
            for (var face:type.options(0)) {
                var gear=shield(type,face);
                var restored=ItemStack.parse(registry,gear.save(registry)).orElseThrow();
                var parts=Equipment.parts(restored);
                t.assertTrue(parts.size()==3 && parts.getFirst().is(face.getItem()) && forStack(restored)==type,"lost "+type+" "+face);
                parts.set(0,Fittings.core("diamond_shield"));
                var changed=Equipment.withParts(restored,parts);
                t.assertTrue(forStack(changed)==type && Equipment.parts(changed).getFirst().is(parts.getFirst().getItem()),
                        "changed profile during swap "+type);
            }
        }
        t.succeed();
    }

    @GameTest(template="empty")
    public static void directionalBlockCostAndMovement(GameTestHelper t) {
        var p=new FakePlayer(t.getLevel(),new GameProfile(UUID.randomUUID(),"tas-angles")) {
            void raise(ItemStack shield) {
                stopUsingItem();
                setItemInHand(InteractionHand.MAIN_HAND,shield);
                tickCount+=30;
                startUsingItem(InteractionHand.MAIN_HAND);
                for (int n=0;n<12;n++) updateUsingItem(getUseItem());
                Combat.tick(new PlayerTickEvent.Post(this));
            }
            LivingShieldBlockEvent hit(double degrees) {
                var arrow=EntityType.ARROW.create(level());
                double angle=Math.toRadians(degrees);
                arrow.setPos(position().add(Math.sin(angle),1,Math.cos(angle)));
                var source=damageSources().arrow(arrow,null);
                return NeoForge.EVENT_BUS.post(new LivingShieldBlockEvent(this,new DamageContainer(source,4),isDamageSourceBlocked(source)));
            }
        };
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(t.absolutePos(new BlockPos(2,1,2)).getBottomCenter());
        p.setYHeadRot(0);
        PlayerState.setSkill(p,"defense",25);
        double speed=p.getAttributeValue(Attributes.MOVEMENT_SPEED);
        p.raise(shield(ROUND_SHIELD,Fittings.core("shield")));
        float before=Combat.stamina(p);
        t.assertTrue(p.hit(0).getBlocked() && Math.abs(before-Combat.stamina(p)-2.88)<.01 && !p.hit(80).getBlocked(),
                "round precision window or arc");
        t.assertTrue(p.getAttributeValue(Attributes.MOVEMENT_SPEED)>speed,"round handling");
        p.raise(shield(SHIELD,Fittings.core("shield")));
        t.assertTrue(p.hit(80).getBlocked() && !p.hit(100).getBlocked(),"kite hemisphere");
        p.raise(shield(TOWER_SHIELD,Fittings.core("shield")));
        var side=p.hit(100);
        t.assertTrue(side.getBlocked() && side.shieldDamage()<4 && !p.hit(130).getBlocked(),"tower defense");
        t.assertTrue(p.getAttributeValue(Attributes.MOVEMENT_SPEED)<speed,"tower burden");
        p.stopUsingItem();
        Combat.tick(new PlayerTickEvent.Post(p));
        t.assertTrue(p.getAttributeValue(Attributes.MOVEMENT_SPEED)==speed && !p.hit(100).getBlocked(),"stale guard");
        t.succeed();
    }

    @GameTest(template="empty")
    public static void newDurabilityPlansRespectCustomParts(GameTestHelper t) {
        var p=AssemblyInputs.artisan(t,"tas-bow-plan");
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        var bow=Fittings.core("steel_bow");
        var parts=List.of(bow,new ItemStack(Items.STICK),new ItemStack(Items.STRING));
        t.assertTrue(AssemblyPlan.save(p,BOW,parts),"save");
        var input=AssemblyPlan.load(p,BOW);
        t.assertTrue(ItemStack.matches(input.getFirst(),bow) && bow.getMaxDamage()==650,"fresh maximum durability");
        for (int i=0;i<3;i++) p.getInventory().setItem(9+i,parts.get(i).copy());
        t.assertTrue(AssemblyPlan.prepare(p,BOW,input).count()==1,"fresh core skipped");
        p.getInventory().getItem(9).setDamageValue(1);
        t.assertTrue(AssemblyPlan.prepare(p,BOW,input).count()==0,"worn core consumed");
        p.getInventory().setItem(9,new ItemStack(bow.getItem()));
        t.assertTrue(AssemblyPlan.prepare(p,BOW,input).count()==1,"clean legacy core skipped");
        p.getInventory().getItem(9).set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("Reserved"));
        t.assertTrue(AssemblyPlan.prepare(p,BOW,input).count()==0,"reserved legacy core consumed");
        t.succeed();
    }

    @GameTest(template="empty")
    public static void storageAssemblyAndPaidExpansion(GameTestHelper t) {
        var at=new BlockPos(2,1,2);
        t.setBlock(at,Materials.ASSEMBLY_TABLE.get());
        var p=AssemblyInputs.artisan(t,"tas-bags");
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(t.absolutePos(at.south()).getBottomCenter());
        for (var type:List.of(BACKPACK,BELT)) {
            var inv=p.getInventory();
            inv.clearContent();
            var menu=AssemblyInputs.open(t,at,p);
            t.assertTrue(menu.clickMenuButton(p,menu.request(templateButton(type))),"template selection");
            var leather=new ItemStack(Items.RABBIT_HIDE);
            inv.setItem(9,leather.copy());
            inv.setItem(10,type.options(1).getFirst());
            inv.setItem(11,new ItemStack(Items.STRING));
            AssemblyInputs.shift(p,9,10,11);
            int base=type==BELT?4:9;
            t.assertTrue(menu.ready() && menu.clickMenuButton(p,menu.confirmationRequest()),"assemble "+type);
            var product=inv.getItem(0);
            t.assertTrue(Accessories.capacity(product)==base && Accessories.mainMaterial(product).is(Items.RABBIT_HIDE),"material");
            t.assertTrue(menu.clickMenuButton(p,menu.request(HONE_TAB)),"enter reinforcement");
            AssemblyInputs.shift(p,0);
            t.assertFalse(menu.ready(),"free upgrade");
            inv.setItem(12,new ItemStack(Items.RABBIT_HIDE,20));
            menu.broadcastChanges();
            int max=type==BELT?8:27;
            for (int n=base;n<max;n++) {
                int request=menu.confirmationRequest();
                t.assertTrue(menu.clickMenuButton(p,request) && !menu.clickMenuButton(p,request),"replay "+n);
                t.assertTrue(Accessories.capacity(menu.getSlot(INPUT).getItem())==n+1
                        && inv.getItem(12).getCount()==20+base-n-1,"wrong payment "+n);
            }
            t.assertTrue(!menu.ready() && !menu.clickMenuButton(p,menu.confirmationRequest()),"cap");
            p.closeContainer();
        }
        t.succeed();
    }
}
