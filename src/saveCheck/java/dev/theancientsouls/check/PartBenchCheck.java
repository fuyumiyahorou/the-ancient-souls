package dev.theancientsouls.check;

import dev.theancientsouls.materials.AssemblyMenu;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Honing;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import static dev.theancientsouls.check.SaveCheck.expect;
import static dev.theancientsouls.check.WorkshopShots.click;

/** Click the packaged assembly screen in a fresh survival world, including a valid cancelled offer. */
final class PartBenchCheck {
    private static final String LANGUAGE = Boolean.getBoolean("tas.uiEnglish") ? "en_us" : "zh_cn";
    private static final String[] PATTERNS = {"axe_head", "pickaxe_head", "sword_blade", "sword_guard", "spear_head", "dagger_blade"};
    private static final int[] SLOTS = {0, 1, 4, 5};
    private static int step, ticks;
    private static CompletableFuture<Void> pending;

    static boolean tick(Minecraft mc) {
        if (pending != null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending = null;
        }
        if (step == 99) return true;
        mc.getToasts().clear();
        if (++ticks < 8) return false;
        if (step == 0) {
            if (mc.screen != null || ticks < 24) return false;
            server(mc, PartBenchCheck::open);
            step++;
            ticks = 0;
            return false;
        }
        if (!(mc.player.containerMenu instanceof AssemblyMenu menu) || mc.screen == null) {
            expect(ticks < 100, "assembly table closed at " + step);
            return false;
        }
        ticks = 0;
        switch (step++) {
            case 1 -> {
                expect(LANGUAGE.equals(mc.getLanguageManager().getSelected()) && mc.screen.width >= 296
                        && mc.screen.height >= 224 && button(mc, "parts_tab").active, "parts tab or language");
                press(mc,"parts_tab");
            }
            case 2 -> {
                expect(!button(mc, "parts_make", 1).active, "empty parts offer");
                place(mc, 0);
            }
            case 3 -> {
                for (int i = 0; i < SLOTS.length; i++) {
                    var slot = menu.getSlot(SLOTS[i]);
                    expect(!slot.isActive() && slot.getItem().is(part(i)), "missing or takeable pattern " + i);
                }
                preview(mc, 0, 1, true);
                click(mc, 149, 65);
            }
            case 4 -> { preview(mc, 1, 1, true); click(mc, 175, 65); }
            case 5 -> { preview(mc, 2, 1, true); click(mc, 201, 65); }
            case 6 -> { preview(mc, 3, 1, false); place(mc, 1); }
            case 7 -> { preview(mc, 3, 1, true); click(mc, 123, 65); }
            case 8 -> { preview(mc, 0, 1, true); click(mc, 274, 175); }
            case 9 -> { preview(mc, 0, 2, true); click(mc, 194, 175); }
            case 10 -> { preview(mc, 0, 1, true); click(mc, 274, 175); }
            case 11 -> { preview(mc, 0, 2, true); click(mc, 274, 175); }
            case 12 -> {
                preview(mc, 0, 3, true);
                capture(mc,"partbench");
            }
            case 13 -> click(mc, 234, 202);
            case 14 -> {
                expect(menu.getSlot(2).getItem().getCount() == 4
                        && ItemStack.matches(menu.getSlot(3).getItem(), new ItemStack(Items.IRON_NUGGET, 2))
                        && mc.player.getInventory().countItem(part(0)) == 3, "batch accounting");
                click(mc, 201, 65);
            }
            case 15 -> { preview(mc, 3, 1, true); capture(mc,"partbench_guard"); step=115; }
            case 115 -> { preview(mc, 3, 1, true); click(mc, 234, 202); step=16; }
            case 16 -> {
                expect(menu.getSlot(2).getItem().getCount() == 3
                        && ItemStack.matches(menu.getSlot(3).getItem(), new ItemStack(Items.IRON_NUGGET)),
                        "guard accounting");
                preview(mc, 3, 1, true);
                press(mc,"build_tab");
            }
            case 17 -> {
                expect(button(mc, "parts_tab").active && !menu.getSlot(2).hasItem() && !menu.getSlot(3).hasItem(),
                        "cancel failed");
                server(mc, PartBenchCheck::verify);
            }
            case 18 -> press(mc,"parts_tab");
            case 19 -> place(mc,0);
            case 20 -> place(mc,1,4);
            case 21 -> click(mc,45,19);
            case 22 -> { preview(mc,4,1,true); click(mc,149,65); }
            case 23 -> { preview(mc,5,1,true); click(mc,123,65); }
            case 24 -> { preview(mc,4,1,true); capture(mc,"partbench_spear"); }
            case 25 -> click(mc,234,202);
            case 26 -> {
                expect(menu.getSlot(2).getItem().getCount()==1 && !menu.getSlot(3).hasItem()
                        && mc.player.getInventory().countItem(part(4))==1,"spear accounting");
                click(mc,45,19);
            }
            case 27 -> {
                expect(!menu.getSlot(2).isActive() && EquipmentTemplate.forHead(menu.getSlot(6).getItem())!=null
                        && !button(mc,"parts_make",1).active,"core preview");
                capture(mc,"partbench_cores");
            }
            case 28, 38 -> press(mc,"modify_tab");
            case 29, 39 -> place(mc,0,2);
            case 30 -> place(mc,1,3);
            case 31, 40 -> click(mc,170,44);
            case 32 -> {
                expect(ItemStack.matches(menu.getSlot(4).getItem(),blade("stone"))
                        && rear(menu.getSlot(6).getItem()).is(part(0)) && button(mc,"modify_confirm").active,"swap quote");
                capture(mc,"partbench_swap");
            }
            case 33, 44 -> click(mc,234,202);
            case 34 -> {
                expect(rear(menu.getSlot(2).getItem()).is(part(0)) && !button(mc,"hone_tab").active
                        && ItemStack.matches(menu.getSlot(3).getItem(),blade("stone")),"return old blade");
                click(mc,81,65);
                click(mc,75,141);
                expect(menu.getCarried().isEmpty() && ItemStack.matches(menu.getSlot(12).getItem(),blade("stone")),
                        "removed spare not returned to inventory");
            }
            case 35, 41 -> press(mc,"hone_tab");
            case 36, 42 -> ProgressionCheck.press(mc,"honing.the_ancient_souls.name_forge");
            case 37, 43 -> {
                expect(Honing.rank(rear(menu.getSlot(2).getItem()))==0 && Honing.rank(rear(menu.getSlot(6).getItem()))==1
                        && button(mc,"modify_confirm").active && mc.player.getInventory().countItem(Items.IRON_INGOT)==1,
                        "reinforcement quote");
                if (step==38) click(mc,45,19);
                else capture(mc,"partbench_upgrade");
            }
            case 45 -> {
                expect(!button(mc,"modify_confirm").active && Honing.rank(rear(menu.getSlot(2).getItem()))==1
                        && mc.player.getInventory().countItem(Items.IRON_INGOT)==0,"reinforcement payment");
                press(mc,"build_tab");
            }
            case 46 -> {
                server(mc,PartBenchCheck::finish);
                step = 99;
            }
            default -> throw new IllegalStateException("unexpected parts step " + step);
        }
        return false;
    }

