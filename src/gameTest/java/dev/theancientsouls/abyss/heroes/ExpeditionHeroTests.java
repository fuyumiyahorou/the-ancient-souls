package dev.theancientsouls.abyss.heroes;

import dev.theancientsouls.abyss.heroes.ExpeditionHeroes.Hero;
import dev.theancientsouls.abyss.AbyssRewards;
import dev.theancientsouls.bestiary.BestiaryLedger;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.WorldPressure;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class ExpeditionHeroTests {
    @GameTest(template="site",batch="abyss_relics")
    public static void deferredContributorsSurviveRestart(GameTestHelper t) {
        var level=t.getLevel();
        var profile=new GameProfile(UUID.randomUUID(),"DelayedVictor");
        var id=profile.getId();
        var present=new ServerPlayer(level.getServer(),level,
                new GameProfile(UUID.randomUUID(),"PresentVictor"),ClientInformation.createDefault());
        var observer=new ServerPlayer(level.getServer(),level,
                new GameProfile(UUID.randomUUID(),"Observer"),ClientInformation.createDefault());
        var inbox=new AbyssRewards();
        inbox.load(new CompoundTag());
        inbox.defer(0,List.of(id,id,present.getUUID()),List.of(present),true);
        inbox.defer(1,List.of(id),List.of(),false);
        inbox.defer(2,List.of(),List.of(),true);
        inbox.defer(8,List.of(id),List.of(),true);
        inbox.defer(8,List.of(id),List.of(),false);
        var snapshot=new CompoundTag();
        inbox.save(snapshot);
        var restored=new AbyssRewards();
        restored.load(snapshot);
        for (var other:List.of(present,observer)) {
            restored.claim(other);
            t.assertTrue(other.getInventory().isEmpty() && BestiaryLedger.kills(other,Hero.GENERAL.id)==0,
                    "paid a non-contributor or duplicate online reward");
        }
        var link=new Connection(PacketFlow.SERVERBOUND);
        var channel=new EmbeddedChannel(link);
        NetworkRegistry.configureMockConnection(link);
        var p=new ServerPlayer(level.getServer(),level,profile,ClientInformation.createDefault());
        level.getServer().getPlayerList().placeNewPlayer(link,p,new CommonListenerCookie(profile,0,
                ClientInformation.createDefault(),false,ConnectionType.NEOFORGE));
        try {
            p.setGameMode(GameType.SURVIVAL);
            var bag=p.getInventory();
            bag.clearContent();
            float health=p.getHealth();
            p.setHealth(0);
            restored.claim(p);
            t.assertTrue(BestiaryLedger.kills(p,Hero.GENERAL.id)==0 && bag.isEmpty(),"counted a dead player before recovery");
            p.setHealth(health);
            restored.claim(p);
            restored.load(snapshot);
            restored.claim(p);
            t.assertTrue(bag.countItem(Hero.GENERAL.relic.get())==1 && bag.countItem(Hero.GENERAL.token.get())==1
                    && bag.countItem(Hero.PRIEST.relic.get())==0 && bag.countItem(Hero.BREAKER.relic.get())==0
                    && bag.countItem(Items.ENCHANTED_BOOK)==1,"replayed, empty, or no-loot entitlement");
            t.assertTrue(BestiaryLedger.kills(p,Hero.GENERAL.id)==1 && BestiaryLedger.kills(p,Hero.PRIEST.id)==1
                    && BestiaryLedger.kills(p,Hero.BREAKER.id)==0 && BestiaryLedger.kills(p,"soul_fragment")==2,
                    "deferred bestiary ignored no-loot kills, confused heroes or replayed a receipt");
            restored.defer(0,List.of(id),List.of(),true);
            restored.claim(p);
            t.assertTrue(bag.countItem(Hero.GENERAL.relic.get())==2 && BestiaryLedger.kills(p,Hero.GENERAL.id)==2,
                    "second city missing");
            for (var hero:Hero.values()) restored.defer(hero.ordinal(),List.of(id,id),List.of(),false);
            restored.claim(p);
            restored.claim(p);
            for (var hero:Hero.values())
                t.assertTrue(BestiaryLedger.kills(p,hero.id)==(hero==Hero.GENERAL?3:hero==Hero.PRIEST?2:1),
                        "per-hero no-loot record "+hero);
            // A prior player save already received two relics before the gate gained bestiary receipts.
            var legacy=snapshot.copy();
            var row=legacy.getList("DeferredRewards",net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
            row.remove("Bestiary");
            row.getIntArray("Totals")[0]=2;
            PlayerState.permanent(p).remove(MOD_ID+":abyss_bestiary_receipts");
            int before=BestiaryLedger.kills(p,Hero.GENERAL.id);
            restored.load(legacy);
            restored.claim(p);
            restored.load(legacy);
            restored.claim(p);
            t.assertTrue(BestiaryLedger.kills(p,Hero.GENERAL.id)==before+2 && bag.countItem(Hero.GENERAL.relic.get())==2,
                    "older receipt failed to restore knowledge or paid the relic again");
        } finally {
            p.disconnect();
            level.getServer().getPlayerList().remove(p);
            channel.finishAndReleaseAll();
        }
        t.succeed();
    }

    @GameTest(template="site",batch="abyss_relics")
    public static void oneDeferredPrizePerHero(GameTestHelper t) {
        var level=t.getLevel();
        var profile=new GameProfile(UUID.randomUUID(),"AbyssReward");
        var cookie=new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
        var link=new Connection(PacketFlow.SERVERBOUND);
        var channel=new EmbeddedChannel(link);
        NetworkRegistry.configureMockConnection(link);
        var p=new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
        level.getServer().getPlayerList().placeNewPlayer(link,p,cookie);
        try {
            p.setGameMode(GameType.SURVIVAL);
            var bag=p.getInventory();
            bag.clearContent();
            for (int i=0;i<36;i++) bag.setItem(i,new ItemStack(Items.STONE,64));
            for (var kind:Hero.values()) {
                var hero=ExpeditionHeroes.create(level,t.absolutePos(new BlockPos(3,4,3)),kind.ordinal());
                ExpeditionHeroes.reward(hero,kind.ordinal(),List.of(p,p));
                t.assertTrue(bag.countItem(kind.relic.get())==0,"replaced full inventory");
                bag.setItem(kind.ordinal(),ItemStack.EMPTY);
                ExpeditionHeroes.deliver(p);
                ExpeditionHeroes.reward(hero,kind.ordinal(),List.of(p));
                t.assertTrue(bag.countItem(kind.relic.get())==1 && bag.countItem(kind.token.get())==0,"missing prize "+kind);
                bag.setItem(kind.ordinal()+10,ItemStack.EMPTY);
                ExpeditionHeroes.deliver(p);
                t.assertTrue(bag.countItem(kind.token.get())==1,"missing remnant "+kind);
            }
            bag.setItem(9,ItemStack.EMPTY);
            ExpeditionHeroes.deliver(p);
            t.assertTrue(bag.getItem(9).isEmpty(),"repeated reward");
        } finally {
            p.disconnect();
            level.getServer().getPlayerList().remove(p);
            channel.finishAndReleaseAll();
        }
        t.succeed();
    }

    @GameTest(template="site",batch="abyss_relics")
    public static void eachRemnantRestoresAnHeirloomOrInscribesOneManual(GameTestHelper t) {
        var level=t.getLevel();
        var recipes=level.getRecipeManager();
        var expected=List.of("protection","smite","efficiency","looting","sharpness","power","feather_falling","unbreaking");
        for (var hero:Hero.values()) {
            var token=hero.token.toStack();
            var string=new ItemStack(Items.STRING);
            var air=ItemStack.EMPTY;
            var jewelry=CraftingInput.of(3,3,List.of(string,air,string.copy(),air,new ItemStack(Items.GOLD_INGOT),air,air,token,air));
            var gear=recipes.getRecipesFor(RecipeType.CRAFTING,jewelry,level);
            t.assertTrue(gear.size()==1 && gear.getFirst().value().assemble(jewelry,level.registryAccess()).is(hero.relic.get()),
                    "wrong craft "+hero);
            var ink=CraftingInput.of(3,1,List.of(token,new ItemStack(Items.BOOK),new ItemStack(Items.LAPIS_LAZULI)));
            var manuals=recipes.getRecipesFor(RecipeType.CRAFTING,ink,level);
            t.assertTrue(manuals.size()==1,"no manual "+hero);
            var result=manuals.getFirst().value().assemble(ink,level.registryAccess());
            var spells=result.get(DataComponents.STORED_ENCHANTMENTS);
            t.assertTrue(result.is(Items.ENCHANTED_BOOK) && result.getCount()==1 && spells!=null && spells.keySet().size()==1
                    && spells.keySet().stream().anyMatch(k->k.getRegisteredName().equals("minecraft:"+expected.get(hero.ordinal()))
                    && spells.getLevel(k)==2),"incorrect rune "+hero);
        }
        t.succeed();
    }

    @GameTest(template="site",batch="abyss_first")
    public static void cityBindingsAndTransience(GameTestHelper t) {
        var home=t.absolutePos(new BlockPos(7,4,7));
        var level=t.getLevel();
        var ids=new String[]{"ironwall_general","pale_priest","siegebreaker","last_monarch",
                "oathbound_knight","star_chaser","faceless_hero","grave_keeper"};
        var drops=new HashSet<>();
        double before=WorldPressure.points(level);
        for (int i=0;i<ids.length;i++) {
            var a=ExpeditionHeroes.create(level,home,i);
            var b=ExpeditionHeroes.create(level,home.east(2),i);
            t.assertTrue(a.hero().id.equals(ids[i]) && a.getType()==b.getType() && drops.add(a.hero().relic.get())
                    && a!=b && !a.isAddedToLevel() && !a.getType().canSerialize() && !a.getType().canSummon()
                    && BossIdentities.of(a)==null && !a.canUsePortal(false),"hero factory "+ids[i]);
            t.assertTrue(level.addFreshEntity(a) && a.getMaxHealth()>=a.hero().health
                    && a.getHealth()==a.getMaxHealth(),"health "+a.hero());
            a.kill();
            a.discard();
            t.assertTrue(WorldPressure.points(level)==before,"hero altered world pressure");
        }
        t.succeed();
    }

    @GameTest(template="site",batch="abyss_first")
    public static void everyHeroCanBeCountered(GameTestHelper t) {
        var level=t.getLevel();
        var home=t.absolutePos(new BlockPos(7,4,7));
        for(var k:Hero.values()) {
            var hero=ExpeditionHeroes.create(level,home,k.ordinal());
            var p=t.makeMockPlayer(GameType.SURVIVAL);
            var duel=new HeroDuel();
            p.setPos(home.south(5).getBottomCenter());
            p.setYRot(180);
            float hp=p.getHealth();
            boolean second=k==Hero.BREAKER || k==Hero.KNIGHT;
            duel.begin(hero,p,second);
            t.assertTrue(hero.stance()==(second?2:1),"windup "+k);
            p.setPos(home.east(5).south(9).getBottomCenter());
            t.assertTrue(!duel.impact(hero,p,6) && p.getHealth()==hp,"wrong shape "+k);
            p.setPos(home.south(5).getBottomCenter());
            if (k==Hero.MASK) {
                p.setYRot(0);
                t.assertFalse(duel.impact(hero,p,6),"gaze while facing away");
                p.setYRot(180);
            }
            t.assertTrue(duel.impact(hero,p,6) && p.getHealth()<hp,"no impact "+k);
            p.invulnerableTime=0;
            t.assertFalse(duel.impact(hero,p,7),"multiple damage from one hitbox "+k);
            duel.cancel(hero);
            t.assertTrue(hero.stance()==0,"lingering cast "+k);
        }
        t.succeed();
    }

    @GameTest(template="site",batch="abyss_first")
    public static void guardAngleAndBellInterrupt(GameTestHelper t) {
        var home=t.absolutePos(new BlockPos(7,4,7));
        var level=t.getLevel();
        var hero=ExpeditionHeroes.create(level,home,0);
        var p=t.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(home.south(4).getBottomCenter());
        var duel=new HeroDuel();
        duel.begin(hero,p,false);
        t.assertTrue(duel.blocking(hero,p),"front not shielded");
        p.setPos(home.north(4).getBottomCenter());
        t.assertFalse(duel.blocking(hero,p),"guarded back");
        hero=ExpeditionHeroes.create(level,home,1);
        t.assertTrue(level.addFreshEntity(hero),"priest join");
        duel.begin(hero,p,true);
        hero.hurt(level.damageSources().playerAttack(p),20);
        duel.tick(hero,p);
        t.assertTrue(hero.stance()==0,"bell interruption failed");
        hero.discard();
        t.succeed();
    }

    @GameTest(template="site",batch="abyss_first")
    public static void rushStopsAtCover(GameTestHelper t) {
        var level=t.getLevel();
        var home=t.absolutePos(new BlockPos(7,4,7));
        var p=t.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(home.south(7).getBottomCenter());
        for (int z=0;z<9;z++) level.setBlock(home.south(z).below(),Blocks.STONE.defaultBlockState(),2);
        for (int y=0;y<4;y++) level.setBlock(home.south(4).above(y),Blocks.STONE.defaultBlockState(),2);
        for(int k:new int[]{2,4}) {
            var hero=ExpeditionHeroes.create(level,home,k);
            var duel=new HeroDuel();
            duel.begin(hero,p,false);
            for (int tick=0;tick<50;tick++) duel.tick(hero,p);
            t.assertTrue(hero.getZ()>home.getZ()+1 && hero.getZ()<home.getZ()+4
                    && level.getBlockState(home.south(4)).is(Blocks.STONE),"rush failed to stop "+hero.hero());
        }
        t.succeed();
    }
}
