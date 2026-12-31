package dev.theancientsouls.check;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.combat.BattleHud;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.delve.DelveBoss;
import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.expedition.ExpeditionCharms;
import dev.theancientsouls.trauma.FieldMedicine;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Disposable arena. No client HUD injection. Only server combat, normal packets and live scene checks. */
final class BattleCheck {
    private enum Frame { DUAL, REGEN, FRENZY, STARS, WALL, HEAVY, PARRY, FAILURE, CLEAR, DELVE, REALM, MEDICINE }
    private static final Frame[] FRAMES=Frame.values();
    private static final boolean WIDE=Boolean.getBoolean("tas.mapWide");
    private static final String NAME="battle_"+(Boolean.getBoolean("tas.uiEnglish")?"en":"zh")+(WIDE?"_wide_":"_");
    private static int index, age, stable;
    private static boolean sampling, used;
    private static CompletableFuture<Integer> setup;
    private static CompletableFuture<Void> saved;
    private static CompletableFuture<Boolean> strike;
    private static BlockPos center;
    private static Mob previous;
    private static volatile boolean armed;
    private static net.minecraft.client.player.LocalPlayer firstBody;
    private static ServerPlayer firstServerBody;
    private static java.util.UUID mapWorld;
    private static CompletableFuture<Void> respawnStep;
    private static int life, oldTick;
    private static String state() {
        return "target="+BattleHud.subject()+" badges="+BattleHud.affixes()+" stars="+BattleHud.stars()
                +" phase2="+BattleHud.secondPhase()+" move="+BattleHud.move()+" heavy="+BattleHud.remaining("heavy")
                +" dodge="+BattleHud.remaining("dodge")+" parry="+BattleHud.remaining("parry")
                +" broken="+BattleHud.remaining("broken")+" tired="+BattleHud.remaining("tired")
                +" relief="+BattleHud.remaining("relief")+" pain="+BattleHud.remaining("pain")
                +" rime="+BattleHud.remaining("rime")+" detox="+BattleHud.remaining("detox");
    }

    static boolean tick(Minecraft mc) {
        if (index==FRAMES.length) return respawn(mc);
        if (mc.screen!=null || mc.getOverlay()!=null || mc.player.tickCount<35) return false;
        if (saved!=null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved=null;
            setup=null;
            age=stable=0;
            if (++index==FRAMES.length) return respawn(mc);
        }
        mc.getToasts().clear();
        var frame=FRAMES[index];
        expect(++age<280,"battle frame timeout "+frame+" "+state());
        if (setup==null) {
            if (index==0) {
                var win=mc.getWindow();
                expect(win.getGuiScaledWidth()==(WIDE?640:320) && win.getGuiScaledHeight()==(WIDE?360:240),"battle scale "+win.getGuiScaledWidth()+"x"+win.getGuiScaledHeight());
                mc.options.hideGui=false;
                NeoForge.EVENT_BUS.addListener(BattleCheck::render);
                NeoForge.EVENT_BUS.addListener(BattleCheck::shieldHit);
            }
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            setup=server.submit(()->prepare(server.getPlayerList().getPlayer(id),frame));
            return false;
        }
        if (!setup.isDone()) return false;
        int subject=setup.join();
        if (frame==Frame.HEAVY) {
            if (strike==null) {
                if (age<26 || mc.level.getEntity(subject)==null || !mc.player.onGround()) return false;
                var server=mc.getSingleplayerServer();
                var id=mc.player.getUUID();
                strike=server.submit(()->strike(server.getPlayerList().getPlayer(id)));
                return false;
            }
            if (!strike.isDone()) return false;
            expect(strike.join(),"real heavy or dodge failed");
        }
        if (frame==Frame.PARRY && !used) {
            if (age<18 || !(mc.player.getMainHandItem().getItem() instanceof net.minecraft.world.item.ShieldItem)) return false;
            used=true;
            armed=true;
            mc.options.keyUse.setDown(true);
            mc.gameMode.useItem(mc.player,InteractionHand.MAIN_HAND);
        }
        if (!matches(frame,subject)) {
            stable=0;
            return false;
        }
        if (++stable>=(index==0 ? 36 : frame==Frame.STARS || frame==Frame.REGEN || frame==Frame.FRENZY ? 9 : 2))
            sampling=true;
        return false;
    }

