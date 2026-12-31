package dev.theancientsouls.guide;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.accessories.AccessoriesMenu;
import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.food.CampKitchen;
import dev.theancientsouls.food.Food;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.trauma.Trauma;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.guide.Milestone.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GuideTests {
    private static final String BATCH = "survival_guide";
    private static final BlockPos START = new BlockPos(2, 1, 2);

    private static GameProfile profile() {
        var id = UUID.randomUUID();
        return new GameProfile(id, "guide-" + id.toString().substring(0, 8));
    }

    private static ServerPlayer join(GameTestHelper test, GameProfile profile) {
        var level = test.getLevel();
        var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var p = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        level.getServer().getPlayerList().placeNewPlayer(connection, p, cookie);
        p.setGameMode(GameType.SURVIVAL);
        test.setBlock(START.below(), Blocks.STONE);
        p.setPos(test.absolutePos(START).getBottomCenter());
        return p;
    }

    private static void leave(ServerPlayer p) {
        p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
    }

    private static void fresh(GameTestHelper test, Consumer<ServerPlayer> check) {
        var p = join(test, profile());
        try {
            test.assertTrue(p.getInventory().isEmpty() && bits(p) == 0, "fresh guide was not empty");
            check.accept(p);
        } finally {
            leave(p);
        }
    }

    private static void expect(GameTestHelper test, ServerPlayer p, Milestone... nodes) {
        long expected = 0;
        for (var node : nodes) expected |= node.bit();
        test.assertTrue(bits(p) == expected, "expected guide bits " + expected + ", found " + bits(p));
    }

    private static ItemStack item(String path) {
        var id = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, path);
        return BuiltInRegistries.ITEM.getOptional(id).orElseThrow().getDefaultInstance();
    }

    // One item at a time. Previously noted items are no longer present during subsequent scans.
    private static void show(GameTestHelper test, ServerPlayer p, ItemStack stack, Milestone... add) {
        test.assertTrue(!stack.isEmpty(), "empty guide fixture");
        long expected = bits(p);
        for (var node : add) expected |= node.bit();
        var original = stack.copy();
        p.getInventory().setItem(9, stack);
        GuideDiscovery.scan(p);
        test.assertTrue(bits(p) == expected && ItemStack.matches(original, p.getInventory().getItem(9)),
                "wrong discovery or stack mutation for " + original + ", expected " + expected + ", found " + bits(p));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void optionalInscriptions(GameTestHelper test) {
        fresh(test, p -> {
            var pos = START.east();
            test.setBlock(pos, Blocks.BARREL);
            var barrel = (net.minecraft.world.level.block.entity.BarrelBlockEntity)
                    test.getLevel().getBlockEntity(test.absolutePos(pos));
            test.assertTrue(!GuideDiscovery.readInscription(p, barrel), "ordinary barrel revealed a guardian");
            barrel.getPersistentData().putString(TheAncientSouls.MOD_ID + ":shrine", "snow_tomb");
            test.assertTrue(p.openMenu(barrel).isPresent(), "cannot open shrine");
            p.closeContainer();
            test.assertTrue(!GuideDiscovery.readInscription(p, barrel), "no inscription cooldown after closing");
            fresh(test, other -> {
                test.assertTrue(GuideDiscovery.readInscription(other, barrel), "second visitor could not read");
                expect(test, other);
            });
            expect(test, p);
        });
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void earlyWingsArePrivateAndFree(GameTestHelper test) {
        fresh(test, owner -> fresh(test, other -> {
            owner.giveExperiencePoints(123);
            owner.getInventory().setItem(8, new ItemStack(Items.ELYTRA));
            var inventory = owner.getInventory().save(new ListTag());
            var growth = PlayerState.permanent(owner).copy();
            growth.remove("guide");
            int xp = owner.totalExperience, levels = owner.experienceLevel;
            GuideDiscovery.scan(owner);
            expect(test, owner, WING);
            test.assertTrue(WING.done(owner) && !END.done(owner) && !WING.mark(owner), "wing gate or duplicate credit");
            GuideDiscovery.scan(owner);
            var after = PlayerState.permanent(owner).copy();
            after.remove("guide");
            test.assertTrue(inventory.equals(owner.getInventory().save(new ListTag())) && growth.equals(after)
                    && owner.experienceLevel == levels && owner.totalExperience == xp,
                    "guide paid or charged items, souls, attributes or XP");
            show(test, other, Bosses.WIND.toStack(), GUARDIAN);
            expect(test, other, GUARDIAN);
            expect(test, owner, WING);
            show(test, owner, Materials.STONE_BLANK.toStack(), STONE);
            expect(test, owner, STONE, WING);
            other.setGameMode(GameType.SPECTATOR);
            other.getInventory().setItem(0, Materials.HARD_HORN.toStack());
            GuideDiscovery.scan(other);
            expect(test, other, GUARDIAN);
        }));
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void pickupOnlyAfterRoomIsAvailable(GameTestHelper test) {
        fresh(test, p -> {
            var inv = p.getInventory();
            for (int i = 0; i < inv.items.size(); i++) inv.setItem(i, new ItemStack(Items.DIRT, 64));
            var drop = new ItemEntity(test.getLevel(), p.getX(), p.getY(), p.getZ(), Materials.AETHER_CRYSTAL.toStack());
            test.assertTrue(test.getLevel().addFreshEntity(drop), "crystal drop failed to spawn");
            try {
                drop.playerTouch(p);
                test.assertTrue(!drop.isRemoved() && inv.countItem(Materials.AETHER_CRYSTAL.get()) == 0,
                        "full inventory took the crystal");
                expect(test, p);
                inv.setItem(9, ItemStack.EMPTY);
                drop.playerTouch(p);
                test.assertTrue(drop.isRemoved() && inv.countItem(Materials.AETHER_CRYSTAL.get()) == 1,
                        "pickup did not transfer exactly one crystal");
                // No direct scan or tick in between. A player can consume a pickup immediately.
                inv.clearContent();
                expect(test, p, CRYSTAL);
            } finally {
                drop.discard();
            }
        });
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void openingMaterialsAndCamp(GameTestHelper test) {
        fresh(test, p -> {
            show(test, p, new ItemStack(Items.COBBLESTONE));
            show(test, p, new ItemStack(Items.STICK));
            show(test, p, new ItemStack(Items.IRON_NUGGET));
            show(test, p, Materials.STONE_BLANK.toStack(), STONE);
            show(test, p, Materials.PLANT_FIBER.toStack(), FIBER);
            show(test, p, new ItemStack(Materials.ASSEMBLY_TABLE.get()), TABLE);
            show(test, p, new ItemStack(Items.SPRUCE_LOG), WOOD);
            show(test, p, new ItemStack(Items.IRON_INGOT), IRON);
            show(test, p, new ItemStack(Items.CLAY_BALL), CLAY);
            show(test, p, item("clay_flask"));
            show(test, p, item("clean_water"), FLASK);
            test.assertTrue(!CLEAN.done(p), "carrying boiled water counted as drinking it");
            show(test, p, item("raw_water"), WATER);
            show(test, p, new ItemStack(Items.SOUL_CAMPFIRE), FIRE);
            show(test, p, new ItemStack(Items.LIME_BED), BED);
            show(test, p, new ItemStack(Items.MUSHROOM_STEW));
            show(test, p, CampKitchen.SOUP.toStack(), MEAL);
            show(test, p, Trauma.BANDAGE.toStack(), BANDAGE);
            expect(test, p, STONE, FIBER, TABLE, WOOD, IRON, CLAY, FLASK, WATER, FIRE, BED, MEAL, BANDAGE);
        });
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rareMaterialsDoNotImplyJourneys(GameTestHelper test) {
        fresh(test, p -> {
            show(test, p, new ItemStack(Items.MAP));
            show(test, p, MapItem.create(test.getLevel(), p.getBlockX(), p.getBlockZ(), (byte) 1, true, true), MAP);
            show(test, p, item("ember_steel_blend"));
            show(test, p, Materials.EMBER_STEEL_INGOT.toStack(), EMBERSTEEL);
            show(test, p, Materials.FROST_IRON_INGOT.toStack(), FROST);
            show(test, p, Materials.AETHER_CRYSTAL.toStack(), CRYSTAL);
            show(test, p, Materials.REDCRAG_SCALE.toStack(), SCALE);
            show(test, p, Materials.HARD_HORN.toStack(), HORN);
            show(test, p, Materials.EMBER_CORE.toStack(), EMBER);
            show(test, p, Materials.STEEL_INGOT.toStack(), STEEL);
            show(test, p, Materials.BRONZE_INGOT.toStack(), BRONZE);
            show(test, p, Bosses.FROST.toStack(), GUARDIAN);
            expect(test, p, MAP, EMBERSTEEL, FROST, CRYSTAL, SCALE, HORN, EMBER, STEEL, BRONZE, GUARDIAN);
        });
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void detachedAndMountedRunes(GameTestHelper test) {
        var sharp = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.SHARPNESS);
        var guard = Equipment.guard("iron");
        guard.enchant(sharp, 2);
        var blade = EquipmentTemplate.SWORD.options(0).getFirst();
        var sword = EquipmentTemplate.SWORD.assemble(List.of(blade, new ItemStack(Items.STICK),
                guard, Materials.PLANT_FIBER.toStack()));
        test.assertTrue(Equipment.parts(sword).size() == 4 && sword.getEnchantments().getLevel(sharp) == 2,
                "guard rune was not applied");
        fresh(test, p -> {
            var book = new ItemStack(Items.ENCHANTED_BOOK);
            var stored = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            stored.set(sharp, 2);
            EnchantmentHelper.setEnchantments(book, stored.toImmutable());
            show(test, p, book);
            show(test, p, blade.copy());
            show(test, p, Enchanting.LEDGER.toStack(), LEDGER);
            show(test, p, guard.copy(), RUNE);
            expect(test, p, LEDGER, RUNE);
        });
        fresh(test, p -> {
            p.setItemInHand(InteractionHand.OFF_HAND, sword);
            GuideDiscovery.scan(p);
            expect(test, p, SWORD, RUNE);
            test.assertTrue(p.getOffhandItem().getEnchantments().getLevel(sharp) == 2, "guide changed the mounted rune");
        });
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void assembledGearOnly(GameTestHelper test) {
        fresh(test, p -> {
            var axe = EquipmentTemplate.AXE.options(0).getFirst();
            var grip = new ItemStack(Items.STICK);
            var tie = Materials.PLANT_FIBER.toStack();
            var plate = Fittings.core("copper_chestplate");
            show(test, p, axe.copy());
            show(test, p, plate.copy());
            show(test, p, Equipment.assemble(Fittings.core("iron_shovel"), grip, tie));
            show(test, p, EquipmentTemplate.DOUBLE_AXE.assemble(List.of(axe, axe.copy(), grip, tie)), AXE);
            show(test, p, Equipment.create("pickaxe", "stone"), PICK);
            var mail = Equipment.assemble(plate, grip, tie);
            test.assertTrue(Equipment.isEquipment(mail), "invalid chestplate fixture");
            p.setItemSlot(EquipmentSlot.CHEST, mail);
            GuideDiscovery.scan(p);
            expect(test, p, AXE, PICK, MAIL);
        });
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void equippedNotCarried(GameTestHelper test) {
        fresh(test, p -> {
            var inv = p.getInventory();
            inv.setItem(9, Accessories.FRAME_PACK.toStack());
            inv.setItem(10, Accessories.MINER_RING.toStack());
            inv.setItem(11, Accessories.POUCH_BELT.toStack());
            GuideDiscovery.scan(p);
            expect(test, p);
            Accessories.open(p);
            test.assertTrue(p.containerMenu instanceof AccessoriesMenu, "could not open accessory panel");
            var menu = (AccessoriesMenu)p.containerMenu;
            // Use the menu's live inventory slots to perform each transaction.
            int start = menu.slots.size() - 36;
            menu.clickMenuButton(p,menu.request(start + 11,0));
            test.assertTrue(Accessories.equipped(p, 1).is(Accessories.POUCH_BELT.get()), "belt was not equipped");
            GuideDiscovery.scan(p);
            expect(test, p);
            menu.clickMenuButton(p,menu.request(start + 10,0));
            test.assertTrue(Accessories.equipped(p, 3).is(Accessories.MINER_RING.get()), "ring was not equipped");
            GuideDiscovery.scan(p);
            expect(test, p, CHARM);
            menu.clickMenuButton(p,menu.request(start + 9,0));
            test.assertTrue(Accessories.equipped(p, 0).is(Accessories.FRAME_PACK.get()), "pack was not equipped");
            GuideDiscovery.scan(p);
            expect(test, p, PACK, CHARM);
            menu.clickMenuButton(p,menu.request(0,0));
            menu.clickMenuButton(p,menu.request(3,0));
            p.closeContainer();
            test.assertTrue(Accessories.equipped(p, 0).isEmpty() && Accessories.equipped(p, 3).isEmpty()
                    && inv.countItem(Accessories.MINER_RING.get()) == 1 && inv.countItem(Accessories.FRAME_PACK.get()) == 1,
                    "guide changed accessory ownership");
            GuideDiscovery.scan(p);
            expect(test, p, PACK, CHARM);
        });
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void oldProfileThenRespawnAndRejoin(GameTestHelper test) {
        var profile = profile();
        var p = join(test, profile);
        try {
            p.getInventory().setItem(9, Food.STEW.toStack());
            p.getInventory().setItem(10, new ItemStack(Items.ELYTRA));
            PlayerState.setSouls(p, 18);
            PlayerState.setSkill(p, "gathering", 4);
            PlayerState.setPerk(p, "recovery", 1);
            // Persist the fields an older release saved, without the new guide bitset.
            PlayerState.permanent(p).remove("guide");
        } finally {
            leave(p);
        }
        p = join(test, profile);
        try {
            test.assertTrue(PlayerState.souls(p) == 18 && PlayerState.skill(p, "gathering") == 4
                    && PlayerState.perk(p, "recovery") == 1 && p.getInventory().countItem(Items.ELYTRA) == 1,
                    "old player was not restored");
            // The login event must backfill old profiles without an explicit scan.
            expect(test, p, MEAL, WING, SOUL, SKILL, PERK);
            var before = p;
            p.kill();
            p.connection.handleClientCommand(new ServerboundClientCommandPacket(
                    ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            p = p.connection.player;
            test.assertTrue(p != before && p.isAlive() && p.getInventory().isEmpty(), "expected a fresh respawn");
            expect(test, p, MEAL, WING, SOUL, SKILL, PERK);
        } finally {
            leave(p);
        }
        p = join(test, profile);
        try {
            test.assertTrue(p.getInventory().isEmpty(), "old belongings came back without recovery");
            expect(test, p, MEAL, WING, SOUL, SKILL, PERK);
        } finally {
            leave(p);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void endBeforeNether(GameTestHelper test) {
        fresh(test, p -> {
            var server = test.getLevel().getServer();
            p.setNoGravity(true);
            for (var dimension : List.of(Level.END, Level.NETHER, Level.OVERWORLD)) {
                var level = server.getLevel(dimension);
                p.teleportTo(level, p.getX(), 220, p.getZ(), 0, 0);
                test.assertTrue(p.serverLevel() == level, "could not enter " + dimension);
                if (dimension == Level.END) expect(test, p, END);
                else expect(test, p, END, NETHER);
            }
        });
        test.succeed();
    }
}
