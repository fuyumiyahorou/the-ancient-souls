package dev.theancientsouls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.accessories.AccessoriesMenu;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.remains.Remains;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.accessories.Accessories.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AccessoriesTests {
    private static final BlockPos AT = new BlockPos(2,1,2);

    private static ServerPlayer join(GameTestHelper test, GameProfile profile) {
        test.setBlock(AT.below(),Blocks.STONE);
        var server = test.getLevel().getServer();
        var cookie = CommonListenerCookie.createInitial(profile,false);
        var player = new ServerPlayer(server,test.getLevel(),profile,cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection,player,cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(AT).getBottomCenter());
        return player;
    }

    private static ServerPlayer fresh(GameTestHelper test) {
        var uuid = UUID.randomUUID();
        return join(test,new GameProfile(uuid,"bag-" + uuid.toString().substring(0,8)));
    }

    private static void leave(ServerPlayer p) {
        p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
    }

    private static ListTag graves(ServerPlayer p) {
        return p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                .getList(TheAncientSouls.MOD_ID + ":remains",Tag.TAG_COMPOUND);
    }

    private static void grave(ServerPlayer p, CompoundTag record) {
        var marker = p.serverLevel().getEntity(record.getUUID("Marker"));
        Remains.interact(new PlayerInteractEvent.EntityInteractSpecific(p,InteractionHand.MAIN_HAND,marker,Vec3.ZERO));
    }

    private static void click(ServerPlayer p, int slot) {
        if (p.containerMenu instanceof AccessoriesMenu menu) {
            menu.broadcastChanges();
            menu.clickMenuButton(p,menu.request(slot,0));
        } else p.containerMenu.clicked(slot,0,ClickType.PICKUP,p);
    }

    private static void single(ServerPlayer p, int slot) {
        var menu = (AccessoriesMenu)p.containerMenu;
        menu.broadcastChanges();
        menu.clickMenuButton(p,menu.request(slot,1));
    }

    private static void storage(ServerPlayer p) {
        p.closeContainer();
        Accessories.openPack(p);
        if (!(p.containerMenu instanceof AccessoriesMenu)) throw new AssertionError("Missing backpack menu");
    }

    private static void wear(ServerPlayer p) {
        p.closeContainer();
        Accessories.open(p);
        if (!(p.containerMenu instanceof AccessoriesMenu)) throw new AssertionError("Missing accessories menu");
    }

    @GameTest(template = "empty")
    public static void independentStorageAndEquipment(GameTestHelper test) {
        var p=fresh(test);
        var inv=p.getInventory();
        inv.setItem(9, TRAVEL_PACK.toStack());
        inv.setItem(10, new ItemStack(Items.APPLE,3));
        inv.setItem(11, POUCH_BELT.toStack());
        inv.setItem(12, new ItemStack(Items.SHULKER_BOX));
        Accessories.open(p);
        var gear=p.containerMenu;
        click(p,AccessoriesMenu.ITEMS+9);
        click(p,AccessoriesMenu.ITEMS+10);
        test.assertTrue(inv.getItem(10).getCount()==3 && units(equipped(p,0))==0,
                "gear page stored cargo");
        storage(p);
        test.assertTrue(gear.getType()!=p.containerMenu.getType(),"pack and accessories share a menu type");
        click(p,0);
        click(p,AccessoriesMenu.ITEMS+11);
        click(p,AccessoriesMenu.ITEMS+12);
        test.assertTrue(equipped(p,0).is(TRAVEL_PACK.get()) && equipped(p,1).isEmpty()
                && inv.getItem(11).is(POUCH_BELT.get()) && inv.getItem(12).is(Items.SHULKER_BOX),
                "backpack accepted container or changed equipment");
        click(p,AccessoriesMenu.ITEMS+10);
        test.assertTrue(units(equipped(p,0))==3 && inv.getItem(10).isEmpty(),
                "failed to deposit in travel pack");
        wear(p);
        click(p,5);
        test.assertTrue(units(equipped(p,0))==3 && inv.countItem(Items.APPLE)==0
                && p.containerMenu.getSlot(5).getItem().isEmpty(),"hidden storage was reachable from equipment");
        click(p,0);
        click(p,AccessoriesMenu.ITEMS+11);
        inv.setItem(10,new ItemStack(Items.DIAMOND,5));
        storage(p);
        click(p,AccessoriesMenu.ITEMS+10);
        test.assertTrue(equipped(p,0).isEmpty() && units(equipped(p,1))==5
                && p.containerMenu.getSlot(AccessoriesMenu.BELT).getItem().getCount()==5,"belt-only storage");
        p.closeContainer();
        leave(p);
        test.succeed();
    }

    private static int units(ItemStack bag) {
        return bag.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY)
                .nonEmptyStream().mapToInt(ItemStack::getCount).sum();
    }

    private static ResourceLocation modifier(String name) {
        return ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,name);
    }

    @GameTest(template = "empty")
    public static void wearableSlotsAndLoad(GameTestHelper test) {
        var p = fresh(test);
        var inv = p.getInventory();
        inv.setItem(9,FRAME_PACK.toStack());
        inv.setItem(10,POUCH_BELT.toStack());
        inv.setItem(11,WIND_AMULET.toStack());
        inv.setItem(12,MINER_RING.toStack());
        inv.setItem(13,GUARD_RING.toStack());
        inv.setItem(14,MINER_RING.toStack());
        inv.setItem(15,new ItemStack(Items.SHULKER_BOX));
        p.inventoryMenu.setCarried(new ItemStack(Items.STRING));
        Accessories.open(p);
        test.assertTrue(p.containerMenu == p.inventoryMenu, "opened with a carried stack");
        p.inventoryMenu.setCarried(ItemStack.EMPTY);
        Accessories.open(p);
        var menu = (AccessoriesMenu)p.containerMenu;
        int stale = menu.request(AccessoriesMenu.ITEMS+10,0);
        test.assertTrue(menu.clickMenuButton(p,menu.request(AccessoriesMenu.ITEMS+9,0))
                && !menu.clickMenuButton(p,stale), "stale button accepted");
        for (int i=10; i<=15; i++) click(p,AccessoriesMenu.ITEMS+i);
        int swap = menu.request(3,1);
        test.assertTrue(menu.clickMenuButton(p,swap) && equipped(p,3).is(GUARD_RING.get())
                && equipped(p,4).is(MINER_RING.get()) && !menu.clickMenuButton(p,swap), "ring swap or replay");
        test.assertTrue(menu.clickMenuButton(p,menu.request(4,1)) && equipped(p,3).is(MINER_RING.get()),
                "right ring did not return to left");
        var speed = p.getAttribute(Attributes.MOVEMENT_SPEED);
        var mine = p.getAttribute(Attributes.BLOCK_BREAK_SPEED);
        var guard = p.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        test.assertTrue(inv.getItem(14).is(MINER_RING.get()) && inv.getItem(15).is(Items.SHULKER_BOX)
                && mine.getModifier(modifier("miner_ring")) != null && guard.getModifier(modifier("guard_ring")) != null
                && speed.getModifier(modifier("wind_amulet")) != null, "duplicate ring, nesting or missing passive");
        storage(p);
        for (int i=0; i<5; i++) {
            inv.setItem(i,new ItemStack(Items.COBBLESTONE,64));
            click(p,AccessoriesMenu.ITEMS+i);
        }
        test.assertTrue(units(equipped(p,0)) == 320 && limit(p) == 36
                && speed.getModifier(modifier("pack_load")).amount() == -.04, "invalid burden at 40/36");
        PlayerState.setSkill(p,"gathering",2);
        refresh(p);
        test.assertTrue(limit(p) == 42 && speed.getModifier(modifier("pack_load")) == null, "gathering did not raise capacity");
        PlayerState.setSkill(p,"gathering",21);
        test.assertTrue(limit(p) == 156, "load did not reach cap at gathering 21");
        PlayerState.setSkill(p,"gathering",999);
        test.assertTrue(limit(p) == 156, "higher gathering levels bypassed the load cap");
        wear(p);
        for (int i=2;i<5;i++) click(p,i);
        test.assertTrue(mine.getModifier(modifier("miner_ring")) == null && guard.getModifier(modifier("guard_ring")) == null
                && speed.getModifier(modifier("wind_amulet")) == null, "passive leaked after removal");
        p.closeContainer();
        leave(p);
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void fullPacksSwapAndReload(GameTestHelper test) {
        var p = fresh(test);
        var inv = p.getInventory();
        inv.setItem(9,FRAME_PACK.toStack());
        inv.setItem(10,POUCH_BELT.toStack());
        Accessories.open(p);
        click(p,AccessoriesMenu.ITEMS+9);
        click(p,AccessoriesMenu.ITEMS+10);
        storage(p);
        for (int i=0; i<23; i++) {
            inv.setItem(i,new ItemStack(Items.COBBLESTONE,64));
            click(p,AccessoriesMenu.ITEMS+i);
        }
        test.assertTrue(units(equipped(p,0)) == 18*64 && units(equipped(p,1)) == 4*64 && inv.countItem(Items.COBBLESTONE) == 64,
                "overflow duplicated or lost an item");
        for (int i=0; i<36; i++) if (inv.getItem(i).isEmpty()) inv.setItem(i,new ItemStack(Items.STICK,64));
        inv.setItem(9,TRAVEL_PACK.toStack());
        var before = saved(p);
        click(p,5);
        wear(p);
        click(p,0);
        test.assertTrue(saved(p).equals(before), "unequipped or withdrew into a full inventory");
        click(p,AccessoriesMenu.ITEMS+9);
        test.assertTrue(capacity(equipped(p,0)) == 9 && units(equipped(p,0)) == 0 && units(inv.getItem(9)) == 18*64
                && p.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(modifier("pack_load")).amount() == -.30,
                "replacement detached contents or removed weight");
        p.closeContainer();
        leave(p);
        var again = join(test,p.getGameProfile());
        test.assertTrue(units(equipped(again,1)) == 4*64 && units(again.getInventory().getItem(9)) == 18*64,
                "cargo changed on relog");
        Accessories.open(again);
        click(again,AccessoriesMenu.ITEMS+9);
        storage(again);
        again.getInventory().getItem(22).shrink(1);
        single(again,5);
        test.assertTrue(units(equipped(again,0)) == 18*64-1 && again.getInventory().getItem(22).getCount() == 64,
                "single-item retrieval failed");
        again.closeContainer();
        leave(again);
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void wornOnlyDeathAndExchange(GameTestHelper test) {
        var p = fresh(test);
        p.getInventory().setItem(9,TRAVEL_PACK.toStack());
        p.getInventory().setItem(10,new ItemStack(Items.DIAMOND,5));
        p.getInventory().setItem(11,GUARD_RING.toStack());
        Accessories.open(p);
        click(p,AccessoriesMenu.ITEMS+9);
        click(p,AccessoriesMenu.ITEMS+11);
        storage(p);
        single(p,AccessoriesMenu.ITEMS+10);
        test.assertTrue(units(equipped(p,0)) == 1 && p.getInventory().getItem(10).getCount() == 4, "single deposit failed");
        click(p,AccessoriesMenu.ITEMS+10);
        var before = saved(p);
        test.assertTrue(!before.isEmpty() && p.getInventory().isEmpty(), "worn-only setup failed");
        var keep = p.serverLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean previous = keep.get();
        try {
            keep.set(true,null);
            Remains.death(new LivingDeathEvent(p,p.damageSources().generic()));
            test.assertTrue(saved(p).equals(before) && graves(p).isEmpty(), "keepInventory created a grave");
        } finally {
            keep.set(previous,null);
        }
        p.kill();
        test.assertTrue(!p.isAlive() && saved(p).isEmpty(), "worn items stayed with dead owner");
        p.connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        var clone = p.connection.player;
        clone.setPos(test.absolutePos(AT).getBottomCenter());
        test.assertTrue(graves(clone).size() == 1 && saved(clone).isEmpty(), "duplicated worn-only snapshot");
        var record = graves(clone).getCompound(0);
        clone.getInventory().setItem(9,POUCH_BELT.toStack());
        clone.getInventory().setItem(10,new ItemStack(Items.EMERALD,3));
        Accessories.open(clone);
        click(clone,AccessoriesMenu.ITEMS+9);
        storage(clone);
        click(clone,AccessoriesMenu.ITEMS+10);
        clone.closeContainer();
        grave(clone,record);
        test.assertTrue(saved(clone).equals(before) && units(equipped(clone,0)) == 5 && equipped(clone,1).isEmpty()
                && record.getBoolean("Exchanged") && clone.getInventory().isEmpty(), "bad rack swap");
        test.runAfterDelay(14, () -> {
            grave(clone,record);
            test.assertTrue(clone.containerMenu != clone.inventoryMenu && units(clone.containerMenu.getSlot(43).getItem()) == 3,
                    "missing belt preview");
            click(clone,43);
            click(clone,43);
            test.assertTrue(graves(clone).isEmpty() && clone.getInventory().countItem(POUCH_BELT.get()) == 1
                    && units(clone.getInventory().getItem(0)) == 3 && saved(clone).equals(before), "duplicated or lost belongings");
            test.assertEntityNotPresent(EntityType.ITEM);
            clone.closeContainer();
            leave(clone);
            test.succeed();
        });
    }
}
