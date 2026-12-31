package dev.theancientsouls.check;

import dev.theancientsouls.adventure.AdventureSync;
import dev.theancientsouls.cartography.MapMarkers;
import dev.theancientsouls.clientmap.MapSurvey;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.ecology.RimeLurker;
import dev.theancientsouls.events.EventBounty.Status;
import dev.theancientsouls.events.EventEncounters;
import dev.theancientsouls.events.EventKind;
import dev.theancientsouls.events.WorldEvents;
import dev.theancientsouls.expedition.ExpeditionItems;
import dev.theancientsouls.expedition.TrialSpire;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.travel.Travel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Stray;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Two processes share timing signals only. No map, challenge or reward values cross via disk. */
final class MapDuo {
    private enum Phase { SPLIT, GUARD, CLEAR, VISIT, TOGETHER, QUALIFIED, QUEUED, PAID }
    private static String[] cues(String side) {
        return Arrays.stream(Phase.values()).map(p->side+"-map-"+p).toArray(String[]::new);
    }
    static final String[] HOST=cues("host"), GUEST=cues("guest");
    private static final BlockPos WEST=new BlockPos(-504,216,504), EAST=new BlockPos(504,216,-504);
    private static final BlockPos BASE=new BlockPos(504,216,248), RIDGE=new BlockPos(248,216,248);

    // Integrated server thread only.
    private static Phase phase;
    private static int age;
    private static RimeLurker hunt;

    private static void signal(Path folder,Phase next) throws IOException {
        phase=next;
        age=0;
        Files.createFile(folder.resolve(HOST[next.ordinal()]));
        Files.createFile(folder.resolve(GUEST[next.ordinal()]));
        System.out.println("TAS_DUO_MAP stage="+next);
    }

    private static boolean ack(Path folder) {
        return Files.isRegularFile(folder.resolve(HOST[phase.ordinal()]+".ok"))
                && Files.isRegularFile(folder.resolve(GUEST[phase.ordinal()]+".ok"));
    }

    private static void move(ServerPlayer p,BlockPos pos) {
        var point=pos.getBottomCenter();
        p.teleportTo(p.serverLevel(),point.x,point.y,point.z,0,0);
        p.setDeltaMovement(Vec3.ZERO);
        p.hurtMarked=true;
        p.fallDistance=0;
    }

    private static void platform(ServerLevel level,BlockPos center) {
        for (var at:BlockPos.betweenClosed(center.offset(-6,-1,-6),center.offset(6,5,6))) {
            boolean edge=Math.abs(at.getX()-center.getX())==6 || Math.abs(at.getZ()-center.getZ())==6;
            var block=at.getY()<center.getY()?Blocks.STONE:edge?Blocks.GLASS:Blocks.AIR;
            level.setBlock(at,block.defaultBlockState(),2);
        }
    }

    private static CompoundTag network(ServerPlayer p,String key) {
        var owner=PlayerState.permanent(p);
        String dim=p.level().dimension().location().toString();
        if (!owner.contains(key)) owner.put(key,new CompoundTag());
        var all=owner.getCompound(key);
        if (!all.contains(dim)) all.put(dim,new CompoundTag());
        return all.getCompound(dim);
    }

    private static String alias(boolean visitor) { return visitor?"East Lodge":"West Lodge"; }

    private static void camp(ServerPlayer p,boolean visitor) {
        var pos=visitor?EAST:WEST;
        var stone=pos.north(2);
        platform(p.serverLevel(),pos);
        p.serverLevel().setBlock(stone,Travel.WAYSTONE.get().defaultBlockState(),2);
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        move(p,pos);
        // Seed existing activations only. The clients must request and assemble their own pages.
        var key=Long.toString(stone.asLong());
        network(p,"waystones").putLong(key,stone.asLong());
        network(p,"waystone_names").putString(key,alias(visitor));
        network(p,"waystone_pins").putBoolean(key,!visitor);
    }

    private static void spire(ServerLevel level) throws Exception {
        for (var pos:BlockPos.betweenClosed(BASE.offset(-6,-1,-6),BASE.offset(6,26,6)))
            level.setBlock(pos,(pos.getY()<=BASE.getY()?Blocks.DIRT:Blocks.AIR).defaultBlockState(),2);
        // Same generator as normal placement. Do not expose a public production entry point for the test.
        var build=TrialSpire.class.getDeclaredMethod("build",WorldGenLevel.class,BlockPos.class,int.class);
        build.setAccessible(true);
        expect(Boolean.TRUE.equals(build.invoke(null,level,BASE,1)),"spire placement");
    }

