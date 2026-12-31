package dev.theancientsouls.end.devourer;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.SoulSeals;
import dev.theancientsouls.expedition.WorldPressure;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class AstralDevourerTests {
    private static final String BATCH="astral_devourer";
    private static final Vec3 CENTER=new Vec3(1490,162,7.625);

    private static ItemStack stack(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,id)));
    }

    @GameTest(template="empty",batch=BATCH)
    public static void astralBaitAndRelics(GameTestHelper t) {
        var level=t.getLevel();
        var pearl=new ItemStack(Items.ENDER_PEARL);
        var fruit=new ItemStack(Items.CHORUS_FRUIT);
        var bait=CraftingInput.of(2,2,List.of(stack("void_scale"),pearl,stack("void_crystal"),fruit));
        var recipe=level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,bait,level).orElseThrow().value();
        var result=recipe.assemble(bait,level.registryAccess());
        t.assertTrue(result.is(AstralDevourer.BAIT.get()) && result.getCount()==1,"one scale must make one bait");
        var missing=CraftingInput.of(2,2,List.of(ItemStack.EMPTY,pearl,stack("void_crystal"),fruit));
        t.assertTrue(!recipe.matches(missing,level),"crafting without a wild scale");
        var chitin=AstralDevourer.CHITIN.toStack();
        var charm=CraftingInput.of(2,2,List.of(chitin,chitin.copy(),pearl,chitin.copy()));
        var keel=level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,charm,level).orElseThrow().value();
        t.assertTrue(keel.assemble(charm,level.registryAccess()).is(AstralDevourer.KEEL.get()),"keel recipe");
        var rune=level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(DevourerData.STAR_REND);
        t.assertTrue(rune.value().isSupportedItem(new ItemStack(Items.IRON_SWORD)),"sword enchantment");
        t.assertTrue(!AstralDevourer.TYPE.get().canSerialize() && !AstralDevourer.TYPE.get().canSummon(),"orphan entity path");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void astralSplitsAndReload(GameTestHelper t) {
        var fight=new AstralBattle(CENTER);
        fight.parts[11].hp=4;
        var pos=fight.parts[11].pos;
        fight.parts[0].flight=new Flight(fight.parts,0,16);
        fight.breakAt(10);
        t.assertTrue(fight.length(0)==10 && fight.length(11)==5 && fight.parts[0].flight==null
                && fight.parts[11].flight==null && fight.parts[11].pos.equals(pos),"split retained attack or moved");
        t.assertTrue(!Flight.Move.BREATH.allowed(11) && Flight.Move.BREATH.allowed(12)
                && !Flight.Move.VOLLEY.allowed(7) && Flight.Move.VOLLEY.allowed(8)
                && !Flight.Move.COIL.allowed(3) && Flight.Move.COIL.allowed(4)
                && Flight.Move.DASH.allowed(2),"per-chain length thresholds");
        fight.breakAt(0);
        fight.breakAt(15);
        fight.breakAt(2);
        t.assertTrue(fight.length(3)==7 && !fight.alive(1) && fight.length(11)==4,"singleton survived");
        var player=UUID.randomUUID();
        fight.contact(player,42);
        for (int i=0;i<599;i++) t.assertTrue(!fight.away(true),"early timeout");
        var saved=fight.save();
        var copy=AstralBattle.load(saved);
        t.assertTrue(copy!=null && copy.id.equals(fight.id) && copy.parts[11].hp==4
                && copy.parts[11].id.equals(fight.parts[11].id) && copy.progress()==fight.progress()
                && copy.members.contains(player) && copy.away(true),"restart healed or reset grace");
        copy=AstralBattle.load(saved);
        t.assertTrue(!copy.away(false) && copy.absent==0 && copy.eligible(641,false)
                && !copy.eligible(642,false) && copy.eligible(642,true) && !copy.eligible(41,true),"invalid claim age");
        for (int i=3;i<=9;i++) copy.breakAt(i);
        copy.breakAt(14);
        t.assertTrue(copy.length(11)==3 && !copy.lastBlow(11) && copy.lastBlow(12),"three-section final blow");
        copy.breakAt(12);
        t.assertTrue(copy.progress()==0 && AstralBattle.load(copy.save())==null,"lone survivors resurrected");
        var sections=saved.getList("Sections",Tag.TAG_COMPOUND);
        sections.getCompound(3).putUUID("Id",sections.getCompound(4).getUUID("Id"));
        t.assertTrue(AstralBattle.load(saved)==null,"duplicate segment UUID loaded");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void astralTurnsAndOuterBoundary(GameTestHelper t) {
        t.assertTrue(!AstralBattle.outer(new Vec3(1023.99,60,0)) && AstralBattle.outer(new Vec3(1024,60,0)),"outer boundary");
        var center=new Vec3(1024,80,0);
        var fight=new AstralBattle(center);
        var flight=new Flight(fight.parts,0,16);
        var head=fight.parts[0];
        var reverse=head.direction.scale(-1);
        t.assertTrue(Flight.turn(head.direction,reverse,2).dot(reverse)>Flight.turn(head.direction,reverse,16).dot(reverse),
                "short worms should turn faster");
        for (int tick=0;tick<250;tick++) {
            var angle=tick*.075;
            Vec3 next=Flight.constrain(head.pos.add(-.55,.5*Math.sin(angle),.53*Math.cos(angle)),center,0,256);
            flight.follow(fight.parts,0,16,next);
            for (int i=1;i<16;i++) t.assertTrue(AstralBattle.outer(fight.parts[i].pos)
                    && fight.parts[i].pos.distanceTo(fight.parts[i-1].pos)<1.02,"detached at "+i+" tick "+tick);
        }
        t.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void astralSafeLandingAndReplay(GameTestHelper t) {
        var level=t.getLevel();
        var p=t.absolutePos(new BlockPos(7,6,7));
        for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) {
            var foot=p.offset(dx,0,dz);
            level.setBlock(foot.below(),Blocks.END_STONE.defaultBlockState(),2);
            level.setBlock(foot,Blocks.AIR.defaultBlockState(),2);
            level.setBlock(foot.above(),Blocks.AIR.defaultBlockState(),2);
        }
        t.assertTrue(AstralLanding.safe(level,p),"flat platform rejected");
        level.setBlock(p.east().below(),Blocks.AIR.defaultBlockState(),2);
        t.assertTrue(!AstralLanding.safe(level,p),"edge accepted");
        level.setBlock(p.east().below(),Blocks.MAGMA_BLOCK.defaultBlockState(),2);
        t.assertTrue(!AstralLanding.safe(level,p),"magma accepted");
        level.setBlock(p.east().below(),Blocks.END_STONE.defaultBlockState(),2);
        level.setBlock(p.north(),Blocks.FIRE.defaultBlockState(),2);
        t.assertTrue(!AstralLanding.safe(level,p),"fire accepted");
        var drop=new AstralLanding(UUID.randomUUID(),p,Set.of(),List.of(
                new ItemStack(SoulSeals.forDimension(Level.END)),AstralDevourer.CHITIN.toStack()),0);
        t.assertTrue(!drop.search(level,1),"unsafe drop");
        var data=new DevourerData();
        t.assertTrue(data.enqueue(drop) && !data.enqueue(drop),"duplicate pending grant");
        var restored=DevourerData.load(data.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
        level.setBlock(p.north(),Blocks.AIR.defaultBlockState(),2);
        var retry=restored.pending.get(drop.id);
        t.assertTrue(retry.origin.equals(p) && retry.search(level,1) && retry.search(level,1),"recovery");
        var items=level.getEntitiesOfClass(ItemEntity.class,new AABB(p));
        t.assertTrue(items.size()==2 && items.getFirst().position().equals(items.getLast().position()),"duplicated/dispersed grant");
        items.forEach(ItemEntity::discard);
        t.succeed();
    }

    private static ServerPlayer join(ServerLevel level,String name) {
        var profile=new GameProfile(UUID.randomUUID(),name);
        var cookie=CommonListenerCookie.createInitial(profile,false);
        var player=new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
        var connection=new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection,player,cookie);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static void leave(ServerPlayer p) {
        if (p==null) return;
        p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
    }

    @GameTest(template="empty",batch=BATCH,timeoutTicks=500)
    public static void astralLiveSectionsAndSingleVictory(GameTestHelper t) {
        var end=t.getLevel().getServer().getLevel(Level.END);
        var pos=BlockPos.containing(CENTER);
        var chunk=new ChunkPos(pos);
        // The head's first step and the tail both fit in this chunk. Prime its 5x5 entity-ticking
        // neighbourhood before starting the test clock on a freshly generated outer island.
        for (int x=-2;x<=2;x++) for (int z=-2;z<=2;z++) end.getChunk(chunk.x+x,chunk.z+z);
        t.startSequence().thenWaitUntil(()->{
            // Only the fixture tickets one outer chunk. The encounter never creates tickets.
            end.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,chunk,2,-7077,true);
            boolean ticking=end.isPositionEntityTicking(pos),entities=end.areEntitiesLoaded(chunk.toLong());
            t.assertTrue(ticking && entities,"waiting for outer fixture tick/entities="+ticking+"/"+entities);
        }).thenExecute(()->{
            var prior=DevourerData.get(end);
            var data=new DevourerData();
            var key=MOD_ID+"_astral_devourer";
            end.getDataStorage().set(key,data);
            ServerPlayer a=null,b=null;
            try (var pressure=new DelveBattlePressure(end)) {
                a=join(t.getLevel(),"AstralFirst");
                b=join(t.getLevel(),"AstralSecond");
                var bait=AstralDevourer.BAIT.toStack(2);
                t.assertTrue("outer".equals(DevourerData.summon(a,bait)) && bait.getCount()==2,"wrong dimension consumed bait");
                for (var p:List.of(a,b)) {
                    p.teleportTo(end,CENTER.x,CENTER.y,CENTER.z,0,0);
                    p.hasChangedDimension();
                }
                t.assertTrue(DevourerData.summon(a,bait)==null && bait.getCount()==1,"summon failed");
                t.assertTrue(DevourerData.summon(b,bait)!=null && bait.getCount()==1 && data.battles.size()==1,"duplicate summon");
                var fight=data.battles.values().iterator().next();
                var one=fight.parts[4].mob;
                var two=fight.parts[5].mob;
                var hit=a.damageSources().playerAttack(a);
                t.assertTrue(one.hurt(hit,5) && two.hurt(hit,5) && !one.hurt(hit,5),"per-hit accounting");
                float after=one.getHealth();
                t.assertTrue(one.hurt(b.damageSources().playerAttack(b),5) && one.getHealth()<after
                        && fight.members.size()==2 && BossIdentities.of(one).apex(),"same-tick co-op");
                two.hurt(b.damageSources().playerAttack(b),1000);
                t.assertTrue(!fight.alive(5) && fight.parts[6].mob.head() && one.tail() && data.pending.isEmpty(),"promotion");
                float ratio=one.getHealth()/one.getMaxHealth();
                fight.parts[4].retire();
                t.assertTrue(fight.place(end,4) && Math.abs(fight.parts[4].mob.getHealth()/fight.parts[4].mob.getMaxHealth()-ratio)<1e-5,
                        "section unload healed");
                int before=WorldPressure.bossCount(end);
                leave(a);
                a=null;
                fight.absent=599;
                t.assertTrue(fight.tick(end) && fight.absent==0,"teammate did not cancel timeout");
                for (int i=0;i<14;i++) if (fight.alive(i)) {
                    var part=fight.parts[i];
                    t.assertTrue(part.mob!=null,"missing loaded section "+i);
                    part.mob.hurt(b.damageSources().playerAttack(b),1000);
                }
                t.assertTrue(fight.length(14)==2 && data.pending.isEmpty(),"premature credit");
                var finalHead=fight.parts[14].mob;
                var source=b.damageSources().playerAttack(b);
                finalHead.hurt(source,1000);
                finalHead.die(source);
                var drop=data.pending.get(fight.id);
                t.assertTrue(data.battles.isEmpty() && data.pending.size()==1 && drop!=null
                        && drop.prizes.stream().filter(s->s.is(SoulSeals.forDimension(Level.END))).mapToInt(ItemStack::getCount).sum()==1
                        && drop.prizes.stream().anyMatch(s->s.is(AstralDevourer.CHITIN.get()))
                        && WorldPressure.bossCount(end)==before+1,"duplicate/missing seal or credit");
                t.assertTrue(DevourerData.summon(b,bait)==null && bait.isEmpty(),"repeat summon");
                var repeat=data.battles.values().iterator().next();
                for (int i=0;i<14;i++) repeat.parts[i].mob.hurt(b.damageSources().playerAttack(b),1000);
                leave(b);
                b=null;
                repeat.parts[14].mob.hurt(end.damageSources().generic(),1000);
                var second=data.pending.get(repeat.id);
                t.assertTrue(second!=null && second.prizes.stream().filter(s->s.is(SoulSeals.forDimension(Level.END)))
                        .mapToInt(ItemStack::getCount).sum()==1 && WorldPressure.bossCount(end)==before+1,
                        "recent disconnected combatant or repeat seal");
                var abandoned=new AstralBattle(CENTER);
                t.assertTrue(data.start(end,abandoned),"timeout fixture");
                abandoned.absent=599;
                data.tick(end);
                t.assertTrue(data.battles.isEmpty() && data.pending.size()==2 && WorldPressure.bossCount(end)==before+1,
                        "timeout generated loot or left a survivor");
            } finally {
                data.battles.values().forEach(AstralBattle::close);
                end.getDataStorage().set(key,prior);
                leave(a);
                leave(b);
                end.getChunkSource().removeRegionTicket(TicketType.POST_TELEPORT,chunk,2,-7077,true);
            }
        }).thenSucceed();
    }
}
