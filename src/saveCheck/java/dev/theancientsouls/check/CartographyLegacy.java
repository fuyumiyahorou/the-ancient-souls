package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.cartography.MapMarkers;
import dev.theancientsouls.clientmap.MapSurvey;
import dev.theancientsouls.clientmap.ParchmentScreen;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.ecology.RimeLurker;
import dev.theancientsouls.events.EventEncounters;
import dev.theancientsouls.events.EventKind;
import dev.theancientsouls.events.WorldEvents;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.travel.Travel;
import dev.theancientsouls.travel.WaystoneScreen;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.IOUtilities;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Three separate JVMs. Only Upgrade links against code added after the archived release. */
final class CartographyLegacy {
    private static final String KEY = "tas_save_check:maplegacy";
    private static final String ALIAS = "Glacier Inn";
    private static final int DISTANCE = 384;
    private static CompletableFuture<Void> work;
    private static BlockPos site, grave;
    private static int step, ticks;
    private static boolean seeded;

    static boolean tick(Minecraft mc,boolean old,boolean reopen) {
        expect(!(old && reopen) && (old ? "0.43.0" : "0.44.0").equals(System.getProperty("tas.expectedRelease")),
                "incorrect map migration build");
        if (old && !seeded) {
            seeded=EventLegacySeed.tick(mc);
            return false;
        }
        if (work!=null) {
            if (!work.isDone()) return false;
            work.join();
            work=null;
        }
        if (mc.player.tickCount<20 || !mc.player.isAlive()) return false;
        expect(++ticks<480,"map migration timeout step="+step+" screen="+mc.screen+" pos="+mc.player.blockPosition());
        return old ? seed(mc) : Upgrade.tick(mc,reopen);
    }

