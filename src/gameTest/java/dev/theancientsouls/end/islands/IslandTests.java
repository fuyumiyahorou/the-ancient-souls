package dev.theancientsouls.end.islands;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.world.GreatRangesGenerator;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.end.islands.IslandBands.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class IslandTests {
    @GameTest(template="empty",batch="islands")
    public static void vanillaChannelsAndPresetRoundTrip(GameTestHelper t) {
        var access=t.getLevel().registryAccess();
        var ops=access.createSerializationContext(JsonOps.INSTANCE);
        var presets=access.registryOrThrow(Registries.WORLD_PRESET);
        var sampler=t.getLevel().getServer().getLevel(Level.END).getChunkSource().randomState().sampler();
        var gateway=access.registryOrThrow(Registries.PLACED_FEATURE)
                .get(ResourceLocation.withDefaultNamespace("end_gateway_return"));
        var large=Set.of(FOREST,CLIFFS,PLATEAU);
        for (var key:List.of(WorldPresets.NORMAL,ResourceKey.create(Registries.WORLD_PRESET,GreatRangesGenerator.ID))) {
            var gen=presets.getOrThrow(key).createWorldDimensions().get(LevelStem.END).orElseThrow().generator();
            var json=ChunkGenerator.CODEC.encodeStart(ops,gen).getOrThrow();
            var restored=ChunkGenerator.CODEC.parse(ops,json).getOrThrow();
            var decoded=restored.getBiomeSource();
            var possible=decoded.possibleBiomes();
            FeatureSorter.buildFeaturesPerStep(List.copyOf(possible),h->restored.getBiomeGenerationSettings(h).features(),true);
            for (var id:BIOMES) {
                var h=access.registryOrThrow(Registries.BIOME).getHolderOrThrow(id);
                t.assertTrue(possible.contains(h) && h.is(ALL) && h.is(BiomeTags.IS_END)
                        && h.is(BiomeTags.HAS_END_CITY)==(!h.is(EDGE)),"biome tags or codec "+id);
                int step=GenerationStep.Decoration.SURFACE_STRUCTURES.ordinal();
                var features=restored.getBiomeGenerationSettings(h).features();
                t.assertTrue((features.size()>step && features.get(step).stream().anyMatch(f->f.value()==gateway))
                        ==large.contains(id),"gateway altered "+id);
            }
            for (int z=-396;z<=396;z+=11) for (int x=-396;x<=396;x+=11) {
                var h=decoded.getNoiseBiome(x,16,z,sampler);
                t.assertTrue(h==gen.getBiomeSource().getNoiseBiome(x,16,z,sampler),"codec mismatch");
                int cx=x>>2,cz=z>>2;
                t.assertTrue(h.is(Biomes.THE_END)==(cx*cx+cz*cz<=4096),"main island mix "+cx+","+cz);
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="islands")
    public static void outerBandDistributionAndCost(GameTestHelper t) {
        var level=t.getLevel().getServer().getLevel(Level.END);
        var source=level.getChunkSource();
        var biomes=source.getGenerator().getBiomeSource();
        var sampler=source.randomState().sampler();
        int[] tally=new int[BIOMES.size()];
        int near=0,far=0,kept=0;
        var keys=List.of(Biomes.END_HIGHLANDS,Biomes.END_MIDLANDS,Biomes.END_BARRENS,Biomes.SMALL_END_ISLANDS);
        var all=t.getLevel().registryAccess().registryOrThrow(Registries.BIOME);
        List<Holder<Biome>> original=new java.util.ArrayList<>();
        for (var key:keys) original.add(all.getHolderOrThrow(key));
        var mask=new IslandBands(original.getFirst());
        for (int z=-384;z<384;z+=5) for (int x=-384;x<384;x+=5) {
            int dist=x*x+z*z;
            if (dist<=4096) continue;
            var found=biomes.getNoiseBiome(x*4+2,16,z*4+2,sampler);
            int i=BIOMES.indexOf(found.unwrapKey().orElseThrow());
            if (i<0) kept++;
            else {
                tally[i]++;
                if (dist<128*128) near++; else far++;
            }
        }
        t.assertTrue(kept>13000 && near>100 && far>1000 && Arrays.stream(tally).min().orElseThrow()>5,
                "distribution "+Arrays.toString(tally)+" kept="+kept+" near="+near+" far="+far);
        // Isolate the extra selection step. The identical replay must return the same count.
        long[] timings=new long[9];
        int sum=0;
        for (int i=-4;i<timings.length;i++) {
            long start=System.nanoTime();
            int count=0;
            for (int n=0;n<32768;n++) {
                var base=original.get(n&3);
                if (mask.select(base,((n&255)+80)*4,(n>>8)*4)!=base) count++;
            }
            long elapsed=System.nanoTime()-start;
            if (i>=0) timings[i]=elapsed;
            if (sum==0) sum=count;
            t.assertTrue(count>0 && count==sum,"inconsistent selection");
        }
        Arrays.sort(timings);
        System.out.println("TAS_ISLANDS seed="+level.getSeed()+" bands="+Arrays.toString(tally)+" kept="+kept
                +" near="+near+" far="+far+" selectMedianNs="+timings[4]/32768.0+" calls=32768 warm=4 runs=9");
        t.succeed();
    }

    @GameTest(template="empty",batch="islands",timeoutTicks=180)
    public static void untouchedFrontier(GameTestHelper t) {
        var level=t.getLevel().getServer().getLevel(Level.END);
        var source=level.getChunkSource();
        var random=RandomSource.create(77113);
        int generated=0;
        for (int i=0;i<12000 && generated<5;i++) {
            int x=96+random.nextInt(512),z=random.nextInt(1024)-512;
            if (!level.getUncachedNoiseBiome(x*4+2,16,z*4+2).is(STEPPE)) continue;
            int middle=x*16+8;
            if (source.getGenerator().getBaseHeight(middle,z*16+8,Heightmap.Types.WORLD_SURFACE_WG,
                    level,source.randomState())<40) continue;
            generated++;
            var chunk=level.getChunk(x,z);
            boolean natural=false;
            int plants=0;
            for (int dx=0;dx<16;dx++) for (int dz=0;dz<16;dz++) {
                int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,dx,dz);
                if (y<24) continue;
                var pos=chunk.getPos().getBlockAt(dx,y+1,dz);
                if (chunk.getBlockState(pos).is(EndIslands.STARGRASS.get())) plants++;
                natural|=StarSkate.natural(level,pos.above());
            }
            if (plants==0) continue;
            var biome=chunk.getNoiseBiome(x*4+2,16,z*4+2);
            t.assertTrue(natural && biome.value().getMobSettings().getMobs(MobCategory.AMBIENT).unwrap()
                    .stream().anyMatch(entry->entry.type==StarSkate.TYPE.get()),"wildlife placement or list");
            var feature=level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                    .get(ResourceLocation.fromNamespaceAndPath(MOD_ID,"island_flora"));
            t.assertTrue(feature!=null && !feature.place(level,source.getGenerator(),random,chunk.getPos().getWorldPosition()),
                    "old chunk received plants");
            System.out.println("TAS_ISLANDS natural="+chunk.getPos()+" plants="+plants+" chunks="+generated);
            t.succeed();
            return;
        }
        throw new IllegalStateException("no decorated starlit waste, generated="+generated);
    }

    @GameTest(template="empty",batch="islands")
    public static void noFreeSupplies(GameTestHelper t) {
        var level=t.getLevel();
        var cap=new ItemStack(EndIslands.GLOWCAP.asItem());
        var grass=new ItemStack(EndIslands.STARGRASS.asItem());
        t.assertTrue(!cap.has(DataComponents.FOOD) && !grass.has(DataComponents.FOOD),"edible island plants");
        var input=CraftingInput.of(2,2,Collections.nCopies(4,cap));
        var recipe=level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,level).orElseThrow();
        var output=recipe.value().assemble(input,level.registryAccess());
        t.assertTrue(output.is(EndIslands.LANTERN.asItem()) && output.getCount()==1,"glowcap lantern recipe");
        var bottle=PotionContents.createItemStack(Items.POTION,Potions.AWKWARD);
        var potion=level.potionBrewing().mix(grass,bottle);
        t.assertTrue(potion.get(DataComponents.POTION_CONTENTS).is(Potions.NIGHT_VISION),"stargrass brew");
        t.succeed();
    }

    @GameTest(template="empty",batch="islands")
    public static void passiveFlightAndSingleRetaliation(GameTestHelper t) {
        var level=t.getLevel();
        var p=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"flyer"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(t.absolutePos(new BlockPos(1,1,1)).getBottomCenter());
        p.setDeltaMovement(2,1,2);
        var skate=StarSkate.TYPE.get().create(level);
        var other=StarSkate.TYPE.get().create(level);
        skate.setPos(p.position().add(1,0,0));
        other.setPos(p.position().add(0,0,1));
        t.assertTrue(Affinity.of(skate).equals(Set.of(Affinity.ENDER,Affinity.NATURE)),"skate affinities");
        for (int i=0;i<80;i++) skate.customServerAiStep();
        t.assertTrue(skate.getTarget()==null && !StarSkate.natural(level,skate.blockPosition()),"passer targeted");
        t.assertTrue(skate.hurt(level.damageSources().playerAttack(p),1)
                && skate.getTarget()==p && other.getTarget()==null,"personal retaliation");
        p.setPos(p.position().add(15,0,0));
        skate.customServerAiStep();
        t.assertTrue(skate.getTarget()==null,"chased past home");
        t.succeed();
    }
}
