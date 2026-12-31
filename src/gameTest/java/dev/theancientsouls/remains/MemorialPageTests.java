package dev.theancientsouls.remains;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.abyss.gate.CityFixture;
import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.cartography.MapMarkers;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.accessories.Accessories;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MemorialPageTests {
    private static final String RECORDS = TheAncientSouls.MOD_ID + ":remains";

    // These are distinct real ServerPlayer data owners; they do not join the player list
    // or trigger save/login callbacks in a shared GameTest world.
    private static ServerPlayer owner(GameTestHelper test, String name) {
        var profile = new GameProfile(UUID.randomUUID(), name);
        var cookie = CommonListenerCookie.createInitial(profile, false);
        return new ServerPlayer(test.getLevel().getServer(), test.getLevel(), profile,
                cookie.clientInformation());
    }

    private static CompoundTag grave(int id, UUID owner, String dimension, BlockPos position) {
        var record = new CompoundTag();
        record.putInt("Id", id);
        if (owner != null) record.putUUID("Owner", owner);
        record.putString("Dimension", dimension);
        if (position != null) record.putLong("Position", position.asLong());
        record.putInt("Souls", id);
        record.putInt("Selected", 0);
        record.put("Items", new ListTag());
        return record;
    }

    private static void install(ServerPlayer player, ListTag records) {
        var saved = Remains.persisted(player);
        saved.put(RECORDS, records);
        saved.putInt(RECORDS + "_last_id", 100);
    }

    @GameTest(template = "empty", batch = "memorial_pages")
    public static void abyssGraveFollowsOriginalCity(GameTestHelper test) {
        var abyss = test.getLevel().getServer().getLevel(AbyssGates.ABYSS);
        test.assertTrue(abyss != null, "missing abyss");
        CityFixture.withCities(abyss, (first, second) -> {
            var profile = new GameProfile(UUID.randomUUID(), "memorial-abyss");
            var player = new ServerPlayer(abyss.getServer(), abyss, profile,
                    CommonListenerCookie.createInitial(profile,false).clientInformation());
            var anchor = new BlockPos(0, -32, 0);
            String home = TheAncientSouls.MOD_ID + ":abyss_city";
            String dimension = AbyssGates.ABYSS.location().toString();
            var state = PlayerState.permanent(player);
            state.putLong(home, anchor.asLong());
            player.setPos(first.above(60).getBottomCenter());
            var legacy = grave(1, player.getUUID(), dimension, second);
            var records = new ListTag();
            records.add(legacy);
            install(player, records);
            var previous = new CompoundTag();
            previous.putLong(dimension, second.asLong());
            Remains.persisted(player).put(TheAncientSouls.MOD_ID + ":safe", previous);
            var pending = grave(2, player.getUUID(), dimension, null);
            test.assertTrue(Remains.appendGrave(player, pending) && !pending.contains("Position")
                    && first.equals(Remains.graveSite(pending)), "foreign safe point captured the new grave");
            var page = MemorialPage.read(player, 0);
            test.assertTrue(page.entries().size() == 2 && anchor.equals(page.entries().getFirst().entrance())
                    && anchor.east(512).equals(page.entries().getLast().entrance())
                    && !legacy.contains("AbyssSite"), "legacy or pending grave lost its own overworld entrance");
            var buf = Unpooled.buffer();
            try {
                Memorials.PAGE_CODEC.encode(buf, page);
                test.assertTrue(Memorials.PAGE_CODEC.decode(buf).equals(page) && !buf.isReadable(),
                        "city entrance missing from memorial page packet");
            } finally { buf.release(); }
            // Keep both fixtures away from the actual battle floors.
            var a = first.above(24);
            var b = second.above(24);
            var floorA = abyss.getBlockState(a.below());
            var floorB = abyss.getBlockState(b.below());
            records.remove(0);
            try {
                abyss.setBlock(a.below(), Blocks.STONE.defaultBlockState(), 2);
                abyss.setBlock(b.below(), Blocks.STONE.defaultBlockState(), 2);
                player.setOnGround(true);
                player.tickCount = 20;
                player.setPos(b.getBottomCenter());
                state.putLong(home, anchor.east(512).asLong());
                Remains.tick(new PlayerTickEvent.Post(player));
                test.assertTrue(!pending.contains("Position"), "a safe landing in another city stole the grave");
                player.setPos(a.getBottomCenter());
                state.putLong(home, anchor.asLong());
                player.tickCount++;
                Remains.tick(new PlayerTickEvent.Post(player));
                test.assertTrue(pending.getLong("Position") == a.asLong(), "first safe landing in home city missed");
                var marks = new ArrayList<MapMarkers.Mark>();
                MemorialPage.appendMapMarkers(player, marks);
                test.assertTrue(marks.size() == 1 && marks.getFirst().x() == a.getX(), "local grave missing");
                player.setPos(b.getBottomCenter());
                state.putLong(home, anchor.east(512).asLong());
                marks.clear();
                MemorialPage.appendMapMarkers(player, marks);
                test.assertTrue(marks.isEmpty(), "foreign grave leaked on the abyss map");
            } finally {
                if (pending.hasUUID("Marker") && abyss.getEntity(pending.getUUID("Marker")) != null)
                    abyss.getEntity(pending.getUUID("Marker")).discard();
                abyss.setBlock(a.below(), floorA, 2);
                abyss.setBlock(b.below(), floorB, 2);
            }
        });
        test.succeed();
    }

    @GameTest(template = "empty", batch = "memorial_pages")
    public static void emptyAndPrivateOwners(GameTestHelper test) {
        var a = owner(test, "memorial-a");
        var b = owner(test, "memorial-b");
        var beforeEmpty = a.getPersistentData().copy();
        var empty = MemorialPage.read(a, 0);
        test.assertTrue(empty.page() == 0 && empty.total() == 0 && empty.pages() == 1
                && empty.entries().isEmpty()
                && MemorialPage.read(a, Integer.MIN_VALUE).equals(empty)
                && MemorialPage.read(a, Integer.MAX_VALUE).equals(empty)
                && a.getPersistentData().equals(beforeEmpty),
                "empty private memorial page was not stable or mutated player NBT");

        var aRecords = new ListTag();
        aRecords.add(grave(3, a.getUUID(), "minecraft:overworld", new BlockPos(4, 70, 8)));
        var foreign = grave(4, b.getUUID(), "minecraft:the_nether", new BlockPos(90, 80, 90));
        foreign.putInt("Souls", 999);
        aRecords.add(foreign);
        aRecords.add(grave(5, null, "minecraft:overworld", null)); // Legacy ownerless save.
        install(a, aRecords);

        var bRecords = new ListTag();
        bRecords.add(grave(21, b.getUUID(), "minecraft:the_end", new BlockPos(1, 65, 2)));
        bRecords.add(grave(22, a.getUUID(), "minecraft:overworld", new BlockPos(4, 70, 8)));
        install(b, bRecords);

        var beforeA = a.getPersistentData().copy();
        var beforeB = b.getPersistentData().copy();
        var aPage = MemorialPage.read(a, 0);
        var bPage = MemorialPage.read(b, 0);
        test.assertTrue(aPage.total() == 2 && aPage.entries().stream().map(MemorialPage.Entry::id)
                .toList().equals(List.of(5, 3)) && aPage.entries().getFirst().position() == null,
                "a saw another owner's record or lost an ownerless legacy record");
        test.assertTrue(bPage.total() == 1 && bPage.entries().getFirst().id() == 21
                && bPage.entries().getFirst().dimension().equals("minecraft:the_end"),
                "b saw another owner's record");
        test.assertTrue(a.getPersistentData().equals(beforeA) && b.getPersistentData().equals(beforeB),
                "private page lookup mutated a player's records");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "memorial_pages")
    public static void pagesSharedPositionsAndExchange(GameTestHelper test) {
        var player = owner(test, "memorial-list");
        var other = owner(test, "memorial-other");
        var records = new ListTag();
        BlockPos shared = new BlockPos(117, 69, 233);
        for (int id = 1; id <= 10; id++) {
            var record = grave(id, id == 3 ? null : player.getUUID(),
                    id == 10 ? "minecraft:the_end" : "minecraft:overworld",
                    id == 9 ? null : id == 7 || id == 8 ? shared : new BlockPos(id, 70, id));
            if (id == 6) record.putBoolean("Exchanged", true);
            if (id == 8) {
                record.putBoolean("Exchanged", true);
                record.putBoolean("Logout", true);
            }
            if (id == 1) {
                record.putInt("Souls", 19);
                var inventory = new Inventory(player);
                inventory.setItem(0, new ItemStack(Items.COBBLESTONE, 2));
                inventory.setItem(1, new ItemStack(Items.BREAD));
                record.put("Items", inventory.save(new ListTag()));
                record.put("Cursor", new ItemStack(Items.DIAMOND, 4).save(player.registryAccess()));
                var accessories = NonNullList.withSize(Accessories.SIZE, ItemStack.EMPTY);
                accessories.set(0, Accessories.TRAVEL_PACK.toStack());
                accessories.set(2, Accessories.WIND_AMULET.toStack());
                record.put("Accessories", Accessories.encode(player, accessories));
            }
            records.add(record);
            if (id == 5) records.add(grave(77, other.getUUID(),
                    "minecraft:the_nether", new BlockPos(1000, 80, 1000)));
        }
        install(player, records);

        var before = player.getPersistentData().copy();
        var first = MemorialPage.read(player, 0);
        var second = MemorialPage.read(player, 1);
        var third = MemorialPage.read(player, 2);
        test.assertTrue(MemorialPage.read(player, Integer.MIN_VALUE).equals(first)
                && MemorialPage.read(player, Integer.MAX_VALUE).equals(third)
                && player.getPersistentData().equals(before),
                "extreme page numbers did not clamp or lookup changed saved records");
        test.assertTrue(MemorialPage.PAGE_SIZE == 4 && first.page() == 0 && first.total() == 10
                && first.pages() == 3 && first.entries().stream().map(MemorialPage.Entry::id)
                .toList().equals(List.of(10, 9, 8, 7)), "first page or owner filtering changed");
        test.assertTrue(second.page() == 1 && second.total() == 10 && second.entries().stream()
                .map(MemorialPage.Entry::id).toList().equals(List.of(6, 5, 4, 3))
                && third.page() == 2 && third.entries().stream().map(MemorialPage.Entry::id)
                .toList().equals(List.of(2, 1)), "later pages skipped or duplicated records");
        test.assertTrue(first.entries().get(0).dimension().equals("minecraft:the_end")
                && first.entries().get(1).position() == null
                && shared.equals(first.entries().get(2).position())
                && shared.equals(first.entries().get(3).position()),
                "dimension, absent position, or collocated remains changed");
        test.assertTrue(first.entries().get(2).logout() && first.entries().get(2).exchanged()
                && !first.entries().get(3).logout() && !second.entries().getFirst().logout(),
                "logout storage, normal swap and pending grave must remain distinguishable");
        test.assertTrue(second.entries().getFirst().exchanged()
                && !second.entries().get(1).exchanged(), "exchange state was not preserved");
        var packed = third.entries().getLast();
        test.assertTrue(packed.souls() == 19 && packed.items() == 7 && packed.accessories() == 2,
                "item counts, cursor, accessories, or souls were disclosed incorrectly");

        // A packet round trip must preserve null positions and the exact private page.
        ByteBuf bytes = Unpooled.buffer();
        try {
            Memorials.PAGE_CODEC.encode(bytes, first);
            var decoded = Memorials.PAGE_CODEC.decode(bytes);
            test.assertTrue(decoded.equals(first) && bytes.readableBytes() == 0,
                    "memorial page packet changed a nullable position or page bounds");
        } finally {
            bytes.release();
        }
        test.succeed();
    }
}
