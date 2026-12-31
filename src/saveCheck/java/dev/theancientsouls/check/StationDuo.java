package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.enchant.RuneMenu;
import dev.theancientsouls.enchant.RuneScreen;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.materials.AssemblyMenu;
import dev.theancientsouls.materials.AssemblyScreen;
import dev.theancientsouls.materials.Materials;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Only the initial platform and supplies are fixtures. Each JVM drives its own real menu. */
final class StationDuo {
    private static final BlockPos BENCH = new BlockPos(248, 195, 248), TABLE = BENCH.east(2);
    private static final long RTT = 2L * Integer.getInteger("tas.duoDelayMs", 0);

    private enum Step {
        ASSEMBLY, LEAVE, REJOIN, REOPEN, MAKE, REFUND, RUNES, PAY, LOGOUT, AUDIT;

        boolean host() { return this != LEAVE && this != REJOIN && this != REOPEN && this != AUDIT; }

        String cue(boolean guest) {
            // DuoCheck drops TCP after these two acknowledgements, without closing the screen.
            if (guest && this == LEAVE) return "guest-leave";
            if (guest && this == LOGOUT) return "guest-slot";
            if (this == REJOIN) return "guest-rejoin";
            if (this == AUDIT) return "guest-pack-login";
            return (guest ? "guest-station-" : "host-station-") + name().toLowerCase(Locale.ROOT);
        }
    }

    static final String[] HOST = Arrays.stream(Step.values()).filter(Step::host)
            .map(s -> s.cue(false)).toArray(String[]::new);
    static final String[] GUEST = Arrays.stream(Step.values()).map(s -> s.cue(true)).toArray(String[]::new);

    private static BlockPos stand(boolean guest) { return (guest ? TABLE : BENCH).south(2); }

    /** Independent expectations on server and clients. Never exchange stacks or quotes via files. */
    private static final class Kit {
        final boolean guest;
        final int levels, souls, fee;
        final List<ItemStack> parts, reagents, loose;
        final ItemStack sword;
        ItemStack book;
        int assemblyQuote, runeQuote;

        Kit(boolean guest) {
            this.guest = guest;
            levels = guest ? 18 : 13;
            souls = guest ? 23 : 41;
            fee = guest ? 2 : 1;
            String metal = guest ? "steel" : "iron";
            var blade = Equipment.parts(Equipment.create("sword", metal)).getFirst();
            parts = List.of(blade, new ItemStack(guest ? Items.BONE : Items.STICK, 3),
                    Equipment.guard(metal), new ItemStack(guest ? Items.LEATHER : Items.STRING, 4));
            sword = EquipmentTemplate.SWORD.assemble(parts);
            expect(!sword.isEmpty(), "station sword fixture");
            var paper = new ItemStack(Items.BOOK);
            var ledger = Enchanting.LEDGER.toStack();
            paper.set(DataComponents.CUSTOM_NAME, Component.literal(guest ? "Indigo" : "Ochre"));
            ledger.set(DataComponents.CUSTOM_NAME, Component.literal(guest ? "TASVisitor" : "TASHost"));
            reagents = List.of(paper, ledger, new ItemStack(Items.LAPIS_LAZULI, guest ? 17 : 11));
            loose = List.of(sword, parts.get(1).copyWithCount(2), parts.get(3).copyWithCount(3));
        }

        List<ItemStack> initial() {
            var items = new ArrayList<>(parts);
            items.addAll(reagents);
            return items;
        }

        List<ItemStack> returned(boolean paid) {
            var items = new ArrayList<>(loose);
            items.addAll(paid ? purchases() : reagents);
            return items;
        }

        List<ItemStack> purchases() {
            var lapis = reagents.get(2);
            return List.of(book, reagents.get(1), lapis.copyWithCount(lapis.getCount() - fee));
        }

        // Check the complete multiset, including counts and components, regardless of return order.
        boolean inventory(Player p, List<ItemStack> expected, boolean paid) {
            if (p.experienceLevel != levels - (paid ? fee : 0) || PlayerState.souls(p) != souls
                    || !p.containerMenu.getCarried().isEmpty() || !p.inventoryMenu.getCraftSlots().isEmpty()) return false;
            var missing = new ArrayList<>(expected);
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                var stack = p.getInventory().getItem(i);
                if (stack.isEmpty()) continue;
                int index = 0;
                while (index < missing.size() && !ItemStack.matches(stack, missing.get(index))) index++;
                if (index == missing.size()) return false;
                missing.remove(index);
            }
            return missing.isEmpty();
        }

