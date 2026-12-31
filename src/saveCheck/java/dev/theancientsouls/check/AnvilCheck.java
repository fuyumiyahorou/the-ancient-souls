package dev.theancientsouls.check;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.RepairSelection;
import dev.theancientsouls.enchant.EnchantmentGrid;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Exercise the shipped inventory packets, anvil widget and saved part data. */
final class AnvilCheck {
    private static final boolean EN = Boolean.getBoolean("tas.uiEnglish");
    private static final String NAME = EN ? "Winter Thorn" : "冬棘";
    private static final String MARKER = "tas_anvil_fixture";
    private static int phase, wait;
    private static volatile boolean acknowledged;
    private static CompletableFuture<Void> pending;

    private static void run(Minecraft mc, Consumer<ServerPlayer> operation) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        pending = server.submit(() -> operation.accept(server.getPlayerList().getPlayer(id)));
    }

    private static ItemStack gear(boolean axe, ServerPlayer player) {
        String kind = axe ? "axe" : "sword";
        var blade = Equipment.parts(Equipment.create(kind, "iron")).getFirst();
        var second = axe ? blade.copy() : Equipment.guard("iron");
        blade.setDamageValue(axe ? 180 : 90);
        second.setDamageValue(axe ? 60 : second.getMaxDamage());
        if (!axe) {
            var rune = player.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.UNBREAKING);
            second.enchant(rune, 2);
            expect(EnchantmentGrid.save(second, Map.of(rune, 7)), "guard layout");
        }
        var grip = new ItemStack(Items.BONE);
        var binding = new ItemStack(Items.LEATHER);
        var product = axe ? EquipmentTemplate.DOUBLE_AXE.assemble(List.of(blade, second, grip, binding))
                : EquipmentTemplate.SWORD.assemble(List.of(blade, grip, second, binding));
        expect(!product.isEmpty() && !product.isEnchanted(), "fixture or dormant rune");
        return product;
    }

    private static void open(ServerPlayer p) {
        var level = p.serverLevel();
        var base = p.blockPosition().atY(184);
        for (var at : BlockPos.betweenClosed(base.offset(-4,-1,-4),base.offset(4,3,4)))
            level.setBlock(at, (at.getY() < 184 ? Blocks.STONE_BRICKS : Blocks.AIR).defaultBlockState(), 2);
        p.teleportTo(level, base.getX()+.5,184,base.getZ()+.5,180,24);
        var anvil = base.north(2);
        level.setBlockAndUpdate(anvil, Blocks.ANVIL.defaultBlockState());
        var inv = p.getInventory();
        expect(inv.isEmpty() && p.experienceLevel == 0, "unexpected starter gear");
        inv.setItem(9, gear(false,p));
        inv.setItem(10, new ItemStack(Items.CLAY_BALL,3));
        inv.setItem(11, new ItemStack(Items.IRON_INGOT,5));
        inv.setItem(12, gear(true,p));
        p.getPersistentData().putLong(MARKER,anvil.asLong());
        p.inventoryMenu.broadcastFullState();
        p.gameMode.useItemOn(p,level,p.getMainHandItem(),InteractionHand.MAIN_HAND,ReviewShots.click(p,anvil).getHitVec());
        expect(p.containerMenu instanceof AnvilMenu,"did not open anvil");
    }

    private static void verify(ServerPlayer p, boolean reopened) {
        var inv = p.getInventory();
        expect(p.getPersistentData().contains(MARKER) && p.experienceLevel==0 && inv.countItem(Items.IRON_INGOT)==1
            && inv.countItem(Items.CLAY_BALL)==3 && !(p.containerMenu instanceof AnvilMenu), "unbalanced final inventory");
        int weapons = 0;
        for (var stack : inv.items) {
            if (!Equipment.isEquipment(stack)) continue;
            var parts = Equipment.parts(stack);
            var type = EquipmentTemplate.forParts(parts);
            boolean axe = type == EquipmentTemplate.DOUBLE_AXE;
            expect(axe || type == EquipmentTemplate.SWORD, "unexpected template");
            var original = gear(axe,p);
            expect(inv.countItem(original.getItem())==1 && parts.size()==4, "duplicated weapon");
            var expected = Equipment.parts(original);
            if (!axe) expected.getFirst().setDamageValue(0);
            expected.get(3).setDamageValue(0);
            for (int i=0;i<4;i++) {
                if (i==3 || !axe && i==0) expected.get(i).remove(DataComponents.REPAIR_COST);
                expect(ItemStack.matches(expected.get(i),parts.get(i)), "wrong part "+type+" slot "+i);
            }
            if (!axe) expect(stack.isEnchanted() && stack.getHoverName().getString().equals(NAME), "rune or name lost");
            weapons++;
        }
        expect(weapons==2, "missing gear");
        System.out.println("TAS_ANVIL_OK audit="+reopened+" swords=1 axes=1 iron=1 clay=3 xp=0 rune=2 rear_damage=0 front_damage=180");
    }

    private static void move(Minecraft mc, AnvilMenu menu, int slot) {
        expect(menu.getCarried().isEmpty() && menu.getSlot(slot).hasItem(), "nothing to move at "+phase);
        mc.gameMode.handleInventoryMouseClick(menu.containerId,slot,0,ClickType.QUICK_MOVE,mc.player);
    }

    private static void supply(Minecraft mc, AnvilMenu menu, Predicate<ItemStack> match) {
        for(int i=3; i<menu.slots.size(); i++) if (match.test(menu.getSlot(i).getItem())) {
            move(mc,menu,i);
            return;
        }
        throw new IllegalStateException("TAS_CHECK_FAIL missing supply at "+phase);
    }

    private static void cycle(Minecraft mc) {
        var screen = mc.screen;
        int x = (screen.width-176)/2 + 151, y = (screen.height-166)/2 - 19;
        expect(screen.mouseClicked(x,y,0),"missed repair selector");
        screen.mouseReleased(x,y,0);
    }

    private static void shot(Minecraft mc, AnvilMenu menu, String label, int target, int units) {
        var name = "repairs_"+label+(EN ? "_en" : "")+".png";
        int slot = RepairSelection.selected(menu);
        int amount = RepairSelection.options(menu).stream().filter(q->q.index()==slot).mapToInt(q->q.units()).findFirst().orElse(0);
        System.out.println("TAS_ANVIL_VIEW "+name+" selected="+slot+" units="+amount+" xp="+menu.getCost()
            +" screen="+mc.screen.width+"x"+mc.screen.height+" result="+menu.getSlot(2).hasItem());
        expect(slot==target && amount==units && menu.getSlot(2).hasItem()==(units>0), "preview "+label);
        var saved = new CompletableFuture<Void>();
        pending = saved;
        Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey()))
                saved.complete(null);
            else saved.completeExceptionally(new IllegalStateException(msg.getString()));
        });
    }

    static boolean tick(Minecraft mc, boolean audit) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (phase==99) return true;
        if (++wait < (phase==0 ? 35 : 9)) return false;
        if (phase==0) {
            if (mc.screen!=null) return false;
            mc.getWindow().setWindowed(EN ? 640 : 1280, EN ? 480 : 720);
            if(audit) run(mc,p->verify(p,true));
            else run(mc,AnvilCheck::open);
            phase = audit ? 99 : 1;
            wait=0;
            return false;
        }
        expect(wait<165,"anvil stage="+phase+" screen="+mc.screen);
        if (phase==25) {
            if (mc.screen!=null) return false;
            run(mc,p->verify(p,false));
            phase=99;
            return false;
        }
        if (!(mc.screen instanceof AnvilScreen screen)) return false;
        var menu = screen.getMenu();
        var left = menu.getSlot(0);
        var right = menu.getSlot(1);
        var out = menu.getSlot(2);
        switch (phase) {
            case 1 -> {
                expect(screen.height>=240 && screen.width>=320 && mc.player.experienceLevel==0,"anvil viewport or starter level");
                move(mc,menu,3);
            }
            case 2 -> shot(mc,menu,"needs",0,0);
            case 3 -> supply(mc,menu,s->s.is(Items.CLAY_BALL));
            case 4 -> shot(mc,menu,"wrong",-1,0);
            case 5 -> move(mc,menu,1);
            case 6 -> supply(mc,menu,s->s.is(Items.IRON_INGOT));
            case 7 -> {
                expect(!out.getItem().isEnchanted() && menu.getCost()==0 && out.mayPickup(mc.player),"blade preview");
                shot(mc,menu,"blade",0,1);
            }
            case 8 -> cycle(mc);
            case 9 -> {
                if (RepairSelection.selected(menu)!=3) return false;
                expect(out.getItem().isEnchanted() && out.mayPickup(mc.player) && out.getItem().getDamageValue()==90,
                        "guard does not restore its rune separately");
                shot(mc,menu,"guard",3,2);
            }
            case 10 -> move(mc,menu,2);
            case 11 -> {
                expect(!left.hasItem() && right.getItem().getCount()==3 && mc.player.experienceLevel==0, "guard cost");
                supply(mc,menu,ItemStack::isEnchanted);
            }
            case 12 -> {
                expect(RepairSelection.selected(menu)==0 && RepairSelection.options(menu).size()==1,"blade remains");
                screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                    .findFirst().orElseThrow().setValue(NAME);
            }
            case 13 -> {
                expect(menu.getCost()==1 && !out.mayPickup(mc.player) && out.getItem().getHoverName().getString().equals(NAME),
                    "rename level gate");
                shot(mc,menu,"rename",0,1);
            }
            case 14 -> {
                // A task submitted straight to the integrated server can overtake a queued
                // Shift-click. Wait for a subsequent rename packet on the same connection.
                var edit = screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                        .findFirst().orElseThrow();
                if (wait==9) {
                    move(mc,menu,2);
                    edit.setValue(NAME+"!");
                    return false;
                }
                if (!acknowledged) {
                    run(mc,p->{
                        var anvil = (AnvilMenu)p.containerMenu;
                        if (!anvil.getSlot(2).getItem().getHoverName().getString().equals(NAME+"!")) return;
                        expect(p.experienceLevel==0 && anvil.getSlot(1).getItem().getCount()==3
                                && anvil.getSlot(0).hasItem() && anvil.getCost()==1 && !anvil.getSlot(2).mayPickup(p),
                                "unpaid rename took inputs");
                        System.out.println("TAS_ANVIL_DENIED xp=0 iron=3 remained=true");
                        acknowledged=true;
                        p.giveExperienceLevels(1);
                    });
                    return false;
                }
                edit.setValue(NAME);
            }
            case 15 -> {
                if (mc.player.experienceLevel!=1) return false;
                expect(out.mayPickup(mc.player),"rename still locked");
                move(mc,menu,2);
            }
            case 16 -> {
                expect(!left.hasItem() && right.getItem().getCount()==2 && mc.player.experienceLevel==0,"rename overcharged");
                supply(mc,menu,s->Equipment.isEquipment(s) && !s.isEnchanted());
            }
            case 17 -> shot(mc,menu,"primary",0,2);
            case 18 -> cycle(mc);
            case 19 -> {
                if (RepairSelection.selected(menu)!=3) return false;
                expect(out.getItem().getDamageValue()==180 && menu.getCost()==0 && out.mayPickup(mc.player),"rear blade fee");
                shot(mc,menu,"secondary",3,1);
            }
            case 20 -> move(mc,menu,2);
            case 21 -> {
                expect(!left.hasItem() && right.getItem().getCount()==1,"wrong rear blade material count");
                move(mc,menu,1);
            }
            case 22 -> supply(mc,menu,ItemStack::isEnchanted);
            case 23 -> {
                expect(!left.getItem().isDamaged() && left.getItem().isEnchanted() && !out.hasItem(),"sword still damaged");
                shot(mc,menu,"full",-1,0);
            }
            case 24 -> mc.player.closeContainer();
        }
        phase++;wait=0;
        return false;
    }
}
