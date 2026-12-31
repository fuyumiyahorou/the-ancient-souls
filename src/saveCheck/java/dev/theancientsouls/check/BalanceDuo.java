package dev.theancientsouls.check;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.guide.Milestone;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.souls.Souls;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import static dev.theancientsouls.check.SaveCheck.expect;

/** The visitor joins with a custom pack already active. Both players get a price change while in bed. */
final class BalanceDuo {
    private static final List<String> STEPS=List.of("arrive","choose","refresh","buy","wake");
    private static String[] cues(String who) { return STEPS.stream().map(s->who+"-"+s).toArray(String[]::new); }
    static final String[] HOST=cues("host");
    static final String[] GUEST=cues("guest");
    private static int stage=-1, since, sleepTick;
    private static int inputStep;
    private static String previous="";
    private static int refreshedFrames;

    static void rendered() {
        if (previous.endsWith("refresh") && inputStep>0) refreshedFrames++;
    }

    static void prepare(ServerPlayer host) {
        BalanceCheck.install(host,true,null,BalanceCheck.PACK,false);
        SmithCheck.install(host,true,null,SmithCheck.PACK,false);
        SmithCheck.checkLive(9);
    }

    private static void bed(ServerPlayer p,BlockPos head,boolean guest) {
        var w=p.serverLevel();
        p.setGameMode(GameType.SURVIVAL);
        PlayerState.setSouls(p,guest?120:100);
        p.getInventory().add(new ItemStack(guest ? Items.ELYTRA : Items.IRON_INGOT));
        var block=Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING,Direction.NORTH);
        w.setBlock(head.south(),block.setValue(BedBlock.PART,BedPart.FOOT),2);
        w.setBlock(head,block.setValue(BedBlock.PART,BedPart.HEAD),2);
        p.teleportTo(w,head.getX()+1.5,head.getY(),head.getZ()+.5,0,0);
        p.resetFallDistance();
        var result=p.startSleepInBed(head);
        expect(result.right().isPresent(),"sleep "+result);
    }

    static boolean tick(ServerPlayer host,ServerPlayer guest,Path folder) throws IOException {
        if (guest==null) return false;
        var w=host.serverLevel();
        int now=w.getServer().getTickCount();
        if (stage>=0) {
            expect(now-since<600,"balance duo timeout "+stage);
            if (!Files.exists(folder.resolve(GUEST[stage]+".ok")) || !Files.exists(folder.resolve(HOST[stage]+".ok"))) return false;
        }
        if (stage==0) {
            BlockPos pos=host.blockPosition().atY(192);
            for (var at:BlockPos.betweenClosed(pos.offset(-4,-1,-3),pos.offset(4,3,3)))
                w.setBlock(at,at.getY()<192?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
            w.setDayTime(14000);
            w.updateSkyBrightness();
            bed(host,pos.west(2),false);
            bed(guest,pos.east(1),true);
            sleepTick=now;
        }
        if (stage==1) {
            if (now-sleepTick<125) return false;
            expect(Souls.choosing(host) && Souls.choosing(guest),"sleep interrupted before repricing");
            BalanceCheck.install(host,true,BalanceCheck.REPRICE,BalanceCheck.SECOND,false);
            SmithCheck.install(host,false,null,dev.theancientsouls.workshop.WorkshopRules.DEFAULTS,false);
            SmithCheck.checkLive(6);
            System.out.println("TAS_DUO_BALANCE held="+(now-sleepTick)+" old=28 new=36");
        }
        if (stage==2) {
            expect(PlayerState.souls(host)==100 && PlayerState.souls(guest)==120,"unexpected charge on reload");
        }
        if (stage>=3) {
            expect(PlayerState.souls(host)==64 && PlayerState.souls(guest)==84 &&
                    PlayerState.skill(host,"defense")==2 && PlayerState.skill(guest,"attack")==2 &&
                    PlayerState.skill(host,"attack")==1 && PlayerState.skill(guest,"defense")==1,"mixed balances");
            expect(Milestone.SKILL.done(host) && Milestone.SKILL.done(guest)
                    && Milestone.IRON.done(host) && !Milestone.IRON.done(guest)
                    && Milestone.WING.done(guest) && !Milestone.WING.done(host),"shared guide records");
            if (stage==3) {
                host.stopSleepInBed(true,true);
                guest.stopSleepInBed(true,true);
            } else {
                expect(!host.isSleeping() && !guest.isSleeping() && !Souls.choosing(host) && !Souls.choosing(guest),"wake");
                System.out.println("TAS_DUO_BALANCE_OK host=64 guest=84 skills=2/2 forcedWake=true");
                return true;
            }
        }
        since=now;
        ++stage;
        Files.createFile(folder.resolve(HOST[stage]));
        Files.createFile(folder.resolve(GUEST[stage]));
        return false;
    }

    static boolean input(Minecraft mc,String name,boolean guest) {
        if (!name.equals(previous)) { inputStep=0; previous=name; }
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        String id=guest?"attack":"defense";
        if (name.endsWith("arrive")) {
            if(!Rules.client().equals(BalanceCheck.PACK) || mc.screen!=null) return false;
            if (!dev.theancientsouls.workshop.Workshop.current().equals(SmithCheck.PACK)) return false;
            SmithCheck.checkLive(9);
            System.out.println("TAS_DUO_SMITH level=9 guest="+guest);
            System.out.println("TAS_DUO_BALANCE login="+Rules.client().skillBase()+" guest="+guest);
            return true;
        }
        if (name.endsWith("choose")) {
            if(inputStep==0) {
                if(!(mc.screen instanceof InBedChatScreen)) return false;
                BalanceCheck.press(mc,"souls.title");
                inputStep++;
                return false;
            }
            if (PlayerState.souls(mc.player)!=(guest?120:100)) return false;
            BalanceCheck.press(mc,"souls.skill."+id);
            expect(BalanceCheck.button(mc,"souls.confirm").active,"initial price");
            return true;
        }
        if (name.endsWith("refresh")) {
            if(!Rules.client().equals(BalanceCheck.SECOND) ||
                    !dev.theancientsouls.workshop.Workshop.current().equals(dev.theancientsouls.workshop.WorkshopRules.DEFAULTS)) return false;
            SmithCheck.checkLive(6);
            System.out.println("TAS_DUO_SMITH level=6 guest="+guest);
            if (inputStep==0) {
                if (mc.screen.children().stream().noneMatch(widget -> widget instanceof net.minecraft.client.gui.components.Button b
                        && b.visible && !b.active && b.getMessage().getString().equals(net.minecraft.network.chat.Component
                        .translatable("souls.the_ancient_souls.reselect").getString()))) return false;
                inputStep++;
                return false;
            }
            // JEI reloads can produce several client ticks before a single new frame.
            if (refreshedFrames<3) return false;
            expect(mc.player.isSleeping() && !BalanceCheck.button(mc,"souls.reselect").active,"old skill price still valid");
            return DuoCheck.picture(mc,guest?"visitor_price":"host_price");
        }
        if (name.endsWith("buy")) {
            if(inputStep++==0) {
                BalanceCheck.press(mc,"souls.skill."+id);
                BalanceCheck.press(mc,"souls.confirm");
                return false;
            }
            return PlayerState.souls(mc.player)==(guest?84:64) && PlayerState.skill(mc.player,id)==2;
        }
        if (mc.player.isSleeping() || mc.screen!=null || ++inputStep<10) return false;
        expect(PlayerState.souls(mc.player)==(guest?84:64) && PlayerState.skill(mc.player,id)==2,"lost after wake");
        expect(Milestone.SKILL.done(mc.player) && Milestone.IRON.done(mc.player)!=guest
                && Milestone.WING.done(mc.player)==guest && !Milestone.PERK.done(mc.player),"wrong guide owner");
        System.out.println("TAS_DUO_GUIDE guest="+guest+" skill=true iron="+!guest+" wing="+guest);
        return true;
    }
}
