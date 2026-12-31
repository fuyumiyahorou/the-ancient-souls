package dev.theancientsouls.combat;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.Honing;
import dev.theancientsouls.materials.AssemblyInputs;
import dev.theancientsouls.trauma.Trauma;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PrecisionBlockTests {
    private static final class Defender extends ServerPlayer {
        Defender(GameTestHelper t,GameProfile profile,CommonListenerCookie cookie) {
            super(t.getLevel().getServer(),t.getLevel(),profile,cookie.clientInformation());
        }
        void raise(int ticks) {
            stopUsingItem();
            startUsingItem(InteractionHand.MAIN_HAND);
            for(int i=0;i<ticks && isUsingItem();i++) updateUsingItem(getUseItem());
        }
        float hit() {
            invulnerableTime=0;
            setYRot(0);
            setYHeadRot(0);
            var arrow=EntityType.ARROW.create(level());
            arrow.setPos(position().add(0,1,1));
            arrow.setDeltaMovement(0,0,-2);
            float before=Combat.stamina(this);
            hurt(damageSources().arrow(arrow,null),4);
            return before-Combat.stamina(this);
        }
    }

    @GameTest(template="empty",timeoutTicks=140)
    public static void firstBlockWindowCooldownAndSpecialty(GameTestHelper t) {
        var profile=new GameProfile(UUID.randomUUID(),"tas-precise");
        var cookie=CommonListenerCookie.createInitial(profile,false);
        var p=new Defender(t,profile,cookie);
        var players=t.getLevel().getServer().getPlayerList();
        var connection=new Connection(PacketFlow.SERVERBOUND);
        var channel=new EmbeddedChannel(connection);
        players.placeNewPlayer(connection,p,cookie);
        p.setGameMode(GameType.SURVIVAL);
        t.setBlock(2,0,2,Blocks.STONE);
        p.setPos(t.absolutePos(new BlockPos(2,1,2)).getBottomCenter());
        p.getInventory().clearContent();
        PlayerState.setSkill(p,"defense",32);
        t.runAfterDelay(65,()->{
            var chimes=new int[1];
            Consumer<PlayLevelSoundEvent.AtPosition> listener=e->{
                if (e.getLevel()==p.level() && e.getSound()!=null && e.getSound().value()==SoundEvents.AMETHYST_BLOCK_CHIME)
                    chimes[0]++;
            };
            NeoForge.EVENT_BUS.addListener(PlayLevelSoundEvent.AtPosition.class,listener);
            try {
                var shield=Equipment.assemble(Fittings.core("shield"),new ItemStack(Items.STICK),new ItemStack(Items.STRING));
                p.setItemInHand(InteractionHand.MAIN_HAND,shield);
                p.raise(4);
                t.assertTrue(!p.isBlocking(),"startup skipped");
                p.raise(5);
                float first=p.hit(),held=p.hit();
                t.assertTrue(first==0 && held==8 && Trauma.hp(p,1)==12,"refund cap / held "+first+"/"+held);
                p.stopUsingItem();
                var cow=EntityType.COW.create(p.level());
                float health=cow.getHealth();
                cow.hurt(p.damageSources().playerAttack(p),4);
                t.assertTrue(health-cow.getHealth()==5,"missing counter");
                cow.invulnerableTime=0;
                cow.hurt(p.damageSources().playerAttack(p),4);
                t.assertTrue(health-cow.getHealth()==9,"counter applied twice");
                p.tickCount+=19;
                p.raise(5);
                t.assertTrue(p.hit()==8,"re-raise ignored cooldown");
                p.tickCount++;
                p.raise(10);
                t.assertTrue(p.hit()==-1,"last precise tick or refund");
                p.tickCount+=20;
                p.raise(11);
                t.assertTrue(p.hit()==8,"late precision");
                p.stopUsingItem();
                p.tickCount+=20;
                cow=EntityType.COW.create(p.level());
                health=cow.getHealth();
                cow.hurt(p.damageSources().playerAttack(p),4);
                t.assertTrue(health-cow.getHealth()==4,"expired counter applied");
                for(int i=0;i<20;i++) shield.hurtAndBreak(1,p,EquipmentSlot.MAINHAND);
                var parts=Equipment.parts(shield);
                parts.set(0,Honing.preview(parts.getFirst(),Honing.Improvement.SPECIALIZE).result());
                p.setItemInHand(InteractionHand.MAIN_HAND,Equipment.withParts(shield,parts));
                p.raise(6);
                t.assertTrue(Math.abs(p.hit()+1.32)<.001 && Math.abs(p.hit()-7.36)<.001,"shield specialty cost");
                PlayerState.vitals(p).putFloat("stamina",0);
                p.raise(6);
                t.assertTrue(!p.isBlocking(),"empty stamina raised shield");
                t.assertTrue(chimes[0]==3,"wrong number of precise block cues "+chimes[0]);
            } finally {
                NeoForge.EVENT_BUS.unregister(listener);
                p.disconnect();
                players.remove(p);
                channel.finishAndReleaseAll();
            }
            t.succeed();
        });
    }

    @GameTest(template="empty")
    public static void soundsOnlyOnSuccessfulMoves(GameTestHelper t) {
        var p=new net.neoforged.neoforge.common.util.FakePlayer(t.getLevel(),new GameProfile(UUID.randomUUID(),"tas-hit-cue")) {
            void ready() { tickCount+=30; attackStrengthTicker=60; }
        };
        p.setGameMode(GameType.SURVIVAL);
        PlayerState.setSkill(p,"attack",32);
        p.setPos(t.absolutePos(new BlockPos(1,1,1)).getBottomCenter());
        p.setYRot(0);
        p.setXRot(14);
        p.setOnGround(true);
        var sword=Equipment.create("sword","iron");
        p.setItemSlot(EquipmentSlot.MAINHAND,sword);
        sword.forEachModifier(EquipmentSlot.MAINHAND,(key,mod)->p.getAttribute(key).addOrUpdateTransientModifier(mod));
        var cow=t.spawn(EntityType.COW,1,1,3);
        cow.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(200);
        cow.setHealth(200);
        var cues=new java.util.ArrayList<String>();
        Consumer<PlayLevelSoundEvent.AtPosition> listener=e->{
            if (e.getLevel()!=p.level() || e.getSound()==null) return;
            var sound=e.getSound().value();
            if (sound==SoundEvents.PLAYER_ATTACK_SWEEP && e.getOriginalPitch()==1.35f) cues.add("finish");
            if (sound==SoundEvents.PLAYER_ATTACK_STRONG && e.getOriginalPitch()==.65f) cues.add("heavy");
            if (sound==SoundEvents.BREEZE_JUMP) cues.add("dodge");
            if (sound==SoundEvents.ITEM_BREAK && e.getOriginalPitch()==.8f) cues.add("breach");
        };
        NeoForge.EVENT_BUS.addListener(PlayLevelSoundEvent.AtPosition.class,listener);
        try {
            for(int i=0;i<3;i++) {
                p.ready();
                cow.invulnerableTime=0;
                cow.setPos(t.absolutePos(new BlockPos(1,1,3)).getBottomCenter());
                p.attack(cow);
            }
            p.ready();
            cow.invulnerableTime=0;
            Combat.action(p,0);
            Combat.action(p,0);
            var mace=Equipment.assemble(Fittings.core("mace"),new ItemStack(Items.STICK),new ItemStack(Items.STRING));
            mace.enchant(p.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                    .getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.BREACH),1);
            p.setItemSlot(EquipmentSlot.MAINHAND,mace);
            cow.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).setBaseValue(18);
            cow.invulnerableTime=0;
            cow.hurt(p.damageSources().playerAttack(p),5);
            Combat.action(p,1);
            Combat.action(p,1);
            t.assertTrue(cues.equals(List.of("finish","heavy","breach","dodge")),"combat cues "+cues);
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
            cow.discard();
        }
        t.succeed();
    }

    @GameTest(template="empty")
    public static void strideRateRespectsDelay(GameTestHelper t) {
        var p=AssemblyInputs.artisan(t,"tas-stride");
        p.setGameMode(GameType.SURVIVAL);
        var empty=ItemStack.EMPTY;
        Accessories.replace(p,Accessories.encode(p,List.of(empty,empty,empty,empty,Accessories.STRIDE_RING.toStack())));
        var rules=Rules.server();
        var tick=new PlayerTickEvent.Post(p);
        Combat.spend(p,100);
        for(int i=1;i<rules.regenDelayTicks();i++) {
            p.tickCount++;
            Combat.tick(tick);
            t.assertTrue(Combat.stamina(p)==0,"ring bypassed delay");
        }
        for(int i=0;i<20;i++) { p.tickCount++; Combat.tick(tick); }
        t.assertTrue(Combat.stamina(p)==rules.regenPerSecond()+2,"unexpected ring recovery");
        Accessories.replace(p,new net.minecraft.nbt.CompoundTag());
        float before=Combat.stamina(p);
        for(int i=0;i<20;i++) { p.tickCount++; Combat.tick(tick); }
        t.assertTrue(Combat.stamina(p)==before+rules.regenPerSecond(),"ring bonus lingered");
        t.succeed();
    }
}
