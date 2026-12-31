package dev.theancientsouls.infernal.command;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class MarshalRelics {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> SIGIL=ITEMS.registerSimpleItem("marshal_sigil");
    public static final DeferredItem<Item> CHARM=ITEMS.registerItem("infernal_charm",
            p->Accessories.neckCharm(p,"infernal_charm"));
    private static final String PAID=MOD_ID+":marshal_paid", READY="marshal_charm_ready";
    private static final ResourceKey<Enchantment> SLAYER=ResourceKey.create(Registries.ENCHANTMENT,
            ResourceLocation.fromNamespaceAndPath(MOD_ID,"advanced_curse_slayer"));
    private MarshalRelics() {}

    static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            if (event.getTabKey()==CreativeModeTabs.INGREDIENTS) event.accept(SIGIL.get());
            if (event.getTabKey()==CreativeModeTabs.COMBAT) event.accept(CHARM.get());
        });
    }

    public static void reward(Mob mob, int stage) {
        if (!(mob instanceof BoneMarshal) || !(mob.level() instanceof ServerLevel level)
                || !mob.isDeadOrDying() || mob.getPersistentData().getBoolean(PAID)) return;
        mob.getPersistentData().putBoolean(PAID,true);
        mob.spawnAtLocation(SIGIL.toStack());
        if (stage>=3 && mob.getRandom().nextInt(4)==0)
            level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(SLAYER)
                    .ifPresent(key -> mob.spawnAtLocation(EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key,1))));
    }

    @SubscribeEvent
    public static void ward(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator()
                || !p.hasEffect(MobEffects.WITHER) || !Accessories.wearsNeck(p,CHARM.getId())) return;
        var state=PlayerState.permanent(p);
        long now=p.serverLevel().getServer().overworld().getGameTime();
        if (state.getLong(READY)>now || !p.removeEffect(MobEffects.WITHER)) return;
        state.putLong(READY,now+600);
        p.heal(2);
    }
}
