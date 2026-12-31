package dev.theancientsouls.curse.tomb;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.theancientsouls.curse.host.CursedHost;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.village.VillagerTradesEvent;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class CryptMaps extends LootModifier {
    static final String TARGET=MOD_ID+":crypt_map";
    private static final Set<String> SOURCES=Set.of("chests/snow_tomb","chests/wayfarer_ruin_cold",
            "chests/wayfarer_ruin_hot","chests/wayfarer_ruin_temperate","chests/tomb_ossuary");
    private static final MapCodec<CryptMaps> CODEC=RecordCodecBuilder.mapCodec(i->codecStart(i).apply(i,CryptMaps::new));
    private CryptMaps(LootItemCondition[] conditions) { super(conditions); }

    static void register(RegisterEvent event) {
        event.register(NeoForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS,
                ResourceLocation.fromNamespaceAndPath(MOD_ID,"crypt_maps"),()->CODEC);
    }

    @Override public MapCodec<? extends IGlobalLootModifier> codec() { return CODEC; }

    @Override protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot,LootContext context) {
        var table=context.getQueriedLootTableId();
        if (table==null || !table.getNamespace().equals(MOD_ID) || !SOURCES.contains(table.getPath())
                || loot.isEmpty() || context.getRandom().nextInt(3)!=0) return loot;
        var origin=context.getParamOrNull(LootContextParams.ORIGIN);
        if (origin!=null) {
            var map=chart(context.getLevel(),BlockPos.containing(origin),context.getRandom().nextInt(3));
            if (!map.isEmpty()) loot.add(map);
        }
        return loot;
    }

    @SubscribeEvent public static void trade(VillagerTradesEvent event) {
        if (event.getType()!=VillagerProfession.CARTOGRAPHER) return;
        event.getTrades().get(3).add((seller,random)->{
            if (!(seller.level() instanceof ServerLevel level)) return null;
            var map=chart(level,seller.blockPosition(),random.nextInt(3));
            return map.isEmpty()?null:new MerchantOffer(new ItemCost(Items.EMERALD,12),
                    Optional.of(new ItemCost(Items.COMPASS)),map,6,12,.2f);
        });
    }

    @SubscribeEvent public static void prune(PlayerContainerEvent.Open event) {
        if (event.getContainer() instanceof MerchantMenu menu && event.getEntity().level() instanceof ServerLevel level)
            menu.getOffers().removeIf(offer->{
                var data=offer.getResult().getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY);
                return data.contains(TARGET) && (level.dimension()!=Level.OVERWORLD
                        || CursedTombs.cleared(level,BlockPos.of(data.copyTag().getLong(TARGET))));
            });
    }

    @SubscribeEvent public static void drop(LivingDropsEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel level) || level.dimension()!=Level.OVERWORLD
                || !(event.getSource().getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) return;
        var mob=event.getEntity();
        boolean sentinel=mob.getPersistentData().getString(MOD_ID+":elite_kind").equals("SENTINEL");
        if (!(mob instanceof CursedHost host && !host.kind.boss) && !sentinel || mob.getRandom().nextInt(8)!=0) return;
        var map=chart(level,mob.blockPosition(),mob.getRandom().nextInt(3));
        if (!map.isEmpty()) event.getDrops().add(new ItemEntity(level,mob.getX(),mob.getY(),mob.getZ(),map));
    }

    static ItemStack chart(ServerLevel level,BlockPos origin,int kind) {
        if (level.dimension()!=Level.OVERWORLD || !level.getServer().isSameThread()) return ItemStack.EMPTY;
        return draw(level,CryptAtlas.get(level).find(level,origin,kind));
    }

    static ItemStack draw(ServerLevel level,CryptSite site) {
        if (site==null || site.royal() || level.dimension()!=Level.OVERWORLD || CursedTombs.cleared(level,site.center()))
            return ItemStack.EMPTY;
        var pos=site.entrance();
        var data=MapItemSavedData.createFresh(pos.getX(),pos.getZ(),(byte)2,true,true,level.dimension());
        var tag=data.save(new CompoundTag(),level.registryAccess());
        tag.putInt("xCenter",(pos.getX()&~255)+128);
        tag.putInt("zCenter",(pos.getZ()&~255)+128);
        var id=level.getFreeMapId();
        var terrain=MapItemSavedData.load(tag,level.registryAccess());
        dev.theancientsouls.exploration.SiteMaps.terrain(level,terrain);
        level.setMapData(id,terrain);
        var map=new ItemStack(Items.FILLED_MAP);
        map.set(DataComponents.MAP_ID,id);
        map.set(DataComponents.ITEM_NAME,Component.translatable("filled_map."+MOD_ID+"."+site.name()));
        CustomData.update(DataComponents.CUSTOM_DATA,map,nbt->nbt.putLong(TARGET,site.center().asLong()));
        MapItemSavedData.addTargetDecoration(map,pos,TARGET,MapDecorationTypes.RED_X);
        return map;
    }
}
