package dev.theancientsouls.events;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.ecology.RimeLurker;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.MagmaCube;
import net.neoforged.neoforge.event.EventHooks;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** An isolated world ledger and a reversible, one-section environmental fixture. */
final class EventTestsFixture implements AutoCloseable {
    final GameTestHelper t;
    final MinecraftServer server;
    final ServerLevel world;
    final EventKind kind;
    final BlockPos pos;
    private final EventData original;
    private final DelveBattlePressure pressure;
    private final long day;
    private final boolean spawn,loot;
    private final LinkedHashMap<BlockPos,BlockState> blocks=new LinkedHashMap<>();
    private final ArrayList<Holder<Biome>> biomes=new ArrayList<>();
    private final ArrayList<UUID> spawned=new ArrayList<>();
    private PalettedContainer<Holder<Biome>> cells() {
        var chunk=world.getChunkAt(pos);
        return (PalettedContainer<Holder<Biome>>)chunk.getSection(world.getSectionIndex(pos.getY())).getBiomes();
    }

    EventTestsFixture(GameTestHelper t,EventKind kind) {
        this(t,kind,new ChunkPos(128,0));
    }

    /** Keep live arrows off the persistence test's unload lane, including across server runs. */
    static ChunkPos firingLane(GameTestHelper t) {
        var origin=t.absolutePos(new BlockPos(2,1,2));
        return new ChunkPos(256+Math.floorMod(origin.getX(),65536),Math.floorMod(origin.getZ(),65536));
    }

    EventTestsFixture(GameTestHelper t,EventKind kind,ChunkPos end) {
        this.t=t;
        this.kind=kind;
        server=t.getLevel().getServer();
        world=server.getLevel(kind.dimension());
        var here=new ChunkPos(t.absolutePos(new BlockPos(2,1,2)));
        pos=kind==EventKind.HUNT ? new BlockPos(here.getMiddleBlockX(),216,here.getMiddleBlockZ())
                : kind==EventKind.DRIFT ? new BlockPos(end.getMiddleBlockX(),216,end.getMiddleBlockZ()) : new BlockPos(8,216,8);
        var cells=cells();
        var key=switch(kind) {
            case HUNT -> Biomes.FROZEN_PEAKS;
            case TIDE -> Biomes.BASALT_DELTAS;
            case DRIFT -> Biomes.END_HIGHLANDS;
        };
        var biome=world.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(key);
        original=WorldEvents.data(world);
        pressure=new DelveBattlePressure(world);
        install(new EventData());
        day=server.overworld().getDayTime();
        var rules=world.getGameRules();
        spawn=rules.getBoolean(GameRules.RULE_DOMOBSPAWNING);
        loot=rules.getBoolean(GameRules.RULE_DOMOBLOOT);
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(true,server);
        rules.getRule(GameRules.RULE_DOMOBLOOT).set(true,server);
        time(18000);
        for(int i=0;i<64;i++) biomes.add(cells.getAndSet(i&3,(i>>2)&3,i>>4,biome));
        for (int x=-3;x<=3;x++) for (int z=-3;z<=3;z++) block(pos.offset(x,-1,z),Blocks.STONE);
    }

