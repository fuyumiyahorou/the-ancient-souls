package dev.theancientsouls.end.nest;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.SoulSeals;
import dev.theancientsouls.expedition.TribalGenerationTests.StructureWindow;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.food.MobFoodDrops;
import dev.theancientsouls.materials.Materials;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class VoidNestTests {
    private static final BlockPos SITE=new BlockPos(3752,180,3752);

    @GameTest(template="empty",batch="void_nest_generation",timeoutTicks=700)
    public static void realOuterIslandNest(GameTestHelper t) {
        if (!(t.getLevel().getServer() instanceof GameTestServer server))
            throw new AssertionError("Disposable GameTest server required");
        var level=server.getLevel(Level.END);
        try (var enabled=new StructureWindow(server,level)) {
            generate(t,level);
        }
        t.succeed();
    }

    private static void generate(GameTestHelper t,ServerLevel level) {
        var dir=level.getServer().getWorldPath(LevelResource.ROOT).resolve("DIM1/region");
        var source=level.getChunkSource();
        var generator=source.getGenerator();
        var registry=level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var spread=(RandomSpreadStructurePlacement)level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET)
                .get(VoidNests.id("void_nests")).placement();
        var context=StructurePieceSerializationContext.fromLevel(level);
        t.assertTrue(!VoidNests.outer(new BlockPos(1055,0,0)) && VoidNests.outer(new BlockPos(1056,0,0))
                && VoidNests.site(level,new ChunkPos(0,0),true)==null
                && VoidNests.site(t.getLevel(),new ChunkPos(130,0),false)==null,"island exclusion");
        boolean normal=false,large=false,placed=false;
        for (int i=0;i<1400 && !(normal && large && placed);i++) {
            var at=spread.getPotentialStructureChunk(level.getSeed(),(i%40+302)*spread.spacing(),(i/40+137)*spread.spacing());
            if ((at.x&31)<4 || (at.x&31)>27 || (at.z&31)<4 || (at.z&31)>27
                    || !Files.notExists(dir.resolve("r."+(at.x>>5)+"."+(at.z>>5)+".mca"))
                    || source.getChunkNow(at.x,at.z)!=null
                    || !spread.isStructureChunk(source.getGeneratorState(),at.x,at.z)) continue;
            for (boolean elder : new boolean[]{false,true}) {
                var nest=registry.get(VoidNests.id(elder?VoidNests.LARGE:VoidNests.SMALL));
                var start=nest.generate(level.registryAccess(),generator,generator.getBiomeSource(),source.randomState(),
                        level.getStructureManager(),level.getSeed(),at,0,level,nest.biomes()::contains);
                if (!start.isValid()) continue;
                var piece=(NestPiece)start.getPieces().getFirst();
                var saved=start.createTag(context,at);
                var read=StructureStart.loadStaticStart(context,saved,level.getSeed());
                var restored=(NestPiece)read.getPieces().getFirst();
                t.assertTrue(piece.ancient==elder && restored.ancient==elder && piece.center.equals(restored.center)
                        && VoidNests.outer(piece.center),"piece or location changed");
                normal|=!elder;
                large|=elder;
                if (!placed) {
                    var chunk=level.getChunkAt(piece.center);
                    var marker=chunk.getExistingDataOrNull(VoidNests.SITE.get());
                    if (marker==null) continue;
                    var center=BlockPos.of(marker.getLong("Roost"));
                    t.assertTrue(center.equals(piece.center) && level.isEmptyBlock(center)
                            && level.getBlockState(center.below()).is(marker.getBoolean("Ancient")?
                            Blocks.CRYING_OBSIDIAN:Blocks.OBSIDIAN),"materialized nest floor");
                    t.assertTrue(NestClaims.get(level).available(center),"worldgen spawned a guard before approach");
                    System.out.println("TAS_VOID_NEST_GENERATED "+center+" ancient="+marker.getBoolean("Ancient"));
                    placed=true;
                }
            }
        }
        t.assertTrue(normal && large && placed,"no natural nesting site normal="+normal+" elder="+large+" placed="+placed);
    }

    private static final class Guest extends ServerPlayer implements AutoCloseable {
        private final EmbeddedChannel channel;
        Guest(ServerLevel level,String name) {
            super(level.getServer(),level.getServer().overworld(),new GameProfile(UUID.randomUUID(),name),ClientInformation.createDefault());
            var conn=new Connection(PacketFlow.SERVERBOUND);
            channel=new EmbeddedChannel(conn);
            NetworkRegistry.configureMockConnection(conn);
            getServer().getPlayerList().placeNewPlayer(conn,this,new CommonListenerCookie(getGameProfile(),0,
                    ClientInformation.createDefault(),false,ConnectionType.NEOFORGE));
            setGameMode(GameType.SURVIVAL);
            if (level!=serverLevel()) {
                teleportTo(level,SITE.getX()+4.5,SITE.getY(),SITE.getZ()+.5,0,0);
                hasChangedDimension();
            }
        }
        @Override public void close() {
            disconnect();
            getServer().getPlayerList().remove(this);
            channel.finishAndReleaseAll();
        }
    }

    @GameTest(template="empty",batch="void_nest_duel",timeoutTicks=400)
    public static void independentGuardsAndRewards(GameTestHelper t) {
        var level=t.getLevel().getServer().getLevel(Level.END);
        // Both adjacent arenas need full neighbours before entity ticking can start.
        var sites=List.of(SITE,SITE.east(16));
        var first=new ChunkPos(SITE);
        for (int x=-2;x<=3;x++) for (int z=-2;z<=2;z++) level.getChunk(first.x+x,first.z+z);
        var source=level.getChunkSource();
        t.startSequence().thenWaitUntil(()->{
            for (var pos:sites) source.addRegionTicket(TicketType.POST_TELEPORT,new ChunkPos(pos),2,-85,true);
            for (var pos:sites) {
                boolean loaded=level.areEntitiesLoaded(new ChunkPos(pos).toLong());
                boolean ticking=level.isPositionEntityTicking(pos);
                t.assertTrue(loaded && ticking,"End arena "+pos+" tick/entities="+ticking+"/"+loaded);
            }
        }).thenExecute(()->{
            try {
                fight(t,level);
            } finally {
                for (var pos:sites) source.removeRegionTicket(TicketType.POST_TELEPORT,new ChunkPos(pos),2,-85,true);
            }
        }).thenSucceed();
    }

    private static void fight(GameTestHelper t,ServerLevel level) {
        var sites=List.of(SITE,SITE.east(16));
        var markers=sites.stream().map(pos->level.getChunkAt(pos).getExistingDataOrNull(VoidNests.SITE.get())).toList();
        var prior=NestClaims.get(level);
        var area=new AABB(SITE).inflate(30,15,30);
        String storage=MOD_ID+"_void_nests";
        level.getDataStorage().set(storage,new NestClaims());
        try (var pressure=new DelveBattlePressure(level);var p=new Guest(level,"VoidFirst");var q=new Guest(level,"VoidSecond")) {
            for (int i=0;i<2;i++) {
                var home=sites.get(i);
                t.assertTrue(level.isEmptyBlock(home),"occupied fixture");
                var mark=new CompoundTag();
                mark.putBoolean("Ancient",i==1);
                mark.putLong("Roost",home.asLong());
                level.getChunkAt(home).setData(VoidNests.SITE.get(),mark);
            }
            for (int i=0;i<2;i++) {
                var base=sites.get(i);
                boolean ancient=i==1;
                p.setPos(base.getBottomCenter().add(4,0,0));
                q.setPos(base.getBottomCenter().add(-4,0,0));
                t.assertTrue(!NestClaims.nearby(base.getBottomCenter().add(0,15,0),base,ancient)
                        && NestClaims.nearby(p.position(),base,ancient),"flight corridor or ground approach");
                var dragon=NestClaims.enterNest(level,base,ancient);
                t.assertTrue(dragon!=null && dragon.ancient()==ancient && !p.startRiding(dragon)
                        && !dragon.canUsePortal(true) && NestClaims.enterNest(level,base,ancient)==null,"spawn or duplicate");
                t.assertTrue(Affinity.of(dragon).equals(Set.of(Affinity.ENDER,Affinity.MYTH))
                        && (ancient ? BossIdentities.of(dragon)!=null && !BossIdentities.of(dragon).apex()
                        : BossIdentities.of(dragon)==null),"dragon identity");
                t.assertTrue(dragon.hurt(p.damageSources().playerAttack(p),11),"first player contribution");
                var id=dragon.getUUID();
                var data=dragon.saveWithoutId(new CompoundTag());
                var saved=NestClaims.get(level).save(new CompoundTag(),level.registryAccess());
                var read=NestClaims.load(saved,level.registryAccess());
                t.assertTrue(!read.available(base) && !read.cleared(base),"lost active claim");
                dragon.discard();
                level.getDataStorage().set(storage,read);
                var restored=(ancient?VoidNests.ANCIENT:VoidNests.DRAGON).get().create(level);
                restored.load(data);
                t.assertTrue(level.addFreshEntity(restored) && restored.getUUID().equals(id)
                        && NestClaims.enterNest(level,base,ancient)==null,"reload spawned duplicate");
                restored.setTarget(p);
                // A straight climb tests the teleport without moving the mob into an unloaded chunk.
                t.assertTrue(!restored.inside(base.getBottomCenter().add(31,0,0)),"horizontal territory too wide");
                p.setPos(base.getBottomCenter().add(3,23,0));
                q.setPos(base.getBottomCenter().add(-3,23,0));
                restored.setPos(base.getBottomCenter().add(0,21,0));
                level.tickNonPassenger(restored);
                t.assertTrue(restored.getTarget()==null && restored.distanceToSqr(base.getBottomCenter())<4
                        && !read.cleared(base),"territory or retreat counted as victory");
                q.setPos(base.getBottomCenter().add(3,0,0));
                restored.invulnerableTime=0;
                var source=q.damageSources().playerAttack(q);
                level.getRandomSequence(MobFoodDrops.SEQUENCE).setSeed(6L); // retain food to check location and eligibility
                t.assertTrue(restored.hurt(source,10000) && !restored.isAlive(),"lethal hit failed "+i+" hp="+restored.getHealth());
                t.assertTrue(read.cleared(base) && NestClaims.enterNest(level,base,ancient)==null,
                        "defeat did not exhaust nest "+i+" active="+restored.isAddedToLevel()+" home="+restored.home());
                var replay=new LivingDropsEvent(restored,source,new ArrayList<>(),true);
                NestClaims.death(replay);
                t.assertTrue(replay.getDrops().isEmpty(),"double settlement");
                var items=level.getEntitiesOfClass(ItemEntity.class,area);
                // The ordinary nest's drops remain in the area when fighting the second dragon.
                var raw=net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(VoidNests.id("drake_meat")).orElseThrow();
                var cooked=net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(VoidNests.id("cooked_drake_meat")).orElseThrow();
                var meat=items.stream().filter(e->e.getItem().is(raw) || e.getItem().is(cooked)).toList();
                t.assertTrue(meat.size()==1 && meat.getFirst().getItem().is(raw)
                        && meat.getFirst().getItem().getCount()>=1 && meat.getFirst().getItem().getCount()<=2
                        && meat.getFirst().blockPosition().equals(sites.getFirst()),"unexpected nest food "+i+" "+meat);
                int count=items.stream().filter(e->e.getItem().is(VoidNests.SCALE.get())).mapToInt(e->e.getItem().getCount()).sum();
                t.assertTrue(count>=2 && count<=3 && items.stream().noneMatch(e->e.getItem().is(SoulSeals.forDimension(Level.END)))
                        && WorldPressure.bossCount(level)==i,"per-kill scales, apex or contribution "+count);
                if (ancient) {
                    t.assertTrue(items.stream().anyMatch(e->e.getItem().is(VoidNests.FANG.get()))
                            && items.stream().anyMatch(e->e.getItem().is(Items.ENCHANTED_BOOK)),"elder relics");
                } else t.assertTrue(read.available(sites.get(1)),"adjacent nest consumed");
                restored.discard();
            }
        } finally {
            level.getEntitiesOfClass(Entity.class,area,e->e instanceof VoidDragon || e instanceof ItemEntity
                    || e instanceof dev.theancientsouls.souls.SoulOrb).forEach(Entity::discard);
            level.getDataStorage().set(storage,prior);
            for (int i=0;i<sites.size();i++) {
                var chunk=level.getChunkAt(sites.get(i));
                if (markers.get(i)==null) chunk.removeData(VoidNests.SITE.get());
                else chunk.setData(VoidNests.SITE.get(),markers.get(i));
            }
        }
    }

    @GameTest(template="empty",batch="void_nest_equipment")
    public static void elderBootsAndPendant(GameTestHelper t) {
        var level=t.getLevel();
        var gold=new ItemStack(Items.GOLD_INGOT);
        var grid=CraftingInput.of(3,3,List.of(gold,ItemStack.EMPTY,gold,ItemStack.EMPTY,new ItemStack(Items.ENDER_PEARL),
                ItemStack.EMPTY,ItemStack.EMPTY,VoidNests.FANG.toStack(),ItemStack.EMPTY));
        var recipe=level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,grid,level).orElseThrow().value();
        var pendant=recipe.assemble(grid,level.registryAccess());
        t.assertTrue(pendant.is(VoidNests.PENDANT.get()),"elder fang recipe");
        try (var p=new Guest(level,"VoidBearer")) {
            var rack=NonNullList.withSize(Accessories.SIZE,ItemStack.EMPTY);
            rack.set(2,pendant);
            Accessories.replace(p,Accessories.encode(p,rack));
            p.addEffect(new MobEffectInstance(MobEffects.LEVITATION,60));
            NestRelics.free(new PlayerTickEvent.Pre(p));
            t.assertTrue(!p.hasEffect(MobEffects.LEVITATION) && p.hasEffect(MobEffects.SLOW_FALLING),"no feather descent");
            p.addEffect(new MobEffectInstance(MobEffects.LEVITATION,60));
            NestRelics.free(new PlayerTickEvent.Pre(p));
            t.assertTrue(p.hasEffect(MobEffects.LEVITATION),"pendant ignored cooldown");
            var rune=level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(NestRelics.ANCHOR);
            var core=Fittings.core("iron_boots");
            core.enchant(rune,1);
            var boots=Equipment.assemble(core,new ItemStack(Items.STICK),Materials.AETHER_CRYSTAL.toStack());
            t.assertTrue(!boots.isEmpty() && rune.value().isSupportedItem(boots),"unsupported modular boots");
            p.setItemSlot(EquipmentSlot.FEET,boots);
            for (boolean grounded:new boolean[]{true,false}) {
                p.setOnGround(grounded);
                var impact=new LivingKnockBackEvent(p,1,1,0);
                NestRelics.settle(impact);
                t.assertTrue(impact.getStrength()==(grounded?.5f:1f),"anchor effect on ground="+grounded);
            }
        }
        t.succeed();
    }
}