    private static void server(Minecraft mc,Consumer<ServerPlayer> action) {
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        work=server.submit(()->{
            var p=server.getPlayerList().getPlayer(id);
            expect(p!=null && p.isAlive() && p.serverLevel()==server.overworld()
                    && SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName())
                    && server.getWorldPath(LevelResource.ROOT).normalize().getFileName().toString().startsWith("tas-maplegacy-"),
                    "unexpected migration world");
            action.accept(p);
        });
    }

    private static void next() {
        step++;
        ticks=0;
    }

    private static void perch(ServerPlayer p,BlockPos at) {
        var level=p.serverLevel();
        level.getChunkAt(at);
        for (var block:BlockPos.betweenClosed(at.offset(-5,-1,-5),at.offset(5,-1,5)))
            level.setBlock(block,Blocks.SEA_LANTERN.defaultBlockState(),2);
        p.teleportTo(level,at.getX()+.5,at.getY(),at.getZ()+.5,180,30);
        p.resetFallDistance();
    }

    private static void prepare(ServerPlayer p) {
        expect(!p.getPersistentData().contains(KEY),"refusing to reseed");
        var level=p.serverLevel();
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
        level.setDayTime(15000);
        var chunk=p.chunkPosition();
        site=chunk.getBlockAt(8,280,8);
        perch(p,site);
        // As in EventView, force a known habitat in an isolated sky platform, away from natural mobs.
        var command="fillbiome "+chunk.getMinBlockX()+" 272 "+chunk.getMinBlockZ()+" "
                +chunk.getMaxBlockX()+" 288 "+chunk.getMaxBlockZ()+" minecraft:frozen_peaks";
        try {
            level.getServer().getCommands().getDispatcher().execute(command,
                    p.createCommandSourceStack().withPermission(2).withSuppressedOutput());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException failure) {
            throw new IllegalStateException(command,failure);
        }
        level.setBlockAndUpdate(site.north(2),Travel.WAYSTONE.get().defaultBlockState());
        var pack=Accessories.TRAVEL_PACK.toStack();
        pack.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(
                new ItemStack(Items.DIAMOND,3),ItemStack.EMPTY,new ItemStack(Items.LADDER,17))));
        Accessories.replace(p,Accessories.encode(p,List.of(pack,Accessories.POUCH_BELT.toStack(),
                Accessories.WIND_AMULET.toStack(),Accessories.MINER_RING.toStack(),Accessories.HEARTH_RING.toStack())));
    }

    private static boolean seed(Minecraft mc) {
        switch (step) {
            case 0 -> server(mc,CartographyLegacy::prepare);
            case 1 -> {
                var stone=site.north(2);
                if (ticks<10 || mc.screen!=null || !mc.player.blockPosition().equals(site)
                        || !mc.level.getBlockState(stone).is(Travel.WAYSTONE.get())) return false;
                mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,new BlockHitResult(
                        stone.getCenter().relative(Direction.SOUTH,.5),Direction.SOUTH,stone,false));
            }
            case 2,3,4 -> {
                if (!(mc.screen instanceof WaystoneScreen screen)) return false;
                var menu=screen.getMenu();
                var meta=menu.getSlot(20).getItem().getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
                if (meta.getInt("revision")<1 || step>2 && !ALIAS.equals(meta.getString("alias"))) return false;
                expect(meta.getLong("position")==site.north(2).asLong(),"wrong station");
                if (step==4) {
                    if (!meta.getBoolean("pin")) return false;
                    screen.onClose();
                } else PacketDistributor.sendToServer(new Travel.Edit(menu.containerId,meta.getInt("revision"),20,
                        step==3,step==3 ? "" : ALIAS));
            }
            case 5 -> {
                if (mc.screen!=null || ticks<8) return false;
                server(mc,CartographyLegacy::hunt);
            }
            case 6 -> {
                if (ticks<30) return false;
                server(mc,CartographyLegacy::record);
            }
            case 7 -> { return true; }
            default -> throw new IllegalStateException("unknown seed step");
        }
        next();
        return false;
    }

    private static void hunt(ServerPlayer p) {
        var level=p.serverLevel();
        var server=level.getServer();
        var inv=p.getInventory();
        for (int i=0;i<inv.items.size();i++) if (inv.getItem(i).isEmpty()) inv.setItem(i,new ItemStack(Items.BRICK,64));
        p.inventoryMenu.broadcastFullState();
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true,server);
        expect(WorldEvents.start(level,site,EventKind.HUNT),"hunt blocked at "+site+" stage="+WorldPressure.stage(level));
        var warning=WorldEvents.current(level);
        server.getWorldData().overworldData().setGameTime(warning.start());
        // Prevent the separate rare hunting drop from masquerading as an event payout.
        PlayerState.permanent(p).putLong("hunt_echo_special",level.getGameTime());
        var target=RimeLurker.TYPE.get().create(level);
        target.setPos(site.getBottomCenter());
        expect(EventEncounters.mark(target,MobSpawnType.NATURAL) && level.addFreshEntity(target)
                && target.hurt(p.damageSources().playerAttack(p),500) && target.isDeadOrDying()
                && !WorldEvents.claim(p,warning.id()),"missing real claim with full inventory");
    }

    private static CompoundTag read(Path file) {
        try {
            return NbtIo.readCompressed(file,NbtAccounter.create(4L<<20));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** Read the actual saved ledger, never fabricate a pending entry or reinsert one after loading. */
    private static CompoundTag ledger(ServerPlayer p) {
        var level=p.serverLevel();
        level.getDataStorage().save();
        // NeoForge 21.1 writes SavedData on its I/O worker. Await the queued write before reading the receipt.
        IOUtilities.waitUntilIOWorkerComplete();
        var file=level.getServer().getWorldPath(LevelResource.ROOT).resolve("data/the_ancient_souls_world_events.dat");
        var data=read(file).getCompound("data");
        var pending=data.getList("Pending",Tag.TAG_COMPOUND);
        var receipt=pending.getCompound(0);
        var event=WorldEvents.current(level);
        var reward=WorldEvents.rules().rewards().get(EventKind.HUNT);
        expect(event!=null && event.kind()==EventKind.HUNT && event.center().equals(site) && pending.size()==1
                && receipt.getUUID("Owner").equals(p.getUUID()) && receipt.getLong("Id")==event.id()
                && receipt.getString("Kind").equals("hunt") && receipt.getString("Item").equals(reward.item())
                && receipt.getInt("Count")==reward.count() && p.getInventory().getFreeSlot()<0
                && p.getInventory().countItem(WorldEvents.rules().reward(EventKind.HUNT).getItem())==0
                && p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                    .getLongArray("the_ancient_souls_event_paid").length==0,"event queue or payment changed "+receipt);
        return data;
    }

    private static void record(ServerPlayer p) {
        var data=new CompoundTag();
        data.putLong("site",site.asLong());
        data.put("permanent",PlayerState.permanent(p).copy());
        data.put("inventory",p.getInventory().save(new ListTag()));
        data.put("ledger",ledger(p));
        data.putInt("stage",WorldPressure.stage(p.serverLevel()));
        p.getPersistentData().put(KEY,data);
        verify(p,"archive");
    }

    private static void verify(ServerPlayer p,String phase) {
        var data=p.getPersistentData().getCompound(KEY);
        expect(data.contains("site"),"missing archived player");
        site=BlockPos.of(data.getLong("site"));
        var stone=site.north(2);
        var perm=PlayerState.permanent(p);
        var before=data.getCompound("permanent");
        for (String key:before.getAllKeys()) {
            boolean guide=key.equals("guide") || key.equals("guide_extra");
            expect(guide ? (perm.getLong(key)&before.getLong(key))==before.getLong(key) :
                    before.get(key).equals(perm.get(key)),"changed legacy field "+key);
        }
        expect(data.get("inventory").equals(p.getInventory().save(new ListTag())) &&
                Accessories.decode(p,Accessories.saved(p)).getFirst().is(Accessories.TRAVEL_PACK.get()),
                "changed inventory or pack");
        var stationId=Long.toString(stone.asLong());
        var dim=p.level().dimension().location().toString();
        expect(perm.getCompound("waystones").getCompound(dim).getLong(stationId)==stone.asLong()
                && ALIAS.equals(perm.getCompound("waystone_names").getCompound(dim).getString(stationId))
                && perm.getCompound("waystone_pins").getCompound(dim).getBoolean(stationId)
                && p.serverLevel().getBlockState(stone).is(Travel.WAYSTONE.get()),"station or preference missing");
        EventLegacySeed.verify(p);
        var remains=p.getPersistentData().getCompound(EventLegacySeed.KEY).getCompound("grave");
        expect(remains.contains("Position"),"unpositioned old grave");
        grave=BlockPos.of(remains.getLong("Position"));
        var ledger=ledger(p);
        expect(data.getInt("stage")==WorldPressure.stage(p.serverLevel()) && data.get("ledger").equals(ledger),
                "changed pressure stage or event ledger");
        System.out.println("TAS_MAP_LEGACY phase="+phase+" keys="+before.size()+" inventory="+data.getList("inventory",Tag.TAG_COMPOUND).size()
                +" accessories="+Accessories.saved(p).size()+" souls="+PlayerState.souls(p)+" station="+stone.toShortString()
                +" alias="+ALIAS+" pinned=true grave="+grave.toShortString()+" pending="+ledger.getList("Pending",Tag.TAG_COMPOUND));
    }

    private static final class Upgrade {
        private static final String NAME="North Camp";
        private static CompoundTag witness;

        private static Path path(Minecraft mc) {
            return mc.gameDirectory.toPath().resolve("maplegacy-"+PlayerState.mapWorld(mc.player)+".nbt");
        }

        private static void click(ParchmentScreen screen,int x,int y) {
            expect(screen.mouseClicked(x,y,0),"map click at "+x+","+y);
            screen.mouseReleased(x,y,0);
        }

        private static void writePin(Minecraft mc,ParchmentScreen map,int x,int z) {
            expect(MapSurvey.pins().isEmpty(),"foreign pins in newly upgraded world");
            click(map,map.mapX()+12,map.mapY()+map.mapHeight()+27);
            expect(map.inking(),"quill inactive");
            click(map,map.screenX(x),map.screenY(z));
            expect(map.editing(),"quill failed to place pin");
            for (char letter:NAME.toCharArray()) expect(map.charTyped(letter,0),"input rejected "+letter);
            expect(map.keyPressed(GLFW.GLFW_KEY_ENTER,0,0) && !map.editing() && MapSurvey.pins().size()==1,
                    "pin not saved from editor");
            var pin=MapSurvey.pins().getFirst();
            expect(pin.x()==x && pin.z()==z && NAME.equals(pin.name()),"pin position or name "+pin);
            witness=new CompoundTag();
            witness.putUUID("world",PlayerState.mapWorld(mc.player));
            witness.putUUID("owner",mc.player.getUUID());
            witness.putInt("id",pin.id());
            witness.putInt("icon",pin.icon());
            witness.putInt("rgb",MapSurvey.rgb(x,z));
            witness.putInt("height",MapSurvey.height(x,z));
            try {
                NbtIo.writeCompressed(witness,path(mc));
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }

        private static boolean tick(Minecraft mc,boolean reopen) {
            switch (step) {
                case 0 -> {
                    if (mc.screen!=null || !MapSurvey.ready() || PlayerState.mapWorld(mc.player)==null) return false;
                    server(mc,p->verify(p,reopen ? "reopen" : "upgrade"));
                }
                case 1 -> {
                    if (reopen) witness=read(path(mc));
                    expect(mc.player.blockPosition().equals(reopen ? site.east(DISTANCE) : site),"unexpected map vantage");
                    ParchmentScreen.open(null);
                }
                case 2 -> {
                    if (!(mc.screen instanceof ParchmentScreen map) || !MapSurvey.ready()) return false;
                    var marks=MapMarkers.visible();
                    if (marks.isEmpty()) return false;
                    var stone=site.north(2);
                    expect(marks.stream().anyMatch(m->m.kind()==0 && m.pinned() && ALIAS.equals(m.alias())
                            && stone.equals(new BlockPos(m.x(),m.y(),m.z()))) && marks.stream().anyMatch(m->m.kind()==1
                            && grave.equals(new BlockPos(m.x(),m.y(),m.z()))),"lost map markers "+marks);
                    int x=site.getX()+4,z=site.getZ()+4;
                    if (!MapSurvey.explored(x,z)) return false;
                    expect(MapSurvey.height(x,z)==site.getY()-1,"incorrect perch height");
                    if (reopen) {
                        expect(witness.getUUID("world").equals(PlayerState.mapWorld(mc.player))
                                && witness.getUUID("owner").equals(mc.player.getUUID())
                                && MapSurvey.pins().equals(List.of(new MapSurvey.Pin(witness.getInt("id"),x,z,
                                        witness.getInt("icon"),NAME))) && witness.getInt("rgb")==MapSurvey.rgb(x,z)
                                && witness.getInt("height")==MapSurvey.height(x,z),"map cache changed");
                    } else writePin(mc,map,x,z);
                    System.out.println("TAS_MAP_LEGACY_CACHE reopen="+reopen+" playerX="+mc.player.getBlockX()
                            +" exploredX="+x+" z="+z+" rgb="+MapSurvey.rgb(x,z)+" height="+MapSurvey.height(x,z)
                            +" pins="+MapSurvey.pins()+" markers="+marks.size()+" identity="+PlayerState.mapWorld(mc.player));
                    map.onClose();
                    if (!reopen) server(mc,p->perch(p,site.east(DISTANCE)));
                }
                case 3 -> {
                    if (mc.screen!=null || ticks<20 || !mc.player.blockPosition().equals(site.east(DISTANCE))) return false;
                    server(mc,p->verify(p,reopen ? "after-reopen-map" : "after-first-map"));
                }
                case 4 -> { return true; }
                default -> throw new IllegalStateException("unknown upgrade step");
            }
            next();
            return false;
        }
    }
}