    void install(EventData data) { server.overworld().getDataStorage().set(WorldEvents.KEY,data); }
    EventData data() { return WorldEvents.data(world); }
    long now() { return server.overworld().getGameTime(); }
    void time(long value) {
        server.overworld().setDayTime(value);
        server.overworld().updateSkyBrightness();
    }
    void block(BlockPos at,Block type) {
        blocks.putIfAbsent(at,world.getBlockState(at));
        world.setBlock(at,type.defaultBlockState(),2);
    }
    void unlock() {
        // Five rank-V victories and both capped minor pools yield 50.32 adventure.
        // A participant's dimension visit can add 15 but not the sixth species needed for V.
        for(int i=0;i<5;i++) WorldPressure.record(world,"boss","event_test_"+i,5);
        for(int i=0;i<4;i++) for (String type:new String[]{"special","elite"})
            WorldPressure.record(world,type,"event_test_"+i,3);
        t.assertTrue(WorldPressure.bossCount(world)==5 && WorldPressure.stage(world)==3,
                "failed to reach event pressure: "+WorldPressure.adventurePoints(world));
    }
    WorldEvents.Window begin() {
        t.assertTrue(WorldEvents.habitat(world,pos,kind) && WorldEvents.start(world,pos,kind),"start "+kind+" "+pos);
        return activate();
    }
    WorldEvents.Window activate() {
        var w=WorldEvents.current(world);
        t.assertTrue(w!=null && w.start()>now() && WorldEvents.active(world,pos)==null,"missing warning");
        // Advance only this window relative to the real server clock, never all other timed systems.
        data().window=new WorldEvents.Window(w.id(),kind,w.center(),w.radius(),now(),now()+w.end()-w.start());
        var active=WorldEvents.active(world,pos);
        t.assertTrue(active!=null && active.id()==w.id(),"active window missing");
        return active;
    }
    @Override public void close() {
        for (var uuid:spawned) if (world.getEntity(uuid) instanceof Mob mob) mob.discard();
        blocks.forEach((at,state)->world.setBlock(at,state,2));
        var cells=cells();
        for (int i=0;i<biomes.size();i++) cells.set(i&3,(i>>2)&3,i>>4,biomes.get(i));
        install(original);
        pressure.close();
        time(day);
        world.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(spawn,server);
        world.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(loot,server);
    }
    Mob spawn(MobSpawnType reason) {
        Mob mob=switch(kind) {
            case HUNT -> RimeLurker.TYPE.get().create(world);
            case TIDE -> EntityType.MAGMA_CUBE.create(world);
            case DRIFT -> EntityType.ENDERMAN.create(world);
        };
        // Keep unique identities but select the original hunter band. Dispatch NeoForge's
        // real finalization hook; the test never writes the hunter or event marker.
        while (Math.floorMod(mob.getUUID().hashCode(),100)>5) mob.setUUID(UUID.randomUUID());
        mob.getRandom().setSeed(97);
        mob.setPos(pos.east(2).getBottomCenter());
        EventHooks.finalizeMobSpawn(mob,world,world.getCurrentDifficultyAt(pos),reason,null);
        if (mob instanceof MagmaCube cube) cube.setSize(1,true);
        t.assertTrue(world.addFreshEntity(mob),"add "+kind+" "+reason);
        spawned.add(mob.getUUID());
        return mob;
    }
    Mob enemy() {
        var mob=spawn(MobSpawnType.NATURAL);
        t.assertTrue(EventEncounters.id(mob)==data().window.id() && !EventEncounters.mark(mob,MobSpawnType.NATURAL),
                "natural identity missing or rolled twice "+kind+" "+mob.getPersistentData());
        return mob;
    }

    static final class Participant extends ServerPlayer implements AutoCloseable {
        private final EmbeddedChannel channel;
        final ArrayList<String> eventChat = new ArrayList<>();
        @Override public void sendSystemMessage(Component message, boolean overlay) {
            super.sendSystemMessage(message,overlay);
            if (message.getContents() instanceof TranslatableContents line
                    && line.getKey().startsWith("event.the_ancient_souls."))
                eventChat.add((overlay ? "overlay:" : "") + line.getKey().substring("event.the_ancient_souls.".length()));
        }
        int alerts;
        net.minecraft.sounds.SoundEvent lastAlert;
        @Override public void playNotifySound(net.minecraft.sounds.SoundEvent sound,net.minecraft.sounds.SoundSource source,
                                              float volume,float pitch) {
            super.playNotifySound(sound,source,volume,pitch);
            if (source==net.minecraft.sounds.SoundSource.HOSTILE && volume>0 && pitch>0) {
                lastAlert=sound;
                alerts++;
            }
        }
        Participant(EventTestsFixture f,GameProfile profile) {
            super(f.server,f.server.overworld(),profile,ClientInformation.createDefault());
            var conn=new Connection(PacketFlow.SERVERBOUND);
            channel=new EmbeddedChannel(conn);
            NetworkRegistry.configureMockConnection(conn);
            var cookie=new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
            f.server.getPlayerList().placeNewPlayer(conn,this,cookie);
            setGameMode(GameType.SURVIVAL);
            moveToSite(this,f);
            // Isolate event payouts from the same item awarded separately for regular special kills.
            dev.theancientsouls.core.PlayerState.permanent(this).putLong("hunt_echo_special",f.server.overworld().getGameTime());
        }
        Participant(EventTestsFixture f,String name) {
            this(f,new GameProfile(UUID.randomUUID(),name));
            getInventory().clearContent();
        }
        static void moveToSite(ServerPlayer p,EventTestsFixture f) {
            var at=f.pos.getBottomCenter();
            if(p.level()!=f.world) {
                p.teleportTo(f.world,at.x,at.y,at.z,0,0);
                p.hasChangedDimension();
            } else p.setPos(at);
            p.setOnGround(true);
        }
        @Override public void close() {
            var current=connection.player;
            current.disconnect();
            current.serverLevel().getServer().getPlayerList().remove(current);
            channel.finishAndReleaseAll();
        }
    }
}
