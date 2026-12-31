package dev.theancientsouls.realms;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.realms.RealmWingsArt.*;
import static dev.theancientsouls.trauma.Trauma.displayedHealth;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RealmWingsTests {
    private static final String BATCH="realm_wings";

    @GameTest(template="empty",batch=BATCH)
    public static void nineKeepersRespectFrozenStageAndHabitat(GameTestHelper t) {
        var names = new HashSet<String>();
        for (int kind=1;kind<=3;kind++) for (int wing=0;wing<3;wing++) {
            double lastHp=0;
            for (int stage=kind;stage<=3;stage++) {
                var site=new RealmSite(BlockPos.ZERO,kind,stage,0,BlockPos.ZERO);
                var level=t.getLevel().getServer().getLevel(site.dimension());
                var pack=RealmWings.create(level,site,wing);
                var guard=pack.getFirst();
                t.assertTrue(pack.size()==1 && guard.getMaxHealth()>lastHp && guard.isPersistenceRequired()
                        && !guard.canPickUpLoot() && guard.getMainHandItem().isEmpty()
                        && guard.hasEffect(MobEffects.WATER_BREATHING) && guard.hasEffect(MobEffects.FIRE_RESISTANCE)
                        && guard.getNavigation() instanceof GroundPathNavigation nav && !nav.canPassDoors(),
                        "incorrect stage or protection "+kind+"/"+stage+"/"+wing);
                lastHp=guard.getMaxHealth();
                if (stage==kind) t.assertTrue(names.add(guard.getCustomName().getString()),"duplicate keeper name");
                if (kind==1) {
                    t.assertTrue(guard.getType()==EntityType.DROWNED && guard.getItemBySlot(EquipmentSlot.HEAD).is(Items.SEAGRASS)
                            && guard.getAttributeValue(Attributes.SPAWN_REINFORCEMENTS_CHANCE)==0,"uncovered drowned");
                } else if (kind==2) {
                    t.assertTrue(guard.getType()==EntityType.PIGLIN_BRUTE
                            && guard.saveWithoutId(new CompoundTag()).getBoolean("IsImmuneToZombification"),"brute conversion");
                } else {
                    var enderman=EntityType.ENDERMAN.create(level);
                    var ordinary=EntityType.ENDERMITE.create(level);
                    enderman.setTarget(guard);
                    t.assertTrue(enderman.getTarget()==null && !enderman.isCreepy(),"idle enderman enraged");
                    enderman.setTarget(ordinary);
                    t.assertTrue(enderman.getTarget()==ordinary,"ordinary endermite protection leaked");
                    enderman.setTarget(guard);
                    t.assertTrue(guard.getType()==EntityType.ENDERMITE && guard.getAttributeValue(Attributes.SCALE)>1.5
                            && enderman.getTarget()==ordinary,"enderman changed target");
                }
            }
        }
        t.assertTrue(RealmWings.approach(1)>RealmWings.approach(3) && RealmWings.warning(3)>=40,"stage timing");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void everySideHallHasAPersonalCounter(GameTestHelper t) {
        var p=new FakePlayer(t.getLevel(),new GameProfile(UUID.randomUUID(),"WingGeometry"));
        var origin=new Vec3(10,80,-20);
        var pos=origin.add(0,0,-3);
        var mark=new CompoundTag();
        p.setPos(pos);
        p.setYRot(0);
        p.setXRot(0);
        t.assertTrue(!BALLAST.safe(mark,p,origin,0) && !TETHER.safe(mark,p,origin,0),"unbraced");
        p.setShiftKeyDown(true);
        t.assertTrue(BALLAST.safe(mark,p,origin,0) && TETHER.safe(mark,p,origin,0),"brace");
        p.setYRot(180);
        t.assertTrue(!TETHER.safe(mark,p,origin,0) && FLARE.safe(mark,p,origin,0),"turn away");
        p.setShiftKeyDown(false);
        p.setYRot(0);
        t.assertTrue(!FLARE.safe(mark,p,origin,0) && !LIFT.safe(mark,p,origin,0),"face flare");
        p.setXRot(-65);
        t.assertTrue(LIFT.safe(mark,p,origin,0),"look up");
        CURRENT.lock(mark,pos,origin,0);
        p.setPos(pos.add(2,0,0));
        t.assertTrue(CURRENT.safe(mark,p,origin,0) && !CURRENT.safe(mark,p,origin,1),"crosscurrent axis");
        mark=new CompoundTag();
        COALS.lock(mark,pos,origin,0);
        COALS.sample(mark,pos.add(1.5,0,0),20);
        t.assertTrue(!COALS.safe(mark,p,origin,0),"half the walk was enough");
        COALS.sample(mark,pos,15);
        t.assertTrue(COALS.safe(mark,p,origin,0) && !QUENCH.safe(mark,p,origin,0),"running in a loop");
        p.setPos(origin.add(1,0,0));
        t.assertTrue(QUENCH.safe(mark,p,origin,0),"cool inner field");
        REFLECTION.lock(mark,pos,origin,0);
        p.setPos(pos);
        t.assertTrue(!REFLECTION.safe(mark,p,origin,0),"same side of mirror");
        p.setPos(origin.add(0,0,2.5));
        t.assertTrue(REFLECTION.safe(mark,p,origin,0),"reflected mark");
        SONAR.sample(mark,pos,14);
        t.assertTrue(SONAR.safe(mark,p,origin,0),"quiet");
        SONAR.sample(mark,pos.add(0,.9,0),8);
        SONAR.sample(mark,pos,0);
        t.assertTrue(!SONAR.safe(mark,p,origin,0),"jump and return escaped sonar");
        t.succeed();
    }

    private static final class Diver extends ServerPlayer implements AutoCloseable {
        final EmbeddedChannel channel;
        int warnings;

        Diver(ServerLevel world,String name) {
            super(world.getServer(),world,new GameProfile(UUID.randomUUID(),name),ClientInformation.createDefault());
            var link=new Connection(PacketFlow.SERVERBOUND);
            channel=new EmbeddedChannel(link);
            world.getServer().getPlayerList().placeNewPlayer(link,this,CommonListenerCookie.createInitial(getGameProfile(),false));
            setGameMode(GameType.SURVIVAL);
            for (int i=0;i<61;i++) tick();
        }

        @Override public void displayClientMessage(Component message,boolean actionBar) {
            if (actionBar && message.getContents() instanceof TranslatableContents key
                    && key.getKey().startsWith(RealmWings.TEXT)) warnings++;
            super.displayClientMessage(message,actionBar);
        }

        @Override public void close() {
            disconnect();
            serverLevel().getServer().getPlayerList().remove(this);
            channel.finishAndReleaseAll();
        }
    }

    private static void advance(Mob keeper,RealmSite site,ServerPlayer target,int ticks) {
        for (int i=0;i<ticks;i++)
            RealmWings.tick(target.serverLevel(),keeper,site.node(2).above(),site,2,target);
    }

    @GameTest(template="empty",batch=BATCH)
    public static void sonarWarnsOnceAndIgnoresUnmarkedPlayers(GameTestHelper t) {
        var world=t.getLevel();
        var center=t.absolutePos(new BlockPos(2,1,2));
        var site=new RealmSite(center.offset(16,0,-16),1,2,17,center);
        var base=center.getBottomCenter();
        var floor=world.getBlockState(center.below());
        var mob=RealmWings.create(world,site,2).getFirst();
        try (var a=new Diver(world,"TideA"); var b=new Diver(world,"TideB"); var late=new Diver(world,"TideLate")) {
            world.setBlock(center.below(),Blocks.LODESTONE.defaultBlockState(),2);
            mob.moveTo(base.add(0,0,-1));
            t.assertTrue(world.addFreshEntity(mob),"missing tide keeper");
            a.setPos(base.add(-1,0,0));
            b.setPos(base.add(1,0,0));
            late.setPos(base.add(6,0,0));
            float hpA=displayedHealth(a), hpB=displayedHealth(b), hpLate=displayedHealth(late);
            int start=RealmWings.approach(site.stage()), warning=RealmWings.warning(site.stage());
            advance(mob,site,a,start);
            var roster=mob.getPersistentData().getCompound(TheAncientSouls.MOD_ID+":realm_keeper_cast")
                    .getList("Roster",net.minecraft.nbt.Tag.TAG_COMPOUND);
            var marked=new java.util.HashSet<UUID>();
            for (int i=0;i<roster.size();i++) marked.add(roster.getCompound(i).getUUID("Player"));
            t.assertTrue(mob.isNoAi() && marked.contains(a.getUUID()) && marked.contains(b.getUUID())
                    && !marked.contains(late.getUUID()),"unexpected roster");
            t.assertTrue(a.warnings==0 && b.warnings==0 && late.warnings==0,"action bar at start of sonar");
            a.setPos(base.add(-1,0,1));
            late.setPos(base.add(0,0,1));
            advance(mob,site,b,warning-14);
            t.assertTrue(a.warnings==0 && b.warnings==0 && late.warnings==0,"action bar on second sonar cue");
            b.setPos(base.add(1,0,1));
            late.setPos(base.add(0,0,2));
            advance(mob,site,a,13);
            t.assertTrue(displayedHealth(b)==hpB,"early hit");
            b.setPos(base.add(1,0,0));
            advance(mob,site,b,1);
            t.assertTrue(displayedHealth(a)==hpA && displayedHealth(b)<hpB && b.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)
                    && displayedHealth(late)==hpLate,"reassigned mark or unannounced hit");
            t.assertTrue(a.warnings==0 && b.warnings==0 && late.warnings==0,"action bar during sonar");
            float after=displayedHealth(b);
            advance(mob,site,b,RealmWings.REST);
            t.assertTrue(!mob.isNoAi() && displayedHealth(b)==after,"repeated impact");
            advance(mob,site,b,start);
            RealmWings.reset(mob);
            mob.setNoAi(false);
            advance(mob,site,b,warning);
            t.assertTrue(displayedHealth(b)==after && displayedHealth(late)==hpLate
                    && world.getBlockState(center.below()).is(Blocks.LODESTONE),"reset replayed the strike");
        } finally {
            mob.discard();
            world.setBlock(center.below(),floor,2);
        }
        t.succeed();
    }
}
