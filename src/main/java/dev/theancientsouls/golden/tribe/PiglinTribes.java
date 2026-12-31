package dev.theancientsouls.golden.tribe;

import dev.theancientsouls.expedition.BossIdentities;
import java.util.EnumMap;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.piglin.PiglinBrute;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

public final class PiglinTribes {
    private static final DeferredRegister<EntityType<?>> MOBS=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    static final EnumMap<Tribe,Supplier<EntityType<TribalChief>>> CHIEFS=new EnumMap<>(Tribe.class);
    static final EnumMap<Tribe,Supplier<Item>> CRESTS=new EnumMap<>(Tribe.class);

    private PiglinTribes() {}

    public static void register(IEventBus bus) {
        for (var tribe:Tribe.ALL) {
            String id=tribe.id+"_chief";
            CHIEFS.put(tribe,MOBS.register(id,key->EntityType.Builder.<TribalChief>of(
                    (type,level)->new TribalChief(type,level,tribe),MobCategory.MONSTER)
                    .sized(.6f,1.95f).eyeHeight(1.79f).clientTrackingRange(8).build(key.toString())));
            CRESTS.put(tribe,ITEMS.registerSimpleItem(tribe.id+"_crest",new Item.Properties().fireResistant()));
            BossIdentities.registerBoss(ResourceLocation.fromNamespaceAndPath(MOD_ID,id),
                    new BossIdentities.Identity(id,tribe.grade,Level.NETHER,false));
            dev.theancientsouls.expedition.BossRewards.register(id,(mob,stage)->reward(mob));
        }
        MOBS.register(bus);
        ITEMS.register(bus);
        TribalSite.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if (e.getTabKey()==CreativeModeTabs.INGREDIENTS) CRESTS.values().forEach(item->e.accept(item.get()));
        });
        bus.addListener((EntityAttributeCreationEvent e)->CHIEFS.forEach((tribe,type)->
            e.put(type.get(),PiglinBrute.createAttributes()
                    .add(Attributes.MAX_HEALTH,tribe.grade==3 ? 92 : 124)
                    .add(Attributes.ATTACK_DAMAGE,tribe.grade==3 ? 4 : 5)
                    .add(Attributes.ARMOR,tribe==Tribe.REDGOLD ? 8 : 3)
                    .add(Attributes.MOVEMENT_SPEED,tribe==Tribe.BLOODFANG ? .36 : .28)
                    .add(Attributes.KNOCKBACK_RESISTANCE,tribe==Tribe.BLACKROCK ? .8 : .35)
                    .add(Attributes.SCALE,1.15).build())));
    }

    public static Mob create(ServerLevel level,int tribe) {
        return CHIEFS.get(Tribe.ALL[tribe]).get().create(level);
    }

    /** Only called by the verified-hunt ledger, including valid repeat kills of successors. */
    public static void reward(Mob defeated) {
        if (!(defeated instanceof TribalChief chief) || !chief.isDeadOrDying()) return;
        Tribe tribe=chief.tribe;
        chief.spawnAtLocation(new ItemStack(CRESTS.get(tribe).get()));
        chief.spawnAtLocation(tribe.weapon(true));
    }
}