    private static boolean respawn(Minecraft mc) {
        expect(++age<420,"battle respawn timeout step="+life+" tick="+mc.player.tickCount+" "+state());
        if (respawnStep!=null) {
            if (!respawnStep.isDone()) return false;
            respawnStep.join();
            respawnStep=null;
        }
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        switch (life) {
            case 0 -> {
                firstBody=mc.player;
                mapWorld=PlayerState.mapWorld(mc.player);
                expect(mapWorld!=null && BattleHud.remaining("pain")>0,"no owner identity or patch before respawn");
                respawnStep=server.submit(()->{
                    var p=server.getPlayerList().getPlayer(id);
                    firstServerBody=p;
                    previous.discard();
                    p.setRespawnPosition(p.level().dimension(),center.north(3),0,true,false);
                    // The preceding patch scene intentionally disabled one leg. Restore it before dodging.
                    PlayerState.vitals(p).putFloat("hp_left_leg",8);
                    PlayerState.vitals(p).putFloat("stamina",100);
                    p.setOnGround(p.serverLevel().getBlockState(p.blockPosition().below()).isSolid());
                    oldTick=p.tickCount;
                    Combat.action(p,1);
                    expect(p.getDeltaMovement().horizontalDistanceSqr()>.1,"no pre-death dodge");
                });
                life++;
            }
            case 1 -> {
                if (BattleHud.remaining("dodge")==0) return false;
                System.out.println("TAS_BATTLE_BEFORE_DEATH tick="+oldTick+" "+state());
                respawnStep=server.submit(()->{
                    var p=server.getPlayerList().getPlayer(id);
                    expect(p==firstServerBody && p.tickCount-oldTick<10,"cooldown elapsed before death");
                    p.kill();
                    expect(!p.isAlive(),"failed to die");
                });
                life++;
            }
            case 2 -> {
                if (mc.player==firstBody || !mc.player.isAlive() || mc.screen!=null || mc.getOverlay()!=null
                        || !mc.player.onGround() || PlayerState.mapWorld(mc.player)==null || BattleHud.remaining("detox")==0)
                    return false;
                expect(mc.player.getId()==firstBody.getId() && mc.player.connection==firstBody.connection
                        && mapWorld.equals(PlayerState.mapWorld(mc.player)),"respawn changed connection or map identity");
                expect(BattleHud.remaining("dodge")==0 && BattleHud.remaining("pain")==0 && BattleHud.remaining("relief")==0
                        && BattleHud.subject()==0,"body timers survived death "+state());
                respawnStep=server.submit(()->{
                    var p=server.getPlayerList().getPlayer(id);
                    expect(p!=firstServerBody && p.getId()==firstServerBody.getId() && p.tickCount<oldTick
                            && mapWorld.equals(PlayerState.mapWorld(p)),"unexpected server replacement");
                    p.setOnGround(p.serverLevel().getBlockState(p.blockPosition().below()).isSolid());
                    Combat.action(p,1);
                    expect(p.getDeltaMovement().horizontalDistanceSqr()>.1,"old cooldown blocked replacement");
                });
                life++;
            }
            case 3 -> {
                if (BattleHud.remaining("dodge")==0) return false;
                life++;
            }
            case 4 -> {
                if (BattleHud.remaining("dodge")!=0) return false;
                expect(mc.player.connection==firstBody.connection && mapWorld.equals(PlayerState.mapWorld(mc.player))
                        && BattleHud.remaining("detox")>0,"new owner snapshot lost");
                System.out.println("TAS_BATTLE_RESPAWN_OK sameId="+mc.player.getId()+" oldTick="+oldTick
                        +" newTick="+mc.player.tickCount+" mapIdentity=true "+state());
                System.out.println("TAS_BATTLE_OK frames="+index+" privateTimers=true cover=true actualCasts=true");
                firstBody=null;
                firstServerBody=null;
                return true;
            }
            default -> throw new IllegalStateException("respawn step "+life);
        }
        return false;
    }

    private static boolean matches(Frame f,int target) {
        boolean observed=BattleHud.subject()==target;
        return switch(f) {
            case DUAL -> observed && BattleHud.affixes()==3;
            case REGEN -> observed && BattleHud.affixes()==5;
            case FRENZY -> observed && BattleHud.affixes()==8;
            case STARS -> observed && BattleHud.affixes()==16 && BattleHud.stars()>=1 && BattleHud.stars()<=5;
            case WALL -> BattleHud.subject()==0 && Minecraft.getInstance().level.getBlockState(center.north(2)).is(Blocks.STONE_BRICKS);
            case HEAVY -> BattleHud.remaining("heavy")>0 && BattleHud.remaining("dodge")>0;
            case PARRY -> BattleHud.remaining("parry")>0;
            case FAILURE -> BattleHud.remaining("tired")>0 && BattleHud.remaining("broken")>0;
            case CLEAR -> BattleHud.subject()==0 && BattleHud.remaining("heavy")+BattleHud.remaining("dodge")
                    +BattleHud.remaining("parry")+BattleHud.remaining("broken")+BattleHud.remaining("tired")==0;
            case DELVE -> observed && !BattleHud.secondPhase() && BattleHud.move().equals("fault");
            case REALM -> observed && BattleHud.secondPhase() && BattleHud.move().equals("pressure");
            case MEDICINE -> BattleHud.subject()==0 && BattleHud.remaining("pain")>BattleHud.remaining("relief")
                    && BattleHud.remaining("relief")>0 && BattleHud.remaining("rime")>0 && BattleHud.remaining("detox")>0;
        };
    }

