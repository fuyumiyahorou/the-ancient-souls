package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.enchant.EnchantmentGrid;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.realms.RealmRunes;
import dev.theancientsouls.trauma.Trauma;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Compiled only against APIs present in the archived 0.39 release. Keep new code in ProgressionCheck. */
final class ProgressionSeed {
    static final String KEY = "tas_save_check:progression";
    static final int SOULS = 4321;
    private static CompletableFuture<Boolean> work;
    private static int phase;

    static boolean tick(Minecraft mc) {
        if (work != null) {
            if (!work.isDone()) return false;
            if (work.join()) return true;
            work = null;
        }
        if (mc.screen != null || mc.player.tickCount < 20 || !mc.player.isAlive()) return false;
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        work = server.submit(() -> step(server.getPlayerList().getPlayer(id)));
        return false;
    }

    private static boolean step(ServerPlayer p) {
        if (p == null || !p.isAlive() || p.tickCount < 15) return false;
        var world = p.serverLevel();
        expect(SaveCheck.WORLD_LABEL.equals(world.getServer().getWorldData().getLevelName()), "foreign fixture");
        var inv = p.getInventory();
        if (phase == 0) {
            expect(inv.isEmpty() && !p.getPersistentData().contains(KEY), "not a new seed");
            PlayerState.setSkill(p, "defense", 12);
            PlayerState.setSkill(p, "enchanting", 9);
            PlayerState.setSouls(p, 137);
            inv.setItem(0, new ItemStack(Items.AMETHYST_SHARD, 7));
            phase++;
            p.kill(); // A real death, marker and respawn clone. No direct grave NBT writes.
            return false;
        }
        if (phase == 1) {
            expect(inv.isEmpty() && PlayerState.souls(p) == 0, "death did not transfer items");
            // Keep the workspace outside interaction range if the death marker is
            // placed on top of the first available platform after the upgrade.
            var at = p.blockPosition().atY(210).east(32);
            for (var pos : BlockPos.betweenClosed(at.offset(-5, -1, -5), at.offset(5, 4, 5)))
                world.setBlock(pos, (pos.getY() < at.getY() ? Blocks.STONE_BRICKS : Blocks.AIR).defaultBlockState(), 2);
            p.teleportTo(world, at.getX() + .5, at.getY(), at.getZ() + .5, 180, 10);
            var record = new CompoundTag();
            record.putString("origin", System.getProperty("tas.expectedRelease"));
            record.putLong("base", at.asLong());
            record.putInt("grave", grave(p).getInt("Id"));
            p.getPersistentData().put(KEY, record);
            PlayerState.setSouls(p, SOULS);
            for (int kind = 1; kind <= 3; kind++) {
                var book = RealmRunes.book(world, kind);
                inv.setItem(12 + kind, book);
                RealmRunes.observe(p, book);
                inv.removeItemNoUpdate(12 + kind); // Do not let login re-learn the bits from inventory.
            }
            p.setItemSlot(EquipmentSlot.HEAD, armor("helmet", false));
            p.setItemSlot(EquipmentSlot.FEET, armor("boots", true));
            inv.setItem(9, armor("chestplate", true));
            inv.setItem(10, armor("leggings", false));
            var sword = Equipment.create("sword", "iron");
            var parts = Equipment.parts(sword);
            var blade = parts.getFirst();
            var sharp = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
            blade.enchant(sharp, 3);
            expect(EnchantmentGrid.save(blade, Map.of(sharp, 39)), "cannot embed 0.39 sharpness");
            inv.setItem(11, Equipment.withParts(sword, parts));
            for (int slot : new int[]{9, 10, 11, 36, 39})
                record.put("slot" + slot, inv.getItem(slot).save(p.registryAccess()));
            PlayerState.vitals(p).putFloat("hp_right_arm", 0);
            PlayerState.vitals(p).putFloat("hp_right_leg", 1);
            p.inventoryMenu.broadcastFullState();
            phase++;
            return false;
        }
        verify(p, false);
        return true;
    }

    private static ItemStack armor(String slot, boolean heavy) {
        var gear = Equipment.assemble(Fittings.core("iron_" + slot),
                heavy ? Materials.HARD_HORN.toStack() : new ItemStack(Items.STICK), new ItemStack(Items.STRING));
        expect(Equipment.parts(gear).size() == 3, "failed to assemble " + slot);
        return gear;
    }

    private static CompoundTag grave(ServerPlayer p) {
        var records = p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                .getList("the_ancient_souls:remains", Tag.TAG_COMPOUND);
        expect(records.size() == 1, "expected one grave");
        var grave = records.getCompound(0);
        var items = grave.getList("Items", Tag.TAG_COMPOUND);
        expect(grave.getUUID("Owner").equals(p.getUUID()) && grave.getInt("Souls") == 137 && items.size() == 1
                && ItemStack.matches(new ItemStack(Items.AMETHYST_SHARD, 7),
                ItemStack.parseOptional(p.registryAccess(), items.getCompound(0))), "grave content changed");
        return grave;
    }

    static void verify(ServerPlayer p, boolean upgraded) {
        var record = p.getPersistentData().getCompound(KEY);
        expect(record.contains("base") && grave(p).getInt("Id") == record.getInt("grave"), "missing grave or fixture");
        expect(PlayerState.skill(p, "defense") == 12 && PlayerState.skill(p, "enchanting") == 9
                && RealmRunes.learned(p) == 7 && PlayerState.souls(p) == (upgraded ? record.getInt("balance") : SOULS),
                "skill, book or soul mismatch");
        expect(Trauma.hp(p, 3) == 0 && Trauma.hp(p, 5) == (upgraded ? 2 : 1), "wounds changed");
        for (int slot : new int[]{9, 10, 11, 36, 39}) {
            int now = upgraded && slot == 9 ? 38 : upgraded && slot == 10 ? 37 : slot;
            var expected = ItemStack.parseOptional(p.registryAccess(), record.getCompound("slot" + slot));
            expect(!expected.isEmpty() && ItemStack.matches(p.getInventory().getItem(now), expected),
                    "0.39 components changed at " + now);
        }
        var blade = Equipment.parts(p.getInventory().getItem(11)).getFirst();
        var sharp = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
        expect(blade.getEnchantments().getLevel(sharp) == 3
                && EnchantmentGrid.layout(blade, blade.getEnchantments()).equals(Map.of(sharp, 39)), "lost embedded grid");
        System.out.println("TAS_PROGRESSION_SEED origin=" + record.getString("origin") + " upgraded=" + upgraded
                + " armor=4 sharpness=3 mask=39 realmBits=7 graveSouls=137 shards=7 balance=" + PlayerState.souls(p)
                + " rightArm=" + Trauma.hp(p, 3) + " rightLeg=" + Trauma.hp(p, 5));
    }
}
