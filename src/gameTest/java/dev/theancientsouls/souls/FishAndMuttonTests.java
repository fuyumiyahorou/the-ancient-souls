package dev.theancientsouls.souls;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class FishAndMuttonTests {
    private static final int SEEDS=256;
    private enum Heat { NONE, BURNING, FIRE_ASPECT }

    @GameTest(template="empty",batch="fish_and_mutton")
    public static void piranhaSalmon(GameTestHelper t) {
        verify(t,"river_piranha",Items.SALMON,Items.COOKED_SALMON,1,4);
    }

    @GameTest(template="empty",batch="fish_and_mutton")
    public static void sharkCod(GameTestHelper t) {
        verify(t,"reef_shark",Items.COD,Items.COOKED_COD,3,6);
    }

    @GameTest(template="empty",batch="fish_and_mutton")
    public static void thornhornMutton(GameTestHelper t) {
        verify(t,"thornhorn",Items.MUTTON,Items.COOKED_MUTTON,2,5);
    }

    private static void equip(GameTestHelper t,Player hunter,Heat heat,int looting) {
        var registry=t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var fire=registry.getHolderOrThrow(Enchantments.FIRE_ASPECT);
        var loot=registry.getHolderOrThrow(Enchantments.LOOTING);
        var blade=Equipment.parts(Equipment.create("sword","iron")).getFirst();
        var guard=Equipment.guard("iron");
        if (looting>0) blade.enchant(loot,looting);
        if (heat==Heat.FIRE_ASPECT) guard.enchant(fire,1);
        var sword=EquipmentTemplate.SWORD.assemble(List.of(blade,new ItemStack(Items.STICK),guard,new ItemStack(Items.STRING)));
        hunter.setItemInHand(InteractionHand.MAIN_HAND,sword);
        var active=hunter.getMainHandItem().getAllEnchantments(registry.asLookup());
        t.assertTrue(!sword.isEmpty() && fire.is(EnchantmentTags.SMELTS_LOOT)
                && active.getLevel(fire)==(heat==Heat.FIRE_ASPECT?1:0)
                && EnchantmentHelper.getEnchantmentLevel(loot,hunter)==looting,
                "inactive sword enchantments "+heat+" looting "+looting+" "+active);
    }

    private static int count(List<ItemStack> stacks,Item item) {
        return stacks.stream().filter(stack->stack.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private static void verify(GameTestHelper t,String species,Item raw,Item cooked,int basicMax,int cap) {
        var level=t.getLevel();
        var hunter=t.makeMockPlayer(GameType.SURVIVAL);
        var type=BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID,species)).orElseThrow();
        var table=level.getServer().reloadableRegistries().getLootTable(type.getDefaultLootTable());
        t.assertTrue(table!=LootTable.EMPTY,"missing "+species+" loot table");
        var horn=BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID,"hard_horn")).orElseThrow();
        var sinew=BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID,"sinew")).orElseThrow();
        var baseline=new int[SEEDS];
        var unheated=new int[SEEDS];
        // VI can exceed every species' cap even from a base count of one. Reaching the maximum while
        // never crossing it exercises the table's explicit limit, not just vanilla Looting III.
        for (int looting:new int[]{0,6}) for (Heat heat:Heat.values()) {
            equip(t,hunter,heat,looting);
            var victim=(Mob)type.create(level);
            victim.setPos(t.absolutePos(new BlockPos(2,2,2)).getBottomCenter());
            if (heat==Heat.BURNING) victim.igniteForSeconds(6);
            t.assertTrue(victim.isOnFire()==(heat==Heat.BURNING),"invalid victim state "+species+" "+heat);
            var context=new LootParams.Builder(level)
                    .withParameter(LootContextParams.THIS_ENTITY,victim)
                    .withParameter(LootContextParams.ORIGIN,victim.position())
                    .withParameter(LootContextParams.DAMAGE_SOURCE,level.damageSources().playerAttack(hunter))
                    .withParameter(LootContextParams.LAST_DAMAGE_PLAYER,hunter)
                    .withParameter(LootContextParams.ATTACKING_ENTITY,hunter)
                    .withParameter(LootContextParams.DIRECT_ATTACKING_ENTITY,hunter)
                    .create(LootContextParamSets.ENTITY);
            int upper=looting==0?basicMax:cap;
            var seen=new boolean[upper+1];
            for (int i=0;i<SEEDS;i++) {
                long seed=(i+1L)*0x9E3779B97F4A7C15L;
                var drops=table.getRandomItems(context,seed);
                int amount=count(drops,heat==Heat.NONE?raw:cooked);
                int opposite=count(drops,heat==Heat.NONE?cooked:raw);
                String scenario=species+" "+heat+" looting="+looting+" seed="+seed;
                t.assertTrue(opposite==0 && amount>=1 && amount<=upper,"food type or count "+scenario+" "+drops);
                seen[amount]=true;
                if (heat==Heat.NONE) unheated[i]=amount;
                else t.assertTrue(amount==unheated[i],"heat changed yield "+scenario);
                if (looting==0) baseline[i]=amount;
                else t.assertTrue(amount>=baseline[i],"looting reduced yield "+scenario);
                if (raw==Items.MUTTON) {
                    int tendons=count(drops,sinew);
                    t.assertTrue(count(drops,horn)==1 && tendons>=1 && tendons<=2,"non-food reward changed "+scenario);
                }
            }
            for (int n=1;n<=upper;n++)
                t.assertTrue(seen[n],"missing yield "+n+" "+species+" "+heat+" looting="+looting+" "+Arrays.toString(seen));
        }
        t.succeed();
    }
}
