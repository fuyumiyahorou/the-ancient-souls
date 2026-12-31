package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.balance.Balance;
import dev.theancientsouls.balance.RuleCodec;
import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.clienthud.BalanceScreen;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.souls.Souls;
import dev.theancientsouls.survival.Survival;
import dev.theancientsouls.travel.Travel;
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
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.storage.LevelResource;
import org.lwjgl.glfw.GLFW;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Runs against the built mod. Only the isolated test world gets these packs. */
final class BalanceCheck {
    private static final boolean EN = Boolean.getBoolean("tas.uiEnglish");
    private static final String FILE = "data/the_ancient_souls/balance/defaults.json";
    private static final String EXAMPLE = sample(FILE);
    private static final String LOCAL = """
        { "travel":{"blocks_per_level":1,"max_fare":3},
          "water":{"per_drink":7,"infection_percent":100,"thirst_percent":100,"parasite_hit_percent":0},
          "stamina":{"dodge_cost":37} }
        """;
    private static final String FORGE = "{\"anvil\":{\"cost_percent\":200},"+LOCAL.substring(1);
    static final String REPRICE = "{\"skills\":{\"skill_base\":18},"+FORGE.substring(1);
    private static final String INVALID = """
        {"travel":{"max_fare":99},"water":{"seconds":0}}
        """;
    static final Rules PACK = RuleCodec.decode("sample",EXAMPLE,Rules.DEFAULTS);
    private static final Rules FIRST = RuleCodec.decode("local",LOCAL,PACK);
    static final Rules SECOND = RuleCodec.decode("local",REPRICE,PACK);
    private static BlockPos base;
    private static int step,ticks,oldAction;
    private static CompletableFuture<Void> pending;

