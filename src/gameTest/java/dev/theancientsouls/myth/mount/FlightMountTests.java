package dev.theancientsouls.myth.mount;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.affinity.Affinity;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.InteractionHand.MAIN_HAND;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class FlightMountTests {
    private static final class Rider extends ServerPlayer implements AutoCloseable {
        private final EmbeddedChannel channel;

        Rider(ServerLevel level,String name) {
            super(level.getServer(),level,new GameProfile(UUID.randomUUID(),name),ClientInformation.createDefault());
            var conn=new Connection(PacketFlow.SERVERBOUND);
            channel=new EmbeddedChannel(conn);
            NetworkRegistry.configureMockConnection(conn);
            new ServerGamePacketListenerImpl(level.getServer(),conn,this,new CommonListenerCookie(getGameProfile(),
                    0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE));
            setGameMode(GameType.SURVIVAL);
            getInventory().clearContent();
        }

        void retry() { boardingCooldown=0; }

        void click(FlightMount mount,ItemStack held) {
            setItemInHand(MAIN_HAND,held);
            mount.interact(this,MAIN_HAND);
        }

        @Override public void close() {
            if (isPassenger()) stopRiding();
            channel.finishAndReleaseAll();
        }
    }

    private static EntityType<FlightMount> species(int kind) {
        return kind<3?FlightMounts.dragon(kind):kind==3?FlightMounts.GRIFFIN.get():FlightMounts.PEGASUS.get();
    }

    private static FlightMount bonded(GameTestHelper t,Rider rider,int kind) {
        var mount=species(kind).create(t.getLevel());
        mount.bind(rider.getUUID());
        mount.setPos(t.absolutePos(new BlockPos(2,3,2)).getBottomCenter());
        rider.setPos(mount.position().add(1,0,0));
        return mount;
    }

    @GameTest(template="empty",batch="flight_mounts")
    public static void onlyIncubationAndRoom(GameTestHelper t) {
        var world=t.getLevel();
        var floor=t.absolutePos(new BlockPos(2,0,2));
        world.setBlockAndUpdate(floor,Blocks.STONE.defaultBlockState());
        for (int i=0;i<5;i++) try (var rider=new Rider(world,"Growth")) {
            var wild=species(i).create(world);
            wild.setBaby(true);
            wild.setBaby(false);
            t.assertTrue(wild.ownerId()==null && !wild.saddled() && !rider.startRiding(wild,true),"wild bypass "+i);
            var young=i<3?FlightMounts.hatch(world,i,rider.getUUID()):bonded(t,rider,i);
            young.setBaby(true);
            young.setPos(floor.above().getBottomCenter());
            young.setHealth(young.getMaxHealth()*.5f);
            rider.click(young,new ItemStack(Items.SADDLE));
            t.assertTrue(!young.saddled() && !rider.startRiding(young,true),"juvenile rider "+i);
            var tag=young.saveWithoutId(new CompoundTag());
            t.assertTrue(tag.getInt("MythGrowingTicks")==24000,"juvenile clock "+i);
            tag.putInt("MythGrowingTicks",1);
            var restored=species(i).create(world);
            restored.load(tag);
            restored.setNoAi(true);
            restored.setOnGround(true);
            // Adjacent wall clips the adult only. A two-block ceiling would already hit a foal.
            var roof=floor.above().east(i<3?2:1);
            world.setBlockAndUpdate(roof,Blocks.STONE.defaultBlockState());
            restored.tick();
            t.assertTrue(restored.isBaby() && restored.getHealth()==young.getHealth(),"unsafe growth "+i
                    +" baby="+restored.isBaby()+" hp="+restored.getHealth()+"/"+young.getHealth());
            world.setBlockAndUpdate(roof,Blocks.AIR.defaultBlockState());
            for (int n=0;n<25;n++) {
                restored.setOnGround(true);
                restored.tick();
            }
            t.assertTrue(!restored.isBaby() && restored.ownerId().equals(rider.getUUID())
                    && Math.abs(restored.getHealth()/restored.getMaxHealth()-.5f)<.001,"growth lost health "+i);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="flight_mounts")
    public static void personalRabbitAndTrials(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(new BlockPos(2,1,2));
        level.setBlockAndUpdate(pos.below(),Blocks.GRASS_BLOCK.defaultBlockState());
        var biome=level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME)
                .getOrThrow(Biomes.MEADOW);
        for (int i=3;i<5;i++) {
            var type=species(i);
            t.assertTrue(biome.getMobSettings().getMobs(MobCategory.CREATURE).unwrap().stream()
                    .anyMatch(e->e.type==type),"wild list "+i);
        }
        try (var p=new Rider(level,"Tamer");var stranger=new Rider(level,"Guest")) {
            var griffin=FlightMounts.GRIFFIN.get().create(level);
            griffin.setPos(pos.getBottomCenter());
            p.setPos(griffin.position());
            stranger.setPos(griffin.position());
            var meat=new ItemStack(Items.RABBIT,4);
            p.click(griffin,new ItemStack(Items.BEEF));
            p.click(griffin,meat);
            var gift=new ItemStack(Items.RABBIT);
            stranger.click(griffin,gift);
            t.assertTrue(griffin.ownerId()==null && !gift.isEmpty() && meat.getCount()==3,"training stolen");
            for (int n=0;n<3;n++) p.click(griffin,meat);
            t.assertTrue(meat.isEmpty() && p.getUUID().equals(griffin.ownerId()),"rabbit bond");
            var horse=FlightMounts.PEGASUS.get().create(level);
            horse.setPos(pos.getBottomCenter());
            horse.setBaby(true);
            horse.setOnGround(true);
            p.click(horse,ItemStack.EMPTY);
            t.assertTrue(!horse.isVehicle(),"juvenile trial");
            horse.setBaby(false);
            for (int n=0;n<3;n++) {
                // Only skip the vanilla post-dismount retry timer, not the training period.
                p.retry();
                horse.setOnGround(true);
                p.click(horse,ItemStack.EMPTY);
                t.assertTrue(p.getVehicle()==horse && !horse.controls(p,17),"controlled trial "+n);
                for (int tick=0;tick<40;tick++) {
                    t.assertTrue(horse.isVehicle(),"trial interrupted "+n+" tick="+tick+" pos="+horse.position());
                    horse.setOnGround(true);
                    horse.tick();
                }
                t.assertTrue(!horse.isVehicle() && !horse.airborne() && (horse.ownerId()!=null)==(n==2),
                        "wrong trial count "+n+" owner="+horse.ownerId()+" vehicle="+horse.isVehicle()
                                +" bond="+horse.saveWithoutId(new CompoundTag()).getInt("FlightBond"));
                stranger.click(horse,ItemStack.EMPTY);
                t.assertTrue(!horse.isVehicle(),"guest took training progress");
            }
            t.assertTrue(horse.ownerId().equals(p.getUUID()) && !horse.saddled(),"horse bypassed saddle");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="flight_mounts")
    public static void oneRealSaddleAndOneOwner(GameTestHelper t) {
        for (int i=0;i<5;i++) try (var p=new Rider(t.getLevel(),"Owner");var other=new Rider(t.getLevel(),"Guest")) {
            var mount=bonded(t,p,i);
            other.setPos(p.position());
            t.assertTrue(Affinity.MYTH.matches(mount) && !mount.canUseSlot(EquipmentSlot.BODY),"armor or affinity "+i);
            for (var bad:List.of(Items.LEATHER_HORSE_ARMOR,Items.DIAMOND_HORSE_ARMOR,Items.CHEST,Items.RABBIT)) {
                var item=new ItemStack(bad);
                p.click(mount,item);
                t.assertTrue(!item.isEmpty() && !mount.saddled() && !p.startRiding(mount,true),"equipped "+bad);
            }
            var saddle=new ItemStack(Items.SADDLE);
            saddle.set(DataComponents.CUSTOM_NAME,Component.literal("Saddle "+i));
            var expected=saddle.copy();
            other.click(mount,expected.copy());
            t.assertTrue(!mount.saddled(),"guest saddled "+i);
            p.click(mount,saddle);
            var tag=mount.saveWithoutId(new CompoundTag());
            var restored=species(i).create(t.getLevel());
            restored.load(tag);
            t.assertTrue(saddle.isEmpty() && restored.saddled() && !other.startRiding(restored,true),"restored saddle "+i);
            p.click(restored,ItemStack.EMPTY);
            t.assertTrue(restored.pilot(p) && !other.startRiding(restored,true),"owner or second rider "+i);
            p.stopRiding();
            p.setShiftKeyDown(true);
            p.click(restored,ItemStack.EMPTY);
            t.assertTrue(!restored.saddled() && p.getInventory().items.stream()
                    .filter(item->ItemStack.isSameItemSameComponents(item,expected)).count()==1,"lost or duped strap "+i);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="flight_mounts")
    public static void loadInjuryAndDimension(GameTestHelper t) {
        try (var p=new Rider(t.getLevel(),"Pilot")) {
            var mount=bonded(t,p,0);
            p.click(mount,new ItemStack(Items.SADDLE));
            p.click(mount,ItemStack.EMPTY);
            mount.controls(p,16);
            mount.travel(Vec3.ZERO);
            p.setYRot(0);
            // Clear the empty template's barrier shell. A dragon is wider than two blocks.
            t.assertTrue(mount.airborne() && mount.pilot(p),"takeoff before throttle");
            var origin=mount.position().add(0,20,0);
            mount.controls(p,1);
            for (int n=0;n<60;n++) {
                mount.setPos(origin);
                mount.travel(Vec3.ZERO);
            }
            t.assertTrue(Math.abs(mount.getZ()-origin.z-.52*1.2)<.0001,"healthy acceleration "+(mount.getZ()-origin.z)+" "+mount.position());
            dev.theancientsouls.core.PlayerState.vitals(p).putFloat("hp_left_leg",0);
            mount.setPos(origin);
            mount.travel(Vec3.ZERO);
            t.assertTrue(Math.abs(mount.getZ()-origin.z-.52)<.0001,"broken leg acceleration "+(mount.getZ()-origin.z));
            var pack=dev.theancientsouls.accessories.Accessories.TRAVEL_PACK.toStack();
            var cargo=java.util.stream.IntStream.range(0,9).mapToObj(i->new ItemStack(Items.IRON_BLOCK,64)).toList();
            pack.set(DataComponents.CONTAINER,net.minecraft.world.item.component.ItemContainerContents.fromItems(cargo));
            p.getInventory().setItem(1,pack);
            dev.theancientsouls.accessories.Accessories.refresh(p);
            double factor=dev.theancientsouls.accessories.Accessories.loadFactor(p);
            mount.setPos(origin);
            mount.travel(Vec3.ZERO);
            t.assertTrue(factor==.70 && Math.abs(mount.getZ()-origin.z-.52*factor)<.0001,"pack load "+factor+" movement "+(mount.getZ()-origin.z));
            mount.controls(p,0);
            var hover=mount.position();
            mount.travel(Vec3.ZERO);
            t.assertTrue(mount.position().equals(hover),"unsafe hover");
            mount.controls(p,32);
            mount.travel(Vec3.ZERO);
            t.assertTrue(mount.getY()<hover.y,"unsafe descent");
            p.stopRiding();
            t.assertTrue(mount.mayBoard(p),"local boarding");
            var other=t.getLevel().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
            t.assertTrue(other!=null,"nether missing");
            p.setServerLevel(other);
            try {
                t.assertTrue(!mount.mayBoard(p) && !mount.controls(p,1),"cross-level flight");
            } finally { p.setServerLevel(t.getLevel()); }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="flight_mounts")
    public static void hoverThrottleAndPassengerActions(GameTestHelper t) {
        for (int i=0;i<5;i++) try (var p=new Rider(t.getLevel(),"Pilot");var other=new Rider(t.getLevel(),"Second")) {
            var mount=bonded(t,p,i);
            p.click(mount,new ItemStack(Items.SADDLE));
            p.click(mount,ItemStack.EMPTY);
            t.assertTrue(mount.pilot(p) && mount.controls(p,16) && !mount.controls(other,32)
                    && !mount.controls(p,64) && FlightMounts.busy(p) && !FlightMounts.busy(other),"bad input gate "+i);
            p.setItemInHand(MAIN_HAND,new ItemStack(Items.APPLE));
            p.startUsingItem(MAIN_HAND);
            var hostile=EntityType.HUSK.create(t.getLevel());
            var attack=new net.neoforged.neoforge.event.entity.player.AttackEntityEvent(p,hostile);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(attack);
            t.assertTrue(!p.isUsingItem() && attack.isCanceled(),"driving allowed attack or use "+i);
            var start=mount.position();
            mount.travel(Vec3.ZERO);
            t.assertTrue(mount.airborne() && mount.getY()>start.y,"takeoff "+i);
            var hover=mount.position();
            mount.controls(p,0);
            p.startUsingItem(MAIN_HAND);
            t.assertTrue(p.isUsingItem(),"hover blocked item use "+i);
            p.stopUsingItem();
            for (int n=0;n<240;n++) {
                mount.tickCount++;
                p.setYRot(n*9);
                p.setXRot(n%90);
                mount.travel(new Vec3(1,1,1));
            }
            t.assertTrue(mount.position().equals(hover) && mount.airborne() && !FlightMounts.busy(p),"hover drift "+i);
            p.setYRot(0);
            mount.controls(p,1);
            mount.travel(Vec3.ZERO);
            t.assertTrue(mount.getZ()>hover.z && mount.getY()==hover.y,"forward "+i);
            mount.tickCount+=15;
            var stale=mount.position();
            mount.travel(Vec3.ZERO);
            t.assertTrue(mount.position().equals(stale) && !FlightMounts.busy(p),"stale command "+i);
            mount.controls(p,32);
            mount.travel(Vec3.ZERO);
            t.assertTrue(mount.getY()<stale.y && FlightMounts.busy(p),"descent "+i);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="flight_mounts")
    public static void assistOnlyAfterNewOrders(GameTestHelper t) {
        for (int i=0;i<5;i++) try (var p=new Rider(t.getLevel(),"Escort")) {
            var mount=bonded(t,p,i);
            var enemy=EntityType.HUSK.create(t.getLevel());
            mount.setPos(mount.position().add(0,12,0));
            p.setPos(mount.position().add(0,0,-2));
            enemy.setPos(mount.position().add(2.5,0,0));
            p.click(mount,new ItemStack(Items.SADDLE));
            p.click(mount,new ItemStack(Items.STICK));
            p.tickCount++;
            p.setLastHurtMob(enemy);
            // Join applies the world's pressure modifier to maximum AND current health.
            t.assertTrue(t.getLevel().addFreshEntity(enemy),"escort target refused");
            try {
                float before=enemy.getHealth(), maximum=enemy.getMaxHealth();
                mount.help(p);
                t.assertTrue(mount.assisting()==(i<3) && (mount.getTarget()==enemy)==(i<3)
                        && (i<3 ? enemy.getHealth()<before && enemy.getHealth()/enemy.getMaxHealth()<before/maximum
                            : enemy.getHealth()==before),"ground command "+i
                        +" guard="+mount.assisting()+" target="+mount.getTarget()+" hp="+before+"/"+maximum
                        +" -> "+enemy.getHealth()+"/"+enemy.getMaxHealth()
                        +" lastAttack="+p.getLastHurtMobTimestamp()+" sight="+mount.hasLineOfSight(enemy));
            p.click(mount,ItemStack.EMPTY);
            t.assertTrue(mount.pilot(p) && !mount.assisting() && mount.getTarget()==null
                    && mount.getNavigation().isDone(),"boarding failed to interrupt "+i);
            p.tickCount++;
            p.setLastHurtMob(enemy);
            mount.help(p);
            t.assertTrue(mount.getTarget()==null,"rider attack ordered escort "+i);
            p.stopRiding();
            p.click(mount,new ItemStack(Items.STICK));
            mount.help(p);
            t.assertTrue(mount.getTarget()==null,"old rider hit replayed "+i);
            } finally {
                enemy.discard();
            }
        }
        t.succeed();
    }
}
