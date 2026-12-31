package dev.theancientsouls.abyss.gate;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.abyss.heroes.ExpeditionHeroes;
import dev.theancientsouls.bestiary.BestiaryLedger;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.SoulSeals;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.travel.Travel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class AbyssGateTests {
    private static final String BATCH="abyss_gates";

    private static ItemStack seal(int i) {
        return new ItemStack(SoulSeals.forDimension(i==0?Level.OVERWORLD:i==1?Level.NETHER:Level.END));
    }

    private static GateData reload(GateData data,ServerLevel level) {
        var registries=level.registryAccess();
        return GateData.load(data.save(new CompoundTag(),registries),registries);
    }

    @GameTest(template="empty",batch=BATCH)
    public static void gateAllOrdersAndRace(GameTestHelper t) {
        for (int a=0;a<3;a++) for (int b=0;b<3;b++) {
            if (a==b) continue;
            int c=3-a-b;
            var data=new GateData();
            var door=new AbyssGates.Door(new BlockPos(a*70,-30,b*70),Direction.WEST,5);
            var city=data.remember(door);
            t.assertTrue(city.mask==0 && !city.open(),"pre-filled");
            var wrong=seal(b);
            t.assertTrue(data.insert(city,a,wrong)==GateData.Result.WRONG && wrong.getCount()==1
                    && data.insert(city,a,new ItemStack(Items.ECHO_SHARD))==GateData.Result.WRONG,"substitute seal");
            var first=seal(a);
            t.assertTrue(data.insert(city,a,first)==GateData.Result.INSERTED && first.isEmpty(),"first slot");
            data=reload(data,t.getLevel());
            city=data.remember(new AbyssGates.Door(door.anchor(),door.front(),2));
            t.assertTrue(city.filled(a) && !city.open() && city.door.hero()==5,"partial restart changed hero or mask");
            t.assertTrue(data.insert(city,b,wrong)==GateData.Result.INSERTED && wrong.isEmpty(),"second slot");
            var one=seal(c);
            var two=seal(c);
            t.assertTrue(data.insert(city,c,one)==GateData.Result.OPENED && data.insert(city,c,two)==GateData.Result.FILLED
                    && one.isEmpty() && two.getCount()==1 && city.open(),"concurrent last payment");
            var other=data.remember(new AbyssGates.Door(door.anchor().east(500),Direction.SOUTH,0));
            t.assertTrue(other.mask==0 && !other.open() && other.origin.distSqr(city.origin)>=512*512,"gates leaked");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void gateWorldLayoutAndPersistence(GameTestHelper t) {
        var data=new GateData();
        var regions=new HashSet<BlockPos>();
        for (int i=0;i<1024;i++) {
            var door=new AbyssGates.Door(new BlockPos(i*32,-29,30),Direction.from2DDataValue(i&3),i&7);
            var city=data.remember(door);
            for (int slot=0;slot<3;slot++) {
                t.assertTrue(door.slot(door.socket(slot))==slot,"rotated socket");
                data.insert(city,slot,seal(slot));
            }
            t.assertTrue(regions.add(city.origin) && data.at(city.entry())==city && data.at(city.arena())==city
                    && city.inside(city.exit()) && !city.inside(city.origin.south(48)),"wrong region "+i);
            var slices=new HashSet<ChunkPos>();
            while (!city.ready()) {
                int next=city.nextPiece();
                t.assertTrue(slices.add(city.piece(next)),"duplicate slice");
                city.built|=1L<<next;
            }
            t.assertTrue(slices.size()==55 && !data.advance(city,1),"fragment available too soon");
            if (i%3>0) t.assertTrue(data.advance(city,0) && !data.advance(city,0) && city.inside(city.arena()),"hero replay");
            if (i%3==2) t.assertTrue(data.advance(city,1) && !data.advance(city,1),"fragment replay");
        }
        var copy=reload(data,t.getLevel());
        int i=0;
        for (var city:copy.cities.values()) {
            t.assertTrue(city.door.hero()==(i&7) && city.won==i%3 && city.ready(),"restart reset city "+i);
            i++;
        }
        t.assertTrue(i==1024 && copy.current.isEmpty() && copy.trips.isEmpty(),"wrong restored history");
        t.succeed();
    }

    private static final class Visitor implements AutoCloseable {
        final EmbeddedChannel channel;
        final ServerPlayer player;
        Visitor(ServerLevel level,String name) {
            var profile=new GameProfile(UUID.randomUUID(),name);
            var cookie=CommonListenerCookie.createInitial(profile,false);
            var connection=new Connection(PacketFlow.SERVERBOUND);
            channel=new EmbeddedChannel(connection);
            player=new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
            level.getServer().getPlayerList().placeNewPlayer(connection,player,cookie);
            player.setGameMode(GameType.SURVIVAL);
        }
        void position(BlockPos p) {
            player.teleportTo(p.getX()+.5,p.getY(),p.getZ()+.5);
            player.hasChangedDimension();
            player.fallDistance=0;
        }
        @Override public void close() {
            player.disconnect();
            player.serverLevel().getServer().getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
    }

    private static void click(ServerPlayer player,BlockPos pos) {
        var hit=new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false);
        GateFrame.click(new PlayerInteractEvent.RightClickBlock(player,InteractionHand.MAIN_HAND,pos,hit));
    }

    @GameTest(template="empty",batch=BATCH)
    public static void heroRosterSurvivesLegacyAndRestart(GameTestHelper t) {
        var data=new GateData();
        var door=new AbyssGates.Door(new BlockPos(12,-40,25),Direction.NORTH,3);
        var city=data.remember(door);
        for (int i=0;i<3;i++) data.insert(city,i,seal(i));
        city.built=GateData.FINISHED;
        t.assertTrue(city.nextHero(3)<0 && !data.victory(city,0,1) && data.advance(city,0),"lost fixed first hero");
        var access=t.getLevel().registryAccess();
        var old=data.save(new CompoundTag(),access);
        old.getList("Cities",net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).remove("DefeatedHeroes");
        data=GateData.load(old,access);
        city=data.remember(door);
        t.assertTrue(city.defeated==8 && !data.victory(city,1,3) && city.nextHero(3)==4,
                "legacy first victory reissued");
        for (int i=1;i<=7;i++) {
            int kind=(3+i)&7;
            int stage=i<=3?1:2;
            t.assertTrue(city.nextHero(3)==kind && data.victory(city,stage,kind)
                    && !data.victory(city,stage,kind) && city.won==stage && city.inside(city.origin.south(48)),
                    "extra hero reset campaign or replayed "+kind);
            if (i==3) t.assertTrue(data.advance(city,1) && !data.advance(city,1),"fragment replay");
            data=reload(data,t.getLevel());
            city=data.remember(door);
        }
        var other=data.remember(new AbyssGates.Door(door.anchor().west(320),Direction.NORTH,3));
        t.assertTrue(city.defeated==255 && city.nextHero(3)<0 && city.won==2 && city.ready()
                && city.door.equals(door) && other.defeated==0,"city roster did not remain local");
        t.succeed();
    }

    private static void choose(ServerPlayer p,BlockPos altar,boolean confirm) {
        p.setShiftKeyDown(confirm);
        try {
            var hit=new BlockHitResult(Vec3.atCenterOf(altar),Direction.WEST,altar,false);
            AbyssGates.use(new PlayerInteractEvent.RightClickBlock(p,InteractionHand.MAIN_HAND,altar,hit));
        } finally { p.setShiftKeyDown(false); }
    }

    private static void legacyResidents(GameTestHelper t,GateData current,GateData.City city,Visitor first,Visitor second) {
        var home=t.getLevel();
        var raw=current.save(new CompoundTag(),home.registryAccess());
        var entry=raw.getList("Cities",net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        entry.remove("Guests");
        entry.remove("Hosts");
        entry.remove("Legacy");
        var legacy=GateData.load(raw,home.registryAccess());
        var site=legacy.cities.get(city.key());
        var p=first.player;
        var state=PlayerState.permanent(p);
        var frame=site.door.anchor();
        home.getDataStorage().set(GateData.KEY,legacy);
        try {
            first.position(site.altar().west(2));
            var other=legacy.remember(new AbyssGates.Door(frame.east(800),Direction.SOUTH,2));
            other.mask=7;
            other.built=GateData.FINISHED;
            other.legacy=true;
            state.putLong(AbyssGates.HOME,other.key());
            t.assertTrue(!AbyssGates.resident(legacy,p,site) && !AbyssGates.resident(legacy,p,other),
                    "return anchor admitted a different city or ignored the actual region");
            state.remove(AbyssGates.HOME);
            choose(p,site.altar(),false);
            t.assertTrue(!AbyssGates.resident(legacy,p,site) && site.guests.isEmpty(),"position alone granted access");
            state.putLong(AbyssGates.HOME,site.key());
            first.position(site.court().west(40));
            t.assertTrue(!AbyssGates.resident(legacy,p,site),"outside footprint granted access");
            first.position(site.altar().west(2));
            var modern=reload(current,home);
            var modernCity=modern.cities.get(city.key());
            modernCity.guests.remove(p.getUUID());
            modernCity.hosts.remove(p.getUUID());
            t.assertTrue(!AbyssGates.resident(modern,p,modernCity),"new gate bypassed its guest list");
            modernCity.legacy=true;
            t.assertTrue(AbyssGates.resident(modern,second.player,modernCity)
                    && !modernCity.hosts.contains(second.player.getUUID()),"ordinary invitee became host");
            AbyssGates.bindHeroes(ExpeditionHeroes::create);
            choose(p,site.altar(),false); // right click before the first server tick after login
            choose(p,site.altar(),true);
            var fight=legacy.current.get(site.key());
            t.assertTrue(fight!=null && fight.kind==5 && site.hosts.contains(p.getUUID()),"old resident could not select hero");
            var returning=second.player;
            second.position(site.court().east(2));
            fight.boss.hurt(returning.damageSources().playerAttack(returning),10);
            second.position(site.exit());
            Passage.inside(legacy,returning);
            Passage.pump(home.getServer(),legacy);
            t.assertTrue(returning.level()==home && AbyssGates.home(legacy,returning)==null
                    && site.hosts.contains(returning.getUUID()) && AbyssGates.admitted(returning,frame),
                    "exiting immediately erased the only legacy credential");
            var rule=p.serverLevel().getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
            boolean loot=rule.get();
            try {
                rule.set(false,home.getServer());
                first.position(site.court().west(2));
                fight.boss.invulnerableTime=0;
                fight.boss.hurt(p.damageSources().playerAttack(p),1000);
            } finally { rule.set(loot,home.getServer()); }
            var hero=ExpeditionHeroes.Hero.STAR.id;
            t.assertTrue(BestiaryLedger.kills(p,hero)==1 && BestiaryLedger.kills(returning,hero)==0,
                    "no-loot fight did not separate present and absent contributors");
            var saved=reload(legacy,home);
            home.getDataStorage().set(GateData.KEY,saved);
            saved.rewards.claim(p);
            saved.rewards.claim(returning);
            reload(saved,home).rewards.claim(returning);
            t.assertTrue(BestiaryLedger.kills(p,hero)==1 && BestiaryLedger.kills(returning,hero)==1,
                    "no-loot fight replayed or lost a hero after departure");
            var restored=saved.cities.get(city.key());
            returning.getPersistentData().remove(AbyssGates.READY);
            second.position(frame.south());
            Passage.request(saved,returning,restored,true);
            Passage.pump(home.getServer(),saved);
            t.assertTrue(returning.level()==p.level() && restored.hosts.contains(returning.getUUID())
                    && restored.won==2 && restored.defeated==(city.defeated|(1<<5)) && !other.guests.contains(returning.getUUID()),
                    "old resident lost free return or city history after reload");
            second.position(site.altar().west(3));
        } finally {
            for (var battle:legacy.current.values()) battle.boss.discard();
            home.getDataStorage().set(GateData.KEY,current);
        }
    }

    @GameTest(template="site",batch=BATCH,timeoutTicks=1000)
    public static void gateMultiplayerRetryAndExit(GameTestHelper t) {
        var home=t.getLevel();
        var abyss=home.getServer().getLevel(AbyssGates.ABYSS);
        t.assertTrue(abyss!=null && abyss.getChunkSource().getGenerator() instanceof FlatLevelSource
                && !abyss.dimensionType().bedWorks() && !abyss.dimensionType().respawnAnchorWorks(),"abyss dimension missing");
        var data=new GateData();
        var frame=t.absolutePos(new BlockPos(7,3,7));
        var city=data.remember(new AbyssGates.Door(frame,Direction.SOUTH,4));
        var sites=List.of(city.entry(),city.arena(),city.origin.south(48));
        // Simulate reloading a partly prepared city. The two simultaneous requests share the remaining slices.
        city.built=GateData.FINISHED;
        for (int i=0;i<55;i++) for (var site:sites) if (city.piece(i).equals(new ChunkPos(site))) city.built&=~(1L<<i);
        for (var site:sites) {
            var c=new ChunkPos(site);
            for (int x=-2;x<=2;x++) for (int z=-2;z<=2;z++) abyss.getChunk(c.x+x,c.z+z);
        }
        t.startSequence().thenWaitUntil(()->{
            for (var site:sites)
                abyss.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,new ChunkPos(site),2,-7811,true);
            for (var site:sites) t.assertTrue(abyss.isPositionEntityTicking(site)
                    && abyss.areEntitiesLoaded(ChunkPos.asLong(site)),"waiting for abyss fixture "+site);
        }).thenExecute(()->{
            var oldData=GateData.get(home.getServer());
            var oldDoors=AbyssGates.doors;
            var oldScene=AbyssGates.scene;
            var oldHeroes=AbyssGates.heroes;
            var oldFinal=AbyssGates.fragment;
            var oldHeroRewards=AbyssGates.heroRewards;
            var oldFinalRewards=AbyssGates.fragmentRewards;
            var called=new ArrayList<Integer>();
            var paid=new ArrayList<UUID>();
            var built=new HashSet<ChunkPos>();
            home.getDataStorage().set(GateData.KEY,data);
            try (var pressure=new DelveBattlePressure(home);var first=new Visitor(home,"GateScout");
                 var second=new Visitor(home,"GateHelper")) {
                for (int i=0;i<3;i++) home.setBlock(city.door.socket(i),Blocks.REINFORCED_DEEPSLATE.defaultBlockState(),2);
                AbyssGates.bindDoors((level,pos)->city.door.slot(pos)>=0?city.door:null);
                first.position(frame.south(9));
                first.player.setItemInHand(InteractionHand.MAIN_HAND,seal(0));
                click(first.player,city.door.socket(0));
                t.assertTrue(city.mask==0 && !first.player.getMainHandItem().isEmpty(),"remote socket");
                first.position(frame.south());
                second.position(frame.south());
                home.setBlock(frame.south().below(),Blocks.POLISHED_DEEPSLATE.defaultBlockState(),2);
                home.setBlock(frame.south(),Blocks.AIR.defaultBlockState(),2);
                home.setBlock(frame.south().above(),Blocks.AIR.defaultBlockState(),2);
                var border=abyss.getWorldBorder();
                double size=border.getSize();
                try {
                    border.setSize(190); // Only the southern edge of the scene is out of bounds.
                    click(first.player,city.door.socket(0));
                    t.assertTrue(city.mask==0 && first.player.getMainHandItem().getCount()==1
                            && data.trips.isEmpty(),"border rejection consumed seal or held tickets");
                } finally { border.setSize(size); }
                var ceiling=city.origin.south(48).above(7);
                var previous=abyss.getBlockState(ceiling);
                try {
                    abyss.setBlock(ceiling,Blocks.OBSIDIAN.defaultBlockState(),2);
                    click(first.player,city.door.socket(0));
                    t.assertTrue(city.mask==0 && first.player.getMainHandItem().getCount()==1
                            && data.trips.isEmpty(),"obstructed fragment consumed seal");
                } finally { abyss.setBlock(ceiling,previous,2); }
                click(first.player,city.door.socket(0));
                first.player.setItemInHand(InteractionHand.MAIN_HAND,seal(2));
                click(first.player,city.door.socket(2));
                first.player.setItemInHand(InteractionHand.MAIN_HAND,seal(1));
                second.player.setItemInHand(InteractionHand.MAIN_HAND,seal(1));
                click(first.player,city.door.socket(1));
                click(second.player,city.door.socket(1));
                t.assertTrue(city.open() && first.player.getMainHandItem().isEmpty()
                        && second.player.getMainHandItem().getCount()==1,"simultaneous real socket payment");
                t.assertTrue(AbyssGates.admitted(first.player,frame) && !AbyssGates.mayEnter(second.player,frame),
                        "unused seal granted access to a stranger");
                Passage.request(data,second.player,city,true);
                t.assertTrue(data.trips.isEmpty(),"non-member queued a passage");
                second.player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                first.player.setShiftKeyDown(true);
                GateFrame.invite(new PlayerInteractEvent.EntityInteract(first.player,InteractionHand.MAIN_HAND,second.player));
                t.assertTrue(!AbyssGates.mayEnter(second.player,frame),"absent consent");
                second.player.setShiftKeyDown(true);
                try (var third=new Visitor(home,"GateThird")) {
                    third.position(frame.south(2));
                    third.player.setShiftKeyDown(true);
                    GateFrame.invite(new PlayerInteractEvent.EntityInteract(first.player,InteractionHand.MAIN_HAND,second.player));
                    t.assertTrue(!AbyssGates.mayEnter(third.player,frame),"bystander automatically admitted");
                    GateFrame.invite(new PlayerInteractEvent.EntityInteract(second.player,InteractionHand.MAIN_HAND,third.player));
                    t.assertTrue(!AbyssGates.mayEnter(third.player,frame),"guest re-invited a stranger");
                }
                first.player.setShiftKeyDown(false);
                second.player.setShiftKeyDown(false);
                t.assertTrue(AbyssGates.mayEnter(second.player,frame),"nearby invitation failed");
                var loaded=reload(data,home);
                var old=data.save(new CompoundTag(),home.registryAccess());
                var entry=old.getList("Cities",net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
                entry.remove("Guests");
                entry.remove("Hosts");
                entry.remove("Legacy");
                var migrated=GateData.load(old,home.registryAccess());
                var oldCity=migrated.cities.get(city.key());
                t.assertTrue(oldCity.legacy && !AbyssGates.permitted(migrated,second.player,oldCity),
                        "legacy gate free for strangers");
                second.player.setItemInHand(InteractionHand.MAIN_HAND,seal(2));
                t.assertTrue(!AbyssGates.permitted(migrated,second.player,oldCity)
                        && second.player.getMainHandItem().getCount()==1,"borrowed seal granted free access");
                second.player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                var other=migrated.remember(new AbyssGates.Door(frame.east(800),Direction.SOUTH,2));
                other.mask=7;
                other.legacy=true;
                var grave=new CompoundTag();
                grave.putString("Dimension",AbyssGates.ABYSS.location().toString());
                grave.putUUID("Owner",second.player.getUUID());
                grave.putLong("Position",oldCity.entry().asLong());
                var list=new net.minecraft.nbt.ListTag();
                list.add(grave);
                var state=second.player.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
                second.player.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG,state);
                state.put(MOD_ID+":remains",list);
                t.assertTrue(AbyssGates.permitted(migrated,second.player,oldCity)
                        && !AbyssGates.permitted(migrated,second.player,other),"old grave crossed cities");
                grave.putUUID("Owner",first.player.getUUID());
                t.assertTrue(!AbyssGates.permitted(migrated,second.player,oldCity),"foreign grave granted access");
                state.remove(MOD_ID+":remains");
                t.assertTrue(loaded.cities.get(city.key()).hosts.equals(java.util.Set.of(first.player.getUUID())),
                        "guest gained invitation rights after reload");
                var proof=dev.theancientsouls.core.PlayerState.permanent(second.player);
                proof.putBoolean(MOD_ID+":abyss_legacy_finale",true);
                t.assertTrue(!AbyssGates.permitted(migrated,second.player,oldCity),"global victory unlocked legacy gates");
                proof.remove(MOD_ID+":abyss_legacy_finale");
                home.getDataStorage().set(GateData.KEY,migrated);
                try {
                    var cost=seal(0);
                    cost.setCount(2);
                    second.player.setItemInHand(InteractionHand.MAIN_HAND,cost);
                    click(second.player,city.door.socket(1));
                    t.assertTrue(cost.getCount()==2 && !AbyssGates.mayEnter(second.player,frame),"accidental payment");
                    second.player.setShiftKeyDown(true);
                    click(second.player,city.door.socket(1));
                    click(second.player,city.door.socket(1));
                    t.assertTrue(cost.getCount()==1 && AbyssGates.mayEnter(second.player,frame)
                            && !AbyssGates.mayEnter(second.player,other.door.anchor())
                            && oldCity.hosts.contains(second.player.getUUID()),"legacy payment scope or duplicate debit");
                } finally {
                    home.getDataStorage().set(GateData.KEY,data);
                    second.player.setShiftKeyDown(false);
                    second.player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                }
                t.assertTrue(loaded.cities.get(city.key()).guests.equals(java.util.Set.of(first.player.getUUID(),second.player.getUUID())),
                        "gate membership not saved");
                AbyssGates.bindScene((level,origin,hero,chunk)->{
                    t.assertTrue(built.add(chunk) && hero==4 && origin.equals(city.origin),"repeated scene");
                    for (var at:sites) if (new ChunkPos(at).equals(chunk))
                        for (int x=-3;x<=3;x++) for (int z=-3;z<=3;z++)
                            level.setBlock(at.offset(x,-1,z),Blocks.DEEPSLATE.defaultBlockState(),2);
                });
                AbyssGates.bindHeroes((level,pos,hero)->EntityType.HUSK.create(level));
                AbyssGates.bindFragment((level,pos)->EntityType.HUSK.create(level));
                AbyssGates.bindHeroRewards((mob,kind,players)->{
                    called.add(kind);
                    players.forEach(p->paid.add(p.getUUID()));
                });
                AbyssGates.bindFragmentRewards(AbyssGates.heroRewards);
                double points=WorldPressure.adventurePoints(home);
                int kinds=WorldPressure.bossCount(home);
                for (var visitor:List.of(first,second)) {
                    visitor.position(frame.south());
                    Passage.request(data,visitor.player,city,true);
                }
                for (int i=0;i<6;i++) Passage.pump(home.getServer(),data);
                t.assertTrue(data.visited && data.trips.isEmpty() && built.size()==3 && city.ready()
                        && first.player.level()==abyss && second.player.level()==abyss,"concurrent entry");
                t.assertTrue(AbyssGates.homeCenter(first.player).orElseThrow().equals(city.origin)
                        && AbyssGates.cityAnchor(abyss,city.entry()).orElseThrow().equals(frame)
                        && AbyssGates.reachable(abyss,city.entry()) && !AbyssGates.reachable(abyss,city.origin.south(48))
                        && AbyssGates.cityAnchor(abyss,city.origin.east(80)).isEmpty(),"wrong gate lookup");
                var foreign=EntityType.ZOMBIE.create(abyss);
                foreign.setPos(city.entry().getBottomCenter());
                t.assertTrue(!abyss.addFreshEntity(foreign),"foreign monster admitted");
                var importMob=new EntityTravelToDimensionEvent(EntityType.ZOMBIE.create(home),AbyssGates.ABYSS);
                AbyssGates.dimension(importMob);
                t.assertTrue(importMob.isCanceled(),"mob crossed dimensions");
                var shortcut=new EntityTeleportEvent.ChorusFruit(first.player,city.origin.getX(),80,city.origin.getZ()+48);
                AbyssGates.blink(shortcut);
                t.assertTrue(shortcut.isCanceled(),"teleport bypassed hero");
                first.player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.LAVA_BUCKET));
                var bucket=new PlayerInteractEvent.RightClickItem(first.player,InteractionHand.MAIN_HAND);
                AbyssGates.bucket(bucket);
                t.assertTrue(bucket.isCanceled(),"unprotected fluid placement");
                first.player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                var at=city.arena();
                first.position(at.east(2));
                second.position(at.west(2));
                t.assertTrue(Encounter.deploy(data,abyss,city,first.player)
                        && !Encounter.deploy(data,abyss,city,second.player),"duplicate boss");
                var guard=data.current.get(city.key()).boss;
                guard.hurt(first.player.damageSources().playerAttack(first.player),6);
                float damaged=guard.getHealth();
                first.position(city.entry());
                Encounter.tick(data,abyss);
                t.assertTrue(guard.isAlive() && damaged<guard.getMaxHealth() && guard.getHealth()==damaged,"teammate reset boss");
                second.position(city.entry());
                Encounter.tick(data,abyss);
                t.assertTrue(guard.isRemoved() && city.won==0 && called.isEmpty(),"abandonment rewarded");
                first.position(at.east(2));
                second.position(at.west(2));
                t.assertTrue(Encounter.deploy(data,abyss,city,first.player),"retry");
                var retry=data.current.get(city.key()).boss;
                t.assertTrue(retry.getHealth()==retry.getMaxHealth(),"retry kept wounds");
                retry.hurt(second.player.damageSources().playerAttack(second.player),1000);
                t.assertTrue(city.won==1 && paid.equals(List.of(second.player.getUUID())),"support got personal loot");
                var finalAt=city.arena();
                first.position(finalAt.east(2));
                t.assertTrue(Encounter.deploy(data,abyss,city,first.player),"missing final");
                var boss=data.current.get(city.key()).boss;
                first.position(city.entry());
                second.position(city.entry());
                Encounter.tick(data,abyss);
                t.assertTrue(boss.isRemoved() && city.won==1 && reload(data,home).cities.get(city.key()).won==1,
                        "second wipe revived hero");
                first.position(finalAt.east(2));
                t.assertTrue(Encounter.deploy(data,abyss,city,first.player),"second retry");
                var boss2=data.current.get(city.key()).boss;
                second.position(finalAt.west(2));
                boss2.hurt(second.player.damageSources().playerAttack(second.player),6);
                second.position(city.entry());
                boss2.invulnerableTime=0;
                boss2.hurt(first.player.damageSources().playerAttack(first.player),1000);
                var inventory=second.player.getInventory();
                int books=inventory.countItem(Items.ENCHANTED_BOOK);
                reload(data,home).rewards.claim(second.player);
                reload(data,home).rewards.claim(second.player);
                t.assertTrue(inventory.countItem(Items.ENCHANTED_BOOK)==books+1
                        && BestiaryLedger.kills(second.player,"soul_fragment")==1,"missing or duplicated deferred fragment");
                t.assertTrue(city.won==2 && called.equals(List.of(4,8)) && !Encounter.deploy(data,abyss,city,first.player)
                        && points==WorldPressure.adventurePoints(home) && kinds==WorldPressure.bossCount(home),"outside progress or replay");
                var altar=city.altar();
                var oldAltar=abyss.getBlockState(altar);
                try {
                    abyss.setBlock(altar,Blocks.CHISELED_DEEPSLATE.defaultBlockState(),2);
                    first.position(altar.west(2));
                    second.position(altar.west(3));
                    first.player.getInventory().selected=8;
                    second.player.getInventory().selected=8;
                    choose(first.player,altar,true);
                    t.assertTrue(data.current.isEmpty(),"unconfirmed challenge started");
                    choose(first.player,altar,false);
                    choose(first.player,altar,false);
                    choose(second.player,altar,false);
                    choose(first.player,altar,true);
                    choose(second.player,altar,true);
                    var duel=data.current.get(city.key());
                    t.assertTrue(duel!=null && duel.kind==6 && duel.center.equals(city.court()) && data.current.size()==1
                            && !Encounter.deploy(data,abyss,city,second.player,5),
                            "player selections leaked or simultaneous summon replaced encounter");
                    first.position(city.court().west(2));
                    duel.boss.hurt(first.player.damageSources().playerAttack(first.player),1000);
                    var restored=reload(data,home).cities.get(city.key());
                    t.assertTrue(restored.won==2 && restored.defeated==((1<<4)|(1<<6)) && data.current.isEmpty()
                            && !Encounter.deploy(data,abyss,city,second.player,6) && called.equals(List.of(4,8,6)),
                            "altar replayed a hero, repaid the fragment or changed the selected reward");
                    legacyResidents(t,data,city,first,second);
                } finally { abyss.setBlock(altar,oldAltar,2); }
                Passage.request(data,first.player,city,false);
                Passage.pump(home.getServer(),data);
                t.assertTrue(first.player.level()==home && Travel.clear(home,first.player.blockPosition()),"unsafe return");
                first.player.getPersistentData().remove(AbyssGates.READY);
                try {
                    Passage.request(data,first.player,city,true);
                    border.setSize(128);
                    Passage.pump(home.getServer(),data);
                    t.assertTrue(first.player.level()==home && data.trips.isEmpty()
                            && !AbyssGates.reachable(abyss,city.entry())
                            && AbyssGates.cityAnchor(abyss,city.entry()).orElseThrow().equals(frame)
                            && reload(data,home).at(city.entry()).won==2,"border shrink erased history or allowed entry");
                    Passage.inside(data,second.player);
                    Passage.pump(home.getServer(),data);
                    t.assertTrue(second.player.level()==home,"stranded after border shrink");
                } finally { border.setSize(size); }
                Passage.request(data,first.player,city,true);
                Passage.pump(home.getServer(),data);
                t.assertTrue(first.player.level()==abyss && built.size()==3 && city.won==2,"grave route sealed");
            } finally {
                for (var battle:data.current.values()) battle.boss.discard();
                home.getDataStorage().set(GateData.KEY,oldData);
                AbyssGates.doors=oldDoors;
                AbyssGates.scene=oldScene;
                AbyssGates.heroes=oldHeroes;
                AbyssGates.fragment=oldFinal;
                AbyssGates.heroRewards=oldHeroRewards;
                AbyssGates.fragmentRewards=oldFinalRewards;
                for (var site:sites)
                    abyss.getChunkSource().removeRegionTicket(TicketType.POST_TELEPORT,new ChunkPos(site),2,-7811,true);
            }
        }).thenSucceed();
    }
}