    private static String sample(String file) {
        try (var stream=BalanceCheck.class.getResourceAsStream("/samples/highlands/"+file)) {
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
    private static void reload(Minecraft mc,boolean example,String local,Rules expected,boolean fallback) {
        server(mc,p->install(p,example,local,expected,fallback));
    }

    static void install(ServerPlayer p,boolean example,String local,Rules expected,boolean fallback) {
        var s=p.serverLevel().getServer();
        var root=s.getWorldPath(LevelResource.DATAPACK_DIR);
        expect(root.toAbsolutePath().normalize().getParent().getFileName().toString().matches("tas-(balance-(en-)?(normal|ranges)-(mesa-)?-?[0-9]+|duo)-[0-9]+"),"unexpected datapack path");
        try {
            for (var name:new String[]{"highlands","local"}) {
                String json=name.equals("local")?local:example?EXAMPLE:null;
                if (json==null) continue;
                var dir=root.resolve(name);
                Files.createDirectories(dir.resolve(FILE).getParent());
                Files.writeString(dir.resolve("pack.mcmeta"),sample("pack.mcmeta"));
                Files.writeString(dir.resolve(FILE),json);
            }
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
        var repo=s.getPackRepository();
        var ids=new ArrayList<>(repo.getSelectedIds());
        ids.remove("file/highlands");
        ids.remove("file/local");
        repo.reload();
        if (example) ids.add("file/highlands");
        if (local!=null) ids.add("file/local");
        expect(repo.getAvailableIds().containsAll(ids),"unavailable pack "+ids);
        s.reloadResources(ids).join();
        verifyRules(expected,fallback);
    }

    private static void verifyRules(Rules expected,boolean fallback) {
        expect(Rules.server().equals(expected),"incorrect server rules "+Rules.server());
        expect(fallback?Balance.problem().contains("water.seconds") && Balance.problem().contains("file/local")
                :Balance.problem().isEmpty(),"unexpected error "+Balance.problem());
        System.out.println("TAS_BALANCE_RULES skill="+expected.skillBase()+" anvil="+expected.anvilPercent()+
                " sip="+expected.waterPerDrink()+" enemy="+expected.enemySouls()+" cap="+expected.maxFare()+" fallback="+fallback);
    }

    private static void setup(ServerPlayer p) {
        verifyRules(Rules.DEFAULTS,false);
        var w=p.serverLevel();
        base=p.blockPosition().atY(184);
        for(var pos:BlockPos.betweenClosed(base.offset(-5,-1,-5),base.offset(5,4,5)))
            w.setBlock(pos,pos.getY()<184?Blocks.STONE_BRICKS.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        p.teleportTo(base.getX()+.5,184,base.getZ()+.5);
        p.giveExperienceLevels(60);
        w.setBlockAndUpdate(base.north(2),Travel.WAYSTONE.get().defaultBlockState());
        w.setBlockAndUpdate(base.south(2),Travel.WAYSTONE.get().defaultBlockState());
        w.setBlockAndUpdate(base.east(2),Blocks.ANVIL.defaultBlockState());
        PlayerState.setSouls(p,98);
    }

    private static void use(ServerPlayer p,BlockPos at) {
        p.gameMode.useItemOn(p,p.serverLevel(),p.getMainHandItem(),InteractionHand.MAIN_HAND,ReviewShots.click(p,at).getHitVec());
    }

    private static void checkMechanics(ServerPlayer p) {
        expect(p.experienceLevel==57 && Travel.cost(base.north(2),base.south(2))==3
                && p.blockPosition().distManhattan(base.north(2))==1,"destination or fare "+p.blockPosition());
        var w=p.serverLevel();
        var data=PlayerState.vitals(p);
        data.putFloat("water",2f);
        for (var id:new String[]{"clean_water","raw_water"}) {
            var flask=BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("the_ancient_souls",id)).getDefaultInstance();
            flask.finishUsingItem(w,p);
            boolean raw=id.equals("raw_water");
            expect(Survival.water(p)==(raw?16:9) && data.getInt("thirst")== (raw?30:0)
                    && data.getInt("parasites")== (raw?60:0),"drinking "+data);
        }
        data.remove("parasites");
        data.remove("thirst");
        p.setOnGround(true);
        data.putFloat("stamina",100);
        Combat.action(p,1);
        expect(Combat.stamina(p)==63,"dodge charge "+Combat.stamina(p));
        p.setDeltaMovement(0,0,0);
        p.teleportTo(base.getX()+.5,184,base.getZ()+.5);
        var animal=EntityType.COW.create(w);
        animal.setPos(p.position());
        expect(w.addFreshEntity(animal),"spawn cow");
        animal.hurt(animal.damageSources().generic(),1000);
        System.out.println("TAS_BALANCE_EFFECTS trip=3 water=2+7+7 thirst=30 parasites=60 dodge=37");
    }

    private static void anvil(ServerPlayer p,boolean create) {
        if (create) {
            var key=p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
            p.getInventory().setItem(12,Equipment.parts(Equipment.create("sword","iron")).getFirst());
            p.getInventory().setItem(13,EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key,5)));
            p.inventoryMenu.broadcastFullState();
        }
        use(p,base.east(2));
        expect(p.containerMenu instanceof AnvilMenu,"open anvil");
    }

    private static void sleep(ServerPlayer p) {
        var w=p.serverLevel();
        var head=base.west(2);
        w.setDayTime(14000);
        var bed=Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING,Direction.NORTH);
        w.setBlock(head.south(),bed.setValue(BedBlock.PART,BedPart.FOOT),2);
        w.setBlock(head,bed.setValue(BedBlock.PART,BedPart.HEAD),2);
        w.updateSkyBrightness();
        var result=p.startSleepInBed(head);
        expect(result.right().isPresent(),"sleep "+result);
    }

    private static void inventory(ServerPlayer p,boolean finished) {
        int blades=0;
        for(var stack:p.getInventory().items) if (Equipment.isHead(stack)) {
            blades++;
            var key=p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
            expect(stack.getEnchantments().getLevel(key)==(finished?5:0),"blade enchantment");
        }
        expect(blades==1 && p.getInventory().countItem(Items.ENCHANTED_BOOK)==(finished?0:1)
                && p.experienceLevel==(finished?7:57),"refund "+p.getInventory().items+" XP="+p.experienceLevel);
        expect(PlayerState.skill(p,"defense")==(finished?2:1) && PlayerState.souls(p)==(finished?64:100),"skills or balance");
        System.out.println("TAS_BALANCE_INVENTORY finished="+finished+" levels="+p.experienceLevel+
                " souls="+PlayerState.souls(p)+" defense="+PlayerState.skill(p,"defense"));
    }

