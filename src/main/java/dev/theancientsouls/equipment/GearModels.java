package dev.theancientsouls.equipment;

import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

/** Keep rendering on the normal baked model path, including optional rendering backends. */
@EventBusSubscriber(modid = Equipment.MOD, value = Dist.CLIENT)
public final class GearModels {
    private static final List<String> TOOLS = List.of("axe", "sword", "pickaxe");
    // Order of the baked overrides in tools/GenerateGearArt.java. Thirty-seconds are exact in float.
    private static final List<String> FINISHES = List.of("iron", "stone", "flint", "copper", "bronze",
        "steel", "diamond", "gold", "netherite", "frost_iron", "ember_steel", "wooden",
        "violet_steel", "dark_steel", "white_gold", "red_gold", "violet_gold", "dark_gold", "hardwood", "ebony", "royal", "regal");
    private static final int WOOD = 0xFFEDA963, STRING = 0xFFFFF1D9;
    // Extra parts have a separate tint so a bronze guard can travel with any blade.
    private static final int[] ACCENTS = {
        0xFFEFEFE8, 0xFFB7B3A6, 0xFFBFB4D9, 0xFFF7956A, 0xFFF4C570, 0xFFB4CDD1,
        0xFF92F8E4, 0xFFFFE55C, 0xFF9C8193, 0xFF7BCFFA, 0xFFFF7729, 0xFFCD8A4F,
        0xFFA98EFF, 0xFF5296BF, 0xFF94F5ED, 0xFFFF7390, 0xFFEC91FC, 0xFFC78635, 0xFFDE8050, 0xFFA97243, 0xFFFFB548, 0xFF83F5B6
    };
    private record Appearance(float finish, int grip, int binding, int accent, float rear) {}
    private static final Appearance DEFAULT = new Appearance(0, WOOD, STRING, 0, 0);

    // A new parts component is installed on every swap. Cache by that immutable value, never by
    // mutable ItemStack. The color handler may be called for every side quad of each layer.
    private static final ThreadLocal<WeakHashMap<ItemContainerContents, Appearance>> LOOKS =
        ThreadLocal.withInitial(WeakHashMap::new);

    private static Appearance appearance(ItemStack stack) {
        var parts = stack.get(Equipment.PARTS.get());
        if (parts == null || parts.getSlots() < 3 || parts.getSlots() > 4) return DEFAULT;
        return LOOKS.get().computeIfAbsent(parts, GearModels::readParts);
    }

    private static Appearance readParts(ItemContainerContents parts) {
        // Iterate the original stacks read-only on a cache miss. getStackInSlot would copy them.
        var slots = parts.nonEmptyItems().iterator();
        if (!slots.hasNext()) return DEFAULT;
        Item core = slots.next().getItem();
        if (!slots.hasNext()) return DEFAULT;
        Item grip = slots.next().getItem();
        if (!slots.hasNext()) return DEFAULT;
        Item tie = slots.next().getItem();
        int handle = handleColor(grip);
        int binding = tie == Items.LEATHER ? 0xFFE67B4F :
            tie == dev.theancientsouls.primitive.PrimitiveCraft.BARK_CORD.get() ? 0xFFCD934D :
            tie == Materials.SINEW.get() ? 0xFFFFB9A1 :
            tie == Materials.PLANT_FIBER.get() ? 0xFFCCD76C :
            tie == Materials.REDCRAG_SCALE.get() ? 0xFFC75332 :
            tie == Materials.AETHER_CRYSTAL.get() ? 0xFF72F5DE :
            tie == Bosses.FROST.get() ? 0xFF68CCFF :
            tie == Bosses.EMBER.get() ? 0xFFFF4934 :
            tie == Bosses.WIND.get() ? 0xFFCE90FF : STRING;
        int accent = 0;
        float rear = 0;
        if (slots.hasNext() && slots.next().getItem() instanceof Equipment.Part extra) {
            int index = Math.max(0, FINISHES.indexOf(extra.material.name()));
            accent = ACCENTS[index];
            rear = (index + 1) / 32f; // Zero selects the original single axe.
        }
        int finish = core instanceof Equipment.Part head
                ? head.material.name().equals("sepulchral") ? 22 : Math.max(0, FINISHES.indexOf(head.material.name()))
                : 0;
        return new Appearance(finish / 32f, handle, binding, accent, rear);
    }

