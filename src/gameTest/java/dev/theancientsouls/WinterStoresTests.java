package dev.theancientsouls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.food.CampKitchen;
import dev.theancientsouls.food.Food;
import dev.theancientsouls.world.Climate;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WinterStoresTests {
    private static final BlockPos START = new BlockPos(2, 1, 2);

    private record Stores(ListTag inventory, int selected, CompoundTag worn) {
        Stores(ServerPlayer p) {
            this(p.getInventory().save(new ListTag()), p.getInventory().selected, Accessories.saved(p));
        }

        void inGrave(GameTestHelper test, ServerPlayer p, int revision) {
            var records = p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                    .getList(TheAncientSouls.MOD_ID + ":remains", Tag.TAG_COMPOUND);
            var grave = records.getCompound(0);
            test.assertTrue(records.size() == 1 && grave.getInt("Id") == 1 && grave.getInt("Revision") == revision
                    && selected == grave.getInt("Selected") && inventory.equals(grave.get("Items"))
                    && worn.equals(grave.get("Accessories")), "changed stored food or accessories, revision " + revision);
        }
    }

    private static ItemStack named(ItemStack stack, String name) {
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static void wear(ServerPlayer p, ItemStack pack, List<ItemStack> contents) {
        pack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(contents));
        var gear = NonNullList.withSize(Accessories.SIZE, ItemStack.EMPTY);
        gear.set(0, pack);
        Accessories.replace(p, Accessories.encode(p, gear));
    }

    private static ServerPlayer join(GameTestHelper test, GameProfile profile) {
        var level = test.getLevel();
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(START).getBottomCenter());
        return player;
    }

    private static void leave(ServerPlayer p) {
        p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
    }

    private static void swap(ServerPlayer p, int revision) {
        p.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), "remains swap 1 " + revision);
    }

    // Close each session and restore the day clock before yielding to other tests or the cooldown.
    private static void date(GameTestHelper test, int year, int day, Climate.Season expected) {
        var world = test.getLevel().getServer().overworld();
        world.setDayTime(((year - 1L) * Climate.DAYS_PER_YEAR + day - 1) * 24000 + 6000);
        test.assertTrue(Climate.day(world) == day && Climate.seasonAt(world.getDayTime(), 0.6f) == expected,
                "wrong temperate season at day " + day);
    }

    @GameTest(template = "empty", batch = "winter_stores")
    public static void namedFoodInGraveSurvivesWinterAndReverseSwap(GameTestHelper test) {
        test.setBlock(START.below(), Blocks.STONE);
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "food-" + id.toString().substring(0, 8));
        var world = test.getLevel().getServer().overworld();
        long previous = world.getDayTime();
        var soup = named(CampKitchen.SOUP.toStack(), "Autumn pumpkin soup");
        var stew = named(Food.STEW.toStack(), "Last pot");
        // A non-default edible component catches reconstruction from an item ID and count alone.
        stew.set(DataComponents.FOOD, new FoodProperties.Builder().nutrition(8).saturationModifier(0.4f)
                .usingConvertsTo(Items.BOWL).build());
        var cargo = List.of(stew, ItemStack.EMPTY, named(new ItemStack(Food.CARROT.get(), 15), "Roasted roots"));
        Stores autumn, spring;
        try {
            date(test, 1, 60, Climate.Season.AUTUMN);
            var p = join(test, profile);
            try {
                var inventory = p.getInventory();
                inventory.selected = 4;
                inventory.setItem(4, soup.copy());
                inventory.setItem(12, named(new ItemStack(Items.BEEF, 17), "Raw"));
                inventory.setItem(13, named(new ItemStack(Items.APPLE, 11), "Harvest"));
                inventory.setItem(40, named(new ItemStack(Items.COOKED_BEEF, 9), "Cooked"));
                wear(p, named(Accessories.TRAVEL_PACK.toStack(), "Pantry"), cargo);
                autumn = new Stores(p);
                p.kill();
                p.connection.handleClientCommand(new ServerboundClientCommandPacket(
                        ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                p = p.connection.player;
                p.setPos(test.absolutePos(START).getBottomCenter());
                test.assertTrue(p.isAlive() && p.getInventory().isEmpty() && Accessories.saved(p).isEmpty(),
                        "food duplicated on respawn");
                autumn.inGrave(test, p, 0);
                date(test, 1, 97, Climate.Season.WINTER);
                autumn.inGrave(test, p, 0);
            } finally {
                leave(p);
            }

            date(test, 2, 7, Climate.Season.SPRING);
            var survivor = join(test, profile);
            try {
                autumn.inGrave(test, survivor, 0);
                survivor.getInventory().selected = 1;
                survivor.getInventory().setItem(1, named(new ItemStack(Items.BREAD, 5), "Spring"));
                wear(survivor, Accessories.FRAME_PACK.toStack(), List.of(new ItemStack(Items.BEETROOT, 6)));
                spring = new Stores(survivor);
                swap(survivor, 0);
                spring.inGrave(test, survivor, 1);
                test.assertTrue(autumn.equals(new Stores(survivor)) && ItemStack.matches(soup, survivor.getMainHandItem()),
                        "food, name, selected slot or count changed at spring recovery");
                var contents = Accessories.equipped(survivor, 0).getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
                test.assertTrue(contents.getSlots() == cargo.size(), "packed food layout lost");
                for (int i = 0; i < cargo.size(); i++) {
                    test.assertTrue(ItemStack.matches(contents.getStackInSlot(i), cargo.get(i)), "changed food component at " + i);
                }
            } finally {
                leave(survivor);
            }
        } finally {
            world.setDayTime(previous);
        }

        test.runAfterDelay(14, () -> {
            long before = world.getDayTime();
            try {
                date(test, 2, 8, Climate.Season.SPRING);
                var owner = join(test, profile);
                try {
                    test.assertTrue(autumn.equals(new Stores(owner)), "changed recovered stores at reconnect");
                    spring.inGrave(test, owner, 1);
                    swap(owner, 1);
                    autumn.inGrave(test, owner, 2);
                    test.assertTrue(spring.equals(new Stores(owner)), "spring food lost in reverse exchange");
                    test.assertEntityNotPresent(EntityType.ITEM);
                } finally {
                    leave(owner);
                }
            } finally {
                world.setDayTime(before);
            }
            System.out.println("TAS_WINTER_STORES autumn=60 winter=97 spring=7 reverse=8 inventory=4 bag=2 revisions=2");
            test.succeed();
        });
    }
}
