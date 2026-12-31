package dev.theancientsouls.check;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.enchant.EnchantmentGrid;
import dev.theancientsouls.equipment.Equipment;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Two independent client processes. Stage a player checkpoint older than its real
 * on-disk journal in the disposable world, then verify the integrated host's login. */
final class JournalCheck {
    private static final String RECORDS = "the_ancient_souls:remains";
    private static final String NEXT = "the_ancient_souls:remains_next";
    private static CompletableFuture<Boolean> task;
    private static BlockPos platform;
    private static int elapsed;

    static boolean tick(Minecraft mc, boolean reopen) {
        expect(++elapsed < 1200, "journal fixture timeout");
        if (task != null) {
            if (!task.isDone()) return false;
            if (task.join()) return true;
            task = null;
        }
        if (mc.screen != null || !mc.player.isAlive() || mc.player.tickCount < 25) return false;
        var server = mc.getSingleplayerServer();
        var owner = mc.player.getUUID();
        task = server.submit(() -> {
            var p = server.getPlayerList().getPlayer(owner);
            if (p == null || !p.isAlive() || p.tickCount < 20) return false;
            expect(server.isSingleplayerOwner(p.getGameProfile()), "not the integrated host");
            if (reopen) verify(p);
            else if (platform == null) {
                die(p);
                return false;
            } else stage(p);
            return true;
        });
        return false;
    }

    private static ItemStack bag() {
        var bag = Accessories.TRAVEL_PACK.toStack();
        bag.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(
                List.of(ItemStack.EMPTY, new ItemStack(Items.DIAMOND, 13))));
        return bag;
    }

    private static ItemStack ledger() {
        var book = Enchanting.LEDGER.toStack();
        var counts = new CompoundTag();
        counts.putInt("minecraft:sharpness#5", 2);
        counts.putInt("minecraft:sharpness#3", 4);
        CustomData.update(DataComponents.CUSTOM_DATA,book,tag -> tag.put("the_ancient_souls:runes",counts));
        return book;
    }

    private static ItemStack sword(ServerPlayer player) {
        var weapon = Equipment.create("sword","iron");
        var parts = Equipment.parts(weapon);
        var blade = parts.getFirst();
        var rune = player.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.UNBREAKING);
        blade.enchant(rune,3);
        // Place the three-cell line vertically in the second column.
        expect(EnchantmentGrid.save(blade,java.util.Map.of(rune,2 | 64 | 2048)), "vertical rune");
        var result = Equipment.withParts(weapon,parts);
        expect(!result.isEmpty(), "missing test sword");
        return result;
    }

    private static CompoundTag persisted(ServerPlayer p) {
        return p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
    }

    private static void die(ServerPlayer p) {
        expect(p.getInventory().isEmpty() && !persisted(p).contains(NEXT), "requires a new fixture");
        platform = p.blockPosition().atY(195);
        var world = p.serverLevel();
        for (var pos : BlockPos.betweenClosed(platform.offset(-3,-1,-3), platform.offset(3,3,3)))
            world.setBlock(pos, (pos.getY() < platform.getY() ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 2);
        p.setRespawnPosition(Level.OVERWORLD, platform, 0, true, false);
        p.teleportTo(world, platform.getX()+0.5, platform.getY(), platform.getZ()+0.5, 0, 0);
        p.getInventory().setItem(5, new ItemStack(Items.EMERALD, 7));
        p.getInventory().setItem(9, ledger());
        p.getInventory().setItem(10, sword(p));
        Accessories.replace(p, Accessories.encode(p, List.of(bag(), ItemStack.EMPTY, ItemStack.EMPTY,
                Accessories.GUARD_RING.toStack(), ItemStack.EMPTY)));
        PlayerState.setSouls(p, 19);
        p.kill();
        expect(persisted(p).getList(RECORDS, Tag.TAG_COMPOUND).size() == 1, "death snapshot missing");
    }

    private static void swap(ServerPlayer p, int revision) {
        p.serverLevel().getServer().getCommands().performPrefixedCommand(
                p.createCommandSourceStack().withSuppressedOutput(), "remains swap 1 " + revision);
    }

    private static void stage(ServerPlayer p) {
        expect(p.getInventory().isEmpty() && PlayerState.souls(p) == 0 && Accessories.saved(p).isEmpty(),
                "respawn duplicated the grave");
        p.teleportTo(p.serverLevel(), platform.getX()+0.5, platform.getY(), platform.getZ()+0.5, 0, 0);
        var inv = p.getInventory();
        inv.selected = 0;
        for (int i = 0; i < 36; i++) inv.setItem(i, new ItemStack(Items.STONE, 64));
        PlayerState.setSouls(p, 4);
        var snapshot = persisted(p).copy();
        var contents = inv.save(new ListTag());
        for (int revision = 0; revision < 65; revision++) {
            p.getPersistentData().remove("the_ancient_souls:swapped");
            swap(p, revision);
            expect(persisted(p).getLong(NEXT) == revision+1, "missing claim " + revision);
        }
        expect(PlayerState.souls(p) == 23 && ItemStack.matches(Accessories.equipped(p, 0), bag()),
                "incorrect pre-rollback balance");
        // Only the owner state rolls back. The log is neither fabricated nor edited.
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG, snapshot);
        p.getPersistentData().remove("the_ancient_souls:swapped");
        inv.load(contents);
        inv.selected = 0;
        inv.setChanged();
        p.inventoryMenu.broadcastFullState();
        System.out.println("TAS_JOURNAL_STAGED swaps=65 playerStep=0 inventory=2304 souls=4");
    }

    private static void verify(ServerPlayer p) {
        var records = persisted(p).getList(RECORDS, Tag.TAG_COMPOUND);
        var grave = records.getCompound(0);
        expect(records.size() == 1 && grave.getInt("Revision") == 65 && grave.getInt("Souls") == 0
                && persisted(p).getLong(NEXT) == 65, "journal did not replay exactly 65 steps");
        var inv = new net.minecraft.world.entity.player.Inventory(p);
        inv.load(grave.getList("Items", Tag.TAG_COMPOUND));
        expect(inv.countItem(Items.STONE) == 36*64 && inv.countItem(Items.EMERALD) == 0
                && inv.countItem(Enchanting.LEDGER.get()) == 0
                && !grave.contains("Accessories"), "full inventory not left behind intact");
        p.getPersistentData().remove("the_ancient_souls:swapped");
        swap(p, 64);
        expect(grave.getInt("Revision") == 65 && PlayerState.souls(p) == 23
                && ItemStack.matches(p.getInventory().getItem(9), ledger())
                && ItemStack.matches(p.getInventory().getItem(10), sword(p))
                && p.getInventory().countItem(Enchanting.LEDGER.get()) == 1
                && p.getInventory().getItem(5).is(Items.EMERALD) && p.getInventory().countItem(Items.EMERALD) == 7
                && p.getInventory().countItem(Items.STONE) == 0 && ItemStack.matches(Accessories.equipped(p, 0), bag())
                && Accessories.equipped(p, 3).is(Accessories.GUARD_RING.get()), "stale request or cargo mismatch");
        System.out.println("TAS_JOURNAL_REOPEN_OK revision=65 souls=23 gems=7 cargo=13 retainedStone=2304");
    }
}