    private static int handleColor(Item grip) {
        if (grip instanceof WeaponGrip shaft && shaft.rime) return 0xFF59F5E2;
        if (grip instanceof WeaponGrip handle && handle.censer) return 0xFFFF8051;
        if (grip instanceof WeaponGrip fitted) return switch (fitted.material) {
            case "bone" -> 0xFFFFF4CC;
            case "stick" -> WOOD;
            default -> ACCENTS[FINISHES.indexOf(fitted.material)];
        };
        return grip == Materials.HARD_HORN.get() ? 0xFFD69D60 :
            grip == Items.BONE ? 0xFFFFF4CC : grip == Items.BAMBOO ? 0xFFC0E365 : WOOD;
    }

    @SubscribeEvent
    public static void colors(RegisterColorHandlersEvent.Item event) {
        event.register((stack,layer) -> {
            if (layer!=0) return -1;
            var parts=stack.get(Equipment.PARTS.get());
            if (parts==null || parts.getSlots()==0) return ACCENTS[0];
            int index=FINISHES.indexOf(Fittings.materialKey(parts.getStackInSlot(0)));
            return ACCENTS[Math.max(0,index)];
        },item("fitted_shield"),item("fitted_round_shield"),item("fitted_tower_shield"));
        event.register((stack, layer) -> switch (layer) {
            case 1 -> appearance(stack).grip();
            case 2 -> appearance(stack).binding();
            default -> -1;
        }, item("fitted_flint_and_steel"));
        // Detached blades and grips now use their own material-specific full-color sprites.
        for (String kind : List.of("spear", "dagger")) {
            event.register((stack, layer) -> switch (layer) {
                case 0 -> ACCENTS[Math.round(appearance(stack).finish() * 32)];
                case 1 -> appearance(stack).grip();
                case 2 -> appearance(stack).binding();
                default -> -1;
            }, item("modular_" + kind));
        }
        for (String tool : TOOLS) {
            event.register((stack, layer) -> switch (layer) {
                case 1 -> appearance(stack).grip();
                case 2 -> appearance(stack).binding();
                case 3 -> tool.equals("axe") ? -1 : appearance(stack).accent();
                default -> -1;
            }, item("modular_" + tool));
        }
    }

    private static Item item(String name) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(Equipment.MOD, name));
    }

    private static void animate(String name, Item source, String... names) {
        Item fitted = item("fitted_" + name);
        for (var property : names) {
            var key = ResourceLocation.withDefaultNamespace(property);
            var function = ItemProperties.getProperty(source.getDefaultInstance(), key);
            if (function != null) ItemProperties.register(fitted, key, function);
        }
    }

    @SubscribeEvent
    public static void install(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            var heavy=ResourceLocation.fromNamespaceAndPath(Equipment.MOD,"heavy");
            for (var template:List.of(EquipmentTemplate.HELMET,EquipmentTemplate.CHESTPLATE,
                    EquipmentTemplate.LEGGINGS,EquipmentTemplate.BOOTS)) {
                for (var core:Fittings.cores(template))
                    ItemProperties.register(Fittings.product(core),heavy,
                            (stack,level,entity,seed)->ArmorSets.piece(stack).heavy()?1f:0f);
            }
            for (String id:List.of("shield","round_shield","tower_shield")) animate(id,Items.SHIELD,"blocking");
            animate("bow", Items.BOW, "pull", "pulling");
            animate("crossbow", Items.CROSSBOW, "pull", "pulling", "charged", "firework");
            for (String material : Fittings.BOW_MATERIALS) {
                animate(material + "_bow", Items.BOW, "pull", "pulling");
                animate(material + "_crossbow", Items.CROSSBOW, "pull", "pulling", "charged", "firework");
            }
            animate("fishing_rod", Items.FISHING_ROD, "cast");
            var finish = ResourceLocation.fromNamespaceAndPath(Equipment.MOD, "finish");
            var extra = ResourceLocation.fromNamespaceAndPath(Equipment.MOD, "extra");
            ItemProperties.register(item("modular_axe"), extra,
                (stack, level, entity, seed) -> appearance(stack).rear());
            ItemProperties.register(item("modular_sword"), extra,
                (stack, level, entity, seed) -> appearance(stack).accent()!=0 ? 1f : 0f);
            for (String tool : TOOLS) {
                ItemProperties.register(item("modular_" + tool), finish,
                    (stack, level, entity, seed) -> appearance(stack).finish());
            }
        });
    }
}
