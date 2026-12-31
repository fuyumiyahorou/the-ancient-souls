package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;

import dev.theancientsouls.end.dragon.DragonBattle;
import dev.theancientsouls.end.dragon.DragonRelics;
import dev.theancientsouls.expedition.SoulSeals;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.feature.SpikeFeature;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;

/** Fresh disposable FIELD save only. No replacement fight manager, skipped animation or generated test gateway. */
final class DragonRitualCheck {
    private static CompletableFuture<Boolean> pending;
    private static int step,round,gate,watch;
    private static UUID first;
    private static long last=-1,entered,pickupUntil;
    private static BlockPos podium,gateway;
    private static boolean walking;
    private static final BlockPos LOOKOUT=new BlockPos(11,85,11);

    static boolean tick(Minecraft mc) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            if (pending.join()) return true;
        }
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=server.submit(()->run(server.getPlayerList().getPlayer(id)));
        return false;
    }

    private static void jump(ServerPlayer p,ServerLevel level,BlockPos position) {
        p.teleportTo(level,position.getX()+.5,position.getY()+.1,position.getZ()+.5,120,25);
        p.getAbilities().invulnerable=true;
        p.getAbilities().mayfly=true;
        p.getAbilities().flying=true;
        p.onUpdateAbilities();
        p.setPortalCooldown(0);
        p.fallDistance=0;
    }

    private static void next(int stage,String detail) {
        System.out.println("TAS_DRAGON_RITUAL round="+round+" step="+step+" ticks="+(last-entered)+" "+detail);
        step=stage;
        entered=last;
    }

    private static int count(ServerLevel level,ServerPlayer p,Item item) {
        int found=p.getInventory().countItem(item);
        for (var e:level.getEntitiesOfClass(ItemEntity.class,new AABB(-140,0,-140,140,220,140)))
            if (e.getItem().is(item)) found+=e.getItem().getCount();
        return found;
    }

    private static int crystals(ServerLevel end) {
        int n=0;
        for (var spike:SpikeFeature.getSpikesForLevel(end))
            n+=end.getEntitiesOfClass(EndCrystal.class,spike.getTopBoundingBox(),EndCrystal::isAlive).size();
        return n;
    }

    private static boolean run(ServerPlayer p) {
        if (p==null) return false;
        var server=p.serverLevel().getServer();
        var end=server.getLevel(Level.END);
        var fight=end.getDragonFight();
        long now=server.overworld().getGameTime();
        if (last==now) return false;
        last=now;
        if (++watch%100==0) System.out.println("TAS_DRAGON_RITUAL_WAIT stage="+step+" elapsed="+(now-entered)
                +" pos="+p.blockPosition()+" dimension="+p.level().dimension().location());
        expect(step==0 || now-entered<=1600,"dragon ritual stalled step="+step+" round="+round);
        var uuid=fight.getDragonUUID();
        var dragon=uuid!=null && end.getEntity(uuid) instanceof EnderDragon d ? d : null;
        switch (step) {
            case 0 -> {
                expect("dragonritual".equals(System.getProperty("tas.saveCheck")) && !Boolean.getBoolean("tas.fieldAudit")
                        && SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName())
                        && server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).normalize()
                        .getFileName().toString().startsWith("tas-dragonritual-"),"not a fresh dragon fixture");
                expect(p.level().dimension()==Level.OVERWORLD && !fight.hasPreviouslyKilledDragon() && uuid==null,"old fight");
                p.setGameMode(GameType.SURVIVAL);
                end.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(true,server);
                jump(p,end,LOOKOUT);
                next(1,"enter End");
            }
            case 1 -> {
                if (dragon==null || !DragonBattle.active(dragon) || crystals(end)<10 || dragon.tickCount<20) return false;
                expect(DragonBattle.phase(dragon)==1 && (round==0 || !first.equals(uuid)),"stale dragon identity");
                if (round==0) first=uuid;
                var gateways=fight.saveData().gateways().orElseThrow();
                gate=gateways.getLast();
                expect(gateways.size()==20-round,"unexpected gateway count");
                var marker=dragon.getPersistentData().getCompound("the_ancient_souls:guardian_oath");
                expect(marker.getInt("Clock")>0 || marker.getInt("Mode")!=0,"AI hook not running");
                float before=dragon.getHealth();
                dragon.hurt(dragon.head,end.damageSources().playerAttack(p),dragon.getMaxHealth()*.8f);
                expect(DragonBattle.phase(dragon)==2 && dragon.getHealth()<before,"crystal-protected hit missed");
                next(2,"spawn "+uuid+" crystals="+crystals(end)+" before="+before+" after="+dragon.getHealth());
            }
            case 2 -> {
                expect(dragon!=null,"dragon vanished before landing");
                var stats=dragon.getPersistentData().getCompound("the_ancient_souls:guardian_oath");
                if (stats.getInt("Mode")!=2 || stats.getInt("Clock")<12) return false;
                walking=true;
                dragon.hurt(dragon.head,end.damageSources().playerAttack(p),Math.max(1,(dragon.getHealth()-dragon.getMaxHealth()*.17f)/.6f));
                expect(DragonBattle.phase(dragon)==3 && dragon.isAlive(),"ground phase threshold");
                next(3,"landed at "+dragon.blockPosition()+" health="+dragon.getHealth());
            }
            case 3 -> {
                expect(dragon!=null,"dragon vanished before finish");
                var stats=dragon.getPersistentData().getCompound("the_ancient_souls:guardian_oath");
                if (now-entered<16 || round==0 && (stats.getInt("Mode")!=0 || stats.getInt("Clock")<60)) return false;
                expect(walking && DragonBattle.phase(dragon)==3,"healing regressed phase");
                dragon.hurt(dragon.head,end.damageSources().playerAttack(p),10000);
                next(4,"fatal blow "+dragon.getPhaseManager().getCurrentPhase().getPhase());
            }
            case 4 -> {
                if (!fight.saveData().dragonKilled() || dragon!=null) return false;
                podium=fight.saveData().exitPortalLocation().orElseThrow();
                double angle=2*(-Math.PI+Math.PI/20*gate);
                gateway=new BlockPos(Mth.floor(96*Math.cos(angle)),75,Mth.floor(96*Math.sin(angle)));
                expect(end.getBlockState(podium.north()).is(Blocks.END_PORTAL)
                        && end.getBlockState(gateway).is(Blocks.END_GATEWAY),"missing gateway or portal");
                expect(fight.saveData().gateways().orElseThrow().size()==19-round,"multiple gateway payouts");
                int seals=count(end,p,SoulSeals.forDimension(Level.END));
                int scales=count(end,p,DragonRelics.SCALE.get());
                expect(seals==round+1 && scales>=3*(round+1) && scales<=5*(round+1),
                        "duplicate or missing rewards seals="+seals+" scales="+scales);
                next(round==0?5:10,"portal="+podium+" gateway="+gateway+" seals="+seals+" scales="+scales);
            }
            case 5 -> {
                p.seenCredits=true;
                jump(p,end,podium.north());
                next(6,"use central portal");
            }
            case 6 -> {
                if (p.level().dimension()!=Level.OVERWORLD) return false;
                next(7,"returned to Overworld via vanilla portal");
            }
            case 7 -> {
                if (now-entered<12) return false;
                jump(p,end,gateway);
                next(8,"use gateway");
            }
            case 8 -> {
                if (p.level()!=end || p.position().horizontalDistanceSqr()<700*700) return false;
                next(9,"outer island arrival "+p.blockPosition());
                jump(p,end,LOOKOUT);
            }
            case 9 -> {
                if (now-entered<24 || !end.isPositionEntityTicking(podium)) return false;
                // Vanilla checks even XP orbs and dropped loot. Walk the real player onto a blocked socket
                // to collect the drops before placing anything. Do not remove entities or replace portal blocks.
                if (now<pickupUntil) return false;
                if (pickupUntil!=0) {
                    jump(p,end,LOOKOUT);
                    pickupUntil=0;
                    return false;
                }
                for (var direction:Direction.Plane.HORIZONTAL) {
                    var base=podium.relative(direction,3);
                    expect(end.getBlockState(base).is(Blocks.BEDROCK) && end.isEmptyBlock(base.above()),
                            "invalid crystal socket "+base+" "+end.getBlockState(base)+" top="+end.getBlockState(base.above()));
                    var volume=new AABB(base.above()).expandTowards(0,1,0);
                    var occupants=end.getEntities(null,volume);
                    if (occupants.isEmpty()) continue;
                    System.out.println("TAS_DRAGON_RITUAL socket="+base+" blocked by="+occupants);
                    if (occupants.stream().anyMatch(e->e instanceof ItemEntity
                            || e instanceof net.minecraft.world.entity.ExperienceOrb)) {
                        jump(p,end,base.above());
                        pickupUntil=now+20;
                    }
                    return false;
                }
                p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.END_CRYSTAL,4));
                for (var direction:Direction.Plane.HORIZONTAL) {
                    var base=podium.relative(direction,3);
                    var hit=new BlockHitResult(base.getCenter().add(0,.5,0),Direction.UP,base,false);
                    expect(Items.END_CRYSTAL.useOn(new UseOnContext(p,InteractionHand.MAIN_HAND,hit)).consumesAction(),
                            "vanilla crystal placement failed at "+base);
                }
                expect(p.getMainHandItem().isEmpty() && !end.getBlockState(podium.north()).is(Blocks.END_PORTAL),
                        "ritual did not close portal");
                round++;
                walking=false;
                next(1,"four vanilla crystals placed");
            }
            case 10 -> {
                if (now-entered<25) return false;
                expect(count(end,p,SoulSeals.forDimension(Level.END))==2,"late duplicate seal");
                next(11,"both fights complete");
                return true;
            }
            default -> throw new IllegalStateException("unexpected ritual state "+step);
        }
        return false;
    }
}
