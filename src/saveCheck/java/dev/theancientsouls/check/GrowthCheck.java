package dev.theancientsouls.check;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.souls.SkillPreview;
import dev.theancientsouls.souls.SoulOrb;
import dev.theancientsouls.souls.Souls;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;

import static dev.theancientsouls.check.SaveCheck.expect;

/** One night in a disposable world. All purchases and wake-ups use the ordinary client buttons. */
final class GrowthCheck {
    private static final boolean AUDIT = Boolean.getBoolean("tas.growthAudit");
    private static final String[] JOBS = {"gathering", "crafting", "farming", "enchanting"};
    private static final int XP = 101;
    private static int stage, ticks, job;
    private static CompletableFuture<Void> pending;
    private static BlockPos bed;

    private static void run(Minecraft mc, Consumer<ServerPlayer> action) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        pending = server.submit(() -> action.accept(server.getPlayerList().getPlayer(id)));
    }

    private static void prepare(ServerPlayer p) {
        expect(p.isAlive() && !p.isCreative() && !p.isSpectator() && p.getInventory().isEmpty()
                && PlayerState.souls(p)==0 && p.totalExperience==0, "growth test needs a fresh survival player");
        var level = p.serverLevel();
        bed = p.blockPosition().atY(210);
        for (int x=-5; x<=5; x++) for (int z=-4; z<=5; z++) {
            level.setBlock(bed.offset(x,-1,z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
            if (Math.abs(x)==5 || z==-4 || z==5) {
                for (int y=0; y<=3; y++) {
                    var block = Math.abs(x)==5 && Math.abs(z)>=4 ? Blocks.SPRUCE_LOG
                            : y==1 || y==2 ? Blocks.GLASS : Blocks.SPRUCE_PLANKS;
                    level.setBlock(bed.offset(x,y,z), block.defaultBlockState(), 2);
                }
            }
        }
        for (int x : new int[]{-3, 3}) {
            level.setBlockAndUpdate(bed.offset(x,0,3), Blocks.BOOKSHELF.defaultBlockState());
            level.setBlockAndUpdate(bed.offset(x,1,3), Blocks.LANTERN.defaultBlockState());
        }
        var state = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        level.setBlock(bed.south(), state.setValue(BedBlock.PART,BedPart.FOOT), 2);
        level.setBlock(bed, state.setValue(BedBlock.PART,BedPart.HEAD), 2);
        level.setDayTime(14000);
        level.setWeatherParameters(2400,0,false,false);
        level.updateSkyBrightness();
        p.teleportTo(level,bed.getX()+1.5,bed.getY(),bed.getZ()+.5,90,15);

        var blade = Equipment.parts(Equipment.create("sword","diamond")).getFirst();
        var edge = Equipment.parts(Equipment.create("axe","ember_steel")).getFirst();
        var sword = EquipmentTemplate.SWORD.assemble(List.of(blade, new ItemStack(Items.STICK),
                Equipment.guard("diamond"), new ItemStack(Items.STRING)));
        var axe = EquipmentTemplate.DOUBLE_AXE.assemble(List.of(edge, edge.copy(),
                new ItemStack(Items.STICK), new ItemStack(Items.STRING)));
        expect(Equipment.level(sword)==13 && Equipment.level(axe)==14, "unexpected weapon grades");
        p.getInventory().setItem(0,axe);
        p.getInventory().setItem(1,sword);
        p.inventoryMenu.broadcastFullState();
        p.giveExperiencePoints(XP);
        PlayerState.setSkill(p,"attack",12);
        PlayerState.setSkill(p,"gathering",10);
        PlayerState.setSkill(p,"crafting",7);
        PlayerState.setSkill(p,"farming",5);
        PlayerState.setSkill(p,"enchanting",6);

        // Simultaneous unattributed deaths exercise real soul rewards, merging, attraction and payment.
        for (int i=0;i<3;i++) {
            var source = EntityType.WITHER.create(level);
            source.setNoAi(true);
            source.setSilent(true);
            source.setPos(p.position().add(-4,0,0));
            expect(level.addFreshEntity(source),"wither spawn");
            source.kill();
            expect(!source.isAlive(),"test mob survived");
        }
        expect(PlayerState.souls(p)==0 && orbs(p)==1, "expected one unclaimed merged soul orb");
    }

    private static int orbs(ServerPlayer p) {
        return p.serverLevel().getEntitiesOfClass(SoulOrb.class,p.getBoundingBox().inflate(7)).size();
    }

    private static void lieDown(ServerPlayer p) {
        expect(!p.isSleeping() && !p.serverLevel().isDay() && !Souls.choosing(p),"wake or skill cleanup");
        var sleep = p.startSleepInBed(bed);
        expect(sleep.right().isPresent(),"bed rejected "+sleep);
    }

    private static void check(Player p, int rank, int perk, int souls) {
        expect(PlayerState.skill(p,"attack")==rank && PlayerState.perk(p,"attack")==perk
                && PlayerState.souls(p)==souls, "incorrect growth settlement rank="+PlayerState.skill(p,"attack")
                +" perk="+PlayerState.perk(p,"attack")+" souls="+PlayerState.souls(p));
        expect(p.totalExperience==XP && p.experienceLevel==7,"XP changed "+p.totalExperience+"/"+p.experienceLevel);
        expect(PlayerState.skill(p,"gathering")==10 && Accessories.limit(p)==90
                && PlayerState.skill(p,"crafting")==7 && PlayerState.skill(p,"farming")==5
                && PlayerState.skill(p,"enchanting")==6,"preview changed other skills");
        var sword=p.getInventory().getItem(0);
        var axe=p.getInventory().getItem(1);
        expect(Equipment.level(sword)==13 && Equipment.skillGap(p,sword)==13-rank
                && Equipment.level(axe)==14 && Equipment.skillGap(p,axe)==4,"wrong gear requirements");
    }

    private static void verifyAwake(ServerPlayer p) {
        check(p,13,1,50);
        expect(!p.isSleeping() && !p.serverLevel().isDay() && !p.getPersistentData().contains(Souls.PANEL)
                && orbs(p)==0, "wake-up, night, or unclaimed orb");
        System.out.println("TAS_CHECK_GROWTH_OK audit="+AUDIT+" attack=13 perk=1 souls=50 xp=101 swordGap=0 axeGap=4");
    }

    private static void change(SkillPreview view,String key,int before,int after) {
        expect(view.changes().stream().anyMatch(c -> c.key().equals(key) && c.before()==before && c.after()==after),
                "wrong preview "+key+" "+view.changes());
    }

    private static void inspectJob(Player p,String skill) {
        var v=SkillPreview.of(p,Souls.IDS.indexOf(skill));
        switch(skill) {
            case "gathering" -> {
                expect(Equipment.level(v.item())==14 && v.gap()==4 && v.nextGap()==3,"gathering axe");
                change(v,"load",90,96);
                change(v,"fishing",18,20);
            }
            case "crafting" -> {change(v,"batch",14,15); change(v,"repair",62,64);}
            case "farming" -> change(v,"fertilize",8,10);
            case "enchanting" -> {change(v,"recover",25,30); change(v,"brew",5,6);}
            default -> throw new IllegalStateException(skill);
        }
        System.out.println("TAS_CHECK_GROWTH_JOB "+skill+" changes="+v.changes());
    }

    private static Button button(Minecraft mc,String key) {
        var needle=Component.translatable(key.equals("wake") ? "multiplayer.stopSleeping"
                : "souls.the_ancient_souls."+key).getString();
        expect(mc.screen!=null,"missing screen "+key);
        return mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->b.visible && b.getMessage().getString().contains(needle))
                .filter(b->!key.startsWith("skill.") || b.getMessage().getString().contains("/"))
                .findFirst().orElseThrow(()->new IllegalStateException("Missing button "+key));
    }

    private static void click(Minecraft mc,String key) {
        var b=button(mc,key);
        int x=b.getX()+b.getWidth()/2, y=b.getY()+b.getHeight()/2;
        var screen=mc.screen;
        expect(b.active && screen.mouseClicked(x,y,0),"cannot click "+key);
        screen.mouseReleased(x,y,0);
    }

    private static void wake(Minecraft mc) {
        click(mc,"sleep");
        expect(mc.screen instanceof InBedChatScreen,"missing bed controls");
        click(mc,"wake");
    }

    private static void grab(Minecraft mc,String file) {
        var done=new CompletableFuture<Void>();
        pending=done;
        Screenshot.grab(mc.gameDirectory,"growth_"+file+".png",mc.getMainRenderTarget(),message->{
            if(message.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey()))
                done.complete(null);
            else done.completeExceptionally(new IllegalStateException(message.getString()));
        });
        System.out.println("TAS_CHECK_GROWTH_FRAME "+file+" "+mc.getLanguageManager().getSelected()
                +" "+mc.screen.width+"x"+mc.screen.height);
    }

    static boolean tick(Minecraft mc) {
        if(pending!=null) {
            if(!pending.isDone())return false;
            pending.join();
            pending=null;
        }
        expect(++ticks<220, "growth timeout "+stage+" screen="+mc.screen+" souls="+PlayerState.souls(mc.player));
        mc.getToasts().clear();
        switch(stage) {
            case 0 -> {
                if(ticks<20 || mc.screen!=null)return false;
                if(AUDIT) {
                    if(PlayerState.souls(mc.player)!=50)return false;
                    check(mc.player,13,1,50);
                    run(mc,GrowthCheck::verifyAwake);
                    stage=100;
                    return false;
                }
                if(!Boolean.getBoolean("tas.uiEnglish"))mc.getWindow().setWindowed(1280,720);
                mc.gui.getChat().clearMessages(false);
                run(mc,GrowthCheck::prepare);
            }
            case 1 -> {
                if(ticks<28 || PlayerState.souls(mc.player)!=240)return false;
                run(mc,p->{
                    expect(orbs(p)==0 && PlayerState.souls(p)==240 && p.totalExperience==XP,"soul pickup");
                    System.out.println("TAS_CHECK_GROWTH_ORB deaths=3 merged=1 souls=240 xp=101");
                    lieDown(p);
                });
            }
            case 2, 6, 13, 22 -> {
                if(!(mc.screen instanceof InBedChatScreen))return false;
                mc.gui.getChat().clearMessages(false);
                click(mc,"title");
            }
            case 3 -> {
                if(ticks<8)return false;
                var v=SkillPreview.of(mc.player,0);
                expect(Equipment.level(v.item())==14 && v.gap()==4 && v.nextGap()==4,"axe bottleneck");
                change(v,"damage",80,80);
                grab(mc,"axe");
            }
            case 4 -> wake(mc);
            case 5 -> {
                if(mc.player.isSleeping() || mc.screen!=null || ticks<6)return false;
                run(mc,p->{
                    var inv=p.getInventory();
                    var axe=inv.getItem(0);
                    inv.setItem(0,inv.getItem(1));
                    inv.setItem(1,axe);
                    p.inventoryMenu.broadcastFullState();
                    check(p,12,0,240);
                    System.out.println("TAS_CHECK_GROWTH_CANCEL attack=12 perk=0 souls=240 axeGap=4");
                    lieDown(p);
                });
            }
            case 7 -> {
                if(ticks<8)return false;
                check(mc.player,12,0,240);
                var v=SkillPreview.of(mc.player,0);
                expect(Equipment.level(v.item())==13 && v.gap()==1 && v.nextGap()==0,"sword projection");
                change(v,"damage",95,100);
                grab(mc,"sword");
            }
            case 8 -> click(mc,"perks");
            case 9 -> {
                if(ticks<6)return false;
                grab(mc,"critical");
            }
            case 10, 19 -> click(mc,"confirm");
            case 11, 20 -> {
                int rank=stage==11 ? 12 : 13, balance=stage==11 ? 180 : 50;
                if(PlayerState.souls(mc.player)!=balance)return false;
                check(mc.player,rank,1,balance);
                wake(mc);
            }
            case 12, 21 -> {
                if(ticks<6 || mc.player.isSleeping() || mc.screen!=null)return false;
                int rank=stage==12 ? 12 : 13, balance=stage==12 ? 180 : 50;
                run(mc,p->{
                    check(p,rank,1,balance);
                    System.out.println("TAS_CHECK_GROWTH_WAKE attack="+rank+" perk=1 souls="+balance+" swordGap="+(13-rank));
                    lieDown(p);
                });
            }
            case 14 -> click(mc,"perks");
            case 15 -> {
                if(ticks<6)return false;
                check(mc.player,12,1,180);
                grab(mc,"learned");
            }
            case 16 -> {
                if(job==0)click(mc,"skills");
                click(mc,"skill."+JOBS[job]);
            }
            case 17 -> {
                if(ticks<6)return false;
                inspectJob(mc.player,JOBS[job]);
                grab(mc,JOBS[job]);
                if(++job<JOBS.length) {
                    stage=16;
                    ticks=0;
                    return false;
                }
            }
            case 18 -> {
                check(mc.player,12,1,180);
                click(mc,"skill.attack");
            }
            case 23 -> {
                if(ticks<8)return false;
                var v=SkillPreview.of(mc.player,0);
                expect(v.gap()==0 && !button(mc,"confirm").active,"affordable despite 50 souls");
                change(v,"damage",100,100);
                grab(mc,"ready");
            }
            case 24 -> wake(mc);
            case 25 -> {
                if(ticks<8 || mc.player.isSleeping() || mc.screen!=null)return false;
                check(mc.player,13,1,50);
                run(mc,GrowthCheck::verifyAwake);
            }
            default -> {return true;}
        }
        stage++;
        ticks=0;
        return false;
    }
}
