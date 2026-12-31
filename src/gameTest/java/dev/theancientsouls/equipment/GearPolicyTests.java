package dev.theancientsouls.equipment;

import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.enchant.EnchantmentGrid;
import dev.theancientsouls.materials.Materials;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Equipment.MOD)
@PrefixGameTestTemplate(false)
public final class GearPolicyTests {
    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Equipment.MOD,path);
    }

    private static boolean book(GameTestHelper t, ItemStack result, String family) {
        var key=t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(id("advanced_"+family)).orElseThrow();
        return result.is(Items.ENCHANTED_BOOK) && result.get(DataComponents.STORED_ENCHANTMENTS).getLevel(key)==1;
    }

    @GameTest(template="empty", batch="gear_sources")
    public static void apprenticeAndMasterTrades(GameTestHelper t) {
        var smith=VillagerProfession.WEAPONSMITH;
        var armor=VillagerProfession.ARMORER;
        trade(t,smith,2,GuardTrades.KNIFE,4,Equipment.head("dagger","bronze"));
        trade(t,smith,3,GuardTrades.SPEAR,5,Equipment.head("spear","iron"));
        trade(t,armor,1,GuardTrades.LIGHT,2,new ItemStack(Items.BAMBOO,4));
        trade(t,armor,3,GuardTrades.HEAVY,6,WeaponGrip.create("steel_grip"));
        trade(t,VillagerProfession.LEATHERWORKER,2,GuardTrades.SINEW,3,Materials.SINEW.toStack());
        trade(t,VillagerProfession.LIBRARIAN,5,GuardTrades.BOOK,28,ItemStack.EMPTY);
        for (var item:List.of(Items.CHAINMAIL_HELMET,Items.CHAINMAIL_CHESTPLATE,Items.CHAINMAIL_LEGGINGS,Items.CHAINMAIL_BOOTS)) {
            var offer=new MerchantOffer(new ItemCost(Items.EMERALD,2),new ItemStack(item),3,1,.1f);
            t.assertTrue(PartGrades.key(offer.getResult()).equals("chainmail")
                    && ItemStack.matches(offer.getResult(),offer.assemble()), "chainmail trade "+item);
        }
        t.succeed();
    }

    private static void trade(GameTestHelper t,VillagerProfession profession,int level,VillagerTrades.ItemListing listing,
                              int cost,ItemStack expected) {
        var pool=VillagerTrades.TRADES.get(profession).get(level);
        t.assertTrue(Arrays.stream(pool).filter(o->o==listing).count()==1,"missing or repeated offer "+expected);
        var seller=EntityType.VILLAGER.create(t.getLevel());
        var offer=listing.getOffer(seller,seller.getRandom());
        var payment=new ItemStack(Items.EMERALD,cost);
        var extra=expected.isEmpty()?new ItemStack(Items.BOOK):ItemStack.EMPTY;
        t.assertTrue(offer!=null && ItemStack.matches(offer.getResult(),offer.assemble())
                && (expected.isEmpty()?book(t,offer.assemble(),"efficiency"):ItemStack.matches(offer.assemble(),expected))
                && !offer.take(payment.copyWithCount(cost-1),extra.copy())
                && offer.take(payment,extra) && payment.isEmpty() && extra.isEmpty(),"incorrect trade "+expected);
    }

    @GameTest(template="empty", batch="gear_sources")
    public static void cacheSamples(GameTestHelper t) {
        var world=t.getLevel();
        var restricted=java.util.regex.Pattern.compile(
                "(core_)?(frost_iron|ember_steel|violet_steel|dark_steel|(white|red|violet|dark)_gold)_.*"
                +"|flame_gland|frost_marrow|storm_sac|umbral_marrow");
        var context=new LootParams.Builder(world).withParameter(LootContextParams.ORIGIN,BlockPos.ZERO.getCenter())
                .create(LootContextParamSets.CHEST);
        var sources=Map.of(
                "dungeon_supplies",Set.of("bone","bronze_dagger_blade","copper_spear_head","hard_horn","sinew","short_grip","long_shaft"),
                "tomb_ossuary",Set.of("steel_dagger_blade","steel_short_grip","steel_grip"),
                "foundry_slag",Set.of("steel_spear_head","steel_grip","steel_long_shaft"),
                "sky_crossing",Set.of("enchanted_book"));
        for (var source:sources.entrySet()) {
            var table=world.getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,
                    id("chests/"+source.getKey())));
            Map<String,Integer> seen=new HashMap<>();
            for (long seed=1;seed<=1024;seed++) {
                int extras=0,flux=0;
                for (var stack:table.getRandomItems(context,seed)) {
                    t.assertTrue(!GearPolicy.disabled(stack)&&!Equipment.isEquipment(stack),"whole gear in chest "+stack);
                    if (stack.is(Materials.FROST_FLUX.get())) flux+=stack.getCount();
                    String item=BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
                    t.assertTrue(!restricted.matcher(item).matches(),"restricted chest item "+item);
                    if (!source.getValue().contains(item)) continue;
                    if (item.equals("enchanted_book")) t.assertTrue(book(t,stack,"unbreaking"),"wrong crossing book");
                    seen.merge(item,stack.getCount(),Integer::sum);
                    extras+=stack.getCount();
                }
                t.assertTrue(extras<=1,"duplicate supplementary draw");
                if (source.getKey().equals("tomb_ossuary") || source.getKey().equals("foundry_slag"))
                    t.assertTrue(flux>=1 && flux<=2,"wrong flux count "+flux);
            }
            System.out.println("TAS_GEAR_CHEST seeds=1..1024 "+source.getKey()+" "+seen);
            t.assertTrue(seen.keySet().equals(source.getValue()),"missing supplies "+source);
        }
        t.succeed();
    }

    @GameTest(template="empty", batch="gear_sources")
    public static void fittingsAndAdvancedRanks(GameTestHelper t) {
        var level=t.getLevel();
        var sharp=level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(id("advanced_sharpness")).orElseThrow();
        for (boolean elite:List.of(false,true)) {
            var mob=EntityType.WITHER_SKELETON.create(level);
            mob.getRandom().setSeed(77113);
            mob.getPersistentData().putBoolean(Elites.ELITE,elite);
            int spears=0,daggers=0,heavy=0,advanced=0;
            for(int i=0;i<256;i++) {
                mob.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.STONE_SWORD));
                mob.setItemSlot(EquipmentSlot.CHEST,new ItemStack(Items.IRON_CHESTPLATE));
                GearPolicy.outfit(new EntityJoinLevelEvent(mob,level,false));
                var weapon=mob.getMainHandItem();
                var armor=mob.getItemBySlot(EquipmentSlot.CHEST);
                var parts=Equipment.parts(weapon);
                t.assertTrue(GearPolicy.generated(weapon)&&GearPolicy.generated(armor)
                        && ArmorSets.piece(armor).frameActive()&&!parts.isEmpty(),"unusable loadout");
                if (ArmorSets.piece(armor).heavy()) heavy++;
                var kind=EquipmentTemplate.forParts(parts);
                if(kind==EquipmentTemplate.SPEAR) spears++;
                if(kind==EquipmentTemplate.DAGGER) daggers++;
                if(weapon.getEnchantmentLevel(sharp)>0) {
                    var blade=parts.getFirst();
                    t.assertTrue((kind==EquipmentTemplate.SPEAR||kind==EquipmentTemplate.DAGGER)
                            && blade.getTagEnchantments().getLevel(sharp)==1
                            && EnchantmentGrid.layout(blade,blade.getTagEnchantments()).containsKey(sharp),
                            "no recoverable rune");
                    advanced++;
                }
            }
            System.out.println("TAS_GEAR_OUTFIT seed=77113 n=256 elite="+elite+" spears="+spears+" daggers="+daggers
                    +" heavy="+heavy+" advancedSharpness="+advanced);
            t.assertTrue(spears>0&&daggers>0&&spears+daggers<256&&heavy>0&&heavy<256&&(advanced>0)==elite,
                    "incomplete issued equipment pool");
        }
        t.succeed();
    }

    @GameTest(template="empty", batch="gear_sources")
    public static void legacyMaceAndTrident(GameTestHelper t) {
        var world=t.getLevel();
        var p=t.makeMockPlayer(GameType.SURVIVAL);
        var cow=EntityType.COW.create(world);
        var registry=world.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        for(var item:List.of(Items.MACE,Items.TRIDENT)) {
            var key=registry.getHolderOrThrow(item==Items.MACE?Enchantments.DENSITY:Enchantments.LOYALTY);
            var old=new ItemStack(item);
            old.setDamageValue(17);
            old.set(DataComponents.CUSTOM_NAME,Component.literal("Old"));
            old.enchant(key,1);
            p.setItemInHand(InteractionHand.MAIN_HAND,old);
            var saved=old.copy();
            t.assertTrue(GearPolicy.disabled(old)&&old.getAttributeModifiers().modifiers().isEmpty()
                    && old.getEnchantmentLevel(key)==0&&old.getTagEnchantments().getLevel(key)==1
                    && NeoForge.EVENT_BUS.post(new AttackEntityEvent(p,cow)).isCanceled()
                    && NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickItem(p,InteractionHand.MAIN_HAND)).isCanceled()
                    && ItemStack.matches(saved,old),"legacy weapon active or changed "+old);
            var core=GearPolicy.replacement(old);
            t.assertTrue(core.is(Fittings.core(item==Items.MACE?"mace":"trident").getItem()),"wrong core");
            core.enchant(key,1);
            var fitted=Equipment.assemble(core,new ItemStack(Items.STICK),new ItemStack(Items.STRING));
            p.setItemInHand(InteractionHand.MAIN_HAND,fitted);
            t.assertTrue(!fitted.isEmpty() && !GearPolicy.disabled(fitted) && !Equipment.broken(fitted)
                    && fitted.getEnchantmentLevel(key)==1 && !fitted.getAttributeModifiers().modifiers().isEmpty()
                    && !NeoForge.EVENT_BUS.post(new AttackEntityEvent(p,cow)).isCanceled(),"unusable assembly "+fitted);
            fitted.setDamageValue(fitted.getMaxDamage()-1);
            t.assertTrue(NeoForge.EVENT_BUS.post(new AttackEntityEvent(p,cow)).isCanceled(),"worn weapon attacked");
        }
        t.succeed();
    }

    @GameTest(template="site", batch="gear_sources")
    public static void drownedWeaponPersistence(GameTestHelper t) {
        var level=t.getLevel();
        var original=EntityType.DROWNED.create(level);
        var old=new ItemStack(Items.TRIDENT);
        old.setDamageValue(47);
        original.setPos(t.absolutePos(new BlockPos(7,4,7)).getCenter());
        original.setItemSlot(EquipmentSlot.MAINHAND,old.copy());
        var drowned=EntityType.DROWNED.create(level);
        drowned.load(original.saveWithoutId(new CompoundTag()));
        GearPolicy.outfit(new EntityJoinLevelEvent(drowned,level,true));
        var cow=EntityType.COW.create(level);
        cow.setPos(drowned.position().add(0,0,4));
        var bounds=drowned.getBoundingBox().inflate(4);
        drowned.performRangedAttack(cow,1);
        t.assertTrue(ItemStack.matches(old,drowned.getMainHandItem())
                && level.getEntitiesOfClass(ThrownTrident.class,bounds,s->s.getOwner()==drowned).isEmpty(),"old trident fired");
        GearPolicy.outfit(new EntityJoinLevelEvent(original,level,false));
        var fitted=original.getMainHandItem();
        t.assertTrue(GearPolicy.generated(fitted) && EquipmentTemplate.forParts(Equipment.parts(fitted))==EquipmentTemplate.TRIDENT,
                "new trident not converted");
        original.performRangedAttack(cow,1);
        var shots=level.getEntitiesOfClass(ThrownTrident.class,bounds,s->s.getOwner()==original);
        t.assertTrue(shots.size()==1,"new trident failed to fire");
        shots.getFirst().discard();
        fitted.setDamageValue(fitted.getMaxDamage()-1);
        original.performRangedAttack(cow,1);
        t.assertTrue(level.getEntitiesOfClass(ThrownTrident.class,bounds,s->s.getOwner()==original).isEmpty(),"worn trident fired");
        t.succeed();
    }
}
