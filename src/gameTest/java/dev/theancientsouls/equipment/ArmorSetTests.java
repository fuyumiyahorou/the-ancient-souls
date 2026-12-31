package dev.theancientsouls.equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.trauma.Trauma;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.armortrim.ArmorTrim;
import net.minecraft.world.item.armortrim.TrimMaterials;
import net.minecraft.world.item.armortrim.TrimPatterns;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.entity.EquipmentSlot.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class ArmorSetTests {
    private static final String BATCH="armor_sets";
    private ArmorSetTests() {}

    private static FakePlayer wearer(GameTestHelper test) {
        return new FakePlayer(test.getLevel(),new GameProfile(UUID.randomUUID(),"SuitCheck"));
    }

    private static ItemStack armor(String name,boolean heavy) {
        return Equipment.assemble(Fittings.core(name),heavy ? Materials.HARD_HORN.toStack() : Items.STICK.getDefaultInstance(),
                Items.LEATHER.getDefaultInstance());
    }

    @GameTest(template="empty",batch=BATCH)
    public static void everyPlateAndFrame(GameTestHelper t) {
        var ids=new HashSet<Item>();
        var families=new HashSet<String>();
        var armorTag=TagKey.create(Registries.ITEM,ResourceLocation.withDefaultNamespace("enchantable/armor"));
        var frames=List.of(Items.STICK.getDefaultInstance(),Items.BAMBOO.getDefaultInstance(),Items.BONE.getDefaultInstance(),
                Materials.HARD_HORN.toStack(),WeaponGrip.create("steel_grip"),WeaponGrip.create("frost_iron_grip"));
        int combinations=0;
        for (var template : List.of(EquipmentTemplate.HELMET,EquipmentTemplate.CHESTPLATE,
                EquipmentTemplate.LEGGINGS,EquipmentTemplate.BOOTS)) {
            for (var core : template.options(0)) {
                for (int i=0;i<frames.size();i++) {
                    boolean heavy=i>=3;
                    // Raw three-part builds mimic legacy stacks without an explicit blueprint.
                    var stack=Equipment.assemble(core,frames.get(i),Items.STRING.getDefaultInstance());
                    t.assertTrue(!stack.has(Equipment.HEAVY_PLATE.get()),"legacy fixture has weight");
                    var piece=ArmorSets.piece(stack);
                    t.assertTrue(stack.is(armorTag) && stack.getItem() instanceof ArmorItem
                            && piece.active() && piece.frameActive() && piece.heavy()==heavy
                            && piece.dodgeDelta()==(heavy ? 1 : -1)
                            && piece.material().equals(Fittings.materialKey(core)),
                            "armor tag, material or weight "+core+" frame "+frames.get(i));
                    var item=(ArmorItem)stack.getItem();
                    var defense=LocalArmor.describe(null,stack,item.getEquipmentSlot());
                    t.assertTrue(defense.plate()==item.getDefense() && defense.lining()==0
                            && defense.toughness()==item.getToughness()+(heavy ? 1 : 0),"frame protection "+core);
                    ids.add(item);
                    families.add(piece.material());
                    combinations++;
                }
            }
        }
        t.assertTrue(combinations==486 && ids.size()==81 && families.size()==21 && families.contains("royal")
                && families.contains("regal")
                && families.contains("turtle") && ArmorSets.bonus("turtle",2)==0,"armor matrix "+ids.size()+" "+families);
        t.succeed();
    }

    @GameTest(template="empty",batch="armor_blueprints")
    public static void plateKeepsWeightAndWear(GameTestHelper t) {
        var registry = t.getLevel().registryAccess();
        var stand = new net.minecraft.world.entity.decoration.ArmorStand(t.getLevel(),0,120,0);
        var trim = new ArmorTrim(registry.registryOrThrow(Registries.TRIM_MATERIAL).getHolderOrThrow(TrimMaterials.GOLD),
                registry.registryOrThrow(Registries.TRIM_PATTERN).getHolderOrThrow(TrimPatterns.SENTRY));
        for (boolean heavy : List.of(true,false)) {
            var legacy = armor("iron_chestplate",heavy);
            legacy.setDamageValue(33);
            legacy.set(DataComponents.TRIM,trim);
            var parts = Equipment.parts(legacy);
            parts.set(1,heavy ? new ItemStack(Items.STICK) : Materials.HARD_HORN.toStack());
            var refit = Equipment.withParts(legacy,parts);
            var loaded = ItemStack.parse(registry,refit.save(registry)).orElseThrow();
            t.assertTrue(ArmorSets.piece(loaded).heavy()==heavy && loaded.getDamageValue()==33
                    && trim.equals(loaded.get(DataComponents.TRIM)), "old refit changed weight, trim or wear");
            stand.setItemSlot(CHEST,loaded);
            stand.tick();
            for (var attribute : List.of(Attributes.KNOCKBACK_RESISTANCE,Attributes.EXPLOSION_KNOCKBACK_RESISTANCE))
                t.assertTrue(Math.abs(stand.getAttributeValue(attribute)-(heavy?.025:0))<.0001,"weight resistance");
            loaded.setDamageValue(loaded.getMaxDamage()-1);
            stand.tick();
            t.assertTrue(stand.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE)==0
                    && stand.getAttributeValue(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE)==0,"broken knockback");
            stand.setItemSlot(CHEST,ItemStack.EMPTY);
            stand.tick();
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="armor_blueprints")
    public static void connectorWearIndependent(GameTestHelper t) {
        int checked=0;
        for (var type : EquipmentTemplate.values()) if (type.armor()) {
            for (var core : type.options(0)) for (var frame : type.options(1)) {
                boolean heavy = type!=type.coreTemplate();
                var plate = type.assemble(List.of(core,frame,new ItemStack(Items.STRING)));
                var parts = Equipment.parts(plate);
                var connector = parts.get(1);
                int chance = switch (PartGrades.key(frame)) {
                    case "stick" -> 4;
                    case "bone" -> 8;
                    case "bamboo" -> 2;
                    case "hard_horn" -> 10;
                    case "steel" -> 12;
                    case "frost_iron" -> 14;
                    default -> throw new IllegalArgumentException("connector "+frame);
                };
                connector.setDamageValue(connector.getMaxDamage()-1);
                t.assertTrue(FittingWear.wear(parts,1,t.getLevel(),null)==chance && Equipment.inactive(connector)
                        && FittingWear.wear(parts,1,t.getLevel(),null)==0,"preservation "+type+" "+frame);
                var broken = Equipment.withParts(plate,parts);
                Fittings.wear(broken,3,t.getLevel(),null);
                var restored = type.assemble(Equipment.parts(broken));
                var view = ArmorSets.piece(restored);
                t.assertTrue(view.active() && !view.frameActive() && view.heavy()==heavy
                        && view.dodgeDelta()==(heavy?1:-1) && view.toughnessBonus()==(heavy?1:0)
                        && restored.getDamageValue()==3 && Equipment.parts(restored).get(2).getDamageValue()==5,
                        "wear, weight or repair loophole "+core+" "+frame);
                checked++;
            }
        }
        t.assertTrue(checked==972,"connector matrix "+checked);
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void replacementMixedAndBroken(GameTestHelper t) {
        var p=wearer(t);
        var health=p.getAttributeValue(Attributes.MAX_HEALTH);
        var chest=armor("iron_chestplate",true);
        var head=armor("iron_helmet",false);
        var lookup=p.registryAccess();
        head.set(DataComponents.TRIM,new ArmorTrim(lookup.registryOrThrow(Registries.TRIM_MATERIAL).getHolderOrThrow(TrimMaterials.GOLD),
                lookup.registryOrThrow(Registries.TRIM_PATTERN).getHolderOrThrow(TrimPatterns.SENTRY)));
        p.setItemSlot(HEAD,head);
        p.setItemSlot(CHEST,chest);
        p.setItemSlot(LEGS,armor("leather_leggings",true));
        p.setItemSlot(FEET,armor("leather_boots",false));
        var mixed=ArmorSets.inspect(p);
        t.assertTrue(mixed.count("iron")==2 && mixed.tier("leather")==2 && mixed.total()==5
                && mixed.dodgeDelta()==-1 && Arrays.equals(ArmorSets.temporary(p),new int[]{1,1,1,1,1,0}),
                "2+2 mixed trim, dodge or remainder");
        p.setItemSlot(LEGS,armor("iron_leggings",false));
        t.assertTrue(ArmorSets.inspect(p).total()==3 && ArmorSets.inspect(p).tier("iron")==2,"three pieces");
        p.setItemSlot(FEET,armor("iron_boots",false));
        t.assertTrue(ArmorSets.inspect(p).total()==8 && ArmorSets.inspect(p).tier("iron")==4
                && ArmorSets.inspect(p).dodgeDelta()==-2,"full set stacked with pair");
        var worn=Equipment.parts(chest);
        for (int n : new int[]{1,2}) worn.get(n).setDamageValue(worn.get(n).getMaxDamage());
        var broken=Equipment.withParts(chest,worn);
        p.setItemSlot(CHEST,broken);
        var inactive=ArmorSets.inspect(p);
        t.assertTrue(inactive.total()==8 && inactive.chest().active() && !inactive.chest().frameActive()
                && inactive.dodgeDelta()==-2 && inactive.chest().toughnessBonus()==1
                && LocalArmor.describe(p,broken,CHEST).liningBroken()
                && LocalArmor.describe(p,broken,CHEST).lining()==0,"broken support dropped core or retained bonuses");
        chest.setDamageValue(chest.getMaxDamage()-1);
        p.setItemSlot(CHEST,chest);
        t.assertTrue(ArmorSets.inspect(p).count("iron")==3 && ArmorSets.inspect(p).total()==3
                && LocalArmor.reduction(p,CHEST)==0,"broken plate counted");
        var quote=AnvilRepairs.options(chest,new ItemStack(Items.IRON_INGOT,2)).getFirst();
        p.setItemSlot(CHEST,quote.result());
        t.assertTrue(quote.index()==0 && quote.after()>0 && ArmorSets.inspect(p).total()==8,"repair lost set");
        p.setItemSlot(CHEST,Items.ELYTRA.getDefaultInstance());
        t.assertTrue(ArmorSets.inspect(p).total()==3 && ArmorSets.inspect(p).tier("iron")==2,"elytra counted");
        p.setItemSlot(CHEST,head.copy());
        t.assertTrue(ArmorSets.inspect(p).count("iron")==3,"misplaced helmet counted");
        for (var slot : List.of(HEAD,CHEST,LEGS,FEET)) p.setItemSlot(slot,ItemStack.EMPTY);
        Trauma.reconcile(p);
        t.assertTrue(ArmorSets.inspect(p).total()==0 && ArmorSets.inspect(p).dodgeDelta()==0
                && p.getAttributeValue(Attributes.MAX_HEALTH)==health,"ghost set modifier");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void localToughnessAndSkill(GameTestHelper t) {
        var p=wearer(t);
        var chest=armor("steel_chestplate",true);
        p.setItemSlot(CHEST,chest);
        p.setItemSlot(HEAD,armor("steel_helmet",false));
        var novice=LocalArmor.describe(p,chest,CHEST);
        float expected=((ArmorItem)chest.getItem()).getToughness()+1.5f;
        t.assertTrue(novice.efficiency()<100 && Math.abs(novice.toughness()-expected*novice.efficiency()/100)<.001
                && ArmorSets.inspect(p).total()==3,"novice penalty affected count or missed toughness");
        PlayerState.setSkill(p,"defense",32);
        t.assertTrue(LocalArmor.describe(p,chest,CHEST).toughness()==expected,"steel pair");
        p.setItemSlot(LEGS,armor("steel_leggings",true));
        p.setItemSlot(FEET,armor("steel_boots",false));
        t.assertTrue(LocalArmor.describe(p,chest,CHEST).toughness()==expected+.5f
                && ArmorSets.inspect(p).total()==8,"sturdy tier did not replace pair");
        p.setItemSlot(FEET,armor("iron_boots",false));
        t.assertTrue(LocalArmor.describe(p,p.getItemBySlot(FEET),FEET).toughness()==0,"steel leaked onto iron");
        t.succeed();
    }
}
