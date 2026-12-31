package dev.theancientsouls.golden.gear;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.*;
import dev.theancientsouls.golden.GoldenSovereign;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.realms.RealmRunes;
import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.armortrim.*;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.entity.EquipmentSlot.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class RoyalGearTests {
    private static FakePlayer player(GameTestHelper t) {
        var player=new FakePlayer(t.getLevel(),new GameProfile(UUID.randomUUID(),"RoyalCheck"));
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static ItemStack armor(String name,boolean heavy) {
        return Equipment.assemble(Fittings.core(name),heavy ? Materials.HARD_HORN.toStack() : new ItemStack(Items.STICK),
                new ItemStack(Items.STRING));
    }

    @GameTest(template="empty",batch="royal_gear")
    public static void goldCoreOnly(GameTestHelper t) {
        var player=player(t);
        var regs=player.registryAccess();
        var alloys=net.minecraft.tags.TagKey.create(Registries.ITEM,ResourceLocation.fromNamespaceAndPath(MOD_ID,"gold_alloys"));
        t.assertTrue(!RoyalGear.INGOT.toStack().is(alloys) && !new ItemStack(Items.GOLD_INGOT).is(alloys),
                "royal or pure ingot in alloys");
        for (var mat:List.of("white_gold","red_gold","violet_gold","dark_gold","royal")) {
            if (!mat.equals("royal")) {
                var item=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,mat+"_ingot"));
                t.assertTrue(new ItemStack(item).is(alloys) && ArmorSets.goldKind(mat)==ArmorSets.GoldKind.ALLOY,
                        "gold alloy classification "+mat);
            }
            var stack=armor(mat+"_chestplate",true);
            stack.set(DataComponents.TRIM,new ArmorTrim(regs.registryOrThrow(Registries.TRIM_MATERIAL).getHolderOrThrow(TrimMaterials.GOLD),
                    regs.registryOrThrow(Registries.TRIM_PATTERN).getHolderOrThrow(TrimPatterns.SENTRY)));
            player.setItemSlot(CHEST,stack);
            t.assertTrue(ArmorSets.piece(stack).active() && !PiglinAi.isWearingGold(player),"alloy or trim passed "+mat);
            for (boolean heavy:List.of(false,true)) {
                var helmet=armor("golden_helmet",heavy);
                player.setItemSlot(HEAD,helmet);
                t.assertTrue(PiglinAi.isWearingGold(player),"gold mixed with "+mat);
                helmet.setDamageValue(helmet.getMaxDamage()-1);
                t.assertTrue(!PiglinAi.isWearingGold(player),"broken gold passed");
                player.setItemSlot(HEAD,ItemStack.EMPTY);
                t.assertTrue(!PiglinAi.isWearingGold(player),"removed gold passed");
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="royal_gear")
    public static void tyrannyConversion(GameTestHelper t) {
        var world=t.getLevel();
        var p=player(t);
        PlayerState.setSkill(p,"defense",40);
        p.setItemSlot(HEAD,armor("royal_helmet",false));
        t.assertTrue(RoyalGear.tyranny(p)==0,"single crown counted");
        p.setItemSlot(CHEST,armor("royal_chestplate",true));
        p.setItemSlot(FEET,armor("iron_boots",false));
        // 4+10+2 plate, 3+4+0 toughness. External attribute buffs are excluded.
        float pair=23*.06f;
        t.assertTrue(Math.abs(RoyalGear.tyranny(p)-pair)<.001,"mixed two-piece conversion "+RoyalGear.tyranny(p));
        var boost=new AttributeModifier(ResourceLocation.fromNamespaceAndPath(MOD_ID,"armor_test"),15,AttributeModifier.Operation.ADD_VALUE);
        p.getAttribute(Attributes.ARMOR).addTransientModifier(boost);
        p.getAttribute(Attributes.ARMOR_TOUGHNESS).addTransientModifier(boost);
        t.assertTrue(Math.abs(RoyalGear.tyranny(p)-pair)<.001,"temporary attributes converted");
        p.setItemSlot(LEGS,armor("royal_leggings",true));
        var boots=armor("royal_boots",false);
        p.setItemSlot(FEET,boots);
        float full=(26+14)*.12f;
        t.assertTrue(Math.abs(RoyalGear.tyranny(p)-full)<.001,"four pieces added instead of replacing pair");
        var victim=EntityType.COW.create(world);
        float before=victim.getHealth();
        t.assertTrue(victim.hurt(world.damageSources().playerAttack(p),2)
                && Math.abs(before-victim.getHealth()-2-full)<.001,"melee bonus not applied once "+(before-victim.getHealth()));
        var arrow=new Arrow(world,p,new ItemStack(Items.ARROW),null);
        victim=EntityType.COW.create(world);
        before=victim.getHealth();
        t.assertTrue(victim.hurt(world.damageSources().arrow(arrow,p),2) && before-victim.getHealth()==2,"ranged tyranny");
        boots.setDamageValue(boots.getMaxDamage()-1);
        t.assertTrue(Math.abs(RoyalGear.tyranny(p)-33*.06f)<.001,"broken boots still contributed");
        p.setItemSlot(LEGS,ItemStack.EMPTY);
        p.setItemSlot(CHEST,ItemStack.EMPTY);
        t.assertTrue(RoyalGear.tyranny(p)==0,"removed set retained bonus");
        t.succeed();
    }

    @GameTest(template="empty",batch="royal_gear")
    public static void sovereignPayout(GameTestHelper t) {
        var level=t.getLevel();
        var drops=new ArrayList<ItemEntity>();
        int books=0;
        for (int i=1;i<=24;i++) {
            var boss=GoldenSovereign.TYPE.get().create(level);
            boss.getRandom().setSeed(i);
            drops.clear();
            boss.captureDrops(drops);
            RoyalGear.reward(boss);
            t.assertTrue(drops.isEmpty(),"paid alive boss");
            boss.setHealth(0);
            RoyalGear.reward(boss);
            RoyalGear.reward(boss);
            boss.captureDrops(null);
            int metal=0,book=0;
            for (var item:drops) {
                var stack=item.getItem();
                if (stack.is(RoyalGear.INGOT.get())) metal+=stack.getCount();
                else if (ItemStack.matches(stack,RoyalGear.book(level))) book++;
                else t.fail("finished gear or unexpected reward "+stack);
            }
            t.assertTrue(metal>=7 && metal<=9 && book<=1,"payout absent or repeated");
            books+=book;
        }
        t.assertTrue(books>0 && books<24,"exclusive book never or always drops");
        var key=level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(RoyalGear.CLEAVE);
        var owner=player(t);
        var recipient=player(t);
        var copy=RoyalGear.book(level);
        t.assertTrue(!RealmRunes.candidate(owner,key,15),"unlocked before possession");
        owner.getInventory().setItem(0,copy);
        RealmRunes.observe(owner,copy);
        t.assertTrue(RealmRunes.candidate(owner,key,0) && !RealmRunes.candidate(recipient,key,15),"learning not personal");
        recipient.getInventory().setItem(0,owner.getInventory().removeItemNoUpdate(0));
        RealmRunes.observe(recipient,copy);
        t.assertTrue(RealmRunes.knows(owner,key) && RealmRunes.knows(recipient,key),"gift failed");
        t.succeed();
    }

    @GameTest(template="empty",batch="royal_gear")
    public static void axeRecipeAndTransfer(GameTestHelper t) {
        var level=t.getLevel();
        var ingot=RoyalGear.INGOT.toStack();
        var grid=CraftingInput.of(3,2,List.of(ingot,ItemStack.EMPTY,ingot,ingot,ingot,ingot));
        var recipe=level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,grid,level).orElseThrow();
        var head=recipe.value().assemble(grid,level.registryAccess());
        t.assertTrue(EquipmentTemplate.forHead(head)==EquipmentTemplate.AXE && PartGrades.key(head).equals("royal"),
                "five ingots did not produce a royal axe head");
        var cleave=level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(RoyalGear.CLEAVE);
        head.enchant(cleave,1);
        var weapon=EquipmentTemplate.AXE.assemble(List.of(head,new ItemStack(Items.STICK),new ItemStack(Items.STRING)));
        t.assertTrue(Equipment.parts(weapon).size()==3 && weapon.getEnchantmentLevel(cleave)==1
                && !Equipment.isBattleAxe(weapon) && Equipment.skills(weapon).equals(List.of("attack","gathering")),
                "double silhouette changed axe template");
        var saved=weapon.copy();
        var newcomer=player(t);
        PlayerState.setSkill(newcomer,"attack",40);
        t.assertTrue(Equipment.deficit(newcomer,weapon)==10,"excess attack erased gathering deficit");
        PlayerState.setSkill(newcomer,"gathering",40);
        t.assertTrue(Equipment.deficit(newcomer,weapon)==0 && ItemStack.matches(saved,weapon),"traded item mutated");
        var target=EntityType.COW.create(level);
        target.getAttribute(Attributes.ARMOR).setBaseValue(20);
        newcomer.setItemSlot(MAINHAND,weapon);
        var source=level.damageSources().playerAttack(newcomer);
        var control=EntityType.COW.create(level);
        control.getAttribute(Attributes.ARMOR).setBaseValue(20);
        t.assertTrue(target.hurt(source,2),"axe missed");
        newcomer.setItemSlot(MAINHAND,ItemStack.EMPTY);
        t.assertTrue(control.hurt(source,7) && Math.abs(target.getHealth()-control.getHealth())<.001,
                "royal cleave not added before armour");
        t.succeed();
    }
}
