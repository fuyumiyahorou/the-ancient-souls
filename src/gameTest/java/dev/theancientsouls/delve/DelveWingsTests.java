package dev.theancientsouls.delve;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import static dev.theancientsouls.trauma.Trauma.displayedHealth;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.delve.DelveWingsPattern.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DelveWingsTests {
    private static final String BATCH = "delve_wings";

    @GameTest(template="empty",batch=BATCH)
    public static void nineWingsUseDistinctUnarmedDefenders(GameTestHelper test) {
        var names = new HashSet<String>();
        var types = List.of(EntityType.BOGGED,EntityType.WITHER_SKELETON,EntityType.STRAY);
        for (int rank=1;rank<=3;rank++) for (int wing=0;wing<3;wing++) {
            var pack = DelveWings.create(test.getLevel(),rank,wing);
            test.assertTrue(pack.size()==(wing==2 ? 2 : 1) && pack.getFirst().getType()==types.get(rank-1),
                    "wrong defender pack "+rank+"/"+wing);
            for (var guard : pack) {
                test.assertTrue(guard.hasCustomName() && names.add(guard.getCustomName().getString())
                        && guard.isPersistenceRequired() && !guard.canPickUpLoot() && guard.getHealth()==guard.getMaxHealth(),
                        "missing name, health or ownership protections");
                for (var slot : EquipmentSlot.values())
                    test.assertTrue(guard.getItemBySlot(slot).isEmpty(),"issued equipment could drop from "+slot);
            }
        }
        test.assertTrue(DelveWings.create(test.getLevel(),4,0).isEmpty() && DelveWings.create(test.getLevel(),1,3).isEmpty(),
                "unknown floor or arena accepted as a wing");
        test.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void everyPatternHasAReachableCounter(GameTestHelper test) {
        var shapes = new HashSet<String>();
        var seen = new HashSet<DelveWingsPattern>();
        for (int rank=1;rank<=3;rank++) for (int wing=0;wing<3;wing++) for (boolean alt : new boolean[]{false,true}) {
            var pattern = choose(rank,wing,alt);
            if (!seen.add(pattern)) continue;
            int safe=0, danger=0;
            var map = new StringBuilder();
            for (int x=-4;x<=4;x++) for (int z=-4;z<=4;z++) {
                if (pattern.hit(x,0,z,2,-1)) { danger++; map.append('X'); }
                else { safe++; map.append('.'); }
            }
            test.assertTrue(shapes.add(map.toString()) && danger>0 && (safe>=5 || pattern==QUAKE
                    && !pattern.hit(0,.6,0,0,0)),"impossible or repeated "+pattern);
        }
        test.assertTrue(seen.size()==values().length && !EAST.hit(-2,0,0,0,0) && !WEST.hit(2,0,0,0,0)
                && !CROSS.hit(-3,0,3,0,0) && !HEARTH.hit(3,0,0,0,0)
                && !RING.hit(2,0,0,0,0) && !VENTS_X.hit(-2,0,0,0,0) && !VENTS_Z.hit(0,0,3,0,0)
                && !DIAGONALS.hit(0,0,-4,0,0) && !CENTER.hit(0,0,0,0,0)
                && !ANCHOR.hit(3,0,1,3,1) && !ECHO.hit(0,0,1,3,1),"warning differs from safe tiles");
        test.succeed();
    }

    private static final class Runner extends ServerPlayer implements AutoCloseable {
        private final EmbeddedChannel channel;
        int warnings;

        Runner(ServerLevel world,String name) {
            super(world.getServer(),world,new GameProfile(UUID.randomUUID(),name),
                    net.minecraft.server.level.ClientInformation.createDefault());
            var link = new Connection(PacketFlow.SERVERBOUND);
            channel = new EmbeddedChannel(link);
            world.getServer().getPlayerList().placeNewPlayer(link,this,CommonListenerCookie.createInitial(getGameProfile(),false));
            setGameMode(GameType.SURVIVAL);
            // Run vanilla spawn protection down before the isolated combat sequence.
            for (int i=0;i<61;i++) tick();
        }

        @Override public void displayClientMessage(Component message,boolean actionBar) {
            if (actionBar && message.getContents() instanceof TranslatableContents text
                    && text.getKey().startsWith("wings.the_ancient_souls.")) warnings++;
            super.displayClientMessage(message,actionBar);
        }

        @Override public void close() {
            disconnect();
            serverLevel().getServer().getPlayerList().remove(this);
            channel.finishAndReleaseAll();
        }
    }

    private static void step(Mob mob,BlockPos center,Runner target,int ticks) {
        for (int i=0;i<ticks;i++) DelveWings.tick(target.serverLevel(),mob,center,3,0,target);
    }

    @GameTest(template="empty",batch=BATCH)
    public static void personalEchoNeverFollowsOrHitsALateEntrant(GameTestHelper test) {
        var world = test.getLevel();
        var center = test.absolutePos(new BlockPos(2,1,2));
        var base = center.getBottomCenter();
        var original = world.getBlockState(center.below());
        var mob = DelveWings.create(world,3,0).getFirst();
        try (var a=new Runner(world,"WingA"); var b=new Runner(world,"WingB"); var late=new Runner(world,"WingLate")) {
            world.setBlock(center.below(),Blocks.LODESTONE.defaultBlockState(),2);
            mob.moveTo(base.add(0,0,-1.5));
            test.assertTrue(world.addFreshEntity(mob),"missing leader");
            a.setPos(base.add(-1.5,0,0));
            b.setPos(base.add(1.5,0,0));
            late.setPos(base.add(6,0,0));
            float hpA=displayedHealth(a), hpB=displayedHealth(b), hpLate=displayedHealth(late);
            step(mob,center,a,DelveWings.approach(3));
            var roster=mob.getPersistentData().getCompound(TheAncientSouls.MOD_ID+":wing_cast");
            test.assertTrue(mob.isNoAi() && roster.getCompound(a.getStringUUID()).getInt("Session")==a.getId()
                    && roster.getCompound(b.getStringUUID()).getInt("Session")==b.getId()
                    && !roster.contains(late.getStringUUID()),"wrong echo roster");
            test.assertTrue(a.warnings==0 && b.warnings==0 && late.warnings==0,"action bar at start of echo");
            // A enters B's circle. The late entrant takes A's old spot without receiving a tell.
            a.setPos(base.add(1.5,0,1));
            late.setPos(base.add(-1.5,0,0));
            step(mob,center,b,DelveWings.WINDUP-1);
            test.assertTrue(displayedHealth(a)==hpA && displayedHealth(b)==hpB && displayedHealth(late)==hpLate,"premature damage");
            step(mob,center,b,1);
            test.assertTrue(displayedHealth(a)==hpA && displayedHealth(b)<hpB && b.hasEffect(MobEffects.WEAKNESS)
                    && displayedHealth(late)==hpLate,"target switch moved a circle or hit a late entrant");
            test.assertTrue(a.warnings==0 && b.warnings==0 && late.warnings==0,"action bar during echo");
            float after=displayedHealth(b);
            step(mob,center,b,DelveWings.RECOVERY);
            test.assertTrue(!mob.isNoAi() && displayedHealth(b)==after,"repeated hit during recovery");
            step(mob,center,b,DelveWings.approach(3));
            DelveWings.reset(mob);
            mob.setNoAi(false);
            step(mob,center,b,DelveWings.WINDUP);
            test.assertTrue(displayedHealth(b)==after && displayedHealth(late)==hpLate
                    && world.getBlockState(center.below()).is(Blocks.LODESTONE),"retreat replayed cast or changed floor");
        } finally {
            mob.discard();
            world.setBlock(center.below(),original,2);
        }
        test.succeed();
    }
}
