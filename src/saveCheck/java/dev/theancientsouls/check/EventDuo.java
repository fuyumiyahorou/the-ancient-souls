package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.ecology.RimeLurker;
import dev.theancientsouls.enchant.EnchantmentGrid;
import dev.theancientsouls.enchant.RuneTiers;
import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.events.EventEncounters;
import dev.theancientsouls.events.EventKind;
import dev.theancientsouls.events.WorldEvents;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.potential.AllocationRequest;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.realms.RealmRunes;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.network.PacketDistributor;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Disposable paired game. Files carry timing and entity IDs, never inventories or rewards. */
final class EventDuo {
    static final String[] HOST={"host-nether","host-warning","host-active","host-finish","host-paid",
            "host-cross","host-empty","host-swap","host-final"};
    static final String[] GUEST={"guest-nether","guest-warning","guest-active","guest-hit","guest-leave",
            "guest-rejoin","guest-paid","guest-cross","guest-empty","guest-swap","guest-final"};
    private static final BlockPos RIDGE=new BlockPos(248,216,248), BASE=new BlockPos(248,108,248);
    private static final String[] TIERS={"standard","advanced","pinnacle"};
    private static final EquipmentSlot[] ARMOR={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
    private static final String[] PLATES={"helmet","chestplate","leggings","boots"};
    private enum Step { JOIN, NETHER, ARRIVE, WARNING, ACTIVE, HIT, LEAVE, REJOIN, FINISH, PAID, CROSS, RESPAWN, EMPTY, SWAP, FINAL }
    private static Step step=Step.JOIN;
    private static int age, lastAttack=-100;
    private static UUID visitor;
    private static RimeLurker target;
    private static long window;
    private static DuoKit hostKit, guestKit;
    private static int hostSouls,guestSouls;
    private static ListTag clientKit;
    private static int clientSouls;
    private static ServerPlayer firstVisitor;
    private static int attempts;

    private static Holder<Enchantment> protection(Player p,int i) {
        String id=i==0?"minecraft:protection":"the_ancient_souls:"+TIERS[i]+"_protection";
        return p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(ResourceLocation.parse(id)).orElseThrow();
    }

    private static void issue(ServerPlayer p,boolean guest) {
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        p.getInventory().selected=0;
        PlayerState.setSouls(p,guest ? 41 : 73);
        PlayerState.setSkill(p,"defense",32);
        PlayerState.setSkill(p,"attack",32);
        for (int i=0;i<ARMOR.length;i++) {
            var plate=Fittings.core("iron_"+PLATES[i]);
            if (i<3) {
                var rune=protection(p,i);
                plate.enchant(rune,1);
                expect(EnchantmentGrid.save(plate,Map.of(rune,99)),"fixture protection layout");
            }
            var frame=(i%2==0)==guest ? Materials.HARD_HORN.toStack() : new ItemStack(Items.STICK);
            var armor=Equipment.assemble(plate,frame,new ItemStack(Items.STRING));
            expect(!armor.isEmpty(),"fixture armor "+PLATES[i]);
            p.setItemSlot(ARMOR[i],armor);
        }
        if (!guest) p.getInventory().setItem(0,Equipment.create("sword","iron"));
        var book=new ItemStack(Items.ENCHANTED_BOOK);
        var stored=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        stored.set(protection(p,2),1);
        book.set(DataComponents.STORED_ENCHANTMENTS,stored.toImmutable());
        p.getInventory().setItem(8,book);
        p.getInventory().setItem(13,new ItemStack(Potential.CRYSTAL.get(),Potential.cost(p)+1));
        p.getInventory().setItem(12,new ItemStack(Items.EMERALD,guest ? 5 : 9));
        p.getInventory().setChanged();
        p.inventoryMenu.broadcastFullState();
    }

    private static boolean quota(Player p,boolean guest) {
        return Potential.spent(p)==1 && Potential.revision(p)==1 && Potential.permanent(p,guest?2:3)==1
                && Potential.stage(p)==0 && p.getInventory().countItem(Potential.CRYSTAL.get())==1;
    }

    /** Independent client and server observations of the actual equipped pieces. */
    private static boolean kit(Player p,boolean guest) {
        var worn=ArmorSets.inspect(p);
        if (worn.count("iron")!=4 || worn.tier("iron")!=4 || worn.total()!=8 || worn.dodgeDelta()!=0
                || !Arrays.equals(PlayerState.temporary(p),new int[]{2,2,1,1,1,1})
                || p.getInventory().countItem(Items.EMERALD)!=(guest?5:9)
                || p.getInventory().countItem(Items.ENCHANTED_BOOK)!=1) return false;
        for(int i=0;i<4;i++) {
            var equipped=p.getItemBySlot(ARMOR[i]);
            if (ArmorSets.piece(equipped).heavy()!=((i%2==0)==guest)) return false;
            if (i==3) continue;
            var k=protection(p,i);
            if (!RuneTiers.tier(k).equals(TIERS[i]) || !RuneTiers.family(k).equals("minecraft:protection")
                    || equipped.getTagEnchantments().getLevel(k)!=1) return false;
            var core=Equipment.parts(equipped).getFirst();
            if (!Map.of(k,99).equals(EnchantmentGrid.layout(core,core.getTagEnchantments()))) return false;
        }
        return true;
    }

    private static void platform(ServerLevel level,BlockPos origin) {
        var chunk=level.getChunkAt(origin);
        boolean hunt=level.dimension()==Level.OVERWORLD;
        if (hunt) {
            // A controlled, sky-visible cold mountain cell in this temporary test world only.
            var biomes=(PalettedContainer<Holder<Biome>>)chunk.getSection(level.getSectionIndex(origin.getY())).getBiomes();
            var snowy=level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.FROZEN_PEAKS);
            for (int i=0;i<64;i++) biomes.set(i%4,(i>>2)%4,i>>4,snowy);
        }
        for (var at:BlockPos.betweenClosed(origin.offset(-6,-1,-6),origin.offset(6,5,6))) {
            boolean edge=Math.abs(at.getX()-origin.getX())==6 || Math.abs(at.getZ()-origin.getZ())==6;
            var block=at.getY()<origin.getY()?Blocks.STONE:edge || !hunt && at.getY()==origin.getY()+5 ?Blocks.GLASS:Blocks.AIR;
            level.setBlock(at,block.defaultBlockState(),2);
        }
    }