    private static void render(RenderFrameEvent.Post event) {
        if (!sampling || saved!=null) return;
        sampling=false;
        var mc=Minecraft.getInstance();
        var frame=FRAMES[index];
        if (mc.screen!=null || mc.getOverlay()!=null || !matches(frame,setup.join())) return;
        if (frame==Frame.DELVE || frame==Frame.REALM) {
            try {
                var field=net.minecraft.client.gui.Gui.class.getDeclaredField("overlayMessageString");
                field.setAccessible(true);
                var overlay=(net.minecraft.network.chat.Component)field.get(mc.gui);
                if (overlay!=null && overlay.getContents() instanceof TranslatableContents text) {
                    String key=text.getKey();
                    expect(!key.startsWith("arts.the_ancient_souls.") && !key.startsWith("realm_arts.the_ancient_souls."),
                            "attack warning in action bar "+key);
                }
            } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        }
        if (frame==Frame.PARRY) mc.options.keyUse.setDown(false);
        String name=NAME+frame.name().toLowerCase(java.util.Locale.ROOT);
        System.out.println("TAS_BATTLE_FRAME "+name+" "+state());
        var done=new CompletableFuture<Void>();
        saved=done;
        Screenshot.grab(mc.gameDirectory,name+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents tr && tr.getKey().equals("screenshot.success")) done.complete(null);
            else done.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    private static void shieldHit(PlayerTickEvent.Post event) {
        if (!armed || !(event.getEntity() instanceof ServerPlayer p) || !p.isBlocking() || p.getTicksUsingItem()<6) return;
        armed=false;
        var arrow=EntityType.ARROW.create(p.serverLevel());
        arrow.setPos(p.position().add(0,1,1));
        arrow.setDeltaMovement(0,0,-2);
        p.hurt(p.damageSources().arrow(arrow,null),4);
    }

    private static boolean strike(ServerPlayer p) {
        float hp=previous.getHealth();
        Combat.action(p,0);
        Combat.action(p,1);
        return previous.getHealth()<hp && p.getDeltaMovement().horizontalDistanceSqr()>.1;
    }

    private static int prepare(ServerPlayer p, Frame f) {
        var level=p.serverLevel();
        expect(SaveCheck.WORLD_LABEL.equals(level.getServer().getWorldData().getLevelName()),"foreign save");
        if (center==null) {
            center=p.chunkPosition().getBlockAt(8,192,8);
            p.setGameMode(GameType.SURVIVAL);
            p.getInventory().clearContent();
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
            level.getGameRules().getRule(GameRules.RULE_ANNOUNCE_ADVANCEMENTS).set(false,level.getServer());
            level.setWeatherParameters(6000,0,false,false);
            level.setDayTime(4600);
            level.updateSkyBrightness();
            for(int x=-7;x<=7;x++) for(int z=-7;z<=7;z++) {
                boolean edge=Math.abs(x)==7 || Math.abs(z)==7;
                level.setBlockAndUpdate(center.offset(x,-1,z),(edge ? Blocks.CUT_COPPER :
                        (x*x+z*z)%3==0 ? Blocks.CRACKED_STONE_BRICKS : Blocks.STONE_BRICKS).defaultBlockState());
                for(int y=0;y<6;y++) {
                    boolean pillar=edge && x%3==0 && Math.abs(z)==7;
                    var block=pillar && y==4 ? Blocks.LANTERN : pillar && y<4 ? Blocks.CHISELED_STONE_BRICKS :
                            edge && y==0 ? Blocks.STONE_BRICK_WALL : Blocks.AIR;
                    level.setBlockAndUpdate(center.offset(x,y,z),block.defaultBlockState());
                }
            }
        }
        if (f==Frame.WALL || f==Frame.HEAVY) {
            for(int x=-1;x<=1;x++) for(int y=0;y<=3;y++)
                level.setBlockAndUpdate(center.offset(x,y,-2),(f==Frame.WALL?Blocks.STONE_BRICKS:Blocks.AIR).defaultBlockState());
            if (f==Frame.WALL) return previous.getId();
        }
        if (previous!=null) previous.discard();
        previous=null;
        p.stopUsingItem();
        var feet=center.north(4).getBottomCenter();
        var spawn=center.getBottomCenter();
        p.teleportTo(level,feet.x,feet.y,feet.z,0,6);
        p.setDeltaMovement(0,0,0);
        PlayerState.vitals(p).putFloat("stamina",100);
        switch(f) {
            case DUAL,REGEN,FRENZY,STARS -> {
                var enemy=EntityType.HUSK.create(level);
                enemy.setNoAi(true);
                enemy.moveTo(spawn.x,spawn.y,spawn.z,180,0);
                var kind=switch(f) {
                    case FRENZY -> Elites.Kind.FRENZY;
                    case STARS -> Elites.Kind.CHAMPION;
                    default -> Elites.Kind.VAMPIRE;
                };
                var second=f==Frame.DUAL ? Elites.Kind.WEBBER : f==Frame.REGEN ? Elites.Kind.REGENERATOR : Elites.Kind.NORMAL;
                try {
                    var apply=Elites.class.getDeclaredMethod("apply",Mob.class,Elites.Kind.class,Elites.Kind.class);
                    apply.setAccessible(true);
                    apply.invoke(null,enemy,kind,second);
                } catch(ReflectiveOperationException ex) { throw new IllegalStateException("elite fixture",ex); }
                previous=enemy;
            }
            case HEAVY -> {
                p.setItemInHand(InteractionHand.MAIN_HAND,Equipment.create("sword","iron"));
                PlayerState.setSkill(p,"attack",Equipment.level(p.getMainHandItem()));
                previous=EntityType.HUSK.create(level);
                previous.setNoAi(true);
                previous.moveTo(feet.x,feet.y,feet.z+2.45,180,0);
            }
            case PARRY -> p.setItemInHand(InteractionHand.MAIN_HAND,Equipment.assemble(Fittings.core("shield"),
                    new ItemStack(Items.STICK),new ItemStack(Items.STRING)));
            case FAILURE -> {
                var sword=Equipment.create("sword","iron");
                p.setItemInHand(InteractionHand.MAIN_HAND,sword);
                for (int i=0;i<8 && !Equipment.broken(sword);i++) sword.hurtAndBreak(4000,p,EquipmentSlot.MAINHAND);
                expect(Equipment.broken(sword),"weapon did not break");
                PlayerState.vitals(p).putFloat("stamina",0);
                p.setOnGround(level.getBlockState(p.blockPosition().below()).isSolid());
                Combat.action(p,1);
                expect(p.getDeltaMovement().horizontalDistanceSqr()==0,"dodge with no stamina");
            }
            case CLEAR -> p.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            case DELVE,REALM -> {
                var lord=DelveBoss.create(level,f==Frame.DELVE ? 1 : 4);
                lord.setHome(center);
                lord.moveTo(spawn.x,spawn.y,spawn.z,180,0);
                lord.setTarget(p);
                if (f==Frame.REALM) lord.setHealth(lord.getMaxHealth()*.4f);
                previous=lord;
            }
            case MEDICINE -> {
                var state=PlayerState.vitals(p);
                state.putFloat("hp_left_leg",0);
                var patch=FieldMedicine.PAIN_PATCH.toStack();
                p.setItemInHand(InteractionHand.MAIN_HAND,patch);
                patch.use(level,p,InteractionHand.MAIN_HAND);
                expect(dev.theancientsouls.trauma.MedicalSupplies.usesLeft(patch)==2,"patch not used");
                Accessories.replace(p,Accessories.encode(p,List.of(ItemStack.EMPTY,ItemStack.EMPTY,
                        ExpeditionCharms.RIME.toStack(),Accessories.ANTIDOTE_RING.toStack(),ItemStack.EMPTY)));
                Accessories.refresh(p);
                p.addEffect(new MobEffectInstance(MobEffects.POISON,200));
                previous=EntityType.HUSK.create(level);
                previous.setNoAi(true);
                previous.moveTo(feet.x,feet.y,feet.z+2.4,180,0);
            }
            default -> throw new IllegalArgumentException(f.name());
        }
        if (previous==null) return 0;
        previous.setPersistenceRequired();
        previous.setYBodyRot(180);
        previous.setYHeadRot(180);
        expect(level.addFreshEntity(previous),"failed to add battle actor");
        if (f==Frame.MEDICINE) {
            p.invulnerableTime=0;
            expect(p.hurt(level.damageSources().mobAttack(previous),2),"no real charm hit");
        }
        return previous.getId();
    }
}