        void assembly(Player p, boolean made) {
            var menu = (AssemblyMenu)p.containerMenu;
            var inputs = made ? List.of(ItemStack.EMPTY, loose.get(1), ItemStack.EMPTY, loose.get(2)) : parts;
            for (int i = 0; i < inputs.size(); i++)
                expect(ItemStack.matches(menu.getSlot(2+i).getItem(), inputs.get(i)), "assembly input " + i);
            var expected = new ArrayList<>(reagents);
            if (made) expected.add(sword);
            expect(inventory(p, expected, false) && ItemStack.matches(menu.getSlot(6).getItem(), made ? ItemStack.EMPTY : sword)
                    && menu.getSlot(8).getItem().is(made ? Items.GRAY_DYE : Items.LIME_DYE),
                    "assembly changed the wrong stacks " + p.getScoreboardName() + " made=" + made);
        }

        void runes(Player p, boolean paid) {
            var menu = (RuneMenu)p.containerMenu;
            var inputs = paid ? purchases() : reagents;
            for (int i = 0; i < inputs.size(); i++)
                expect(ItemStack.matches(menu.getSlot(RuneMenu.TARGET+i).getItem(), inputs.get(i)), "rune input " + i);
            expect(inventory(p, loose, paid), "rune inventory or payment " + p.getScoreboardName() + " paid=" + paid);
            if (paid) {
                expect(!menu.getSlot(47).hasItem() && menu.request(51) < 0, "paid preview still actionable");
                return;
            }
            var choice = menu.getSlot(5 + fee).getItem();
            var rune = choice.get(DataComponents.STORED_ENCHANTMENTS);
            expect(choice.is(Items.ENCHANTED_BOOK) && rune != null && rune.size() == 1, "missing selected rune");
            var result = reagents.getFirst().transmuteCopy(Items.ENCHANTED_BOOK, 1);
            result.set(DataComponents.STORED_ENCHANTMENTS, rune);
            expect(ItemStack.matches(result, menu.getSlot(47).getItem()) && menu.getSlot(51).getItem().is(Items.LIME_DYE),
                    "preview does not belong to " + p.getScoreboardName());
            book = result;
            runeQuote = menu.request(51);
            expect(runeQuote >= 0, "missing rune quote");
        }
    }

    // Server thread. No station writes after issuing the two initial sets of supplies.
    private static Step step;
    private static int start = -1;
    private static Kit local, visitor;
    private static UUID visitorId;
    private static ServerPlayer previous;

    private static void platform(ServerLevel level) {
        level.getChunkAt(BENCH);
        for (var pos : BlockPos.betweenClosed(BENCH.offset(-4,-1,-4), TABLE.offset(4,4,4))) {
            var block = pos.getY() < BENCH.getY() ? Blocks.STONE_BRICKS
                    : pos.getY() == BENCH.getY()+4 ? Blocks.GLASS : Blocks.AIR;
            level.setBlock(pos, block.defaultBlockState(), 2);
        }
        level.setBlockAndUpdate(BENCH, Materials.ASSEMBLY_TABLE.get().defaultBlockState());
        level.setBlockAndUpdate(TABLE, Blocks.ENCHANTING_TABLE.defaultBlockState());
    }

    private static void prepare(ServerPlayer p, Kit kit) {
        expect(p.getInventory().isEmpty() && p.experienceLevel == 0, "need fresh station players");
        p.setGameMode(GameType.SURVIVAL);
        int index = 9;
        for (var stack : kit.initial()) p.getInventory().setItem(index++, stack.copy());
        p.giveExperienceLevels(kit.levels);
        PlayerState.setSouls(p, kit.souls);
        p.inventoryMenu.broadcastFullState();
        var pos = stand(kit.guest);
        p.teleportTo(p.serverLevel(), pos.getX()+.5, pos.getY(), pos.getZ()+.5, kit.guest ? 155 : -155, 23);
        p.resetFallDistance();
    }

    private static void release(Path folder, Step next, int now) throws IOException {
        step = next;
        start = now;
        if (next.host()) Files.createFile(folder.resolve(next.cue(false)));
        Files.createFile(folder.resolve(next.cue(true)));
        System.out.println("TAS_STATIONS step=" + step + " tick=" + now);
    }

    static boolean tick(ServerPlayer host, ServerPlayer guest, Path folder) throws Exception {
        var level = host.serverLevel();
        int now = level.getServer().getTickCount();
        if (start < 0) start = now;
        expect(now - start < 1800, "station server timeout " + step + " host=" + host.position()
                + " guest=" + (guest == null ? "absent" : guest.position()));
        if (step == null) {
            if (guest == null || !guest.isAlive() || guest.isChangingDimension()) return false;
            visitorId = guest.getUUID();
            expect(level == guest.serverLevel() && !visitorId.equals(host.getUUID()), "station identities");
            platform(level);
            prepare(host, local = new Kit(false));
            prepare(guest, visitor = new Kit(true));
            release(folder, Step.ASSEMBLY, now);
            return false;
        }
        expect(level.getEntitiesOfClass(ItemEntity.class, new AABB(BENCH).inflate(6)).isEmpty(), "station item dropped");
        if (guest != null) expect(guest.getUUID().equals(visitorId) && guest.serverLevel() == level, "visitor changed");
        if (step.host() && !Files.exists(folder.resolve(step.cue(false) + ".ok"))
                || !Files.exists(folder.resolve(step.cue(true) + ".ok"))) return false;
        if (step == Step.LEAVE || step == Step.LOGOUT) {
            if (guest != null) return false;
        } else if (guest == null || !guest.isAlive()) return false;
        expect(host.blockPosition().equals(stand(false)) && (guest == null || guest.blockPosition().equals(stand(true))),
                "station position changed");
        switch (step) {
            case ASSEMBLY, REOPEN -> {
                local.assembly(host, false);
                visitor.assembly(guest, false);
                var a = (AssemblyMenu) host.containerMenu;
                var b = (AssemblyMenu) guest.containerMenu;
                expect(a.stationInputs() != b.stationInputs() && a.confirmationRequest() != b.confirmationRequest(),
                        "shared assembly container or quote");
                if (step == Step.ASSEMBLY) {
                    previous = guest;
                    local.assemblyQuote = a.confirmationRequest();
                    visitor.assemblyQuote = b.confirmationRequest();
                    release(folder, Step.LEAVE, now);
                } else {
                    expect(local.assemblyQuote == a.confirmationRequest() && visitor.assemblyQuote != b.confirmationRequest(),
                            "guest rejoin changed host order or reused visitor order");
                    release(folder, Step.MAKE, now);
                }
            }
            case LEAVE -> {
                local.assembly(host, false);
                release(folder, Step.REJOIN, now);
            }
            case REJOIN -> {
                local.assembly(host, false);
                expect(previous != guest && guest.containerMenu == guest.inventoryMenu
                        && visitor.inventory(guest, visitor.initial(), false), "unpaid inputs not restored on new connection");
                release(folder, Step.REOPEN, now);
            }
            case MAKE -> {
                local.assembly(host, true);
                visitor.assembly(guest, true);
                release(folder, Step.REFUND, now);
            }
            case REFUND -> {
                if (host.containerMenu != host.inventoryMenu || guest.containerMenu != guest.inventoryMenu) return false;
                expect(local.inventory(host, local.returned(false), false) && visitor.inventory(guest, visitor.returned(false), false),
                        "unconsumed assembly inputs not returned");
                release(folder, Step.RUNES, now);
            }
            case RUNES -> {
                local.runes(host, false);
                visitor.runes(guest, false);
                expect(((RuneMenu)host.containerMenu).stationInputs() != ((RuneMenu)guest.containerMenu).stationInputs()
                        && local.runeQuote != visitor.runeQuote && !ItemStack.matches(local.book, visitor.book),
                        "shared rune inputs, preview or quote");
                release(folder, Step.PAY, now);
            }
            case PAY -> {
                local.runes(host, true);
                visitor.runes(guest, true);
                previous = guest;
                release(folder, Step.LOGOUT, now);
            }
            case LOGOUT -> {
                if (host.containerMenu != host.inventoryMenu) return false;
                expect(local.inventory(host, local.returned(true), true), "host lost paid book");
                release(folder, Step.AUDIT, now);
            }
            case AUDIT -> {
                expect(previous != guest && guest.containerMenu == guest.inventoryMenu
                        && visitor.inventory(guest, visitor.returned(true), true)
                        && local.inventory(host, local.returned(true), true), "balance changed after second login");
                System.out.println("TAS_STATIONS_OK swords=2 books=2 rejoined=2 xp=12/16 lapis=10/15 souls=41/23 drops=0");
                return true;
            }
        }
        return false;
    }

    // Client thread only. A filesystem cue can arrive before the player's delayed
    // position, inventory and XP packets. Never click a block during that window.
    private static Kit client;
    private static Step current;
    private static int action, age;
    private static long deadline, stable;
    private static Tag paidBook;

    private static boolean ready(Minecraft mc, List<ItemStack> items, boolean paid) {
        var p = mc.player;
        var feet = stand(client.guest);
        if (mc.screen != null || p.containerMenu != p.inventoryMenu || !p.onGround()
                || !p.blockPosition().equals(feet) || !mc.level.getBlockState(feet.below()).is(Blocks.STONE_BRICKS)
                || !mc.level.getBlockState(BENCH).is(Materials.ASSEMBLY_TABLE.get())
                || !mc.level.getBlockState(TABLE).is(Blocks.ENCHANTING_TABLE) || !client.inventory(p, items, paid)) {
            stable = 0;
            return false;
        }
        if (stable == 0) stable = Util.getMillis();
        return Util.getMillis() - stable >= 600 + RTT;
    }

    private static void click(Minecraft mc, int slot) {
        mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId, slot, 0, ClickType.PICKUP, mc.player);
    }

    private static void put(Minecraft mc, ItemStack wanted, int target) {
        var menu = mc.player.containerMenu;
        expect(menu.getCarried().isEmpty() && !menu.getSlot(target).hasItem(), "occupied destination " + target);
        var source = menu.slots.stream().filter(s -> s.container == mc.player.getInventory()
                && ItemStack.matches(s.getItem(), wanted)).findFirst().orElseThrow();
        click(mc, source.index);
        expect(ItemStack.matches(menu.getCarried(), wanted), "failed to pick up " + wanted);
        click(mc, target);
        expect(menu.getCarried().isEmpty() && ItemStack.matches(menu.getSlot(target).getItem(), wanted),
                "failed to insert " + wanted + " into " + target);
    }

    private static boolean fill(Minecraft mc, boolean rune) {
        var p = mc.player;
        if (action == 0) {
            if (!ready(mc, rune ? client.returned(false) : client.initial(), false)) return false;
            var at = rune ? TABLE : BENCH;
            var hit = new BlockHitResult(at.getCenter().relative(Direction.SOUTH, .5), Direction.SOUTH, at, false);
            mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit);
            action++;
            return false;
        }
        if (rune ? !(mc.screen instanceof RuneScreen) : !(mc.screen instanceof AssemblyScreen)) return false;
        var menu = p.containerMenu;
        var items = rune ? client.reagents : client.parts;
        if (action <= items.size()) {
            int index = action - 1;
            if (index == 0 && !client.inventory(p, rune ? client.returned(false) : client.initial(), false)) return false;
            put(mc, items.get(index), (rune ? RuneMenu.TARGET : 2) + index);
            action++;
            deadline = Util.getMillis() + 250 + RTT;
            return false;
        }
        if (rune) {
            if (action == items.size()+1) {
                if (!menu.getSlot(5 + client.fee).getItem().is(Items.BOOK) || ((RuneMenu)menu).request(51) < 0)
                    return false;
                click(mc, 5 + client.fee);
                action++;
                deadline = Util.getMillis() + 300 + RTT;
                return false;
            }
            if (!menu.getSlot(47).hasItem()) return false;
            client.runes(p, false);
        } else {
            var bench = (AssemblyMenu)menu;
            if (!bench.getSlot(8).getItem().is(Items.LIME_DYE) || bench.confirmationRequest() == 8) return false;
            client.assembly(p, false);
            if (current == Step.REOPEN && action == items.size()+1) {
                // Deliberately replay the old connection's unspent quote against
                // identical parts. The new preview must remain unconsumed.
                expect(client.assemblyQuote != bench.confirmationRequest(), "reused assembly quote");
                mc.gameMode.handleInventoryButtonClick(menu.containerId, client.assemblyQuote);
                action++;
                deadline = Util.getMillis() + 500 + RTT;
                return false;
            }
            client.assemblyQuote = bench.confirmationRequest();
        }
        return current == Step.REOPEN || DuoCheck.picture(mc, "station_" + (client.guest ? "guest_" : "host_")
                + (rune ? "runes" : "assembly"));
    }

    private static boolean confirm(Minecraft mc, boolean rune) {
        var p = mc.player;
        var menu = p.containerMenu;
        expect(rune ? mc.screen instanceof RuneScreen : mc.screen instanceof AssemblyScreen, "confirmation lost screen");
        if (action == 0) {
            int quote = rune ? client.runeQuote : client.assemblyQuote;
            expect(quote == (rune ? ((RuneMenu)menu).request(51) : ((AssemblyMenu)menu).confirmationRequest()),
                    "preview changed before " + current);
            // Submit exactly once. A delayed or rejected payment must time out rather than generating another quote.
            mc.gameMode.handleInventoryButtonClick(menu.containerId, quote);
            action++;
            return false;
        }
        if (rune) {
            if (!menu.getSlot(RuneMenu.TARGET).getItem().is(Items.ENCHANTED_BOOK)
                    || p.experienceLevel != client.levels - client.fee || menu.getSlot(47).hasItem()
                    || ((RuneMenu)menu).request(51) >= 0) return false;
            client.runes(p, true);
        } else {
            if (menu.getSlot(6).hasItem() || menu.getSlot(2).hasItem()
                    || !menu.getSlot(8).getItem().is(Items.GRAY_DYE)) return false;
            client.assembly(p, true);
        }
        return true;
    }

    static boolean input(Minecraft mc, String name, Path folder) {
        boolean guest = name.startsWith("guest-");
        if (current == null || !name.equals(current.cue(guest))) {
            current = Arrays.stream(Step.values()).filter(s -> name.equals(s.cue(guest))).findFirst().orElseThrow();
            action = age = 0;
            deadline = stable = 0;
            mc.getToasts().clear();
            mc.gui.getChat().clearMessages(false);
            if (client == null) client = new Kit(guest);
            // Enchantment holders belong to a connection's registry. Rebind
            // the exact prior expectation without reading the new inventory.
            if (current == Step.AUDIT) client.book = ItemStack.parse(mc.player.registryAccess(), paidBook).orElseThrow();
        }
        if (++age % 250 == 0) System.out.println("TAS_STATIONS waiting=" + name + " action=" + action
                + " pos=" + mc.player.position() + " xp=" + mc.player.experienceLevel + " screen=" + mc.screen
                + " inventory=" + mc.player.getInventory().items);
        expect(age < 1300, "station client timeout " + name + " action=" + action + " pos=" + mc.player.position());
        if (Util.getMillis() < deadline) return false;
        var p = mc.player;
        switch (current) {
            case ASSEMBLY, REOPEN, RUNES -> { return fill(mc, current == Step.RUNES); }
            case MAKE, PAY -> { return confirm(mc, current == Step.PAY); }
            case REJOIN -> { return ready(mc, client.initial(), false); }
            case AUDIT -> { return ready(mc, client.returned(true), true); }
            case LEAVE -> {
                expect(mc.screen instanceof AssemblyScreen, "premature assembly close");
                client.assembly(p, false);
                return true;
            }
            case REFUND -> {
                if (action == 0) {
                    client.assembly(p, true);
                    p.closeContainer();
                    action++;
                }
                return ready(mc, client.returned(false), false);
            }
            case LOGOUT -> {
                if (action == 0) {
                    // Both ends have already verified the paid state. Send the exact expired
                    // request once, never a new charge, and wait for a delayed round trip.
                    client.runes(p, true);
                    mc.gameMode.handleInventoryButtonClick(p.containerMenu.containerId, client.runeQuote);
                    action++;
                    deadline = Util.getMillis() + 500 + RTT;
                    return false;
                }
                if (action == 1) {
                    expect(mc.screen instanceof RuneScreen, "premature rune close");
                    client.runes(p, true);
                    if (guest) {
                        paidBook = client.book.save(p.registryAccess());
                        return true;
                    }
                    p.closeContainer();
                    action++;
                }
                return ready(mc, client.returned(true), true);
            }
        }
        throw new IllegalStateException("unknown station task " + name);
    }
}