    private static void move(ServerPlayer p,ServerLevel level,BlockPos pos,boolean guest) {
        var point=(guest?pos.east(2):pos.west(2)).getBottomCenter();
        p.teleportTo(level,point.x,point.y,point.z,guest?90:-90,26);
        p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        p.hurtMarked=true;
        p.fallDistance=0;
    }

    private static ListTag records(ServerPlayer p) {
        return p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getList("the_ancient_souls:remains",Tag.TAG_COMPOUND);
    }

    private static void checkGrave(ServerPlayer p,DuoKit kit,int souls) {
        var list=records(p);
        expect(list.size()==1 && DuoKit.blank(p),"unexpected grave count or duplicated inventory");
        var grave=list.getCompound(0);
        expect(grave.getUUID("Owner").equals(p.getUUID()) && grave.getInt("Id")==1
                && grave.getString("Dimension").equals("minecraft:the_nether"),"mixed ownership/site");
        kit.checkGrave(grave,souls,0);
    }

    private static void signal(Path folder,String key,int id) throws IOException {
        var temp=folder.resolve(key+".part");
        Files.writeString(temp,Integer.toString(id));
        Files.move(temp,folder.resolve(key),StandardCopyOption.ATOMIC_MOVE);
    }
    private static void both(Path folder,String key) throws IOException {
        signal(folder,"host-"+key,0);
        signal(folder,"guest-"+key,0);
    }
    private static boolean ack(Path folder,String key) { return Files.isRegularFile(folder.resolve(key+".ok")); }
    private static boolean paired(Path folder,String key) { return ack(folder,"host-"+key) && ack(folder,"guest-"+key); }
    private static void enter(Step next) {
        System.out.println("TAS_DUO_EVENT stage="+next+" afterTicks="+age);
        step=next;
        age=0;
    }

