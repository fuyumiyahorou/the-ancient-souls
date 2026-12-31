package dev.theancientsouls.illager.army;

import dev.theancientsouls.illager.army.IllagerArmy.Unit;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.equipment.Equipment;
import java.util.EnumMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class OfficerMarks {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    private static final EnumMap<Unit,DeferredItem<Item>> MARKS=new EnumMap<>(Unit.class);
    private static final String STAMP=MOD_ID+":army_stamp";
    private OfficerMarks() {}

    static void register(IEventBus bus) {
        for (var unit:Unit.values()) if (unit.officer())
            MARKS.put(unit,ITEMS.registerSimpleItem(unit.id()+"_mark"));
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if (e.getTabKey()==CreativeModeTabs.INGREDIENTS) MARKS.values().forEach(mark->e.accept(mark.get()));
        });
    }

    static ItemStack mark(Unit unit) { return MARKS.get(unit).toStack(); }

    private static boolean marked(ItemStack core) {
        var stamp=core.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY);
        if (stamp.isEmpty()) return false;
        String role=stamp.copyTag().getString(STAMP);
        String id=switch (role) {
            case "captain" -> "steel_axe_head";
            case "knight" -> "steel_spear_head";
            case "tamer" -> "steel_dagger_blade";
            case "archmage" -> "steel_sword_blade";
            case "general" -> "core_steel_bow";
            default -> "";
        };
        return !id.isEmpty() && BuiltInRegistries.ITEM.getKey(core.getItem()).equals(ResourceLocation.fromNamespaceAndPath(MOD_ID,id));
    }

    static boolean active(ItemStack stack) {
        if (stack==null || !Equipment.isEquipment(stack) || Equipment.broken(stack)) return false;
        var parts=Equipment.parts(stack);
        return !parts.isEmpty() && marked(parts.getFirst()) && !Equipment.inactive(parts.getFirst());
    }

    @SubscribeEvent public static void strike(LivingIncomingDamageEvent e) {
        var source=e.getSource();
        if (!(source.getEntity() instanceof ServerPlayer p) || p.isSpectator() || e.getAmount()<=0
                || p.isAlliedTo(e.getEntity()) || !Affinity.ILLAGER.matches(e.getEntity())) return;
        ItemStack weapon;
        if (source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity()==p) weapon=Combat.effectWeapon(p);
        else if (source.is(DamageTypes.ARROW) && source.getDirectEntity() instanceof AbstractArrow arrow
                && !dev.theancientsouls.souls.Specialties.restricted(arrow))
            weapon=arrow.getWeaponItem();
        else return;
        if (active(weapon)) e.setAmount(e.getAmount()+1);
    }

    @SubscribeEvent public static void hint(ItemTooltipEvent e) {
        if (marked(e.getItemStack()) || active(e.getItemStack()))
            e.getToolTip().add(Component.translatable("tooltip."+MOD_ID+".army_stamp"));
        for (var entry:MARKS.entrySet()) if (e.getItemStack().is(entry.getValue().get())) {
            e.getToolTip().add(Component.translatable("tooltip."+MOD_ID+"."+entry.getKey().id()+"_mark"));
            return;
        }
    }
}
