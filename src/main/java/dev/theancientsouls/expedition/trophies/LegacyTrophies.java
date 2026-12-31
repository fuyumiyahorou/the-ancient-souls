package dev.theancientsouls.expedition.trophies;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.ecology.RockBeast;
import dev.theancientsouls.expedition.BossRewards;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The existing boss ledger decides eligibility, including historical raid membership and den ownership. */
@EventBusSubscriber(modid=MOD_ID)
public final class LegacyTrophies {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    private LegacyTrophies() {}

    enum Trophy {
        RAID_RAVAGER("raid_ravager","ravager_horn","horn_pendant"),
        RAID_EVOKER("raid_evoker","evoker_sigil","fang_pendant"),
        ELDER_GUARDIAN("elder_guardian","prism_lens","prism_pendant"),
        DEN_CHIEF("den_chief","den_crest","den_pendant");
        final String encounter;
        final DeferredItem<Item> material,pendant;
        final ResourceLocation charm;

        Trophy(String encounter,String ingredient,String necklace) {
            this.encounter=encounter;
            material=ITEMS.registerSimpleItem(ingredient);
            charm=ResourceLocation.fromNamespaceAndPath(MOD_ID,necklace);
            pendant=ITEMS.registerItem(necklace,p->Accessories.neckCharm(p,necklace));
        }
    }

    public static void register(IEventBus bus) {
        var trophies=Trophy.values();
        ITEMS.register(bus);
        for (var trophy:trophies) BossRewards.register(trophy.encounter,(mob,stage)->mob.spawnAtLocation(trophy.material.get()));
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            for(var trophy:trophies) {
                if (e.getTabKey()==CreativeModeTabs.INGREDIENTS) e.accept(trophy.material.get());
                if (e.getTabKey()==CreativeModeTabs.TOOLS_AND_UTILITIES) e.accept(trophy.pendant.get());
            }
        });
    }

    private static Trophy protects(DamageSource source) {
        var attacker=source.getEntity();
        var kind=attacker==null?null:attacker.getType();
        if (kind==EntityType.RAVAGER || kind==EntityType.HOGLIN) return Trophy.RAID_RAVAGER;
        if (kind==EntityType.EVOKER || kind==EntityType.VEX || source.getDirectEntity()!=null
                && source.getDirectEntity().getType()==EntityType.EVOKER_FANGS) return Trophy.RAID_EVOKER;
        if (attacker instanceof Guardian || source.is(DamageTypes.DROWN)) return Trophy.ELDER_GUARDIAN;
        if (attacker instanceof RockBeast || source.is(DamageTypes.IN_WALL) || source.is(DamageTypes.FALLING_BLOCK)
                || source.is(DamageTypes.FALLING_ANVIL) || source.is(DamageTypes.FALLING_STALACTITE)) return Trophy.DEN_CHIEF;
        return null;
    }

    @SubscribeEvent public static void wearer(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || event.getAmount()<=0) return;
        var item=protects(event.getSource());
        if (item!=null && Accessories.wearsNeck(p,item.charm)) event.setAmount(event.getAmount()*.75f);
    }
}