    private static RimeLurker encounter(ServerLevel level) {
        var type=RimeLurker.TYPE.get();
        boolean valid=false;
        for (int i=0; i<256 && !valid; i++)
            valid=SpawnPlacements.checkSpawnRules(type,level,MobSpawnType.NATURAL,RIDGE,level.random);
        expect(valid,"test site never passed the real natural spawn placement");
        var mob=type.create(level);
        mob.setPos(RIDGE.getBottomCenter());
        EventHooks.finalizeMobSpawn(mob,level,level.getCurrentDifficultyAt(RIDGE),MobSpawnType.NATURAL,null);
        expect(EventEncounters.id(mob)==window && level.addFreshEntity(mob),"missing natural event marker");
        // Fixed range and health for repeatable, separate client attacks despite TCP latency.
        mob.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);
        mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        mob.setHealth(4);
        return mob;
    }

    private static void rewards(ServerPlayer p,boolean guest) {
        expect(kit(p,guest) && RealmRunes.knows(p,protection(p,2)) && p.getInventory().countItem(dev.theancientsouls.expedition.ExpeditionItems.ECHO_SHARD.get())==1,
                "wrong kit, learning, or supply count "+p.getScoreboardName());
        expect(!WorldEvents.claim(p,window),"repeat event receipt accepted");
    }

    static boolean tick(ServerPlayer host,ServerPlayer guest,Path folder) throws Exception {
        var server=host.serverLevel().getServer();
        var main=server.overworld();
        var nether=server.getLevel(Level.NETHER);
        age++;
        if (age%200==0) System.out.println("TAS_DUO_EVENT_WAIT "+step+" age="+age+" guest="+(guest==null?"-":guest.position())
                +" hp="+(target==null?"-":target.getHealth()+" at="+target.position())+" host="+host.position());
        if (step==Step.HIT || step==Step.FINISH || step==Step.SWAP)
            expect(age<300,"event input timeout "+step);
        expect(age<2500,"event duo timeout "+step);
        if (guest==null && step!=Step.LEAVE) return false;
        if (visitor!=null && guest!=null) expect(guest.getUUID().equals(visitor),"visitor UUID changed");
        switch (step) {
            case JOIN -> {
                if (guest.tickCount<15 || guest.isChangingDimension() || !guest.isAlive()) return false;
                firstVisitor=guest;
                visitor=guest.getUUID();
                expect(!host.getUUID().equals(visitor) && records(host).isEmpty() && records(guest).isEmpty(),"new profiles required");
                main.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true,server);
                main.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(false,server);
                main.getGameRules().getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(true,server);
                main.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
                main.setDayTime(18000);
                main.updateSkyBrightness();
                platform(nether,BASE);
                issue(host,false);
                issue(guest,true);
                host.setRespawnPosition(Level.OVERWORLD,RIDGE.west(2),-90,true,false);
                guest.setRespawnPosition(Level.OVERWORLD,RIDGE.east(2),90,true,false);
                move(host,nether,BASE,false);
                move(guest,nether,BASE,true);
                both(folder,"nether");
                enter(Step.NETHER);
            }
            case NETHER -> {
                if (!paired(folder,"nether") || host.isChangingDimension() || guest.isChangingDimension()) return false;
                expect(WorldPressure.stage(main)>=1 && kit(host,false) && kit(guest,true),"Nether entry / equipment");
                platform(main,RIDGE);
                move(host,main,RIDGE,false);
                move(guest,main,RIDGE,true);
                enter(Step.ARRIVE);
            }
            case ARRIVE -> {
                if (age<15 || host.isChangingDimension() || guest.isChangingDimension()) return false;
                boolean loaded=main.getChunkSource().getChunkNow(RIDGE.getX()>>4,RIDGE.getZ()>>4)!=null;
                if (age<120 && !loaded) return false;
                main.setDayTime(18000);
                main.updateSkyBrightness();
                System.out.println("TAS_DUO_EVENT_SITE loaded="+loaded+" stage="+WorldPressure.stage(main)
                        +" night="+main.isNight()+" sky="+main.canSeeSky(RIDGE)+" difficulty="+main.getDifficulty()
                        +" biome="+main.getBiome(RIDGE).getRegisteredName()+" village="+main.isCloseToVillage(RIDGE,2)
                        +" spawning="+main.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                        +" habitat="+WorldEvents.habitat(main,RIDGE,EventKind.HUNT)+" existing="+WorldEvents.current(main));
                expect(WorldEvents.start(main,RIDGE,EventKind.HUNT),"cannot open night hunt");
                window=WorldEvents.current(main).id();
                both(folder,"warning");
                enter(Step.WARNING);
            }
            case WARNING -> {
                if (!paired(folder,"warning") || WorldEvents.active(main,RIDGE)==null) return false;
                expect(quota(host,false) && quota(guest,true),"shared or duplicated potential allocation");
                // Reset the strike positions after the minute-long outdoor warning.
                // Wandering animals can move a stationary client out of melee reach.
                for (var nearby:main.getEntitiesOfClass(net.minecraft.world.entity.Mob.class,
                        new net.minecraft.world.phys.AABB(RIDGE).inflate(6)))
                    System.out.println("TAS_DUO_EVENT_NEARBY "+nearby);
                move(host,main,RIDGE,false);
                move(guest,main,RIDGE,true);
                target=encounter(main);
                both(folder,"active");
                enter(Step.ACTIVE);
            }
            case ACTIVE -> {
                if (!paired(folder,"active")) return false;
                signal(folder,"guest-hit",target.getId());
                enter(Step.HIT);
            }
            case HIT -> {
                if (!ack(folder,"guest-hit") || target.getHealth()>=4) return false;
                expect(target.isAlive() && target.getPersistentData().getCompound("the_ancient_souls:world_event")
                        .getCompound("Damage").getFloat(guest.getStringUUID())>0,"missing guest contribution");
                System.out.println("TAS_DUO_EVENT_HIT side=guest health="+target.getHealth()+" id="+window);
                guestKit=DuoKit.read(guest);
                guestSouls=PlayerState.souls(guest);
                signal(folder,"guest-leave",0);
                enter(Step.LEAVE);
            }
            case LEAVE -> {
                if (guest!=null || !ack(folder,"guest-leave")) return false;
                expect(target.isAlive() && EventEncounters.id(target)==window,"lost fight on disconnect");
                signal(folder,"guest-rejoin",0);
                enter(Step.REJOIN);
            }
            case REJOIN -> {
                if (!ack(folder,"guest-rejoin") || guest.tickCount<15) return false;
                expect(guest!=firstVisitor && WorldEvents.active(main,guest.blockPosition()).id()==window,"rejoin window");
                guestKit.checkPlayer(guest,guestSouls);
                expect(quota(guest,true),"potential changed on visitor reconnect");
                move(host,main,RIDGE,false);
                // Isolate the participation reward from the independent hunting cooldown.
                PlayerState.permanent(host).putLong("hunt_echo_special",main.getGameTime());
                signal(folder,"host-finish",target.getId());
                enter(Step.FINISH);
            }
            case FINISH -> {
                if (!ack(folder,"host-finish") || target.isAlive()) return false;
                rewards(host,false);
                rewards(guest,true);
                both(folder,"paid");
                enter(Step.PAID);
            }
            case PAID -> {
                if (!paired(folder,"paid") || age<25) return false;
                rewards(host,false);
                rewards(guest,true);
                expect(WorldEvents.stop(main) && !WorldEvents.claim(host,window),"ended window paid");
                move(host,nether,BASE,false);
                move(guest,nether,BASE,true);
                both(folder,"cross");
                enter(Step.CROSS);
            }
            case CROSS -> {
                if (!paired(folder,"cross") || host.isChangingDimension() || guest.isChangingDimension()
                        || !host.onGround() || !guest.onGround()) return false;
                hostKit=DuoKit.read(host);
                guestKit=DuoKit.read(guest);
                hostSouls=PlayerState.souls(host);
                guestSouls=PlayerState.souls(guest);
                host.kill();
                guest.kill();
                checkGrave(host,hostKit,hostSouls);
                checkGrave(guest,guestKit,guestSouls);
                both(folder,"empty");
                enter(Step.RESPAWN);
            }
            case RESPAWN -> {
                if (!paired(folder,"empty") || !host.isAlive() || !guest.isAlive()) return false;
                checkGrave(host,hostKit,hostSouls);
                checkGrave(guest,guestKit,guestSouls);
                move(host,nether,BASE,false);
                move(guest,nether,BASE,true);
                enter(Step.EMPTY);
            }
            case EMPTY -> {
                if (age<24 || host.isChangingDimension() || guest.isChangingDimension()) return false;
                both(folder,"swap");
                enter(Step.SWAP);
            }
            case SWAP -> {
                if (!paired(folder,"swap") || !records(host).isEmpty() || !records(guest).isEmpty()) return false;
                hostKit.checkPlayer(host,hostSouls);
                guestKit.checkPlayer(guest,guestSouls);
                both(folder,"final");
                enter(Step.FINAL);
            }
            case FINAL -> {
                if (!paired(folder,"final") || age<24) return false;
                hostKit.checkPlayer(host,hostSouls);
                guestKit.checkPlayer(guest,guestSouls);
                expect(records(host).isEmpty() && records(guest).isEmpty() && RealmRunes.knows(host,protection(host,2))
                        && RealmRunes.knows(guest,protection(guest,2)) && quota(host,false) && quota(guest,true),
                        "replayed potential or lost unlock after respawn");
                System.out.println("TAS_DUO_EVENTS_OK id="+window+" contributors=2 rewardEcho=1+1 guideHunt=true duplicateRejected=2"
                        +" reconnect=1 netherGraves=2 restored=2 hostSouls="+hostSouls+" guestSouls="+guestSouls);
                return true;
            }
        }
        return false;
    }

    static boolean input(Minecraft mc,String name,Path folder,boolean guest) throws IOException {
        if (mc.screen!=null) return false;
        var p=mc.player;
        var notice=PlayerState.event(p);
        boolean hunt=notice.getString("kind").equals("hunt") && notice.getBoolean("inside") && notice.getInt("seconds")>0;
        boolean active=hunt && !notice.getBoolean("warning");
        boolean paid=p.getInventory().countItem(dev.theancientsouls.expedition.ExpeditionItems.ECHO_SHARD.get())==1;
        String side=guest?"guest":"host";
        if (name.endsWith("-nether")) return mc.level.dimension()==Level.NETHER && kit(p,guest);
        if (name.endsWith("-warning")) {
            int part=guest?2:3;
            if (mc.level.dimension()!=Level.OVERWORLD || !hunt || active || !kit(p,guest)
                    || !Potential.canAllocate(p,part) || Potential.slot(p)!=13) return false;
            var request=AllocationRequest.capture(p,part,13);
            PacketDistributor.sendToServer(request);
            PacketDistributor.sendToServer(request);
            return true;
        }
        if (name.endsWith("-active") || name.equals("guest-rejoin")) return active && kit(p,guest) && !paid && quota(p,guest);
        if (name.equals("guest-hit") || name.equals("host-finish")) {
            if (paid && !guest) return true;
            int id=Integer.parseInt(Files.readString(folder.resolve(name)));
            if (p.tickCount%50==0) System.out.println("TAS_DUO_AIM "+side+" active="+active+" strength="+p.getAttackStrengthScale(.5f)
                    +" at="+p.position()+" target="+mc.level.getEntity(id));
            if (!active || p.tickCount-lastAttack<25 || p.getAttackStrengthScale(.5f)<.99f) return false;
            if (!(mc.level.getEntity(id) instanceof RimeLurker target) || !target.isAlive() || p.distanceTo(target)>3) return false;
            expect(++attempts<=8,"too many attacks");
            lastAttack=p.tickCount;
            System.out.println("TAS_DUO_EVENT_ATTACK side="+side+" before="+target.getHealth()+" distance="+p.distanceTo(target));
            mc.gameMode.attack(p,target);
            return guest;
        }
        if (name.equals("guest-leave")) return active && !paid;
        if (name.endsWith("-paid")) return active && paid && kit(p,guest) && dev.theancientsouls.guide.Milestone.HUNT.done(p);
        if (name.endsWith("-cross")) {
            if (mc.level.dimension()!=Level.NETHER || !notice.isEmpty() || !kit(p,guest) || !paid) return false;
            clientKit=p.getInventory().save(new ListTag());
            clientSouls=PlayerState.souls(p);
            return true;
        }
        if (name.endsWith("-empty")) return mc.level.dimension()==Level.OVERWORLD && p.getInventory().isEmpty()
                && PlayerState.souls(p)==0 && Arrays.stream(PlayerState.temporary(p)).sum()==0;
        if (mc.level.dimension()!=Level.NETHER) return false;
        if (name.endsWith("-swap")) {
            if (!p.getInventory().isEmpty()) return false;
            mc.getConnection().sendCommand("remains swap 1 0");
            mc.getConnection().sendCommand("remains swap 1 0");
            return true;
        }
        if (!dev.theancientsouls.guide.Milestone.HUNT.done(p) || !kit(p,guest) || !quota(p,guest) || !paid || !notice.isEmpty() || PlayerState.souls(p)!=clientSouls
                || !clientKit.equals(p.getInventory().save(new ListTag()))) return false;
        System.out.println("TAS_DUO_EVENT_CLIENT_OK side="+side+" armor=2+2 iron=4 temporary=8 tiers=3 masks=99"
                +" potential=1 crystal=1 echo=1 emerald="+p.getInventory().countItem(Items.EMERALD)+" souls="+PlayerState.souls(p));
        return true;
    }
}
