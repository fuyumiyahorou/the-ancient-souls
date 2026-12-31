package dev.theancientsouls.curse.compass;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class ImmortalCompassTests {
    private static final String BATCH="immortal_compass";

    private static ItemStack item(String path) {
        var stack=new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,path)));
        if (stack.isEmpty()) throw new AssertionError("missing item "+path);
        return stack;
    }

    private static CraftingInput grid(ItemStack a,ItemStack b,ItemStack c) {
        return CraftingInput.of(2,2,List.of(c,ItemStack.EMPTY,a,b));
    }

    @GameTest(template="empty",batch=BATCH)
    public static void threeDifferentSourcesInAnyOrder(GameTestHelper t) {
        var level=t.getLevel();
        var ingredients=new ArrayList<ItemStack>();
        var sources=new HashSet<String>();
        for (String name:List.of("wither_marrow","infernal_heart","void_lens","blood_fang","hollow_plate",
                "lunar_heart","marshal_sigil","warden_resonance","frost_plate","wind_membrane","ring_basalt",
                "censer_heart","spire_seal")) {
            var material=item(name);
            var source=CompassRecipe.source(material);
            t.assertTrue(source!=null && sources.add(source),"wrong or duplicate source "+name);
            ingredients.add(material);
        }
        var a=ingredients.get(0);
        var b=ingredients.get(1);
        var c=ingredients.get(2);
        var recipe=level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,grid(a,b,c),level).orElseThrow().value();
        t.assertTrue(recipe instanceof CompassRecipe && recipe.assemble(grid(a,b,c),level.registryAccess())
                .is(ImmortalCompass.ITEM.get()),"three Withers did not make a compass");
        int combinations=0;
        for (int i=0;i<ingredients.size();i++) for (int j=i+1;j<ingredients.size();j++)
            for (int k=j+1;k<ingredients.size();k++) {
                var input=grid(ingredients.get(k),ingredients.get(i),ingredients.get(j));
                t.assertTrue(recipe.matches(input,level) && recipe.assemble(input,level.registryAccess())
                        .is(ImmortalCompass.ITEM.get()),"valid traded materials rejected");
                combinations++;
            }
        t.assertTrue(combinations==286,"source coverage");
        var renamed=a.copyWithCount(3);
        renamed.set(DataComponents.CUSTOM_NAME,Component.literal("void_lens"));
        for (var bad:List.of(renamed,item("sepulchral_ingot"),new ItemStack(Items.NETHER_STAR),
                new ItemStack(Items.SCULK_CATALYST),new ItemStack(Items.ECHO_SHARD),ItemStack.EMPTY)) {
            var input=grid(a,b,bad);
            t.assertTrue(!recipe.matches(input,level) && recipe.assemble(input,level.registryAccess()).isEmpty(),
                    "duplicate, generic or immortal king prize accepted "+bad);
        }
        t.assertTrue(!recipe.matches(grid(a,a,a),level)
                && !recipe.matches(CraftingInput.of(2,2,List.of(a,b,c,new ItemStack(Items.COMPASS))),level),
                "extra ingredients or same Wither thrice");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void trackerSurvivesTradingAndDimensionChanges(GameTestHelper t) {
        var world=t.getLevel();
        var nether=world.getServer().getLevel(Level.NETHER);
        var p=new BlockPos(-3304,48,4488);
        var stack=ImmortalCompass.ITEM.toStack();
        ImmortalCompass.point(stack,p);
        var given=ItemStack.parseOptional(world.registryAccess(),(CompoundTag)stack.save(world.registryAccess()));
        var tracker=given.get(DataComponents.LODESTONE_TRACKER);
        t.assertTrue(tracker!=null && !tracker.tracked() && tracker.target().orElseThrow().equals(GlobalPos.of(Level.NETHER,p))
                && p.equals(ImmortalCompass.target(given)) && RoyalSearch.Nether.of(world)==null
                && RoyalSearch.Nether.of(nether)!=null,"lost target or wrong dimension after trade");
        t.assertTrue(tracker.tick(nether)==tracker && tracker.tick(world)==tracker,
                "ordinary lodestone validation removed a crypt");
        ImmortalCompass.point(given,null);
        t.assertTrue(ImmortalCompass.target(given)==null && p.equals(ImmortalCompass.target(stack))
                && given.getCount()==1,"invalidation spent the compass or shared a mutable stack");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void savedStartsOverrideTerrainPredictions(GameTestHelper t) {
        var pos=new ChunkPos(-17,91);
        var root=new CompoundTag();
        var structures=new CompoundTag();
        var starts=new CompoundTag();
        var crypt=new CompoundTag();
        root.put("structures",structures);
        structures.put("starts",starts);
        t.assertTrue(RoyalSearch.stored(null,pos,true) && !RoyalSearch.stored(null,pos,false)
                && !RoyalSearch.stored(root,pos,true),"old chunk predicted a new tomb");
        starts.put(RoyalSearch.ID.toString(),crypt);
        crypt.putString("id",RoyalSearch.ID.toString());
        crypt.putInt("ChunkX",pos.x);
        crypt.putInt("ChunkZ",pos.z);
        var selected=RoyalSearch.selector();
        root.acceptAsRoot(selected);
        t.assertTrue(RoyalSearch.stored(selected.getResult(),pos,false)
                && !RoyalSearch.stored(selected.getResult(),new ChunkPos(pos.x+1,pos.z),true),
                "saved coordinates, selector or generation setting ignored");
        crypt.putString("id","INVALID");
        t.assertTrue(!RoyalSearch.stored(root,pos,true),"empty structure start accepted");
        t.succeed();
    }

    private static final class Survey implements RoyalSearch.Sites {
        final Set<BlockPos> valid=new HashSet<>(),cleared=new HashSet<>();
        final Set<ChunkPos> visited=new HashSet<>();
        CompletableFuture<Boolean> pending;
        int probes;
        public int spacing() { return 32; }
        public ChunkPos placement(int x,int z) { return new ChunkPos(x*32,z*32); }
        public BlockPos candidate(ChunkPos pos) {
            visited.add(pos);
            var point=pos.getMiddleBlockPosition(43);
            return valid.contains(point) ? point : null;
        }
        public boolean unavailable(BlockPos target) { return cleared.contains(target); }
        public CompletableFuture<Boolean> present(BlockPos target) {
            probes++;
            var future=pending;
            pending=null;
            return future!=null ? future : CompletableFuture.completedFuture(true);
        }
    }

    private static BlockPos solve(RoyalSearch search) {
        for (int n=0;n<1200 && !search.done;n++) search.step();
        if (!search.done) throw new AssertionError("unbounded search");
        return search.result;
    }

    @GameTest(template="empty",batch=BATCH)
    public static void bothPartiesRedirectAfterClearAndPendingRead(GameTestHelper t) {
        var survey=new Survey();
        var a=new BlockPos(8,43,8);
        var b=a.east(512);
        var c=a.west(1024);
        survey.valid.addAll(List.of(a,b,c));
        var first=solve(new RoyalSearch(survey,a,null));
        var second=solve(new RoyalSearch(survey,a.east(16),null));
        t.assertTrue(a.equals(first) && a.equals(second),"first parties did not share nearest target");
        var read=new CompletableFuture<Boolean>();
        survey.pending=read;
        var restart=new RoyalSearch(survey,a,second);
        restart.step();
        int before=survey.probes;
        for (int n=0;n<20;n++) restart.step();
        t.assertTrue(!restart.done && survey.probes==before,"pending I/O resubmitted");
        survey.cleared.add(a);
        read.complete(true);
        t.assertTrue(b.equals(solve(restart)) && restart.redirected
                && b.equals(solve(new RoyalSearch(survey,a,first))),"lost race on shared target");
        survey.cleared.add(b);
        t.assertTrue(c.equals(solve(new RoyalSearch(survey,b,b))),"second tomb ignored after clear");
        survey.cleared.add(c);
        survey.visited.clear();
        int width=1+RoyalSearch.MAX_RING*2;
        t.assertTrue(solve(new RoyalSearch(survey,a,null))==null && survey.visited.size()==width*width,
                "duplicate cells or incomplete bounded sweep");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void realNetherSurveyNeverLoadsDistantChunks(GameTestHelper t) {
        var level=t.getLevel().getServer().getLevel(Level.NETHER);
        var sites=RoyalSearch.Nether.of(level);
        t.assertTrue(sites!=null,"missing royal structure set");
        var source=level.getChunkSource();
        for (int i=0;i<96;i++) {
            var pos=sites.placement(2410+i%12,-3127+i/12);
            var candidate=sites.candidate(pos);
            if (candidate==null) continue;
            t.assertTrue(source.getChunkNow(pos.x,pos.z)==null && !sites.unavailable(candidate),
                    "survey loaded a chunk");
            var read=sites.present(candidate);
            t.startSequence().thenWaitUntil(()->t.assertTrue(read.isDone(),"pending royal metadata"))
                    .thenExecute(()->t.assertTrue(!read.isCompletedExceptionally()
                            && read.getNow(false)==level.getServer().getWorldData().worldGenOptions().generateStructures()
                            && source.getChunkNow(pos.x,pos.z)==null,"metadata scan forced generation"))
                    .thenSucceed();
            return;
        }
        t.fail("no usable royal placement in bounded sample");
    }
}
