package dev.theancientsouls.expedition.deposits;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.ecology.Ecology;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.expedition.ExpeditionOres;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.expedition.ExpeditionOres.Seam.RIME;
import static dev.theancientsouls.expedition.deposits.DormantVeins.*;
import static dev.theancientsouls.expedition.deposits.ExpeditionDeposits.Seam.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DormantVeinTests {
    @GameTest(template="empty",batch="dormant_veins")
    public static void lockedRockHasOnlyHostLoot(GameTestHelper t) {
        var level = t.getLevel();
        var pos = t.absolutePos(new BlockPos(1,1,1));
        var tool = Equipment.create("pickaxe","diamond");
        var silk = tool.copy();
        silk.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.SILK_TOUCH),1);
        int count = 0;
        for (var seam : minerals()) {
            count++;
            var hidden = state(seam,seam.stage()-1);
            var visible = state(seam,seam.stage());
            t.assertTrue(visible.is(seam.ore().get()) && !Ecology.isOre(hidden)
                    && hidden.getBlock().asItem() == Items.AIR && tool.isCorrectToolForDrops(hidden)
                    && hidden.getPistonPushReaction() == PushReaction.BLOCK,"inert state "+seam);
            var intact = Block.getDrops(hidden,level,pos,null,null,silk);
            t.assertTrue(intact.size() == 1 && intact.getFirst().getItem() instanceof net.minecraft.world.item.BlockItem host
                    && seam.accepts(host.getBlock().defaultBlockState())
                    && hidden.getBlock().getLootTable().equals(host.getBlock().getLootTable()),"silk/loot table "+seam);
            for (var pick : List.of(tool,ItemStack.EMPTY)) {
                var normal = Block.getDrops(hidden,level,pos,null,null,pick);
                t.assertTrue(normal.stream().noneMatch(drop -> drop.is(seam.product().get())
                        || drop.is(seam.ore().asItem())),"locked reward "+seam);
            }
        }
        t.assertTrue(count == 7,"missing dormant mineral");
        t.succeed();
    }

    @GameTest(template="empty",batch="dormant_veins")
    public static void revealSurvivesReloadAndRespectsRebuiltStone(GameTestHelper t) {
        var level = t.getLevel();
        var start = t.absolutePos(new BlockPos(1,1,1));
        var chunk = level.getChunkAt(start);
        var rime = start.atY(120);
        var sky = rime.above();
        var deep = start.atY(-31);
        var rebuilt = rime.below();
        var spent = rebuilt.below();
        var cells = List.of(rime,sky,deep,rebuilt,spent);
        var before = cells.stream().map(chunk::getBlockState).toList();
        var previous = chunk.removeData(SITES.get());
        var queue = new Pending();
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        try {
            for (var p : cells) {
                var mineral = p.equals(sky) ? SKYHEART : p.equals(deep) ? ANCIENT : RIME;
                level.setBlock(p,state(mineral,0),flags);
                remember(chunk,p);
            }
            queue.enqueue(chunk);
            level.setBlock(rebuilt,Blocks.STONE.defaultBlockState(),flags);
            level.setBlock(spent,Blocks.AIR.defaultBlockState(),flags);
            queue.drain(level,0);
            t.assertTrue(chunk.getBlockState(rime) == state(RIME,0)
                    && ProspectingRod.sample(chunk,sky,5) == null,"premature reveal");
            queue.drain(level,1);
            t.assertTrue(chunk.getBlockState(rime).is(RIME.ore().get())
                    && chunk.getBlockState(sky) == state(SKYHEART,0)
                    && chunk.getBlockState(rebuilt).is(Blocks.STONE) && chunk.getBlockState(spent).isAir()
                    && chunk.getData(SITES.get()).length == 2,"stage transition changed old stone");
            var saved = chunk.writeAttachmentsToNBT(level.registryAccess()).copy();
            queue.remove(chunk.getPos());
            queue.drain(level,5);
            t.assertTrue(chunk.getBlockState(sky) == state(SKYHEART,0),"unloaded chunk processed");
            chunk.removeData(SITES.get());
            chunk.readAttachmentsFromNBT(level.registryAccess(),saved);
            queue.enqueue(chunk);
            queue.drain(level,4);
            var sample = ProspectingRod.sample(chunk,sky.above(),4);
            t.assertTrue(sample != null && sample.ore() == SKYHEART
                    && chunk.getBlockState(deep) == state(ANCIENT,0),"reload lost staged reveals");
            queue.drain(level,5);
            t.assertTrue(chunk.getBlockState(deep).is(ANCIENT.block()) && !chunk.hasData(SITES.get()),
                    "negative Y or stale records");
            level.setBlock(deep,Blocks.DEEPSLATE.defaultBlockState(),flags);
            queue.enqueue(chunk);
            queue.drain(level,5);
            t.assertTrue(chunk.getBlockState(deep).is(Blocks.DEEPSLATE),"mined vein respawned");
        } finally {
            chunk.removeData(SITES.get());
            if (previous != null) chunk.setData(SITES.get(),previous);
            for (int i=0;i<cells.size();i++) level.setBlock(cells.get(i),before.get(i),flags);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="dormant_veins")
    public static void resonanceCostsAndIndependentCooldowns(GameTestHelper t) {
        var level = t.getLevel();
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        var peaks = biomes.getHolderOrThrow(Biomes.FROZEN_PEAKS);
        var plains = biomes.getHolderOrThrow(Biomes.PLAINS);
        var pos = new BlockPos(4,120,4);
        var host = Blocks.STONE.defaultBlockState();
        var p = new FakePlayer(level,new GameProfile(UUID.randomUUID(),"resonance"));
        p.setGameMode(GameType.SURVIVAL);
        p.setItemInHand(InteractionHand.MAIN_HAND,Equipment.create("pickaxe","stone"));
        var copper = new ItemStack(Items.COPPER_INGOT,16);
        p.setItemInHand(InteractionHand.OFF_HAND,copper);
        OreResonance.extract(p,pos,host,peaks,5,0);
        p.setItemInHand(InteractionHand.MAIN_HAND,Equipment.create("pickaxe","diamond"));
        OreResonance.extract(p,pos,host,peaks,0,0);
        OreResonance.extract(p,pos,host,plains,5,0);
        OreResonance.extract(p,pos.atY(75),host,peaks,5,0);
        OreResonance.extract(p,pos,Blocks.BRICKS.defaultBlockState(),peaks,5,0);
        var bag = p.getInventory();
        for (int i=1;i<bag.items.size();i++) bag.setItem(i,new ItemStack(Items.DIRT,64));
        OreResonance.extract(p,pos,host,peaks,5,0);
        t.assertTrue(copper.getCount() == 16,"charged on invalid or full inventory");
        for (int i=1;i<bag.items.size();i++) bag.setItem(i,ItemStack.EMPTY);
        OreResonance.extract(p,pos,host,peaks,5,10);
        t.assertTrue(copper.getCount() == 12 && bag.countItem(SKYHEART.product().get()) == 1,
                "highest available mineral");
        OreResonance.extract(p,pos,host,peaks,5,50);
        OreResonance.extract(p,pos,host,peaks,5,24009);
        t.assertTrue(copper.getCount() == 8 && bag.countItem(ExpeditionOres.RIME_GEM.get()) == 1,
                "per-mineral cooldown");
        OreResonance.extract(p,pos,host,peaks,5,24010);
        t.assertTrue(copper.getCount() == 4 && bag.countItem(SKYHEART.product().get()) == 2,"day reset");
        copper.shrink(1);
        OreResonance.extract(p,pos,host,peaks,5,48010);
        t.assertTrue(copper.getCount() == 3 && bag.countItem(SKYHEART.product().get()) == 2,"insufficient copper");
        t.succeed();
    }
}