    private static void capture(Minecraft mc,String name) {
        var saved = new CompletableFuture<Void>();
        pending = saved;
        Screenshot.grab(mc.gameDirectory, name + "_" + LANGUAGE + ".png", mc.getMainRenderTarget(), message -> {
            if (message.getContents() instanceof TranslatableContents t && t.getKey().equals("screenshot.success"))
                saved.complete(null);
            else saved.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    private static void server(Minecraft mc, Consumer<ServerPlayer> action) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        pending = server.submit(() -> action.accept(server.getPlayerList().getPlayer(id)));
    }

    private static void press(Minecraft mc,String key) {
        var b=button(mc,key);
        expect(b.active,"inactive "+key+" step="+step);
        ProgressionCheck.click(mc,b.getX()+b.getWidth()/2,b.getY()+b.getHeight()/2);
    }

    private static Button button(Minecraft mc, String key, Object... args) {
        var label = Component.translatable("assembly.the_ancient_souls." + key, args).getString();
        expect(!label.startsWith("assembly."), "missing translation " + key);
        return mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.visible && label.equals(b.getMessage().getString())).findFirst()
                .orElseThrow(() -> new IllegalStateException("missing " + label + " step=" + step));
    }

    private static Item part(int index) {
        return BuiltInRegistries.ITEM.getOptional(net.minecraft.resources.ResourceLocation
                .fromNamespaceAndPath("the_ancient_souls", "iron_" + PATTERNS[index])).orElseThrow();
    }

    private static void preview(Minecraft mc, int index, int quantity, boolean ready) {
        var preview = mc.player.containerMenu.getSlot(6);
        expect(!preview.isActive() && preview.getItem().is(part(index))
                && button(mc, "parts_make", quantity).active == ready, "preview " + PATTERNS[index] + " step=" + step);
    }

    private static void place(Minecraft mc, int index) {
        place(mc,index,index);
    }

    private static void place(Minecraft mc, int index,int sourceColumn) {
        var menu = mc.player.containerMenu;
        var supply = menu.getSlot(9 + sourceColumn).getItem().copy();
        click(mc, 21 + 18 * sourceColumn, 141);
        expect(!supply.isEmpty() && ItemStack.matches(supply, menu.getCarried()), "pick up " + index);
        click(mc, 33 + 48 * index, 65);
        expect(menu.getCarried().isEmpty() && ItemStack.matches(supply, menu.getSlot(2 + index).getItem()),
                "supply " + index);
    }

    private static void open(ServerPlayer player) {
        var world = player.serverLevel();
        var inv = player.getInventory();
        expect(inv.isEmpty() && !player.isCreative() && SaveCheck.WORLD_LABEL.equals(world.getServer().getWorldData()
                .getLevelName()), "unexpected fixture");
        var base = player.blockPosition().atY(220);
        for (var pos : BlockPos.betweenClosed(base.offset(-2, -1, -3), base.offset(2, 2, 2)))
            world.setBlock(pos, pos.getY() < 220 ? Blocks.STONE_BRICKS.defaultBlockState() : Blocks.AIR.defaultBlockState(), 2);
        player.teleportTo(world, base.getX() + .5, 220, base.getZ() + .5, 180, 24);
        var table = base.north(2);
        world.setBlockAndUpdate(table, Materials.ASSEMBLY_TABLE.get().defaultBlockState());
        inv.setItem(9, new ItemStack(Items.IRON_INGOT, 13));
        inv.setItem(10, new ItemStack(Items.IRON_NUGGET, 2));
        inv.setItem(13, new ItemStack(Materials.PLANT_FIBER.get(), 2));
        player.inventoryMenu.broadcastFullState();
        player.gameMode.useItemOn(player, world, player.getMainHandItem(), InteractionHand.MAIN_HAND,
                ReviewShots.click(player, table).getHitVec());
    }

    private static void verify(ServerPlayer player) {
        var inv = player.getInventory();
        expect(player.containerMenu instanceof AssemblyMenu menu && menu.stationInputs().isEmpty()
                && menu.getCarried().isEmpty() && inv.countItem(Items.IRON_INGOT) == 3
                && inv.countItem(Materials.PLANT_FIBER.get()) == 2 && inv.countItem(part(0)) == 3
                && inv.countItem(Items.IRON_NUGGET) == 1 && inv.countItem(part(3)) == 1
                && inv.items.stream().mapToInt(ItemStack::getCount).sum() == 10,
                "cancel did not return exact stock");
        System.out.println("TAS_PARTBENCH language=" + LANGUAGE
                + " patterns=4 axes=3 guards=1 iron=13->3 nuggets=2->1 fiber=2->2 missingFastenerBlocked=true cancelled=true");
        expect(inv.getItem(0).is(part(0)) && inv.getItem(9).is(Items.IRON_INGOT)
                && inv.getItem(10).is(Items.IRON_NUGGET) && inv.getItem(13).is(Materials.PLANT_FIBER.get()),"returned stock slots");
        inv.setItem(11,EquipmentTemplate.DOUBLE_AXE.assemble(List.of(blade("copper"),blade("stone"),
                new ItemStack(Items.STICK),new ItemStack(Items.STRING))));
        inv.setItem(12,inv.removeItem(0,1));
        player.containerMenu.broadcastChanges();
    }

    private static ItemStack blade(String material) {
        return Equipment.parts(Equipment.create("axe",material)).getFirst();
    }

    private static ItemStack rear(ItemStack tool) {
        var stored=Equipment.parts(tool);
        expect(stored.size()==4 && ItemStack.matches(stored.getFirst(),blade("copper")),"front blade changed");
        return stored.get(3);
    }

    private static void finish(ServerPlayer player) {
        var inv=player.getInventory();
        expect(player.containerMenu instanceof AssemblyMenu menu && menu.stationInputs().isEmpty()
                && menu.getCarried().isEmpty() && inv.countItem(Items.IRON_INGOT)==0
                && inv.countItem(Items.IRON_NUGGET)==1 && inv.countItem(Materials.PLANT_FIBER.get())==0
                && inv.countItem(part(0))==2
                && inv.countItem(part(3))==1 && inv.countItem(part(4))==1 && ItemStack.matches(inv.getItem(12),blade("stone"))
                && Honing.rank(rear(inv.getItem(11)))==1,"refit accounting");
        player.closeContainer();
        System.out.println("TAS_REFIT language="+LANGUAGE+" spear=1 iron=3->0 fiber=2->0 rear=stone->iron rank=1 cancelled=true");
    }
}