    private static void start(ServerLevel level) {
        var server=level.getServer();
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true,server);
        level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(true,server);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
        level.setDayTime(18000);
        level.updateSkyBrightness();
        platform(level,RIDGE);
        var chunk=level.getChunkAt(RIDGE);
        var cells=(PalettedContainer<Holder<Biome>>)chunk.getSection(level.getSectionIndex(RIDGE.getY())).getBiomes();
        var peaks=level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.FROZEN_PEAKS);
        for (int i=0;i<64;i++) cells.set(i%4,(i>>2)%4,i>>4,peaks);
        WorldPressure.record(level,"boss","map_duo",3);
        expect(WorldEvents.start(level,RIDGE,EventKind.HUNT),"hunt schedule stage="+WorldPressure.stage(level));
    }

    private static void strike(ServerLevel level,ServerPlayer guest) {
        var inv=guest.getInventory();
        for (int i=0;i<inv.items.size();i++) inv.setItem(i,new ItemStack(Items.STONE,64));
        guest.inventoryMenu.broadcastChanges();
        hunt=RimeLurker.TYPE.get().create(level);
        hunt.setPos(RIDGE.getBottomCenter());
        EventHooks.finalizeMobSpawn(hunt,level,level.getCurrentDifficultyAt(RIDGE),MobSpawnType.NATURAL,null);
        expect(EventEncounters.id(hunt)==WorldEvents.current(level).id() && level.addFreshEntity(hunt),"natural hunt mark");
        hunt.setNoAi(true);
        expect(hunt.hurt(level.damageSources().playerAttack(guest),2) && hunt.isAlive(),"first contribution");
    }

    static boolean tick(ServerPlayer host,ServerPlayer guest,Path folder) throws Exception {
        var level=host.serverLevel();
        if (phase==null) {
            if (guest==null || guest.tickCount<20 || guest.isChangingDimension()) return false;
            expect(!host.getUUID().equals(guest.getUUID()) && guest.serverLevel()==level,"paired owners");
            camp(host,false);
            camp(guest,true);
            start(level);
            signal(folder,Phase.SPLIT);
            return false;
        }
        expect(guest!=null && guest.isAlive() && host.isAlive(),"lost map participant "+phase);
        if (++age%200==0) System.out.println("TAS_DUO_MAP_WAIT "+phase+" age="+age
                +" host="+AdventureSync.local(host)+" guest="+AdventureSync.local(guest));
        expect(age<2000,"map timeout "+phase);
        if (phase==Phase.TOGETHER && WorldEvents.active(level,RIDGE)==null) return false;
        if (!ack(folder)) return false;
        expect(matches(host,phase,false) && matches(guest,phase,true),"server / client mismatch "+phase);
        switch (phase) {
            case SPLIT -> {
                spire(level);
                move(host,BASE.above().west(2));
                move(guest,BASE.above().east(2));
                signal(folder,Phase.GUARD);
            }
            case GUARD -> {
                var guards=level.getEntitiesOfClass(Stray.class,new AABB(BASE).inflate(6),
                        mob->mob.isAlive() && mob.getPersistentData().contains("the_ancient_souls:spire_home"));
                expect(guards.size()==1,"shared first guard");
                var guard=guards.getFirst();
                guard.hurt(level.damageSources().playerAttack(host),10000);
                expect(!guard.isAlive(),"first guard survived");
                signal(folder,Phase.CLEAR);
            }
            case CLEAR -> {
                move(guest,RIDGE.east(2));
                signal(folder,Phase.VISIT);
            }
            case VISIT -> {
                move(host,RIDGE.west(2));
                signal(folder,Phase.TOGETHER);
            }
            case TOGETHER -> {
                move(host,RIDGE.west(2));
                move(guest,RIDGE.east(2));
                strike(level,guest);
                signal(folder,Phase.QUALIFIED);
            }
            case QUALIFIED -> {
                if (age<12) return false;
                hunt.hurt(level.damageSources().playerAttack(guest),10000);
                expect(!hunt.isAlive(),"hunt survivor");
                signal(folder,Phase.QUEUED);
            }
            case QUEUED -> {
                for (var item:level.getEntitiesOfClass(ItemEntity.class,new AABB(RIDGE).inflate(6))) item.discard();
                guest.getInventory().setItem(28,ItemStack.EMPTY);
                guest.inventoryMenu.broadcastChanges();
                signal(folder,Phase.PAID);
            }
            case PAID -> {
                expect(!WorldEvents.claim(guest,WorldEvents.current(level).id()),"second receipt");
                WorldEvents.stop(level);
                System.out.println("TAS_DUO_MAP_OK privateSurvey=true privatePins=true privateStones=true "
                        +"spire=0/1->1/0 privateCircle=true guest=QUALIFIED,QUEUED,PAID host=NONE");
                return true;
            }
        }
        return false;
    }

    private static boolean matches(Player player,Phase step,boolean visitor) {
        var event=PlayerState.event(player);
        if (!"hunt".equals(event.getString("kind"))) return false;
        boolean inside=step.ordinal()>=Phase.TOGETHER.ordinal() || step==Phase.VISIT && visitor;
        if (event.getBoolean("inside")!=inside) return false;
        if (inside) {
            if (event.getInt("centerX")!=RIDGE.getX() || event.getInt("centerZ")!=RIDGE.getZ()
                    || event.getInt("radius")!=96) return false;
        } else expect(!event.contains("centerX") && !event.contains("centerZ") && !event.contains("radius"),
                "unvisited event coordinates "+step);
        var snapshot=AdventureSync.current(player);
        var room=snapshot.challenge();
        if (step==Phase.GUARD || step==Phase.CLEAR || step==Phase.VISIT && !visitor) {
            int mask=step==Phase.GUARD?0:1;
            if (room.kind()!=1 || room.floor()!=1 || room.wing()!=-1 || room.locked()
                    || room.mask()!=mask || room.guards()!=1-mask) return false;
        } else if (room.kind()!=0) return false;
        var r=snapshot.rewards();
        if (r.offer()==null || r.offer().kind()!=EventKind.HUNT || !r.loot()) return false;
        var want=visitor?switch(step) {
            case QUALIFIED -> Status.QUALIFIED;
            case QUEUED -> Status.QUEUED;
            case PAID -> Status.PAID;
            default -> Status.NONE;
        }:Status.NONE;
        if (r.status()!=want || r.pending().size()!=(want==Status.QUEUED?1:0)) return false;
        if (want==Status.QUEUED) {
            var due=r.pending().getFirst();
            if (due.kind()!=EventKind.HUNT || !due.reward().item().equals("the_ancient_souls:echo_shard")
                    || due.reward().count()!=1 || player.getInventory().getFreeSlot()>=0) return false;
        }
        return player.getInventory().countItem(ExpeditionItems.ECHO_SHARD.get())==(want==Status.PAID?1:0);
    }

    // Client thread only. Derive the expected phase from DuoCheck's signal, never integrated server fields.
    static boolean input(Minecraft mc,String name,Path folder,boolean guest) {
        var step=Phase.valueOf(name.substring(name.lastIndexOf('-')+1));
        var own=guest?EAST:WEST;
        var other=guest?WEST:EAST;
        // A fast host may still hold the previous NONE / outside snapshot. Check it again
        // only after the remote client has observed its new circle or personal status.
        if (!guest && (step==Phase.VISIT || step.ordinal()>=Phase.QUALIFIED.ordinal())
                && !Files.isRegularFile(folder.resolve(GUEST[step.ordinal()]+".ok"))) return false;
        if (!MapSurvey.ready() || !matches(mc.player,step,guest)) return false;
        expect(!MapSurvey.explored(other.getX(),other.getZ()),"foreign survey "+name);
        var marks=MapMarkers.visible();
        expect(marks.stream().noneMatch(m->m.alias().equals(alias(!guest))
                || m.x()==other.getX() && m.z()==other.getZ()-2),"foreign stone "+name);
        if (marks.stream().noneMatch(m->m.kind()==0 && m.x()==own.getX() && m.z()==own.getZ()-2
                && m.alias().equals(alias(guest)) && m.pinned()==!guest)) return false;
        int icon=guest?1:2;
        String label=guest?"Visitor":"Host";
        if (step==Phase.SPLIT) {
            if (!MapSurvey.explored(own.getX(),own.getZ())) return false;
            expect(MapSurvey.pins().isEmpty() && !MapSurvey.savePin(0,other.getX(),other.getZ(),icon,label)
                    && MapSurvey.savePin(0,own.getX(),own.getZ(),icon,label),"pin gating "+name);
        }
        var pins=MapSurvey.pins();
        expect(pins.size()==1 && pins.getFirst().x()==own.getX() && pins.getFirst().z()==own.getZ()
                && pins.getFirst().icon()==icon && pins.getFirst().name().equals(label),"pin ownership "+name);
        if (step==Phase.PAID) {
            if (!MapSurvey.explored(RIDGE.getX(),RIDGE.getZ())) return false;
            System.out.println("TAS_DUO_MAP_CLIENT_OK side="+(guest?"guest":"host")+" pin="+label
                    +" reward="+AdventureSync.current(mc.player).rewards().status());
        }
        return true;
    }
}
