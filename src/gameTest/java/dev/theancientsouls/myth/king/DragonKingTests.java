package dev.theancientsouls.myth.king;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.SoulSeals;
import dev.theancientsouls.expedition.WorldPressure;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Set;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DragonKingTests {
    private static DragonKing king(ServerLevel level) {
        var king=DragonKing.TYPE.get().create(level);
        king.getAttribute(Attributes.ARMOR).setBaseValue(0);
        return king;
    }
    private static DragonCourt reload(DragonCourt court,ServerLevel level) {
        return DragonCourt.load(court.save(new CompoundTag(),level.registryAccess()),level.registryAccess());
    }

    @GameTest(template="empty",batch="dragon_shares")
    public static void scaleDerivedRelics(GameTestHelper t) {
        var level=t.getLevel();
        var id=ResourceLocation.fromNamespaceAndPath(MOD_ID,"threefold_edge");
        var rune=level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(id).orElseThrow();
        var recipe=(ShapelessRecipe)level.getRecipeManager().byKey(id).orElseThrow().value();
        var scale=KingRelics.SCALE.get().getDefaultInstance();
        var grid=CraftingInput.of(2,2,List.of(new ItemStack(Items.BOOK),new ItemStack(Items.LAPIS_LAZULI),scale,scale.copy()));
        var book=recipe.assemble(grid,level.registryAccess());
        t.assertTrue(recipe.matches(grid,level) && book.is(Items.ENCHANTED_BOOK)
                && book.get(DataComponents.STORED_ENCHANTMENTS).getLevel(rune)==1,"king book");
        var pendant=(ShapedRecipe)level.getRecipeManager().byKey(ResourceLocation.fromNamespaceAndPath(MOD_ID,"triune_pendant"))
                .orElseThrow().value();
        var empty=ItemStack.EMPTY;
        var gold=new ItemStack(Items.GOLD_INGOT);
        grid=CraftingInput.of(3,3,List.of(empty,new ItemStack(Items.STRING),empty,gold,empty,gold.copy(),empty,scale,empty));
        t.assertTrue(pendant.matches(grid,level) && pendant.assemble(grid,level.registryAccess()).is(KingRelics.PENDANT.get()),
                "king pendant");
        t.succeed();
    }
    @GameTest(template="empty",batch="dragon_court")
    public static void threeFirstsAndRelocation(GameTestHelper t) {
        var level=t.getLevel();
        var court=new DragonCourt();
        try (var save=new DelveBattlePressure(level)) {
            for(var id:new String[]{"tempest_drake","permafrost_drake","tempest_drake"}) {
                WorldPressure.record(level,"boss",id,4);
                t.assertTrue(!court.advance(level,100,s->WorldPressure.hasSlain(level,s)),"duplicate tribe awakened king");
            }
            WorldPressure.record(level,"boss","cataclysm_drake",4);
            t.assertTrue(court.advance(level,101,s->WorldPressure.hasSlain(level,s))
                    && !court.advance(level,101,s->true) && WorldPressure.bossCount(level)==3,"gate not unique");
            var marker=court.snapshot(level);
            var buffer=Unpooled.buffer();
            try {
                DragonCourt.Crown.CODEC.encode(buffer,marker);
                t.assertTrue(DragonCourt.Crown.CODEC.decode(buffer).equals(marker) && marker.visible(),"map packet");
            } finally { buffer.release(); }
            var king=king(level);
            king.setPos(marker.x()+.5,105,marker.z()+.5);
            court.bind(king);
            court.provoke(king);
            court.absence(100,false);
            court=reload(court,level);
            t.assertTrue(court.owns(king) && !court.advance(level,120,s->true)
                    && court.snapshot(level).equals(marker) && !court.snapshot(level.getServer().getLevel(Level.END)).visible()
                    && !court.defeat(king,120),"unloading counted as death");
            t.assertTrue(!court.absence(100+DragonCourt.GRACE-1,true),"early return");
            court.absence(550,false);
            t.assertTrue(!court.absence(551,false) && court.absence(550+DragonCourt.GRACE,false)
                    && court.snapshot(level).equals(marker),"retreat deadline");
            king.setHealth(0);
            t.assertTrue(court.defeat(king,1000) && !court.defeat(king,1000) && !court.snapshot(level).visible(),"old marker");
            court=reload(court,level);
            t.assertTrue(!court.advance(level,999+DragonCourt.COOLDOWN,s->true)
                    && court.advance(level,1000+DragonCourt.COOLDOWN,s->false)
                    && !court.snapshot(level).equals(marker) && court.snapshot(level).visible(),"reappearance");
        }
        t.succeed();
    }
    @GameTest(template="empty",batch="dragon_shares")
    public static void splitAllSixOrdersAndRestore(GameTestHelper t) {
        var level=t.getLevel();
        for(int first=0;first<3;first++) for(int second=0;second<3;second++) if (first!=second) {
            int last=3-first-second;
            var king=king(level);
            float max=king.hp(first);
            t.assertTrue(king.apply(-1,12)==12 && king.hp(first)==max-4 && king.hp(second)==max-4
                    && king.hp(last)==max-4,"three shares");
            king.apply(first,10000);
            t.assertTrue(king.survivors()==2 && king.hp(first)==0 && king.hp(second)==max-4,"spill over");
            king.apply(-1,12);
            t.assertTrue(king.hp(second)==max-10 && king.hp(last)==max-10,"two shares");
            var data=king.saveWithoutId(new CompoundTag());
            var loaded=king(level);
            loaded.load(data);
            t.assertTrue(loaded.survivors()==2 && loaded.hp(first)==0 && loaded.hp(second)==max-10,"reload");
            loaded.apply(second,10000);
            loaded.apply(-1,12);
            t.assertTrue(loaded.survivors()==1 && loaded.hp(last)==max-22,"last head");
            t.assertTrue(!loaded.recoverCrowns() && loaded.hp(first)>0 && loaded.hp(first)<max*.03f
                    && Math.abs(loaded.hp(0)+loaded.hp(1)+loaded.hp(2)-loaded.getHealth())<.001f,
                    "instant crown reset or body diverged");
            for (int i=0;i<51;i++) if (loaded.recoverCrowns()) break;
            t.assertTrue(loaded.survivors()==3 && loaded.hp(first)==max && !loaded.engaged(),"reset");
        }
        t.succeed();
    }
    private static final class Hunter implements AutoCloseable {
        final ServerPlayer player;
        final EmbeddedChannel channel;
        Hunter(ServerLevel level,String name) {
            var profile=new GameProfile(UUID.randomUUID(),name);
            var cookie=new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
            var conn=new Connection(PacketFlow.SERVERBOUND);
            channel=new EmbeddedChannel(conn);
            NetworkRegistry.configureMockConnection(conn);
            player=new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
            level.getServer().getPlayerList().placeNewPlayer(conn,player,cookie);
            player.setGameMode(GameType.SURVIVAL);
        }
        @Override public void close() {
            player.disconnect();
            player.serverLevel().getServer().getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
    }

    @GameTest(template="empty",batch="dragon_trophy")
    public static void realPartsAndSingleSettlement(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(new BlockPos(1,12,1));
        var region=new AABB(pos).inflate(12,300,12);
        var old=Set.copyOf(level.getEntitiesOfClass(ItemEntity.class,region));
        var rule=level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
        boolean previous=rule.get();
        try(var save=new DelveBattlePressure(level);var a=new Hunter(level,"FirstStrike");var b=new Hunter(level,"LateVisitor")) {
            rule.set(true,level.getServer());
            a.player.setPos(pos.getCenter().add(0,0,5));
            b.player.setPos(pos.getCenter().add(5,0,0));
            for(int pass=0;pass<2;pass++) {
                var king=king(level);
                king.setPos(pos.getCenter());
                king.placeParts();
                t.assertTrue(level.addFreshEntity(king),"king spawn");
                var parts=king.getParts();
                float max=king.hp(0);
                t.assertTrue(!king.hurt(level.damageSources().fall(),100) && !king.engaged(),"environment triggered rage");
                var swing=level.damageSources().playerAttack(a.player);
                t.assertTrue(parts[4].hurt(swing,20) && !parts[5].hurt(swing,20) && !parts[0].hurt(swing,20)
                        && Math.abs(king.hp(0)-(max-4))<.001 && king.engaged() && king.targetable(b.player),"wing duplicate");
                var visitor=level.damageSources().playerAttack(b.player);
                t.assertTrue(parts[pass].hurt(visitor,2000) && king.survivors()==2 && king.isAlive()
                        && !parts[pass].isPickable() && king.hp(2)>0,"direct part");
                t.assertTrue(level.getEntitiesOfClass(ItemEntity.class,region,e->!old.contains(e)).isEmpty(),"early drops");
                a.player.setPos(pos.getCenter().add(0,0,65));
                king.tick();
                t.assertTrue(king.posture(pass)==0 && king.posture(2)!=0 && !king.targetable(a.player),"uninvolved player");
                a.player.setPos(pos.getCenter().add(0,0,5));
                king.hurt(level.damageSources().playerAttack(a.player),20000);
                // Same-tick duplicate must still be rejected. Start a fresh encounter for the decisive shared hit.
                t.assertTrue(king.isAlive(),"repeated from same player");
                king.restore();
                t.assertTrue(!king.getPersistentData().contains(MOD_ID+":hunt_participation"),"credit retained on retreat");
                parts[pass].hurt(swing,2000);
                king.hurt(visitor,20000);
                var drops=level.getEntitiesOfClass(ItemEntity.class,region,e->!old.contains(e));
                long seals=drops.stream().filter(e->e.getItem().is(SoulSeals.forDimension(Level.OVERWORLD))).count();
                long scales=drops.stream().filter(e->e.getItem().is(KingRelics.SCALE.get())).count();
                t.assertTrue(king.isDeadOrDying() && king.survivors()==0 && seals==1 && scales==1
                        && WorldPressure.bossCount(level)==1,"final two heads "+pass+" seals="+seals+" scales="+scales);
                drops.forEach(Entity::discard);
                king.discard();
            }
        } finally { rule.set(previous,level.getServer()); }
        t.succeed();
    }
}
