package dev.theancientsouls.check;

import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.enchant.EnchantmentGrid;
import dev.theancientsouls.enchant.Ledger;
import dev.theancientsouls.enchant.LedgerScreen;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.Blocks;

import static dev.theancientsouls.check.SaveCheck.expect;
import static net.minecraft.world.item.enchantment.Enchantments.*;

/** Split books, confirm two withdrawals, rotate a new piece, upgrade a filled grid and replace an incompatible grip. */
final class RuneJourney {
    private static final boolean EN=Boolean.getBoolean("tas.uiEnglish");
    private static CompletableFuture<Void> pending;
    private static BlockPos at;
    private static int phase, ticks;

    private static void run(Minecraft mc,Consumer<ServerPlayer> action) {
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=server.submit(()->action.accept(server.getPlayerList().getPlayer(id)));
    }

    private static Holder<Enchantment> key(Player p,ResourceKey<Enchantment> id) {
        return p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(id);
    }

    private static ItemStack book(ServerPlayer p,int sharp,ResourceKey<Enchantment> extra) {
        var book=new ItemStack(Items.ENCHANTED_BOOK);
        var entries=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        if (sharp>0) entries.set(key(p,SHARPNESS),sharp);
        entries.set(key(p,extra),1);
        EnchantmentHelper.setEnchantments(book,entries.toImmutable());
        return book;
    }

    private static ItemStack filled(ServerPlayer p) {
        var blade=Equipment.parts(Equipment.create("sword","iron")).getFirst();
        var grid=new CompoundTag();
        var names=List.of(SHARPNESS,UNBREAKING,KNOCKBACK,VANISHING_CURSE,SWEEPING_EDGE);
        int[] masks={39,458752,8456,4288,35840};
        for(int i=0;i<names.size();i++) {
            var enchantment=key(p,names.get(i));
            blade.enchant(enchantment,i==0?5:1);
            grid.putInt(enchantment.getRegisteredName(),masks[i]);
        }
        CustomData.update(DataComponents.CUSTOM_DATA,blade,data->data.put("the_ancient_souls:enchantment_grid",grid));
        expect(EnchantmentGrid.layout(blade,blade.getEnchantments())!=null,"legacy 16-cell blade");
        return blade;
    }

    private static void setup(ServerPlayer p) {
        var inv=p.getInventory();
        expect(inv.isEmpty() && p.experienceLevel==0,"new world");
        at=p.blockPosition().atY(184);
        var world=p.serverLevel();
        for (var pos:BlockPos.betweenClosed(at.offset(-4,-1,-4),at.offset(4,3,4)))
            world.setBlock(pos,(pos.getY()<184?Blocks.STONE_BRICKS:Blocks.AIR).defaultBlockState(),2);
        world.setBlockAndUpdate(at.north(2),Blocks.ANVIL.defaultBlockState());
        world.setBlockAndUpdate(at.north(2).east(),Blocks.ANVIL.defaultBlockState());
        world.setBlockAndUpdate(at.north(2).west(),Materials.ASSEMBLY_TABLE.get().defaultBlockState());
        p.teleportTo(world,at.getX()+.5,184,at.getZ()+.5,0,0);
        p.giveExperienceLevels(61);
        p.setItemInHand(InteractionHand.MAIN_HAND,Enchanting.LEDGER.toStack());
        p.setItemInHand(InteractionHand.OFF_HAND,book(p,5,MENDING));
        inv.setItem(9,book(p,5,FIRE_ASPECT));
        inv.setItem(10,book(p,3,UNBREAKING));
        inv.setItem(11,new ItemStack(Items.BOOK,2));
        inv.setItem(12,Equipment.parts(Equipment.create("sword","iron")).getFirst());
        inv.setItem(13,filled(p));
        inv.setItem(14,book(p,0,FIRE_ASPECT));
        var head=Equipment.parts(Equipment.create("pickaxe","iron")).getFirst();
        head.enchant(key(p,SILK_TOUCH),1);
        var handle=new ItemStack(Items.STICK);
        handle.enchant(key(p,FORTUNE),3);
        inv.setItem(15,head);
        inv.setItem(16,handle);
        inv.setItem(17,new ItemStack(Items.STRING));
        inv.setItem(18,new ItemStack(Items.BONE));
        p.inventoryMenu.broadcastFullState();
    }

    private static void station(ServerPlayer p,BlockPos pos) {
        p.gameMode.useItemOn(p,p.serverLevel(),p.getMainHandItem(),InteractionHand.MAIN_HAND,
            ReviewShots.click(p,pos).getHitVec());
    }

