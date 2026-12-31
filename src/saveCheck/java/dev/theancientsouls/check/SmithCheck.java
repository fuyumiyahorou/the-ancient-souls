package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.workshop.*;
import dev.theancientsouls.ecology.EliteConfig;
import dev.theancientsouls.ecology.EliteRules;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.enchant.EnchantmentGrid;
import static dev.theancientsouls.check.BalanceCheck.press;
import dev.theancientsouls.equipment.Equipment;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import org.lwjgl.glfw.GLFW;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Runs against the built mod. Only the isolated test world gets these packs. */
final class SmithCheck {
    private static final boolean EN = Boolean.getBoolean("tas.uiEnglish");
    private static final String FILE = "data/the_ancient_souls/workshop/defaults.json";
    private static final String ELITES = "data/the_ancient_souls/elites/defaults.json";
    private static final String FRONTIER = sample("elites", ELITES);
    private static final EliteRules FRONTIER_RULES = EliteRules.decode("frontier", FRONTIER, EliteRules.DEFAULTS);
    private static final String EXAMPLE = sample(FILE);
    private static final String FAMILY_ONLY = """
        {"runes":{"minecraft:luck_of_the_sea":{"family":"test:ocean"}}}
        """;
    private static final WorkshopRules OCEAN = WorkshopCodec.decode("family",FAMILY_ONLY,WorkshopRules.DEFAULTS);
    private static final String INVALID = """
        {"materials":{"iron":{"level":1}},"runes":{"missing:test":{"shape":"cross","cap":1}}}
        """;
    static final WorkshopRules PACK = WorkshopCodec.decode("sample",EXAMPLE,WorkshopRules.DEFAULTS);
    private static BlockPos base;
    private static int step,ticks;
    private static CompletableFuture<Void> pending;

    private static String sample(String file) {
        return sample("forge", file);
    }

