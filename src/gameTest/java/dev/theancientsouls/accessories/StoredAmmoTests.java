package dev.theancientsouls.accessories;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.trauma.CareSession;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.SpectralArrow;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ArrowLooseEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.accessories.Accessories.*;
import static net.minecraft.world.InteractionHand.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class StoredAmmoTests {
    private static ItemStack equip(ServerPlayer p, boolean crossbow, boolean enchanted) {
        PlayerState.setSkill(p, "agility", 25);
        var core = Fittings.core(crossbow ? "crossbow" : "bow");
        if (enchanted) core.enchant(p.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(crossbow ? Enchantments.MULTISHOT : Enchantments.INFINITY),1);
        var weapon=Equipment.assemble(core,new ItemStack(Items.STICK),new ItemStack(Items.STRING));
        p.setItemInHand(MAIN_HAND,weapon);
        return weapon;
    }

    private static ItemStack tipped() {
        var item=PotionContents.createItemStack(Items.TIPPED_ARROW,Potions.POISON);
        item.set(DataComponents.CUSTOM_NAME,Component.literal("Venom"));
        return item;
    }

    private static void load(ServerPlayer p,ItemStack pack,ItemStack belt) {
        var bag=TRAVEL_PACK.toStack();
        var pouch=POUCH_BELT.toStack();
        AccessoriesMenu.store(bag,List.of(new ItemStack(Items.FIREWORK_ROCKET,2),ItemStack.EMPTY,pack));
        AccessoriesMenu.store(pouch,List.of(belt));
        replace(p,encode(p,List.of(bag,pouch,ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY)));
    }

    private static void release(ServerPlayer p, ItemStack weapon, int charge) {
        weapon.getItem().releaseUsing(weapon,p.level(),p,weapon.getUseDuration(p)-charge);
        p.stopUsingItem();
    }

    private static List<AbstractArrow> arrows(ServerPlayer p) {
        return p.serverLevel().getEntitiesOfClass(AbstractArrow.class,p.getBoundingBox().inflate(3),a->a.getOwner()==p);
    }

    @GameTest(template="empty",batch="stored_ammo")
    public static void prioritiesCancelAndFinalArrow(GameTestHelper t) {
        var p=CareSession.join(t);
        try {
            var bow=equip(p,false,false);
            load(p,tipped(),new ItemStack(Items.SPECTRAL_ARROW));
            var original=saved(p);
            p.getInventory().setItem(9,new ItemStack(Items.ARROW,2));
            p.setItemInHand(OFF_HAND,new ItemStack(Items.SPECTRAL_ARROW));
            t.assertTrue(p.getProjectile(bow)==p.getOffhandItem(),"hand priority");
            p.setItemInHand(OFF_HAND,ItemStack.EMPTY);
            t.assertTrue(p.getProjectile(bow)==p.getInventory().getItem(9),"inventory priority");
            release(p,bow,20);
            t.assertTrue(p.getInventory().getItem(9).getCount()==1 && unchanged(p,original),"loose arrow debited storage");
            var control=arrows(p).getFirst();
            var damage=control.getBaseDamage();
            control.discard();
            p.getInventory().setItem(9,ItemStack.EMPTY);
            t.assertTrue(ItemStack.matches(p.getProjectile(bow),tipped())
                    && bow.getItem().use(p.level(),p,MAIN_HAND).getResult().consumesAction(),"no stored bow nock");
            p.stopUsingItem();
            release(p,bow,1);
            Consumer<ArrowLooseEvent> cancel=e->{ if (e.getEntity()==p) e.setCanceled(true); };
            NeoForge.EVENT_BUS.addListener(ArrowLooseEvent.class,cancel);
            try { release(p,bow,20); }
            finally { NeoForge.EVENT_BUS.unregister(cancel); }
            t.assertTrue(unchanged(p,original) && arrows(p).isEmpty(),"canceled or short draw spent an arrow");
            release(p,bow,20);
            var shot=arrows(p).getFirst();
            t.assertTrue(ItemStack.matches(shot.getPickupItemStackOrigin(),tipped()) && shot.getBaseDamage()==damage
                    && p.getProjectile(bow).is(Items.SPECTRAL_ARROW),"tipped arrow changed or belt not selected");
            shot.discard();
            release(p,bow,20);
            t.assertTrue(arrows(p).size()==1 && arrows(p).getFirst() instanceof SpectralArrow
                    && p.getProjectile(bow).isEmpty() && !bow.getItem().use(p.level(),p,MAIN_HAND).getResult().consumesAction()
                    && contents(equipped(p,0)).getStackInSlot(0).getCount()==2,"last arrow or packed rockets");
        } finally { arrows(p).forEach(AbstractArrow::discard); CareSession.leave(p); }
        t.succeed();
    }

    @GameTest(template="empty",batch="stored_ammo")
    public static void infinityCreativeAndSwappedStorage(GameTestHelper t) {
        var p=CareSession.join(t);
        try {
            var bow=equip(p,false,true);
            load(p,new ItemStack(Items.ARROW),ItemStack.EMPTY);
            var original=saved(p);
            release(p,bow,20);
            t.assertTrue(unchanged(p,original) && arrows(p).size()==1
                    && arrows(p).getFirst().pickup==AbstractArrow.Pickup.CREATIVE_ONLY,"infinity spent or cloned an arrow");
            arrows(p).forEach(AbstractArrow::discard);
            load(p,tipped(),ItemStack.EMPTY);
            release(p,bow,20);
            t.assertTrue(arrows(p).size()==1 && p.getProjectile(bow).isEmpty(),"infinity refunded a potion arrow");
            arrows(p).forEach(AbstractArrow::discard);
            p.setGameMode(GameType.CREATIVE);
            load(p,new ItemStack(Items.SPECTRAL_ARROW),ItemStack.EMPTY);
            original=saved(p);
            release(p,bow,20);
            t.assertTrue(unchanged(p,original) && arrows(p).getFirst() instanceof SpectralArrow,
                    "creative fallback hid or spent the stored arrow");
            arrows(p).forEach(AbstractArrow::discard);
            p.setGameMode(GameType.SURVIVAL);
            Consumer<ArrowLooseEvent> swap=e->{ if(e.getEntity()==p) load(p,tipped(),ItemStack.EMPTY); };
            NeoForge.EVENT_BUS.addListener(ArrowLooseEvent.class,swap);
            try { release(p,bow,20); }
            finally { NeoForge.EVENT_BUS.unregister(swap); }
            t.assertTrue(arrows(p).isEmpty() && ItemStack.matches(p.getProjectile(bow),tipped()),
                    "changed bag created a free projectile or charged a different arrow");
        } finally { arrows(p).forEach(AbstractArrow::discard); CareSession.leave(p); }
        t.succeed();
    }

    private static List<ItemStack> hints(ServerPlayer p) {
        StoredAmmo.tick(new PlayerTickEvent.Post(p));
        var channel=(EmbeddedChannel)p.connection.getConnection().channel();
        channel.runPendingTasks();
        return channel.outboundMessages().stream().filter(ClientboundCustomPayloadPacket.class::isInstance)
                .map(ClientboundCustomPayloadPacket.class::cast).map(ClientboundCustomPayloadPacket::payload)
                .filter(StoredAmmo.Hint.class::isInstance).map(StoredAmmo.Hint.class::cast)
                .map(StoredAmmo.Hint::stack).toList();
    }

    @GameTest(template="empty",batch="stored_ammo")
    public static void crossbowMultishotRelogAndOwnerSync(GameTestHelper t) {
        var p=CareSession.join(t);
        var peer=CareSession.join(t);
        var profile=p.getGameProfile();
        try {
            var weapon=equip(p,true,true);
            load(p,tipped(),new ItemStack(Items.ARROW));
            load(peer,new ItemStack(Items.SPECTRAL_ARROW),ItemStack.EMPTY);
            t.assertTrue(ItemStack.matches(hints(p).getLast(),tipped())
                    && hints(peer).getLast().is(Items.SPECTRAL_ARROW),"owner snapshot not isolated");
            var before=saved(p);
            int time=CrossbowItem.getChargeDuration(weapon,p);
            release(p,weapon,time-1);
            t.assertTrue(!CrossbowItem.isCharged(weapon) && unchanged(p,before),"early crossbow debit");
            release(p,weapon,time);
            var shots=weapon.getOrDefault(DataComponents.CHARGED_PROJECTILES,ChargedProjectiles.EMPTY).getItems();
            t.assertTrue(shots.size()==3 && ItemStack.matches(shots.getFirst(),tipped())
                    && shots.subList(1,3).stream().allMatch(s->s.has(DataComponents.INTANGIBLE_PROJECTILE)
                    && s.get(DataComponents.POTION_CONTENTS).is(Potions.POISON)),"multishot changed or copied real ammunition");
            t.assertTrue(hints(p).getLast().is(Items.ARROW) && hints(peer).size()==1
                    && StoredProjectiles.preview(peer).is(Items.SPECTRAL_ARROW),"wrong owner or repeated update");
            CareSession.leave(p);
            p=CareSession.join(t,profile);
            weapon=p.getMainHandItem();
            t.assertTrue(CrossbowItem.isCharged(weapon) && hints(p).getLast().is(Items.ARROW),"relog lost charge or ammo");
            var loaded=saved(p);
            ((CrossbowItem)weapon.getItem()).performShooting(p.level(),p,MAIN_HAND,weapon,3,0,null);
            t.assertTrue(arrows(p).size()==3 && unchanged(p,loaded),"crossbow firing charged twice");
            p.setItemInHand(OFF_HAND,new ItemStack(Items.FIREWORK_ROCKET));
            release(p,weapon,time);
            t.assertTrue(weapon.get(DataComponents.CHARGED_PROJECTILES).contains(Items.FIREWORK_ROCKET)
                    && p.getOffhandItem().isEmpty() && unchanged(p,loaded),"held firework priority changed");
        } finally {
            arrows(p).forEach(AbstractArrow::discard);
            CareSession.leave(p);
            CareSession.leave(peer);
        }
        t.succeed();
    }
}
