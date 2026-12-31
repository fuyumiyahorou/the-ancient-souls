package dev.theancientsouls.accessories;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.accessories.Accessories.*;

/** A real death, three paid-in-time swaps and a final gather. Never patch the grave or its timers. */
@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class RingRemainsTests {
    private static final String READY="antidote_ring_ready";
    private static final BlockPos SPAWN=new BlockPos(2,1,2);

    private static ItemStack named(ItemStack stack,String title) {
        stack.set(DataComponents.CUSTOM_NAME,Component.literal(title));
        return stack;
    }

    private record Kit(ItemStack bag,ItemStack left,ItemStack right) {
        static Kit make(boolean first) {
            String id=first?"first":"second";
            var pack=named(first?FRAME_PACK.toStack():TRAVEL_PACK.toStack(),id+" pack");
            pack.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(
                    named(new ItemStack(Items.APPLE,first?13:7),id+" apples"), ItemStack.EMPTY,
                    named(new ItemStack(Items.COBBLESTONE,first?36:24),id+" stone"))));
            return new Kit(pack,named(first?ANTIDOTE_RING.toStack():BREEZE_RING.toStack(),id+" left"),
                    named(first?HEARTH_RING.toStack():STRIDE_RING.toStack(),id+" right"));
        }

        void verify(GameTestHelper t,ServerPlayer p,CompoundTag rack) {
            var gear=decode(p,rack);
            t.assertTrue(gear!=null && gear.get(1).isEmpty() && gear.get(2).isEmpty()
                    && ItemStack.matches(gear.get(0),bag) && ItemStack.matches(gear.get(3),left)
                    && ItemStack.matches(gear.get(4),right),"ring order, cargo component or stack count changed "+rack);
        }

        void wear(GameTestHelper t,ServerPlayer p) {
            var inv=p.getInventory();
            t.assertTrue(inv.isEmpty() && saved(p).isEmpty(),"expected empty survivor");
            inv.setItem(9,bag.copy());
            inv.setItem(10,left.copy());
            inv.setItem(11,right.copy());
            open(p);
            var menu=(AccessoriesMenu)p.containerMenu;
            for (int slot=9;slot<=11;slot++)
                p.connection.handleContainerButtonClick(new ServerboundContainerButtonClickPacket(
                        menu.containerId,menu.request(AccessoriesMenu.ITEMS+slot,0)));
            p.closeContainer();
            t.assertTrue(inv.isEmpty(),"worn items left in inventory");
            verify(t,p,saved(p));
        }
    }

    private static ListTag records(ServerPlayer p) {
        return p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getList(MOD_ID+":remains",Tag.TAG_COMPOUND);
    }

    private static void command(ServerPlayer p,String action,int revision) {
        p.serverLevel().getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(),
                "remains "+action+" 1 "+revision);
    }

    private static void check(GameTestHelper t,ServerPlayer p,Kit worn,Kit stored,int revision,long ready) {
        var list=records(p);
        t.assertTrue(list.size()==1,"missing or duplicated grave");
        var grave=list.getCompound(0);
        t.assertTrue(grave.getInt("Revision")==revision && grave.getInt("Id")==1
                && grave.getUUID("Owner").equals(p.getUUID()) && grave.getInt("Souls")==0
                && grave.getList("Items",Tag.TAG_COMPOUND).isEmpty() && !grave.contains("Cursor")
                && p.getInventory().isEmpty() && p.containerMenu.getCarried().isEmpty()
                && PlayerState.souls(p)==24,"inventory, soul balance or receipt changed at "+revision);
        worn.verify(t,p,saved(p));
        stored.verify(t,p,grave.getCompound("Accessories"));
        boolean first=worn.left().is(ANTIDOTE_RING.get());
        t.assertTrue(warmth(p)==first && cooling(p)!=first && stride(p)!=first,"stale ring bonuses");
        p.addEffect(new MobEffectInstance(MobEffects.POISON,200));
        detox(p);
        t.assertTrue(p.hasEffect(MobEffects.POISON) && PlayerState.permanent(p).getLong(READY)==ready,
                "death or swap reset personal cooldown");
        p.removeEffect(MobEffects.POISON);
        t.assertTrue(t.getLevel().getEntitiesOfClass(ItemEntity.class,new AABB(p.blockPosition()).inflate(3),
                drop->drop.getItem().has(DataComponents.CUSTOM_NAME)).isEmpty(),"equipment leaked to ground");
    }

    private static void leave(ServerPlayer p,EmbeddedChannel channel) {
        p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
        channel.finishAndReleaseAll();
    }

    private static void cycle(GameTestHelper t,ServerPlayer p,EmbeddedChannel channel,Kit first,Kit second,
                              int revision,long ready) {
        boolean cleanup=true;
        try {
            var worn=revision%2==0?second:first;
            var stored=revision%2==0?first:second;
            if (revision>0) {
                command(p,"swap",revision-1);
                check(t,p,worn,stored,revision,ready);
            }
            if (revision==3) {
                command(p,"gather",revision);
                command(p,"gather",revision);
                worn.verify(t,p,saved(p));
                var inv=p.getInventory();
                t.assertTrue(records(p).isEmpty() && inv.save(new ListTag()).size()==3
                        && ItemStack.matches(inv.getItem(0),stored.bag())
                        && ItemStack.matches(inv.getItem(1),stored.left())
                        && ItemStack.matches(inv.getItem(2),stored.right())
                        && PlayerState.souls(p)==24 && PlayerState.permanent(p).getLong(READY)==ready,
                        "gather duplicated, lost or rewrote the final kit");
                t.succeed();
                return;
            }
            command(p,"swap",revision);
            check(t,p,stored,worn,revision+1,ready);
            // Even a fresh revision is ineligible while the real 12-tick swap cooldown is running.
            command(p,"swap",revision+1);
            check(t,p,stored,worn,revision+1,ready);
            t.runAfterDelay(13,()->cycle(t,p,channel,first,second,revision+1,ready));
            cleanup=false;
        } finally {
            if (cleanup) leave(p,channel);
        }
    }

    @GameTest(template="empty",batch="ring_remains",timeoutTicks=120)
    public static void twoKitsThroughDeathAndRepeatedSwaps(GameTestHelper t) {
        t.setBlock(SPAWN.below(),Blocks.STONE);
        var profile=new GameProfile(UUID.randomUUID(),"RingExchange");
        var connection=new Connection(PacketFlow.SERVERBOUND);
        var channel=new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var cookie=new CommonListenerCookie(profile,0,net.minecraft.server.level.ClientInformation.createDefault(),
                false,ConnectionType.NEOFORGE);
        var level=t.getLevel();
        var player=new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
        level.getServer().getPlayerList().placeNewPlayer(connection,player,cookie);
        var first=Kit.make(true);
        var second=Kit.make(false);
        long ready=level.getGameTime()+1200;
        ServerPlayer survivor;
        try {
            player.setGameMode(GameType.SURVIVAL);
            player.setPos(t.absolutePos(SPAWN).getBottomCenter());
            first.wear(t,player);
            player.addEffect(new MobEffectInstance(MobEffects.POISON,200));
            detox(player);
            t.assertTrue(!player.hasEffect(MobEffects.POISON) && PlayerState.permanent(player).getLong(READY)==ready,
                    "antidote did not start personal cooldown");
            PlayerState.setSouls(player,19);
            var link=player.connection;
            player.kill();
            link.handleClientCommand(new ServerboundClientCommandPacket(
                    ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            survivor=link.player;
            survivor.setPos(t.absolutePos(SPAWN).getBottomCenter());
            t.assertTrue(survivor!=player && survivor.isAlive() && !survivor.isCreative() && !survivor.isSpectator()
                    && saved(player).isEmpty() && saved(survivor).isEmpty() && records(survivor).size()==1
                    && PlayerState.souls(survivor)==0 && records(survivor).getCompound(0).getInt("Souls")==19,
                    "death capture or survival clone failed");
            first.verify(t,survivor,records(survivor).getCompound(0).getCompound("Accessories"));
            second.wear(t,survivor);
            PlayerState.setSouls(survivor,5);
        } catch (RuntimeException | Error failure) {
            leave(player.connection.player,channel);
            throw failure;
        }
        cycle(t,survivor,channel,first,second,0,ready);
    }
}