    private static String sample(String pack, String file) {
        try (var stream=SmithCheck.class.getResourceAsStream("/samples/"+pack+"/"+file)) {
            if (stream==null) throw new IllegalStateException("missing sample "+file);
            return new String(stream.readAllBytes(),StandardCharsets.UTF_8);
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }

    private static void server(Minecraft mc,Consumer<ServerPlayer> action) {
        var s=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=s.submit(() -> action.accept(s.getPlayerList().getPlayer(id)));
    }

    // Actual data pack repository and server reload. A null layer is disabled, never deleted.
    private static void reload(Minecraft mc,boolean example,String local,WorkshopRules expected,boolean fallback) {
        server(mc,p->install(p,example,local,expected,fallback));
    }

    static void install(ServerPlayer p,boolean example,String local,WorkshopRules expected,boolean fallback) {
        var s=p.serverLevel().getServer();
        var root=s.getWorldPath(LevelResource.DATAPACK_DIR);
        expect(root.toAbsolutePath().normalize().getParent().getFileName().toString().matches("tas-(smith-(en-)?(normal|ranges)-(mesa-)?-?[0-9]+|duo)-[0-9]+"),"unexpected datapack path");
        try {
            for (var name:new String[]{"forge","smith-local"}) {
                String json=name.equals("smith-local")?local:example?EXAMPLE:null;
                if (json==null) continue;
                var dir=root.resolve(name);
                Files.createDirectories(dir.resolve(FILE).getParent());
                Files.writeString(dir.resolve("pack.mcmeta"),sample("pack.mcmeta"));
                Files.writeString(dir.resolve(FILE),json);
                if (local != null && !FAMILY_ONLY.equals(local) && name.equals("smith-local")) {
                    Files.createDirectories(dir.resolve(ELITES).getParent());
                    Files.writeString(dir.resolve(ELITES), "{\"affix_per_mille\":1000,\"champion_per_mille\":1}");
                }
            }
            if (example) {
                var dir=root.resolve("elites");
                Files.createDirectories(dir.resolve(ELITES).getParent());
                Files.writeString(dir.resolve("pack.mcmeta"), sample("elites","pack.mcmeta"));
                Files.writeString(dir.resolve(ELITES), FRONTIER);
            }
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
        var repo=s.getPackRepository();
        var ids=new ArrayList<>(repo.getSelectedIds());
        ids.remove("file/forge");
        ids.remove("file/elites");
        ids.remove("file/smith-local");
        repo.reload();
        if (example) ids.add("file/forge");
        if (example) ids.add("file/elites");
        if (local!=null) ids.add("file/smith-local");
        expect(repo.getAvailableIds().containsAll(ids),"unavailable pack "+ids);
        s.reloadResources(ids).join();
        verifyRules(expected,fallback);
    }

    private static void verifyRules(WorkshopRules expected, boolean fallback) {
        var elites = expected.equals(PACK) ? FRONTIER_RULES : EliteRules.DEFAULTS;
        expect(elites.equals(EliteConfig.current()), "wrong elite rules " + EliteConfig.current());
        expect(fallback ? EliteConfig.problem().contains("file/smith-local") : EliteConfig.problem().isEmpty(),
                "unexpected elite diagnostic " + EliteConfig.problem());
        System.out.println("TAS_ELITES affix="+elites.affixPerMille()+" second="+elites.secondAffixPerMille()
                +" sources="+elites.sources()+" fallback="+fallback);
        expect(Workshop.current().equals(expected),"wrong workshop on server");
        expect(fallback ? Workshop.problem().contains("missing:test") && Workshop.problem().contains("file/smith-local")
                : Workshop.problem().isEmpty(),"unexpected diagnostic "+Workshop.problem());
        System.out.println("TAS_SMITH_RULES iron="+expected.materials().get("iron")+" fallback="+fallback);
    }

    private static ItemStack sword(ItemStack blade) {
        return EquipmentTemplate.SWORD.assemble(java.util.List.of(blade,new ItemStack(Items.STICK),
                Equipment.guard("gold"),new ItemStack(Items.STRING)));
    }

    static void checkLive(int grade) {
        verifySword(sword(Equipment.parts(Equipment.create("sword","iron")).getFirst()),grade);
    }

    private static void verifySword(ItemStack gear,int grade) {
        expect(!gear.isEmpty() && Equipment.level(gear)==grade,"expected "+grade+" got "+Equipment.level(gear));
    }

    private static void checkBlade(ServerPlayer p,int grade) {
        var sharp=p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
        var blade=p.getInventory().items.stream().filter(item->item.getEnchantments().getLevel(sharp)==12)
                .findFirst().orElseThrow();
        expect(EnchantmentGrid.layout(blade,blade.getEnchantments()).get(sharp)==EnchantmentGrid.previewMask("cross"),
                "changed old cross");
        verifySword(sword(blade),grade);
        verifySword(p.getInventory().getItem(10),grade);
        System.out.println("TAS_SMITH_GEAR level="+grade+" oldSharpness=12 oldShape=cross xp="+p.experienceLevel);
    }

    private static void setup(ServerPlayer p) {
        verifyRules(WorkshopRules.DEFAULTS,false);
        var w=p.serverLevel();
        base=p.blockPosition().atY(184);
        for(var pos:BlockPos.betweenClosed(base.offset(-5,-1,-5),base.offset(5,4,5)))
            w.setBlock(pos,pos.getY()<184?Blocks.STONE_BRICKS.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        p.teleportTo(base.getX()+.5,184,base.getZ()+.5);
        p.giveExperienceLevels(400);
        w.setBlockAndUpdate(base.east(2),Blocks.ANVIL.defaultBlockState());
        var gear=sword(Equipment.parts(Equipment.create("sword","iron")).getFirst());
        verifySword(gear,6);
        p.getInventory().setItem(10,gear);
        p.inventoryMenu.broadcastFullState();
    }

    private static void use(ServerPlayer p,BlockPos at) {
        p.gameMode.useItemOn(p,p.serverLevel(),p.getMainHandItem(),InteractionHand.MAIN_HAND,ReviewShots.click(p,at).getHitVec());
    }

    private static void anvil(ServerPlayer p,boolean create) {
        if (create) {
            var key=p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
            p.getInventory().setItem(12,Equipment.parts(Equipment.create("sword","iron")).getFirst());
            p.getInventory().setItem(13,EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key,12)));
            p.inventoryMenu.broadcastFullState();
        }
        use(p,base.east(2));
        expect(p.containerMenu instanceof AnvilMenu,"open anvil");
    }

    private static void shift(Minecraft mc,int slot) {
        mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId,slot,0,ClickType.QUICK_MOVE,mc.player);
    }
    private static void shot(Minecraft mc,String name) {
        var saved=new CompletableFuture<Void>();
        String file="smith_"+name+(EN?"_en":"")+".png";
        pending=saved;
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey()))
                saved.complete(null);
            else saved.completeExceptionally(new IllegalStateException(msg.getString()));
        });
        System.out.println("TAS_SMITH_VIEW "+file+" "+mc.screen.width+"x"+mc.screen.height);
    }
    private static boolean synced(WorkshopRules expected,boolean fallback) {
        return Workshop.current().equals(expected) && Workshop.clientFallback()==fallback;
    }
    static boolean tick(Minecraft mc, boolean audit) {
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        if (step==99) return true;
        var p=mc.player;
        var menu=p.containerMenu;
        expect(++ticks<200,"smith step "+step+" screen="+mc.screen+" error="+Workshop.problem());
        if (ticks<(step==0?40:10)) return false;
        switch(step) {
            case 0 -> {
                if (mc.screen!=null) return false;
                mc.getWindow().setWindowed(EN?640:1280,EN?480:720);
                if (audit) {
                    server(mc,u->{verifyRules(PACK,true);checkBlade(u,9);});
                    step=30; ticks=0; return false;
                }
                server(mc,SmithCheck::setup);
            }
            case 1,18,30 -> KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_H));
            case 2,19,31 -> press(mc,"hud.guide");
            case 3,20,32 -> press(mc,"balance.title");
            case 4 -> shot(mc,"entry");
            case 5,21,33 -> press(mc,"workshop.title");
            case 6 -> {
                expect(synced(WorkshopRules.DEFAULTS,false),"not default");
                verifySword(p.getInventory().getItem(10),6);
                shot(mc,"default");
                step=49;
            }
            case 50 -> reload(mc,false,FAMILY_ONLY,OCEAN,false);
            case 51 -> {
                if (!synced(OCEAN,false)) return false;
                press(mc,"workshop.runes");
            }
            case 52 -> shot(mc,"family");
            case 53 -> {
                press(mc,"workshop.materials");
                step=6;
            }
            case 7 -> reload(mc,true,null,PACK,false);
            case 8 -> {
                if(!synced(PACK,false)) return false;
                verifySword(p.getInventory().getItem(10),9);
                shot(mc,"materials");
            }
            case 9 -> press(mc,"workshop.weights");
            case 10 -> shot(mc,"weights");
            case 11 -> press(mc,"workshop.runes");
            case 12 -> shot(mc,"runes");
            case 13 -> { mc.setScreen(null); server(mc,u->anvil(u,true)); }
            case 14 -> {
                if(!(menu instanceof AnvilMenu)) return false;
                shift(mc,6); shift(mc,7);
            }
            case 15 -> {
                if(!(menu instanceof AnvilMenu) || !menu.getSlot(2).hasItem()) return false;
                shot(mc,"anvil");
            }
            case 16 -> shift(mc,2);
            case 17 -> {
                if(menu.getSlot(2).hasItem()) return false;
                p.closeContainer();
                server(mc,u->checkBlade(u,9));
            }
            case 22 -> reload(mc,true,INVALID,PACK,true);
            case 23 -> {
                if(!synced(PACK,true)) return false;
                shot(mc,"invalid");
                step=99; return false;
            }
            case 34 -> {
                if(!synced(PACK,true)) return false;
                shot(mc,"reopen");
            }
            case 35 -> reload(mc,true,null,PACK,false);
            case 36 -> {
                if(!synced(PACK,false)) return false;
                press(mc,"workshop.runes");
            }
            case 37 -> reload(mc,false,null,WorkshopRules.DEFAULTS,false);
            case 38 -> {
                if(!synced(WorkshopRules.DEFAULTS,false)) return false;
                verifySword(p.getInventory().getItem(10),6);
                server(mc,u->checkBlade(u,6));
            }
            case 39 -> {
                shot(mc,"restored");
            }
            case 40 -> {
                mc.setScreen(null);
                server(mc,SmithCheck::verifyRepairReturn);
                step=99; return false;
            }
            default -> throw new IllegalStateException("smith "+step);
        }
        step++;
        ticks=0;
        return false;
    }

    private static void verifyRepairReturn(ServerPlayer p) {
        var at = p.blockPosition().east(2);
        p.serverLevel().setBlockAndUpdate(at,Blocks.ANVIL.defaultBlockState());
        use(p, at);
        expect(p.containerMenu instanceof AnvilMenu,"open repair menu");
        var menu=p.containerMenu;
        var head=Equipment.parts(Equipment.create("sword","iron")).getFirst();
        head.setDamageValue(25);
        var inv=p.getInventory();
        int iron=inv.countItem(Items.IRON_INGOT), blades=inv.countItem(head.getItem()), xp=p.experienceLevel;
        menu.getSlot(0).set(head.copy());
        menu.getSlot(1).set(new ItemStack(Items.IRON_INGOT,2));
        expect(menu.getSlot(2).hasItem() && menu.getSlot(2).mayPickup(p),"no repair preview");
        install(p,true,null,PACK,false);
        expect(p.containerMenu==p.inventoryMenu && inv.countItem(Items.IRON_INGOT)==iron+2
                && inv.countItem(head.getItem())==blades+1 && p.experienceLevel==xp
                && inv.items.stream().anyMatch(s->ItemStack.matches(s,head)), "repair refund failed");
        install(p,false,null,WorkshopRules.DEFAULTS,false);
        System.out.println("TAS_REPAIR_RELOAD returned=2 damage=25 previewTaken=false xp="+xp);
    }
}
