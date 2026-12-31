package dev.theancientsouls.expedition.deposits;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.ecology.Ecology;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.expedition.ExpeditionOres;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.expedition.deposits.ExpeditionDeposits.*;
import static dev.theancientsouls.expedition.deposits.ExpeditionDeposits.Seam.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DepositTests {
    @GameTest(template="empty",batch="deposits")
    public static void lateFrontiersOnly(GameTestHelper t) {
        var owner=new ChunkPos(-2,1);
        var pos=owner.getBlockAt(0,0,0);
        t.assertTrue(fresh(owner,pos,ChunkStatus.CARVERS,false)
                && !fresh(owner,pos,ChunkStatus.FEATURES,false)
                && !fresh(owner,pos,ChunkStatus.FULL,false)
                && !fresh(owner,pos,ChunkStatus.CARVERS,true)
                && !fresh(owner,pos.west(),ChunkStatus.CARVERS,false),"backfill or cross-write");
        var world=t.getLevel();
        var access=world.registryAccess();
        var id=ResourceLocation.fromNamespaceAndPath(MOD_ID,"expedition_deposits");
        var actual=access.registryOrThrow(Registries.CONFIGURED_FEATURE).get(id);
        t.assertTrue(actual!=null && actual.feature() instanceof ExpeditionDeposits
                && !actual.place(world,world.getChunkSource().getGenerator(),RandomSource.create(77113),
                t.absolutePos(new BlockPos(1,1,1))),"backfilled completed chunk");
        var placed=access.registryOrThrow(Registries.PLACED_FEATURE).get(id);
        for (var biome:List.of(Biomes.FROZEN_PEAKS,Biomes.END_HIGHLANDS,Biomes.NETHER_WASTES,Biomes.PLAINS)) {
            var features=access.registryOrThrow(Registries.BIOME).getHolderOrThrow(biome).value()
                    .getGenerationSettings().features();
            int step=GenerationStep.Decoration.UNDERGROUND_ORES.ordinal();
            t.assertTrue(placed!=null && features.size()>step && features.get(step).stream()
                    .anyMatch(h->h.value()==placed),"missing deposits "+biome);
        }
        for (int stage=0;stage<=5;stage++) for (var dim:List.of(Level.OVERWORLD,Level.NETHER,Level.END)) {
            t.assertTrue(ASTRAL.active(dim,stage)==(dim==Level.END && stage>=4)
                    && SKYHEART.active(dim,stage)==(dim==Level.OVERWORLD && stage>=4)
                    && ANCIENT.active(dim,stage)==(dim==Level.OVERWORLD && stage>=5)
                    && INFERNO.active(dim,stage)==(dim==Level.NETHER && stage>=5),"gate "+stage+dim);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="deposits")
    public static void seededSlices(GameTestHelper t) {
        long seed=77113;
        for (var seam:Seam.values()) {
            int west=0,east=0;
            for (int x=-256;x<256;x++) {
                t.assertTrue(ASTRAL.anchor(seed,x%30,14)==null,"main island deposit");
                var owner=new ChunkPos(x,83);
                var points=new ArrayList<BlockPos>();
                seam.slice(seed,owner,points::add);
                var next=new ArrayList<BlockPos>();
                seam.slice(seed,new ChunkPos(x+1,83),next::add);
                var repeated=new ArrayList<BlockPos>();
                seam.slice(seed,owner,repeated::add);
                t.assertTrue(points.equals(repeated),"generation order "+seam);
                for (var p:points) {
                    t.assertTrue(new ChunkPos(p).equals(owner) && p.getY()>=seam.minY() && p.getY()<=seam.maxY(),
                            "spill "+seam+" "+p);
                    if ((p.getX()&15)==15 && next.contains(p.east())) {
                        if (x<0) west++; else east++;
                    }
                }
            }
            t.assertTrue(west+east>0,"no joined vein "+seam);
            for (var b:List.of(Blocks.BEDROCK,Blocks.CHEST,Blocks.DIAMOND_ORE,Blocks.AIR,Blocks.WATER))
                t.assertTrue(!seam.accepts(b.defaultBlockState()),"replaced "+b);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="deposits")
    public static void dropsAndLocalReadings(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(new BlockPos(1,1,1));
        var chunk=level.getChunkAt(pos);
        var pick=Equipment.create("pickaxe","diamond");
        var iron=Equipment.create("pickaxe","iron");
        var silk=pick.copy();
        silk.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.SILK_TOUCH),1);
        for (var seam:Seam.values()) {
            var state=seam.block().defaultBlockState();
            var gem=switch(seam) {
                case ASTRAL -> VOID_CRYSTAL;
                case SKYHEART -> SKYHEART_GEM;
                case ANCIENT -> ANCIENT_FRAGMENT;
                case INFERNO -> INFERNO_GEM;
            };
            t.assertTrue(Ecology.isOre(state) && pick.isCorrectToolForDrops(state)
                    && !iron.isCorrectToolForDrops(state),"tier "+seam);
            var normal=Block.getDrops(state,level,pos,null,null,pick);
            var intact=Block.getDrops(state,level,pos,null,null,silk);
            t.assertTrue(normal.size()==1 && normal.getFirst().is(gem.get()) && normal.getFirst().getCount()==1
                    && intact.size()==1 && intact.getFirst().is(seam.block().asItem()),"loot "+seam);
            level.setBlockAndUpdate(pos,state);
            var hit=ProspectingRod.sample(chunk,pos.above(12),seam.stage());
            t.assertTrue(ProspectingRod.sample(chunk,pos.above(12),seam.stage()-1)==null
                    && ProspectingRod.sample(chunk,pos.above(13),5)==null
                    && ProspectingRod.sample(chunk,pos.east(16),5)==null,"unavailable reading "+seam);
            if (seam==SKYHEART || seam==ANCIENT)
                t.assertTrue(hit!=null && hit.ore()==seam && hit.heading()==Direction.DOWN,"missed "+seam);
            else t.assertTrue(hit==null,"off-dimension "+seam);
        }
        level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        t.succeed();
    }

    private static void equip(ServerPlayer p,ItemStack stack) {
        var slots=NonNullList.withSize(Accessories.SIZE,ItemStack.EMPTY);
        slots.set(2,stack);
        Accessories.replace(p,Accessories.encode(p,slots));
    }

    private static ItemStack craft(GameTestHelper t,ItemStack... slots) {
        var input=CraftingInput.of(3,3,List.of(slots));
        var world=t.getLevel();
        var recipe=world.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,world).orElseThrow();
        return recipe.value().assemble(input,world.registryAccess());
    }

    @GameTest(template="empty",batch="deposits")
    public static void craftedPendantsAndCooldown(GameTestHelper t) {
        var air=ItemStack.EMPTY;
        var s=new ItemStack(Items.STRING);
        var gold=new ItemStack(Items.GOLD_INGOT);
        var rime=ExpeditionOres.RIME_GEM.toStack();
        var deep=ANCIENT_FRAGMENT.toStack();
        var rod=craft(t,rime,air,ExpeditionOres.PYRE_GEM.toStack(),air,new ItemStack(Items.COPPER_INGOT),air,
                new ItemStack(Items.STICK),air,air);
        var sky=craft(t,s,air,s,air,rime,air,gold,SKYHEART_GEM.toStack(),gold);
        var ward=craft(t,s,air,s,air,deep,air,deep,INFERNO_GEM.toStack(),deep);
        t.assertTrue(rod.is(ROD.get()) && sky.is(SKYHEART_CHARM.get()) && ward.is(ANCIENT_WARD.get()),"recipes");
        var p=new FakePlayer(t.getLevel(),new GameProfile(UUID.randomUUID(),"skyward"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(t.absolutePos(new BlockPos(1,1,1)).getBottomCenter());
        equip(p,sky);
        t.assertTrue(!p.causeFallDamage(8,1,p.damageSources().fall()),"fall reduction");
        equip(p,sky.copy());
        t.assertTrue(p.causeFallDamage(8,1,p.damageSources().fall()),"swapping renewed skyheart");
        equip(p,ward);
        var damage=p.damageSources().mobAttack(EntityType.ZOMBIE.create(t.getLevel()));
        for (float amount:new float[]{5,20,8}) {
            var hit=new LivingDamageEvent.Pre(p,new DamageContainer(damage,amount));
            DepositCharms.ward(hit);
            t.assertTrue(hit.getNewDamage()==(amount==20 ? 16 : amount),"threshold, cap or cooldown "+amount);
            equip(p,ward.copy());
        }
        t.succeed();
    }
}
