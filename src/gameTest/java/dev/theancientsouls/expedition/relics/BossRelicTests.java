package dev.theancientsouls.expedition.relics;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.curse.compass.ImmortalCompass;
import dev.theancientsouls.enchant.EnchantmentGrid;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.SoulSeals;
import dev.theancientsouls.expedition.WitherSpoils;
import dev.theancientsouls.expedition.WorldPressure;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.expedition.relics.BossRelics.Form.*;
import static net.minecraft.world.item.Items.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class BossRelicTests {
    private static final String BATCH="boss_relics";

    private static void craft(GameTestHelper t,BossRelics.Form form,Item... slots) {
        var level=t.getLevel();
        var grid=CraftingInput.of(3,3,Arrays.stream(slots).map(Item::getDefaultInstance).toList());
        var recipe=level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,grid,level).orElseThrow().value();
        var item=recipe.assemble(grid,level.registryAccess());
        t.assertTrue(item.is(form.item.get()) && item.getCount()==1 && !item.isStackable()
                && WitherSpoils.source(item)==null,"bad relic recipe "+form);
        var user=t.makeMockPlayer(GameType.SURVIVAL);
        user.setItemInHand(InteractionHand.MAIN_HAND,item);
        var result=item.use(level,user,InteractionHand.MAIN_HAND);
        t.assertTrue(result.getResult().consumesAction() && result.getObject().isEmpty()
                && user.getOffhandItem().is(form.item.get()) && !user.getCooldowns().isOnCooldown(form.item.get()),
                "main-hand use did not equip "+form);
    }

    @GameTest(template="empty",batch=BATCH)
    public static void fourRelicRecipesAndSlots(GameTestHelper t) {
        craft(t,FORK,COPPER_INGOT,AIR,COPPER_INGOT,AIR,ImmortalCompass.RESONANCE.get(),AIR,AIR,STICK,AIR);
        craft(t,CASKET,BONE,GOLD_NUGGET,BONE,BONE,WitherSpoils.WITHER_MARROW.get(),BONE,BONE,BONE,BONE);
        craft(t,FAN,MAGMA_CREAM,WitherSpoils.INFERNAL_HEART.get(),MAGMA_CREAM,AIR,BLAZE_ROD,AIR,AIR,BLAZE_ROD,AIR);
        craft(t,MIRROR,AIR,PURPUR_BLOCK,AIR,ENDER_PEARL,WitherSpoils.VOID_LENS.get(),ENDER_PEARL,AIR,PURPUR_BLOCK,AIR);
        t.succeed();
    }

    private static boolean use(Player p,BossRelics.Form form) {
        var item=form.item.toStack();
        p.setItemInHand(InteractionHand.OFF_HAND,item);
        return item.use(p.level(),p,InteractionHand.OFF_HAND).getResult().consumesAction();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void fourRelicEffectsAndCooldowns(GameTestHelper t) {
        var level=t.getLevel();
        var c=t.absolutePos(new BlockPos(16,4,16)).atY(140);
        var p=t.makeMockPlayer(GameType.SURVIVAL);
        p.setPos(c.getBottomCenter());
        var near=EntityType.ZOMBIE.create(level);
        var far=EntityType.ZOMBIE.create(level);
        var animal=EntityType.COW.create(level);
        near.setPos(c.east(7).getBottomCenter());
        far.setPos(c.west(13).getBottomCenter());
        animal.setPos(c.south(3).getBottomCenter());
        var group=List.of(near,far,animal);
        try {
            for (var mob:group) {
                mob.setNoAi(true);
                t.assertTrue(level.addFreshEntity(mob),"spawn");
            }
            t.assertTrue(use(p,FORK) && near.hasEffect(MobEffects.GLOWING)
                    && !far.hasEffect(MobEffects.GLOWING) && !animal.hasEffect(MobEffects.GLOWING),"fork radius");
            t.assertTrue(!use(p,CASKET) && !p.getCooldowns().isOnCooldown(CASKET.item.get()),"wasted cure");
            p.addEffect(new MobEffectInstance(MobEffects.WITHER,100));
            p.addEffect(new MobEffectInstance(MobEffects.POISON,100));
            p.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,100));
            t.assertTrue(use(p,CASKET) && !p.hasEffect(MobEffects.WITHER) && !p.hasEffect(MobEffects.POISON)
                    && p.hasEffect(MobEffects.WEAKNESS),"wrong cure");
            p.igniteForSeconds(4);
            t.assertTrue(use(p,FAN) && !p.isOnFire() && p.getEffect(MobEffects.FIRE_RESISTANCE).getDuration()==160,
                    "fan did not protect");
            p.addEffect(new MobEffectInstance(MobEffects.LEVITATION,200));
            t.assertTrue(use(p,MIRROR) && !p.hasEffect(MobEffects.LEVITATION)
                    && p.getEffect(MobEffects.SLOW_FALLING).getDuration()==120
                    && p.getEffect(MobEffects.MOVEMENT_SPEED).getAmplifier()==1,"mirror effects");
            for (var form:BossRelics.Form.values()) t.assertTrue(p.getCooldowns().isOnCooldown(form.item.get())
                    && !use(p,form),"fresh copy reset cooldown "+form);
        } finally {
            group.forEach(Entity::discard);
        }
        t.succeed();
    }

    private static float received(Player p,DamageSource source) {
        var event=new LivingIncomingDamageEvent(p,new DamageContainer(source,10));
        BossRelics.dampen(event);
        return event.getAmount();
    }

    private static ItemStack assemble(ItemStack plate) {
        return EquipmentTemplate.CHESTPLATE.assemble(List.of(plate,STICK.getDefaultInstance(),STRING.getDefaultInstance()));
    }

    private static float sonicLoss(GameTestHelper t,DamageSource source,ItemStack armor) {
        var target=t.makeMockPlayer(GameType.SURVIVAL);
        target.setPos(t.absolutePos(new BlockPos(16,4,16)).atY(145).getBottomCenter());
        target.setItemSlot(EquipmentSlot.CHEST,armor);
        float before=target.getHealth();
        t.assertTrue(target.hurt(source,6),"sonic boom rejected");
        return before-target.getHealth();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void wardenLootAndDampening(GameTestHelper t) {
        var level=t.getLevel();
        var at=t.absolutePos(new BlockPos(16,4,16)).atY(145);
        var area=new AABB(at).inflate(6);
        var rune=level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(BossRelics.WARD);
        var profile=new GameProfile(UUID.randomUUID(),"WardenRelics");
        var cookie=new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
        var connection=new Connection(PacketFlow.SERVERBOUND);
        var channel=new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var p=new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
        level.getServer().getPlayerList().placeNewPlayer(connection,p,cookie);
        try (var pressure=new DelveBattlePressure(level)) {
            p.setGameMode(GameType.SURVIVAL);
            p.setPos(at.east(3).getBottomCenter());
            var sources=level.damageSources();
            for (int round=0;round<2;round++) {
                var mob=EntityType.WARDEN.create(level);
                mob.setPos(at.getBottomCenter());
                t.assertTrue(level.addFreshEntity(mob) && mob.hurt(sources.playerAttack(p),10000)
                        && mob.isDeadOrDying(),"warden fight");
                mob.discard();
                int materials=0,books=0;
                for (var drop:level.getEntitiesOfClass(ItemEntity.class,area)) {
                    var stack=drop.getItem();
                    if (stack.is(ImmortalCompass.RESONANCE.get())) materials+=stack.getCount();
                    if (stack.is(ENCHANTED_BOOK) && EnchantmentHelper.getEnchantmentsForCrafting(stack).getLevel(rune)==1)
                        books+=stack.getCount();
                    t.assertTrue(!stack.is(SoulSeals.forDimension(Level.OVERWORLD)),"warden seal");
                }
                t.assertTrue(materials==round+1 && books==round+1 && WorldPressure.bossCount(level)==1,
                        "wrong first or repeat reward "+materials+"/"+books);
            }
            // Vanilla armor is disabled by GearPolicy. Socket the rune on the plate before assembly.
            var plate=Fittings.core("diamond_chestplate");
            var plain=assemble(plate.copy());
            plate.enchant(rune,1);
            var grid=EnchantmentGrid.layout(plate,plate.getTagEnchantments());
            t.assertTrue(grid!=null && EnchantmentGrid.save(plate,grid),"dampening grid rejected");
            var armor=assemble(plate);
            t.assertTrue(!plain.isEmpty() && !armor.isEmpty() && armor.getEnchantmentLevel(rune)==1,
                    "dampening lost in assembly");
            var sonic=sources.sonicBoom(EntityType.WARDEN.create(level));
            p.setItemSlot(EquipmentSlot.OFFHAND,armor);
            t.assertTrue(received(p,sonic)==10,"offhand armor worked");
            p.setItemSlot(EquipmentSlot.OFFHAND,ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.CHEST,armor);
            float boom=received(p,sonic),blast=received(p,sources.explosion(null,null)),fall=received(p,sources.fall());
            t.assertTrue(Math.abs(boom-7.2f)<.001f && Math.abs(blast-7.2f)<.001f && fall==10,
                    "dampening sonic="+boom+" blast="+blast+" fall="+fall);
            float base=sonicLoss(t,sonic,plain),protectedLoss=sonicLoss(t,sonic,armor.copy());
            t.assertTrue(base>0 && Math.abs(protectedLoss-.72f*base)<.001f,
                    "actual sonic loss plain="+base+" dampened="+protectedLoss);
        } finally {
            p.disconnect();
            level.getServer().getPlayerList().remove(p);
            channel.finishAndReleaseAll();
            level.getEntitiesOfClass(Entity.class,area,e->e.getType()==EntityType.WARDEN || e instanceof ItemEntity
                    || e instanceof dev.theancientsouls.souls.SoulOrb).forEach(Entity::discard);
        }
        t.succeed();
    }
}
