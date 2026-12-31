package dev.theancientsouls.abyss.fragment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.WorldPressure;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.abyss.fragment.FragmentPrizes.*;
import static dev.theancientsouls.abyss.fragment.SoulFragment.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class SoulFragmentTests {
    private static final String BATCH="abyss_fragment";

    private static BlockPos center(GameTestHelper t) {
        return t.absolutePos(new BlockPos(16,4,16)).atY(140);
    }

    private static Player target(GameTestHelper t,BlockPos pos) {
        var p=t.makeMockPlayer(GameType.SURVIVAL);
        p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        p.setHealth(p.getMaxHealth());
        p.setPos(pos.getBottomCenter());
        return p;
    }

    private static void step(SoulFragment boss,int count,Player... party) {
        var group=List.of(party);
        for (int i=0;i<count;i++) boss.fight.step(boss,(ServerLevel)boss.level(),group);
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void fragmentSweepAndCover(GameTestHelper t) {
        var level=t.getLevel();
        var center=center(t);
        var boss=create(level,center);
        var front=target(t,center.east(4));
        var behind=target(t,center.west(5));
        var absent=target(t,center.east(5));
        step(boss,17,front,behind);
        t.assertTrue(boss.phase()==1 && boss.action()==SWEEP && front.getHealth()==front.getMaxHealth(),"early sweep");
        step(boss,1,front,behind);
        t.assertTrue(front.getHealth()<front.getMaxHealth() && behind.getHealth()==behind.getMaxHealth()
                && absent.getHealth()==absent.getMaxHealth(),"sweep arc or party gate");
        var wall=center.south(3);
        var prior=level.getBlockState(wall);
        try {
            level.setBlock(wall,Blocks.STONE.defaultBlockState(),2);
            boss=create(level,center);
            boss.setHealth(boss.getMaxHealth()*.54f);
            var grounded=target(t,center.east(5));
            var jumping=target(t,center.west(5).above());
            var hidden=target(t,center.south(5));
            step(boss,29,grounded,jumping,hidden);
            t.assertTrue(boss.phase()==2 && boss.action()==PULSE && grounded.getHealth()==grounded.getMaxHealth(),
                    "incorrect wave or early hit");
            step(boss,5,grounded,jumping,hidden);
            t.assertTrue(grounded.getHealth()<grounded.getMaxHealth() && jumping.getHealth()==jumping.getMaxHealth()
                    && hidden.getHealth()==hidden.getMaxHealth() && level.getBlockState(wall).is(Blocks.STONE),
                    "wave bypassed cover, jump or terrain protection");
            boss=create(level,center);
            boss.setHealth(boss.getMaxHealth()*.28f);
            step(boss,35,jumping);
            jumping.setPos(center.west(5).getBottomCenter());
            step(boss,20,jumping);
            t.assertTrue(boss.phase()==3 && jumping.getHealth()<jumping.getMaxHealth(),"second wave absent");
        } finally {
            level.setBlock(wall,prior,2);
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void fragmentBoltsAndReset(GameTestHelper t) {
        var level=t.getLevel();
        var center=center(t);
        var boss=create(level,center);
        var right=target(t,center.east(10));
        var left=target(t,center.west(10));
        var south=target(t,center.south(10));
        var wall=center.south(5).above(2);
        var prior=level.getBlockState(wall);
        try {
            level.setBlock(wall,Blocks.STONE.defaultBlockState(),2);
            step(boss,17,right,left,south);
            t.assertTrue(boss.action()==VOLLEY && boss.fight.shots()==3,"missing multiplayer shots");
            left.setPos(center.north(10).getBottomCenter());
            step(boss,14,right,left,south);
            t.assertTrue(right.getHealth()<right.getMaxHealth() && left.getHealth()==left.getMaxHealth()
                    && south.getHealth()==south.getMaxHealth(),"homing bolt or wall penetration");
            step(boss,1);
            t.assertTrue(boss.fight.shots()==0 && boss.action()==0,"abandoned projectiles");
            step(boss,17,left);
            t.assertTrue(boss.fight.shots()==1,"single volley");
            boss.onRemovedFromLevel();
            t.assertTrue(boss.fight.shots()==0,"orphaned shot");
        } finally {
            level.setBlock(wall,prior,2);
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void partialPrismDeliverySurvivesReloadAndDeath(GameTestHelper t) {
        var level=t.getLevel().getServer().getLevel(AbyssGates.ABYSS);
        var boss=create(level,center(t));
        boss.setHealth(0);
        var p=recipient(level,"PrismFull");
        for (int i=0;i<36;i++) p.getInventory().setItem(i,new ItemStack(Items.STONE,64));
        p.getInventory().setItem(0,new ItemStack(PRISM.get(),63));
        award(boss,8,List.of(p,p));
        award(boss,8,List.of(p));
        t.assertTrue(p.getInventory().countItem(PRISM.get())==64
                && p.getInventory().countItem(Items.ENCHANTED_BOOK)==0,"partial insertion lost");
        var record=p.saveWithoutId(new CompoundTag());
        var after=new ServerPlayer(level.getServer(),level,p.getGameProfile(),ClientInformation.createDefault());
        after.load(record);
        after.getInventory().setItem(1,ItemStack.EMPTY);
        after.setHealth(0);
        deliver(after);
        t.assertTrue(after.getInventory().getItem(1).isEmpty(),"delivered to dead player");
        after.setHealth(10);
        deliver(after);
        t.assertTrue(after.getInventory().countItem(PRISM.get())==65,"wrong prism remainder");
        after.getInventory().setItem(2,ItemStack.EMPTY);
        deliver(after);
        after.getInventory().setItem(3,ItemStack.EMPTY);
        deliver(after);
        t.assertTrue(after.getInventory().countItem(PRISM.get())==65
                && after.getInventory().countItem(Items.ENCHANTED_BOOK)==1,"book lost or reward replayed");
        t.succeed();
    }

    private static ServerPlayer recipient(ServerLevel level,String name) {
        return new ServerPlayer(level.getServer(),level,new GameProfile(UUID.randomUUID(),name),ClientInformation.createDefault());
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void fragmentIdentityAndPersonalRewards(GameTestHelper t) {
        var home=t.getLevel();
        var abyss=home.getServer().getLevel(AbyssGates.ABYSS);
        t.assertTrue(abyss!=null,"missing abyss");
        var boss=create(abyss,center(t));
        double before=WorldPressure.adventurePoints(home);
        int count=WorldPressure.bossCount(home);
        t.assertTrue(!boss.isAddedToLevel() && !boss.getType().canSummon() && !boss.getType().canSerialize()
                && boss.getHealth()==boss.getMaxHealth() && Affinity.MYTH.matches(boss)
                && BossIdentities.of(boss)==null && !boss.hurt(abyss.damageSources().generic(),50),"invalid factory");
        var first=recipient(abyss,"FragmentA");
        var second=recipient(abyss,"FragmentB");
        var other=recipient(home,"FragmentC");
        var party=List.of(first,first,second,other);
        award(boss,8,party);
        t.assertTrue(!boss.paid,"living reward");
        boss.setHealth(0);
        award(boss,3,party);
        t.assertTrue(!boss.paid,"hero reward");
        award(boss,8,party);
        award(boss,8,party);
        var rune=abyss.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(RUNE).orElseThrow();
        for (var p:List.of(first,second)) t.assertTrue(p.getInventory().countItem(PRISM.get())==2
                && p.getInventory().countItem(Items.ENCHANTED_BOOK)==1
                && p.getInventory().items.stream().anyMatch(stack->stack.is(Items.ENCHANTED_BOOK)
                    && EnchantmentHelper.getEnchantmentsForCrafting(stack).getLevel(rune)==1),"duplicate or missing payout");
        t.assertTrue(other.getInventory().countItem(PRISM.get())==0 && before==WorldPressure.adventurePoints(home)
                && count==WorldPressure.bossCount(home),"outside reward or progression");
        var string=Items.STRING.getDefaultInstance();
        var prism=PRISM.get().getDefaultInstance();
        var grid=CraftingInput.of(3,3,List.of(string,ItemStack.EMPTY,string,prism,ItemStack.EMPTY,prism,
                ItemStack.EMPTY,Items.ECHO_SHARD.getDefaultInstance(),ItemStack.EMPTY));
        var recipe=abyss.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,grid,abyss).orElseThrow().value();
        t.assertTrue(recipe.assemble(grid,abyss.registryAccess()).is(PENDANT.get()),"unusable loot");
        t.succeed();
    }
}