    private static CompoundTag stock(Player player) {
        return player.getMainHandItem().getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY)
                .copyTag().getCompound("the_ancient_souls:runes");
    }

    private static void verify(ServerPlayer p,boolean audit) {
        var inv=p.getInventory();
        var data=stock(p);
        expect(data.getAllKeys().size()==4 && data.getInt("minecraft:sharpness#3")==1 &&
                data.getInt("minecraft:mending#1")==1 && data.getInt("minecraft:fire_aspect#1")==1 &&
                data.getInt("minecraft:unbreaking#1")==1 && p.getOffhandItem().isEmpty(),"ledger total "+data);
        int moved=0,upgraded=0,picks=0,handles=0;
        for(var item:inv.items) {
            if (item.isEmpty()) continue;
            var spells=item.getEnchantments();
            if (Equipment.isHead(item)) {
                var layout=EnchantmentGrid.layout(item,spells);
                expect(layout!=null,"unreadable layout");
                int sharp=spells.getLevel(key(p,SHARPNESS));
                if (sharp==5 && spells.size()==1 && layout.get(key(p,SHARPNESS))==8460) moved++;
                else if (sharp==6 && layout.equals(EnchantmentGrid.layout(filled(p),filled(p).getEnchantments()))) upgraded++;
                else throw new IllegalStateException("unexpected blade "+spells+" "+layout);
            } else if (Equipment.isEquipment(item)) {
                var parts=Equipment.parts(item);
                expect(parts.size()==3 && parts.get(1).is(Items.BONE) && spells.getLevel(key(p,SILK_TOUCH))==1
                    && spells.getLevel(key(p,FORTUNE))==0,"wrong replacement");
                picks++;
            } else if (item.is(Items.STICK) && spells.getLevel(key(p,FORTUNE))==3) handles++;
        }
        expect(moved==1 && upgraded==1 && picks==1 && handles==1 && Equipment.isEquipment(inv.getItem(11))
            && inv.getItem(16).is(Items.STICK) && inv.getItem(16).getEnchantments().getLevel(key(p,FORTUNE))==3
            && inv.countItem(Items.ENCHANTED_BOOK)==1
            && inv.countItem(Items.BOOK)==0 && inv.countItem(Enchanting.LEDGER.get())==1 && p.experienceLevel==0,"accounting");
        expect(inv.items.stream().anyMatch(i->i.is(Items.ENCHANTED_BOOK)
                && EnchantmentHelper.getEnchantmentsForCrafting(i).getLevel(key(p,FIRE_ASPECT))==1),"refused book lost");
        System.out.println("TAS_RUNES_"+(audit?"REOPEN":"SAVE")+" rotated=8460 full=16 upgraded=6 stock=4 fire_books=1 xp=0 fortune_grip=1 silk_pick=1");
    }

    private static void shot(Minecraft mc,String label) {
        String file="runes_"+label+(EN?"_en":"")+".png";
        var saved=new CompletableFuture<Void>();
        pending=saved;
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey()))
                saved.complete(null);
            else saved.completeExceptionally(new IllegalStateException(msg.getString()));
        });
        System.out.println("TAS_RUNES_VIEW "+file+" xp="+mc.player.experienceLevel+" gui="+mc.screen.width+"x"+mc.screen.height);
    }

    private static void press(Minecraft mc,int x,int y,int button) {
        var screen=mc.screen;
        expect(screen.mouseClicked(x,y,button),"missed control "+x+","+y+" stage "+phase);
        screen.mouseReleased(x,y,button);
    }

    private static void click(Minecraft mc,int slot,ClickType type) {
        mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId,slot,0,type,mc.player);
    }

    private static void insert(Minecraft mc,Predicate<ItemStack> match) {
        var menu=mc.player.containerMenu;
        for(int i=3;i<menu.slots.size();i++) if (match.test(menu.getSlot(i).getItem())) {
            click(mc,i,ClickType.QUICK_MOVE);
            return;
        }
        throw new IllegalStateException("no anvil input at "+phase);
    }

    private static int sharp(ItemStack item,Player player) {
        return EnchantmentHelper.getEnchantmentsForCrafting(item).getLevel(key(player,SHARPNESS));
    }

    private static void conflictInputs(Player player) {
        var menu=player.containerMenu;
        var head=menu.getSlot(2).getItem();
        var grip=menu.getSlot(3).getItem();
        expect(menu.getCarried().isEmpty() && !menu.getSlot(15).hasItem() && !menu.getSlot(16).hasItem()
                && !menu.getSlot(17).hasItem() && menu.getSlot(18).getItem().is(Items.BONE)
                && Equipment.isHead(head) && head.getEnchantments().getLevel(key(player,SILK_TOUCH))==1
                && grip.is(Items.STICK) && grip.getEnchantments().getLevel(key(player,FORTUNE))==3
                && menu.getSlot(4).getItem().is(Items.STRING) && !menu.getSlot(6).hasItem(),
                "conflicting materials moved or charged");
    }

    static boolean tick(Minecraft mc,boolean audit) {
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();pending=null;
        }
        if (phase==99) return true;
        var p=mc.player;
        var menu=p.containerMenu;
        expect(++ticks<180,"phase "+phase+" menu="+menu+" screen="+mc.screen+" inventory="+p.getInventory().items);
        if (ticks<(phase==0?40:9)) return false;
        if (phase>=12 && phase<=20 && !(mc.screen instanceof LedgerScreen)) return false;
        if ((phase>=23 && phase<=29 || phase>=32 && phase<=40) && !(mc.screen instanceof AnvilScreen)) return false;
        int ax=(mc.getWindow().getGuiScaledWidth()-176)/2,ay=(mc.getWindow().getGuiScaledHeight()-166)/2;
        int lx=ax-66,ly=ay-28;
        switch (phase) {
            case 0 -> {
                if (mc.screen!=null) return false;
                mc.getWindow().setWindowed(EN?640:1280,EN?480:720);
                if (audit) {
                    run(mc,u->verify(u,true));
                    phase=99;
                    return false;
                }
                run(mc,RuneJourney::setup);
            }
            case 1,4,7,10 -> {
                if (mc.screen!=null || !p.getMainHandItem().is(Enchanting.LEDGER.get())) return false;
                mc.gameMode.useItem(p,InteractionHand.MAIN_HAND);
            }
            case 2,5,8 -> {
                if (!(mc.screen instanceof LedgerScreen) || !p.getOffhandItem().isEmpty()) return false;
                int expected=phase==2?2:phase==5?3:5;
                if(stock(p).getAllKeys().size()!=expected) return false;
                p.closeContainer();
            }
            case 3,6,9 -> {
                int slot=8+phase/3;
                mc.gameMode.handleInventoryMouseClick(p.inventoryMenu.containerId,slot,40,ClickType.SWAP,p);
            }
            case 11 -> {
                if (!(mc.screen instanceof LedgerScreen)) return false;
                expect(Ledger.books(p)==2 && stock(p).getInt("minecraft:sharpness#5")==2 && stock(p).getInt("minecraft:sharpness#3")==1,"merged levels");
                shot(mc,"ledger");
            }
            case 12 -> mc.screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .findFirst().orElseThrow().setValue(key(p,SHARPNESS).value().description().getString());
            case 13 -> shot(mc,"search");
            case 14,17,19 -> press(mc,lx+153,ly+46,0);
            case 15 -> shot(mc,"confirm");
            case 16 -> press(mc,lx+255,ly+202,0);
            case 18,20 -> {
                int stock=phase==18?2:1;
                expect(Ledger.books(p)==stock && stock(p).getInt("minecraft:sharpness#5")==stock,"charged on preview");
                press(mc,lx+160,ly+202,0);
            }
            case 21 -> {
                if(Ledger.books(p)>0) return false;
                expect(stock(p).getInt("minecraft:sharpness#3")==1 && !stock(p).contains("minecraft:sharpness#5"),"wrong entry taken");
                p.closeContainer();
                System.out.println("TAS_RUNES_WITHDRAW split=3 entries=6 canceled=1 stock=4 taken=2 plain=0");
            }
            case 22 -> run(mc,u->station(u,at.north(2)));
            case 23 -> insert(mc,s->Equipment.isHead(s) && !s.isEnchanted());
            case 24,37 -> insert(mc,s->s.is(Items.ENCHANTED_BOOK) && sharp(s,p)==5);
            case 25 -> {
                expect(((AnvilMenu)menu).getCost()==25 && menu.getSlot(2).hasItem(),"first price");
                shot(mc,"auto");
            }
            case 26 -> press(mc,ax-36,ay+79,0);
            case 27 -> press(mc,ax-25,ay+31,0);
            case 28 -> {
                var output=menu.getSlot(2).getItem();
                if (!Integer.valueOf(8460).equals(EnchantmentGrid.layout(output,output.getEnchantments()).get(key(p,SHARPNESS)))) return false;
                shot(mc,"rotate");
            }
            case 29 -> click(mc,2,ClickType.QUICK_MOVE);
            case 30 -> {
                if (p.experienceLevel!=36 || menu.getSlot(0).hasItem())return false;
                p.closeContainer();
            }
            case 31 -> {
                run(mc,u->station(u,at.north(2).east()));
            }
            case 32 -> insert(mc,s->s.getEnchantments().size()==5);
            case 33 -> insert(mc,s->s.is(Items.ENCHANTED_BOOK) && sharp(s,p)==0);
            case 34 -> {
                expect(!menu.getSlot(2).hasItem() && menu.getSlot(1).hasItem() && p.experienceLevel==36,"overflow not rejected");
                shot(mc,"full");
            }
            case 35 -> click(mc,1,ClickType.QUICK_MOVE);
            case 36 -> expect(menu.getSlot(1).getItem().isEmpty(),"rejected book");
            case 38 -> {
                expect(sharp(menu.getSlot(2).getItem(),p)==6 && ((AnvilMenu)menu).getCost()==36,"full grid upgrade");
                shot(mc,"upgrade");
            }
            case 39 -> click(mc,2,ClickType.QUICK_MOVE);
            case 40 -> {
                if (p.experienceLevel!=0 || menu.getSlot(0).hasItem()) return false;
                p.closeContainer();
            }
            case 41 -> click(mc,11,ClickType.SWAP);
            case 42 -> {
                expect(p.getInventory().getItem(11).is(Enchanting.LEDGER.get()) && p.getMainHandItem().isEmpty(),
                        "ledger did not leave the selected hotbar slot");
                run(mc,u->station(u,at.north(2).west()));
            }
            case 43,44,45 -> {
                if(mc.screen==null || !mc.screen.getClass().getSimpleName().equals("AssemblyScreen")) return false;
                click(mc,phase-28,ClickType.QUICK_MOVE);
            }
            case 46 -> {
                conflictInputs(p);
                var alert=menu.getSlot(8).getItem();
                var lore=alert.get(DataComponents.LORE);
                expect(!menu.getSlot(6).hasItem() && alert.is(Items.BARRIER) && lore!=null && lore.lines().size()==2,"conflict display");
                var names=lore.lines().get(1).getString();
                expect(names.contains(key(p,SILK_TOUCH).value().description().getString()) && names.contains(key(p,FORTUNE).value().description().getString()),"missing names");
                shot(mc,"conflict");
            }
            case 47 -> mc.gameMode.handleInventoryButtonClick(menu.containerId,
                    ((dev.theancientsouls.materials.AssemblyMenu)menu).confirmationRequest());
            case 48 -> {
                conflictInputs(p);
                // Swap the new grip into the occupied slot and return the enchanted stick to its source.
                WorkshopShots.click(mc,21,159);
                expect(menu.getCarried().is(Items.BONE),"missing replacement bone");
                WorkshopShots.click(mc,81,65);
                expect(menu.getCarried().is(Items.STICK) && menu.getCarried().getEnchantments()
                        .getLevel(key(p,FORTUNE))==3,"old grip lost in swap");
                WorkshopShots.click(mc,147,141);
            }
            case 49 -> {
                expect(menu.getCarried().isEmpty() && menu.getSlot(3).getItem().is(Items.BONE)
                        && !menu.getSlot(18).hasItem() && menu.getSlot(16).getItem().is(Items.STICK)
                        && menu.getSlot(8).getItem().is(Items.LIME_DYE) && menu.getSlot(6).hasItem()
                        && p.getInventory().getFreeSlot()==0,"compatible grip or product destination");
                shot(mc,"swap");
            }
            case 50 -> WorkshopShots.click(mc,234,202);
            case 51 -> {
                if (!Equipment.isEquipment(p.getInventory().getItem(0))) return false;
                expect(!menu.getSlot(2).hasItem() && !menu.getSlot(3).hasItem() && !menu.getSlot(4).hasItem()
                        && !menu.getSlot(6).hasItem() && menu.getCarried().isEmpty(),"assembly did not settle");
                p.closeContainer();
            }
            case 52 -> click(mc,11,ClickType.SWAP);
            case 53 -> {
                run(mc,u->verify(u,false));
                phase=99;
                return false;
            }
            default -> throw new IllegalStateException("phase "+phase);
        }
        phase++;
        ticks=0;
        return false;
    }
}
