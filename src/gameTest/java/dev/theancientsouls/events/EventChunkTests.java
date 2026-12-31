package dev.theancientsouls.events;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import com.mojang.authlib.GameProfile;
import dev.theancientsouls.events.EventTestsFixture.Participant;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class EventChunkTests {
    private EventChunkTests() {}

    @GameTest(template="empty",batch="event_real_unload",timeoutTicks=800)
    public static void realEntityAndTerrainUnload(GameTestHelper t) {
        var end=t.getLevel().getServer().getLevel(Level.END);
        var chunk=new ChunkPos(2056>>4,0);
        t.startSequence().thenWaitUntil(()->{
            hold(end,chunk);
            t.assertTrue(end.areEntitiesLoaded(chunk.toLong()),"waiting for End chunk");
        }).thenExecute(()->new RoundTrip(t,chunk).run());
    }

    private static void hold(ServerLevel world,ChunkPos chunk) {
        world.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,chunk,0,-1);
        world.getChunk(chunk.x,chunk.z);
    }

    /** No manual entity save, remove or load: release tickets and wait for the server's chunk manager. */
    private static final class RoundTrip implements Runnable {
        private final GameTestHelper t;
        private final EventTestsFixture f;
        private final ChunkPos chunk;
        private Mob original;
        private UUID id;
        private GameProfile profile;
        private WorldEvents.Window active;
        private boolean released;
        private int ticks;

        RoundTrip(GameTestHelper t,ChunkPos chunk) {
            this.t=t;
            this.chunk=chunk;
            f=new EventTestsFixture(t,EventKind.DRIFT);
        }

        private void release() {
            f.world.getChunkSource().removeRegionTicket(TicketType.POST_TELEPORT,chunk,0,-1);
        }

        private void start() {
            f.unlock();
            active=f.begin();
            try(var p=new Participant(f,"EventReturn")) {
                profile=p.getGameProfile();
                original=f.enemy();
                id=original.getUUID();
                // Freeze only movement and vanilla distance despawning while the last player leaves.
                original.setNoAi(true);
                original.setPersistenceRequired();
                float before=original.getHealth();
                t.assertTrue(original.hurt(p.damageSources().playerAttack(p),3) && original.getHealth()<before
                        && f.world.getEntity(id)==original,"missing opening contribution");
            }
            release();
        }

        private boolean loaded() {
            return f.world.getChunkSource().getChunkNow(chunk.x,chunk.z)!=null;
        }

        @Override public void run() {
            boolean finished=true;
            try {
                t.assertTrue(++ticks<650,"event chunk timed out released="+released+" terrain="+loaded()
                        +" entities="+f.world.areEntitiesLoaded(chunk.toLong())+" removed="+(original==null ? null : original.getRemovalReason()));
                if (ticks==1) start();
                if (!released) {
                    if (!loaded() && !f.world.areEntitiesLoaded(chunk.toLong()) && original.isRemoved()) {
                        t.assertTrue(original.getRemovalReason()==Entity.RemovalReason.UNLOADED_TO_CHUNK,
                                "mob despawned instead of unloading");
                        var nbt=f.data().save(new CompoundTag(),f.world.registryAccess());
                        f.install(EventData.load(nbt,f.world.registryAccess()));
                        WorldEvents.step(f.server);
                        t.assertTrue(active.equals(WorldEvents.current(f.world)) && !WorldEvents.habitat(f.world,f.pos,f.kind)
                                && !loaded(),"scheduler loaded remote terrain or lost window");
                        released=true;
                    }
                } else {
                    hold(f.world,chunk);
                    if (f.world.getEntity(id) instanceof Mob restored) {
                        finish(restored);
                        t.succeed();
                        return;
                    }
                }
                // GameTestInfo removes the current map key after run() returns. Reusing
                // the same Runnable would replace that key and lose the next callback.
                t.runAfterDelay(1,this::run);
                finished=false;
            } finally {
                if (finished) {
                    if (id!=null && f.world.getEntity(id) instanceof Mob mob) mob.discard();
                    release();
                    f.close();
                }
            }
        }

        private void finish(Mob mob) {
            t.assertTrue(mob!=original && mob.isAlive() && EventEncounters.id(mob)==active.id()
                    && active.equals(EventEncounters.live(mob)),"lost restored identity");
            try(var p=new Participant(f,profile); var ally=new Participant(f,"EventFinisher")) {
                mob.invulnerableTime=0;
                t.assertTrue(mob.hurt(ally.damageSources().playerAttack(ally),1000) && mob.isDeadOrDying(),"finishing hit");
                var reward=WorldEvents.rules().reward(f.kind);
                t.assertTrue(p.getInventory().countItem(reward.getItem())==reward.getCount()
                        && ally.getInventory().countItem(reward.getItem())==reward.getCount()
                        && f.data().claimed.size()==2,"offline contribution lost after chunk reload");
                System.out.println("TAS_EVENT_CHUNK unloaded=terrain+entity reloaded=same_uuid receipts=2 ticks="+ticks);
            }
        }
    }
}
