package dev.theancientsouls.trauma;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.InteractionHand.OFF_HAND;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class CareTests {
    private static final String BATCH = "targeted_care";
    private static final BlockPos START = new BlockPos(2, 1, 2);
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static void trial(GameTestHelper test, Consumer<ServerPlayer> exercise) {
        var level = test.getLevel();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "care-" + id.toString().substring(0, 8));
        var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var p = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        level.getServer().getPlayerList().placeNewPlayer(connection, p, cookie);
        try {
            test.setBlock(START.below(), Blocks.STONE);
            p.setGameMode(GameType.SURVIVAL);
            p.setPos(test.absolutePos(START).getBottomCenter());
            p.getInventory().clearContent();
            p.setOnGround(true);
            exercise.accept(p);
        } finally {
            p.disconnect();
            level.getServer().getPlayerList().remove(p);
        }
        test.succeed();
    }

    private static void advance(ServerPlayer p, int from, int to) {
        var event = new PlayerTickEvent.Post(p);
        for (int i = from; i <= to; ++i) {
            p.tickCount = i;
            Trauma.recover(event);
        }
    }

    private static void sleep(GameTestHelper test, ServerPlayer p) {
        var bed = Blocks.RED_BED.defaultBlockState();
        var foot = test.absolutePos(START);
        var head = foot.relative(bed.getValue(BedBlock.FACING));
        var level = test.getLevel();
        level.setBlockAndUpdate(head.below(), Blocks.STONE.defaultBlockState());
        level.setBlock(foot, bed.setValue(BedBlock.PART, BedPart.FOOT), FLAGS);
        level.setBlock(head, bed.setValue(BedBlock.PART, BedPart.HEAD), FLAGS);
        p.startSleeping(head);
    }

    private static void lastRoll(GameTestHelper test, int target) {
        trial(test, p -> {
            var state = PlayerState.vitals(p);
            state.putFloat("hp_chest", 1);
            state.putFloat("hp_right_leg", 0);
            state.putFloat("water", 2);
            p.getInventory().setItem(35, Trauma.BANDAGE.toStack());
            test.assertTrue(Care.canTreat(p, 1) && Care.canTreat(p, 5) && Care.find(p) == 35,
                    "either life-threatening or disabling injury must be selectable");
            test.assertTrue(Care.apply(p, target, 35) && Care.find(p) == -1 && !Care.canTreat(p, target)
                    && !Care.apply(p, target == 1 ? 5 : 1, 35), "one bandage must buy exactly one course");
            for (int step = 0; step <= 5; ++step) {
                advance(p, Math.max(1, step * 20), step * 20 + 19);
                test.assertTrue(Trauma.hp(p, 1) == (target == 1 ? 1 + step : 1)
                        && Trauma.hp(p, 5) == (target == 5 ? step : 0)
                        && Trauma.legDisabled(p) == (target == 1 || step == 0)
                        && Care.remaining(p, target) == 5 - step,
                        "misdirected, accelerated or stalled treatment at step " + step);
            }
            test.assertTrue(!state.contains("care_" + target), "spent treatment still present");
        });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void saveChestWithLastRoll(GameTestHelper test) {
        lastRoll(test, 1);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void regainMobilityWithLastRoll(GameTestHelper test) {
        lastRoll(test, 5);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void explicitInventorySlotAndReplay(GameTestHelper test) {
        trial(test, p -> {
            var inv = p.getInventory();
            var state = PlayerState.vitals(p);
            inv.selected = 6;
            inv.setItem(14, Trauma.BANDAGE.toStack());
            p.setItemInHand(OFF_HAND, new ItemStack(Trauma.BANDAGE.get(), 2));
            test.assertTrue(Care.find(p) == 40, "offhand should precede stored rolls");
            p.setItemInHand(MAIN_HAND, Trauma.BANDAGE.toStack());
            test.assertTrue(Care.find(p) == 6 && !Care.canTreat(p, 3) && !Care.apply(p, 3, 6),
                    "main hand should come first, healthy targets must reject");
            state.putFloat("hp_right_arm", 0);
            for (int index : new int[]{Integer.MIN_VALUE, -1, 6, 7, 255, Integer.MAX_VALUE})
                test.assertTrue(!Care.apply(p, index, 6), "invalid body index " + index);
            for (int slot : new int[]{36, 37, 38, 39}) inv.setItem(slot, Trauma.BANDAGE.toStack());
            for (int slot : new int[]{Integer.MIN_VALUE, -1, 36, 37, 38, 39, 41, 255, Integer.MAX_VALUE})
                test.assertTrue(!Care.apply(p, 3, slot), "invalid supply slot " + slot);
            for (int slot = 36; slot <= 39; ++slot) {
                test.assertTrue(inv.getItem(slot).is(Trauma.BANDAGE.get()), "armor slot mutated");
                inv.setItem(slot, ItemStack.EMPTY);
            }
            // Substitute the selected roll between client inspection and server receipt.
            var roll = inv.removeItemNoUpdate(6);
            inv.setItem(6, new ItemStack(Items.PAPER));
            inv.setItem(9, roll);
            test.assertTrue(!Care.apply(p, 3, 6) && inv.getItem(6).is(Items.PAPER)
                    && inv.countItem(Trauma.BANDAGE.get()) == 4 && Care.remaining(p, 3) == 0,
                    "stale request rerouted or consumed a replacement");
            test.assertTrue(Care.apply(p, 3, 40) && !Care.apply(p, 3, 40) && !Care.apply(p, 3, 14),
                    "duplicate requests must not stack care");
            advance(p, 1, 20);
            test.assertTrue(!Care.apply(p, 3, 9) && Care.remaining(p, 3) == 4 && Trauma.hp(p, 3) == 1
                    && inv.getItem(40).getCount() == 1 && inv.countItem(Trauma.BANDAGE.get()) == 3,
                    "late replay reset the course or spent a second roll");
        });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void blockedInteractionStates(GameTestHelper test) {
        trial(test, p -> {
            var state = PlayerState.vitals(p);
            state.putFloat("hp_left_leg", 0);
            state.putInt("treat_target", 4);
            p.getInventory().setItem(15, Trauma.BANDAGE.toStack());
            p.inventoryMenu.setCarried(new ItemStack(Items.STICK));
            test.assertTrue(!Care.apply(p, 4, 15) && p.inventoryMenu.getCarried().is(Items.STICK),
                    "cursor was not empty");
            p.inventoryMenu.setCarried(ItemStack.EMPTY);
            p.containerMenu = ChestMenu.threeRows(1, p.getInventory());
            test.assertTrue(!Care.apply(p, 4, 15), "inventory request accepted with chest open");
            p.closeContainer();
            p.setItemInHand(MAIN_HAND, new ItemStack(Items.APPLE));
            p.startUsingItem(MAIN_HAND);
            test.assertTrue(p.isUsingItem() && !Care.apply(p, 4, 15), "using another item");
            p.stopUsingItem();
            sleep(test, p);
            test.assertTrue(p.isSleeping() && !Care.apply(p, 4, 15), "sleeping player");
            p.stopSleeping();
            p.setGameMode(GameType.SPECTATOR);
            test.assertTrue(p.isSpectator() && !Care.apply(p, 4, 15), "spectator");
            p.setGameMode(GameType.SURVIVAL);
            p.getCooldowns().addCooldown(Trauma.BANDAGE.get(), 10);
            test.assertTrue(!Care.apply(p, 4, 15), "bandage on cooldown");
            p.getCooldowns().removeCooldown(Trauma.BANDAGE.get());
            p.setHealth(0);
            test.assertTrue(!p.isAlive() && !Care.apply(p, 4, 15), "dead player");
            p.setHealth(p.getMaxHealth());
            test.assertTrue(p.getInventory().getItem(15).getCount() == 1 && state.getInt("treat_target") == 4
                    && Care.remaining(p, 4) == 0 && Care.apply(p, 4, 15),
                    "rejected request changed the supplies, manual selection or wound");
        });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void sleepOnlyMendsMinorWounds(GameTestHelper test) {
        trial(test, p -> {
            var state = PlayerState.vitals(p);
            state.putFloat("hp_head", 6);
            state.putFloat("hp_chest", 1);
            state.putFloat("hp_left_arm", 0);
            state.putFloat("hp_right_arm", 0);
            state.putFloat("hp_right_leg", 0);
            state.putFloat("water", 20);
            p.getFoodData().setFoodLevel(20);
            p.getInventory().setItem(12, Trauma.BANDAGE.toStack());
            var head = CareRequest.capture(p, 0, 12);
            var chest = CareRequest.capture(p, 1, 12);
            sleep(test, p);
            advance(p, 0, 201);
            test.assertTrue(p.isSleeping() && Trauma.hp(p, 0) == 7 && Trauma.hp(p, 1) == 1
                    && Trauma.armsDisabled(p) && Trauma.hp(p, 5) == 0 && !chest.apply(p),
                    "sleep healed a severe injury or consumed an unpaid bandage");
            p.stopSleeping();
            test.assertTrue(!head.apply(p) && chest.apply(p) && Care.remaining(p, 1) == 5,
                    "minor recovery did not expire just the changed target");
        });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void quickUseAndPanelShareSelection(GameTestHelper test) {
        trial(test, p -> {
            var state = PlayerState.vitals(p);
            state.putFloat("hp_chest", 1);
            state.putFloat("hp_left_arm", 0);
            state.putFloat("hp_right_leg", 0);
            p.setItemInHand(OFF_HAND, new ItemStack(Trauma.BANDAGE.get(), 3));
            p.setShiftKeyDown(true);
            for (int i = 0; i < 2; ++i)
                p.gameMode.useItem(p, p.level(), p.getOffhandItem(), OFF_HAND);
            p.setShiftKeyDown(false);
            test.assertTrue(state.getInt("treat_target") == 2 && p.getOffhandItem().getCount() == 3,
                    "cycling should select the left arm without paying");
            test.assertTrue(Care.apply(p, 5, 40) && !state.contains("treat_target")
                    && Care.remaining(p, 5) == 5 && p.getOffhandItem().getCount() == 2,
                    "explicit right leg treatment should supersede the held selection");
            p.gameMode.useItem(p, p.level(), p.getOffhandItem(), OFF_HAND);
            test.assertTrue(p.isUsingItem() && Care.remaining(p, 1) == 0 && p.getOffhandItem().getCount() == 2,
                    "held bandage spent before charging");
            for (int tick = 1; tick <= 32; tick++) {
                p.tickCount = tick;
                p.doTick();
            }
            test.assertTrue(Care.remaining(p, 1) == 5 && Care.remaining(p, 2) == 0
                    && p.getOffhandItem().getCount() == 1 && !Care.apply(p, 1, 40),
                    "ordinary quick use should prioritize the chest and lock the same wound");
            p.setShiftKeyDown(true);
            p.gameMode.useItem(p, p.level(), p.getOffhandItem(), OFF_HAND);
            p.setShiftKeyDown(false);
            test.assertTrue(state.getInt("treat_target") == 2, "cycle should skip active dressings");
            state.putFloat("hp_left_arm", 6);
            state.putFloat("hp_right_arm", 0);
            p.gameMode.useItem(p, p.level(), p.getOffhandItem(), OFF_HAND);
            test.assertTrue(p.getOffhandItem().getCount() == 1 && Care.remaining(p, 3) == 0
                    && !state.contains("treat_target"), "stale manual selection redirected to a new wound");
        });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void fullHealingEndsPaidCare(GameTestHelper test) {
        trial(test, p -> {
            var state = PlayerState.vitals(p);
            state.putFloat("hp_left_arm", 4);
            p.getInventory().setItem(0, Trauma.BANDAGE.toStack());
            test.assertTrue(Care.apply(p, 2, 0), "light injury should also allow a roll");
            MobEffects.HEAL.value().applyInstantenousEffect(null, null, p, 0, 1);
            test.assertTrue(Trauma.hp(p, 2) == 6 && !state.contains("care_2"), "potion left paid doses banked");
            state.putFloat("hp_left_arm", 1);
            advance(p, 1, 100);
            test.assertTrue(Trauma.hp(p, 2) == 1 && Care.canTreat(p, 2), "old roll healed a later injury");
        });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void restRequiresSuppliesAndMinorWounds(GameTestHelper test) {
        trial(test, p -> {
            var state = PlayerState.vitals(p);
            float boundary = Trauma.max(2) * 0.4f;
            state.putFloat("hp_left_arm", boundary);
            state.putFloat("hp_right_arm", Math.nextDown(boundary));
            state.putFloat("hp_right_leg", 0);
            PlayerState.setPerk(p, "recovery", 5);
            state.putFloat("water", 11.9f);
            advance(p, 0, 100);
            state.putFloat("water", 12);
            p.getFoodData().setFoodLevel(13);
            advance(p, 101, 201);
            p.getFoodData().setFoodLevel(14);
            advance(p, 202, 301);
            test.assertTrue(Trauma.hp(p, 2) == boundary, "thirst, hunger or incomplete rest healed a wound");
            advance(p, 302, 302);
            test.assertTrue(Trauma.hp(p, 2) == boundary + 1 && Trauma.hp(p, 3) == Math.nextDown(boundary)
                    && Trauma.hp(p, 5) == 0, "recovery perk crossed the severe wound threshold");
        });
    }

    private static void interact(ServerPlayer p, BlockPos pos) {
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        p.gameMode.useItemOn(p, p.serverLevel(), p.getMainHandItem(), MAIN_HAND, hit);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void disabledArmsMineOpenCraftAndDress(GameTestHelper test) {
        trial(test, p -> {
            var level = test.getLevel();
            var start = test.absolutePos(START);
            var rock = start.north();
            var door = start.west();
            var chest = start.east();
            level.setBlockAndUpdate(rock, Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(door.below(), Blocks.STONE.defaultBlockState());
            var oak = Blocks.OAK_DOOR.defaultBlockState();
            level.setBlock(door, oak.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), FLAGS);
            level.setBlock(door.above(), oak.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), FLAGS);
            level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            var box = (ChestBlockEntity) level.getBlockEntity(chest);
            box.setItem(0, new ItemStack(Materials.PLANT_FIBER.get(), 3));
            p.setItemInHand(MAIN_HAND, Equipment.create("pickaxe", "stone"));
            var stone = level.getBlockState(rock);
            float normal = p.getDigSpeed(stone, rock);
            PlayerState.vitals(p).putFloat("hp_left_arm", 0);
            PlayerState.vitals(p).putFloat("hp_right_arm", 0);
            test.assertTrue(Trauma.armsDisabled(p) && Care.find(p) == -1 && normal > 0
                    && Math.abs(p.getDigSpeed(stone, rock) - 0.1f * normal) < 0.0001f
                    && p.gameMode.destroyBlock(rock) && level.getBlockState(rock).isAir(),
                    "disabled arms should retain 10% mining speed with a usable tool");
            interact(p, door);
            test.assertTrue(level.getBlockState(door).getValue(DoorBlock.OPEN), "could not open door");
            interact(p, chest);
            var storage = p.containerMenu;
            test.assertTrue(storage instanceof ChestMenu && storage.stillValid(p), "could not open chest");
            storage.clicked(0, 0, ClickType.PICKUP, p);
            storage.clicked(27, 0, ClickType.PICKUP, p); // First player inventory slot in a single chest.
            p.closeContainer();
            var menu = p.inventoryMenu;
            test.assertTrue(box.isEmpty() && menu.getSlot(9).getItem().getCount() == 3, "fiber transfer failed");
            menu.clicked(9, 0, ClickType.PICKUP, p);
            for (int slot = 1; slot <= 3; ++slot) menu.clicked(slot, 1, ClickType.PICKUP, p);
            test.assertTrue(menu.getSlot(0).getItem().is(Trauma.BANDAGE.get()), "2x2 recipe was unavailable");
            menu.clicked(0, 0, ClickType.PICKUP, p);
            test.assertTrue(!Care.apply(p, 3, 9), "cursor stack paid for treatment");
            menu.clicked(9, 0, ClickType.PICKUP, p);
            for (int slot = 0; slot <= 4; ++slot)
                test.assertTrue(menu.getSlot(slot).getItem().isEmpty(), "crafting input/output not cleared");
            test.assertTrue(Care.find(p) == 9 && Care.apply(p, 3, 9) && Care.find(p) == -1
                    && Trauma.armsDisabled(p), "missing or instant treatment");
            advance(p, 1, 20);
            test.assertTrue(!Trauma.armsDisabled(p) && Trauma.hp(p, 2) == 0 && Trauma.hp(p, 3) == 1
                    && Math.abs(p.getDigSpeed(stone, rock) - normal) < 0.0001f,
                    "targeted right arm self-rescue did not restore normal mining");
        });
    }
}