    static Button button(Minecraft mc,String key) {
        var label=Component.translatable(key.replaceFirst("[.]",".the_ancient_souls.")).getString();
        return mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
            .filter(b->b.visible && (b.getMessage().getString().equals(label) || key.startsWith("souls.skill.") && b.getMessage().getString().startsWith(label+"  "))).findFirst()
            .orElseThrow(()->new IllegalStateException("TAS_CHECK_FAIL balance at "+step+" button "+label+" on "+mc.screen));
    }
    static void press(Minecraft mc,String key) {
        var b=button(mc,key);
        expect(b.active,"disabled "+key);
        b.onPress();
    }
    private static int data(Minecraft mc,int slot,String key) {
        return mc.player.containerMenu.getSlot(slot).getItem().getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY)
                .copyTag().getInt(key);
    }
    private static void way(Minecraft mc,int slot) {
        mc.gameMode.handleInventoryButtonClick(mc.player.containerMenu.containerId,(data(mc,20,"revision")<<5)|slot);
    }
    private static void shift(Minecraft mc,int slot) {
        mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId,slot,0,ClickType.QUICK_MOVE,mc.player);
    }
    private static void shot(Minecraft mc,String name) {
        var saved=new CompletableFuture<Void>();
        String file="balance_"+name+(EN?"_en":"")+".png";
        pending=saved;
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey()))
                saved.complete(null);
            else saved.completeExceptionally(new IllegalStateException(msg.getString()));
        });
        System.out.println("TAS_BALANCE_VIEW "+file+" "+mc.screen.width+"x"+mc.screen.height);
    }
    private static boolean synced(Rules expected,boolean fallback) {
        return Rules.client().equals(expected) && Balance.clientFallback()==fallback;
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
        expect(++ticks<160,"balance step "+step+" screen="+mc.screen+" xp="+p.experienceLevel+
                " souls="+PlayerState.souls(p)+" settings="+Rules.client());
        if(ticks<(step==0?40:8)) return false;
        switch(step) {
            case 0 -> {
                if (mc.screen!=null) return false;
                mc.getWindow().setWindowed(EN?640:1280,EN?480:720);
                if (audit) {
                    server(mc,u->{verifyRules(SECOND,true);inventory(u,true);});
                    step=70;
                    ticks=0;
                    return false;
                }
                server(mc,BalanceCheck::setup);
            }
            case 1,35,71 -> KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_H));
            case 2,36,72 -> press(mc,"hud.guide");
            case 3 -> shot(mc,"guide");
            case 4,37,73 -> press(mc,"balance.title");
            case 5 -> {
                expect(mc.screen instanceof BalanceScreen && synced(Rules.DEFAULTS,false),"initial guide");
                shot(mc,"default");
                step=79;
            }
            case 80 -> press(mc,"ui.pressure.open");
            case 81,83 -> {
                if (!(mc.screen instanceof dev.theancientsouls.clienthud.PressureScreen page)
                        || page.progress()==null) return false;
                expect(page.progress().stage()==0 && page.progress().hundredths()<1500,"wrong fresh expedition");
                if (step==81) shot(mc,"expedition");
                else page.onClose();
            }
            case 82 -> press(mc,"ui.pressure.refresh");
            case 84 -> {
                expect(mc.screen instanceof BalanceScreen,"lost parent after expedition");
                System.out.println("TAS_PRESSURE_UI snapshot, refresh and return");
                step=5;
            }
            case 6 -> reload(mc,true,null,PACK,false);
            case 7 -> {
                if(!synced(PACK,false)) return false;
                shot(mc,"example");
            }
            case 8 -> press(mc,"balance.compare");
            case 9 -> shot(mc,"compare");
            case 10 -> press(mc,"balance.current");
            case 11 -> {
                var back=mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                        .filter(b->b.visible && b.getMessage().equals(net.minecraft.network.chat.CommonComponents.GUI_BACK))
                        .findFirst().orElseThrow();
                expect(back.active,"balance back disabled");
                back.onPress();
            }
            case 12 -> {
                mc.screen.onClose();
                expect(mc.screen!=null && mc.screen.getClass().getSimpleName().equals("StatusScreen"),"guide return to body");
                mc.screen.onClose();
            }
            case 13 -> server(mc,u->{Travel.interact(ReviewShots.click(u,base.north(2)));u.closeContainer();
                    Travel.interact(ReviewShots.click(u,base.south(2)));});
            case 14 -> {
                expect(data(mc,0,"fare")==1 && data(mc,20,"count")==1,"first fare");
                way(mc,0);
            }
            case 15 -> {
                expect(menu.getSlot(22).getItem().is(Items.LIME_DYE),"unselected trip");
                oldAction=(data(mc,20,"revision")<<5)|22;
                shot(mc,"trip");
            }
            case 16 -> reload(mc,true,LOCAL,FIRST,false);
            case 17 -> {
                if (!synced(FIRST,false) || data(mc,0,"fare")!=3) return false;
                expect(menu.getSlot(22).getItem().isEmpty(),"accepted new fare automatically");
                mc.gameMode.handleInventoryButtonClick(menu.containerId,oldAction);
            }
            case 18 -> {
                expect(p.experienceLevel==60 && p.blockPosition().equals(base),"stale travel");
                way(mc,0);
            }
            case 19 -> shot(mc,"fare");
            case 20 -> way(mc,22);
            case 21 -> {
                if (mc.screen!=null || p.experienceLevel!=57) return false;
                server(mc,BalanceCheck::checkMechanics);
            }
            case 22 -> {
                if (PlayerState.souls(p)!=100) return false;
                server(mc,u->anvil(u,true));
            }
            case 23,28 -> {
                expect(menu instanceof AnvilMenu,"no anvil");
                for (int i=3;i<menu.slots.size();i++) if (Equipment.isHead(menu.getSlot(i).getItem())) { shift(mc,i); break; }
            }
            case 24,29 -> {
                for (int i=3;i<menu.slots.size();i++) if (menu.getSlot(i).getItem().is(Items.ENCHANTED_BOOK)) { shift(mc,i); break; }
            }
            case 25 -> {
                expect(((AnvilMenu)menu).getCost()==32 && menu.getSlot(2).hasItem(),"125% rounded fee");
                shot(mc,"anvil");
            }
            case 26 -> reload(mc,true,FORGE,FIRST.withAnvilPercent(200),false);
            case 27 -> {
                if(mc.screen!=null || !synced(FIRST.withAnvilPercent(200),false)) return false;
                server(mc,u->{inventory(u,false);anvil(u,false);});
            }
            case 30 -> {
                expect(((AnvilMenu)menu).getCost()==50 && menu.getSlot(2).hasItem(),"200% fee");
                shot(mc,"double");
            }
            case 31 -> shift(mc,2);
            case 32 -> {
                if (p.experienceLevel!=7) return false;
                p.closeContainer();
            }
            case 33 -> server(mc,BalanceCheck::sleep);
            case 34 -> {
                if (!(mc.screen instanceof InBedChatScreen)) return false;
                press(mc,"souls.title");
                step=44;ticks=0;return false;
            }
            case 44 -> press(mc,"souls.skill.defense");
            case 45 -> {
                expect(button(mc,"souls.confirm").active,"missing skill offer");
                shot(mc,"offer");
            }
            case 46 -> reload(mc,true,REPRICE,SECOND,false);
            case 47 -> {
                if (!synced(SECOND,false)) return false;
                expect(!button(mc,"souls.reselect").active && PlayerState.souls(p)==100,"stale skill charge");
                shot(mc,"reselect");
            }
            case 48 -> press(mc,"souls.skill.defense");
            case 49 -> {
                expect(Rules.client().price(false,2)==36,"changed price");
                press(mc,"souls.confirm");
            }
            case 50 -> {
                if (PlayerState.souls(p)!=64 || PlayerState.skill(p,"defense")!=2) return false;
                shot(mc,"paid");
            }
            case 51 -> press(mc,"souls.sleep");
            case 52 -> {
                if (p.isSleeping() || mc.screen!=null) return false;
                server(mc,u->inventory(u,true));
                step=35;ticks=0;return false;
            }
            case 38 -> shot(mc,"stacked");
            case 39 -> reload(mc,true,INVALID,SECOND,true);
            case 40 -> {
                if(!synced(SECOND,true)) return false;
                shot(mc,"invalid");
            }
            case 41 -> {
                server(mc,u->inventory(u,true));
                step=99;
                return false;
            }
            case 70 -> {
                if(!synced(SECOND,true)) return false;
                System.out.println("TAS_BALANCE_REOPEN fallback=true skill=18 souls=64 levels=7");
            }
            case 74 -> shot(mc,"reopen");
            case 75 -> reload(mc,true,null,PACK,false);
            case 76 -> {
                if(!synced(PACK,false)) return false;
                shot(mc,"recover");
            }
            case 77 -> reload(mc,false,null,Rules.DEFAULTS,false);
            case 78 -> {
                if (!synced(Rules.DEFAULTS,false)) return false;
                server(mc,u->inventory(u,true));
                System.out.println("TAS_BALANCE_RESTORED defaults=true");
                step=99;
                return false;
            }
            default -> throw new IllegalStateException("unknown stage "+step);
        }
        step++;
        ticks=0;
        return false;
    }
}
