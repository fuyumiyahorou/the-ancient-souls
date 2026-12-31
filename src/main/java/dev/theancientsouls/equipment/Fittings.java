package dev.theancientsouls.equipment;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.souls.SkillEffects;
import java.util.*;
import java.util.function.Supplier;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.DispenserBlock;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.SimpleTier;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Use the game's normal bow, farming and armor behavior with replaceable cores. */
public final class Fittings {
    static final List<String> BOW_MATERIALS = List.of("steel", "frost_iron", "ember_steel", "violet_steel",
            "dark_steel", "white_gold", "red_gold", "violet_gold", "dark_gold");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Equipment.MOD);
    private static final Map<String, Pattern> PATTERNS = new LinkedHashMap<>();
    private static final Map<Item, Pattern> BY_CORE = new IdentityHashMap<>();
    private static final Map<Item, Pattern> BY_PRODUCT = new IdentityHashMap<>();
    private record Pattern(String material, String skill, Supplier<Item> core, Supplier<Item> product, EquipmentTemplate template) {}

    private static void add(String id, int uses, String skill, Supplier<Item> factory) {
        var core = ITEMS.register("core_" + id, () -> Equipment.fittedPart(id,uses));
        var product = ITEMS.register("fitted_" + id, factory);
        String key = id.equals("fishing_rod") || id.equals("flint_and_steel") ? id : id.substring(id.lastIndexOf('_') + 1);
        String material = id.equals(key) ? id : id.substring(0, id.length() - key.length() - 1);
        if (material.equals("golden")) material = "gold";
        PATTERNS.put(id, new Pattern(material, skill, core, product, EquipmentTemplate.valueOf(key.toUpperCase(Locale.ROOT))));
    }

    private static final Map<EquipmentTemplate,Supplier<Item>> SHIELDS=new EnumMap<>(EquipmentTemplate.class);

    private static void shields() {
        // The original plate and product remain the iron face and kite shield. No NBT rewrite.
        add("shield",336,"defense",() -> new ShieldItem(props(336)));
        var kite=PATTERNS.get("shield");
        SHIELDS.put(EquipmentTemplate.SHIELD,kite.product());
        SHIELDS.put(EquipmentTemplate.ROUND_SHIELD,ITEMS.register("fitted_round_shield",() -> new ShieldItem(props(336))));
        SHIELDS.put(EquipmentTemplate.TOWER_SHIELD,ITEMS.register("fitted_tower_shield",() -> new ShieldItem(props(336))));
        for (var m : Equipment.materials()) {
            if (m.name().equals("iron")) continue;
            String id=m.name()+"_shield";
            var face=ITEMS.register("core_"+id,() -> new Item(new Item.Properties().durability(m.uses()).setNoRepair()));
            PATTERNS.put(id,new Pattern(m.name(),"defense",face,kite.product(),EquipmentTemplate.SHIELD));
        }
    }

    public static Item shieldItem(EquipmentTemplate type) { return SHIELDS.get(type).get(); }

    public static EquipmentTemplate shieldType(ItemStack stack) {
        for (var variant:SHIELDS.entrySet()) if (stack.is(variant.getValue().get())) return variant.getKey();
        return EquipmentTemplate.SHIELD;
    }

    public static void register(IEventBus bus) {
        armor("leather", ArmorMaterials.LEATHER, 5);
        armor("chainmail", ArmorMaterials.CHAIN, 15);
        armor("iron", ArmorMaterials.IRON, 15);
        armor("golden", ArmorMaterials.GOLD, 7);
        armor("diamond", ArmorMaterials.DIAMOND, 33);
        armor("netherite", ArmorMaterials.NETHERITE, 37);
        KitArmor.register(bus);
        armor("copper", KitArmor.material("copper"), 10);
        armor("bronze", KitArmor.material("bronze"), 14);
        armor("rock_shell", KitArmor.material("rock_shell"), 16);
        armor("steel", KitArmor.material("steel"), 20);
        armor("frost_iron", KitArmor.material("frost_iron"), 22);
        armor("ember_steel", KitArmor.material("ember_steel"), 25);
        armor("violet_steel", KitArmor.material("violet_steel"), 25);
        armor("dark_steel", KitArmor.material("dark_steel"), 27);
        for (String material : List.of("white_gold", "red_gold", "violet_gold", "dark_gold"))
            armor(material, KitArmor.material(material), material.equals("dark_gold") ? 38 : 36);
        armor("royal", KitArmor.material("royal"), 42);
        armor("regal", KitArmor.material("regal"), 40);
        add("turtle_helmet", 275, "defense", () -> new ArmorItem(ArmorMaterials.TURTLE, ArmorItem.Type.HELMET, props(275)));
        for (var m : Equipment.materials()) {
            if (List.of("wooden","stone","iron","gold","diamond","netherite","hardwood","ebony").contains(m.name()))
                tools(m.name().equals("gold")?"golden":m.name(),
                        new SimpleTier(m.tier().getIncorrectBlocksForDrops(), m.name().equals("stone") ? Tiers.STONE.getUses() : m.uses(), m.speed(), m.bonus(),
                        m.tier().getEnchantmentValue(), () -> Ingredient.of(Honing.materialSupply(m.name()))));
        }
        ranged("", 384, 465);
        for (var material : BOW_MATERIALS) {
            var m = Equipment.materials().stream().filter(value -> value.name().equals(material)).findFirst().orElseThrow();
            ranged(material + "_", m.uses(), m.uses() + 80);
        }
        shields();
        add("fishing_rod", 64, "gathering", () -> new FishingRodItem(props(64)));
        add("shears", 238, "gathering", () -> new ShearsItem(props(238).component(DataComponents.TOOL, ShearsItem.createToolProperties())));
        add("brush", 64, "gathering", () -> new BrushItem(props(64)));
        add("flint_and_steel", 64, "gathering", () -> new FireStriker(props(64)));
        add("trident", 250, "attack", () -> new TridentItem(props(250).attributes(TridentItem.createAttributes()).component(DataComponents.TOOL, TridentItem.createToolProperties())));
        add("mace", 500, "attack", () -> new MaceItem(props(500).attributes(MaceItem.createAttributes()).component(DataComponents.TOOL, MaceItem.createToolProperties())));
        ITEMS.register(bus);
        bus.addListener((net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent e) -> e.enqueueWork(() -> {
            for (Pattern pattern : PATTERNS.values()) {
                BY_CORE.put(pattern.core.get(), pattern);
                BY_PRODUCT.put(pattern.product.get(), pattern);
            }
            for (var item:SHIELDS.values()) BY_PRODUCT.put(item.get(),PATTERNS.get("shield"));
            transferDispenser(Items.SHEARS, "shears");
            transferDispenser(Items.BRUSH, "brush");
            // Already loaded vanilla strikers still power contraptions in existing worlds.
            var ignite = DispenserBlock.DISPENSER_REGISTRY.get(Items.FLINT_AND_STEEL);
            DispenserBlock.registerBehavior(PATTERNS.get("flint_and_steel").product.get(),
                (source, stack) -> Equipment.broken(stack) ? stack : ignite.dispense(source, stack));
        }));
    }

    // These two vanilla behaviours are registered by item identity, not by tool ability.
    private static void transferDispenser(Item original, String id) {
        var behavior = DispenserBlock.DISPENSER_REGISTRY.get(original);
        DispenserBlock.registerBehavior(original, DispenseItemBehavior.NOOP);
        DispenserBlock.registerBehavior(PATTERNS.get(id).product.get(),
            (source, stack) -> Equipment.broken(stack) ? stack : behavior.dispense(source, stack));
    }

    private static Item.Properties props(int uses) {
        return new Item.Properties().durability(uses + 1).setNoRepair();
    }

    private static void ranged(String prefix, int bowUses, int crossbowUses) {
        add(prefix + "bow", bowUses, "agility", () -> new BowItem(props(bowUses)));
        add(prefix + "crossbow", crossbowUses, "agility", () -> new CrossbowItem(
            props(crossbowUses).component(DataComponents.CHARGED_PROJECTILES, net.minecraft.world.item.component.ChargedProjectiles.EMPTY)));
    }

    private static void armor(String material, Holder<ArmorMaterial> armor, int factor) {
        for (var type : ArmorItem.Type.values()) {
            if (type == ArmorItem.Type.BODY) continue;
            int uses = type.getDurability(Equipment.armorFactor(material,factor));
            add(material + "_" + type.getName(), uses, "defense", () -> new ArmorItem(armor, type, props(uses)));
        }
    }

    private static void tools(String material, Tier tier) {
        int uses = tier.getUses();
        add(material + "_hoe", uses, "farming", () -> new HoeItem(tier, props(uses).attributes(DiggerItem.createAttributes(tier, -tier.getAttackDamageBonus(), -1 + Equipment.materialTempo(material)))));
        add(material + "_shovel", uses, "mining", () -> new ShovelItem(tier, props(uses).attributes(DiggerItem.createAttributes(tier, 1.5f, -3 + Equipment.materialTempo(material)))));
    }

    static String materialKey(ItemStack core) {
        var pattern = BY_CORE.get(core.getItem());
        return pattern == null ? "" : pattern.material;
    }

    static Item product(ItemStack core) {
        var pattern = BY_CORE.get(core.getItem());
        return pattern == null ? Items.AIR : pattern.product().get();
    }

    static EquipmentTemplate template(ItemStack core) {
        var pattern = BY_CORE.get(core.getItem());
        return pattern == null ? null : pattern.template;
    }

    static List<ItemStack> cores(EquipmentTemplate template) {
        return PATTERNS.values().stream().filter(p -> p.template == template)
                .map(p -> p.core.get().getDefaultInstance()).toList();
    }

    public static boolean isCore(ItemStack s) { return BY_CORE.containsKey(s.getItem()); }
    public static boolean fitted(ItemStack s) { return BY_PRODUCT.containsKey(s.getItem()); }
    static boolean matchesProduct(ItemStack core, ItemStack stack) {
        if (!isCore(core)) return false;
        var expected=BY_CORE.get(core.getItem());
        var actual=BY_PRODUCT.get(stack.getItem());
        return expected==actual || expected.template==EquipmentTemplate.SHIELD && actual==PATTERNS.get("shield");
    }

    static boolean compatible(ItemStack from, ItemStack to) {
        if (from.is(to.getItem())) return true;
        if (from.getItem() instanceof ArmorItem oldArmor && to.getItem() instanceof ArmorItem newArmor)
            return oldArmor.getType() == newArmor.getType();
        return from.getItem() instanceof BowItem && to.getItem() instanceof BowItem ||
            from.getItem() instanceof CrossbowItem && to.getItem() instanceof CrossbowItem ||
            from.getItem() instanceof HoeItem && to.getItem() instanceof HoeItem ||
            from.getItem() instanceof ShovelItem && to.getItem() instanceof ShovelItem;
    }

    static Item supply(ItemStack core) {
        Pattern pattern = BY_CORE.get(core.getItem());
        if (pattern == null) return Items.AIR;
        Item material = Honing.materialSupply(pattern.material.equals("shield") ? "iron" : pattern.material);
        if (material != Items.AIR) return material;
        return switch (pattern.material) {
            case "leather" -> Items.LEATHER;
            case "rock_shell" -> KitArmor.shell();
            case "turtle" -> Items.TURTLE_SCUTE;
            case "bow", "fishing_rod" -> Items.STRING;
            case "brush" -> Items.COPPER_INGOT;
            case "flint_and_steel" -> Items.FLINT;
            case "trident" -> Items.PRISMARINE_SHARD;
            case "mace" -> Items.BREEZE_ROD;
            default -> Items.IRON_INGOT;
        };
    }

    /** Keep a wound proportional: upgrading cannot reset wear or revive a broken core. */
    static void improveDurability(ItemStack core, HoningProgress growth) {
        int base = isCore(core) ? Equipment.baseDurability(core)
            : FittingWear.durability(core);
        int previous = core.getMaxDamage();
        int wear = core.getDamageValue();
        int next = Math.round(base * (1 + growth.powerPercent() / 100f));
        core.set(DataComponents.MAX_DAMAGE, next);
        core.setDamageValue(wear == previous ? next : Math.min(next - 1, Math.round((float)wear * next / previous)));
    }

    public static void wear(ItemStack stack, int amount, net.minecraft.server.level.ServerLevel level,
                            net.minecraft.world.entity.LivingEntity holder) {
        if (amount <= 0 || Equipment.broken(stack) || holder != null && holder.hasInfiniteMaterials()) return;
        var parts = Equipment.parts(stack);
        if (parts.isEmpty() || !isCore(parts.getFirst())) return;
        ItemStack core = parts.getFirst();
        if (holder instanceof net.minecraft.server.level.ServerPlayer player) Honing.practice(core, player);
        int damage = net.minecraft.world.item.enchantment.EnchantmentHelper.processDurabilityChange(level, stack, amount);
        int protection = FittingWear.wear(parts, damage, level, holder);
        int chance = Honing.read(core).preservationPercent();
        if (chance > 0 && level.random.nextInt(100) < chance) damage = 0;
        if (protection > 0 && level.random.nextInt(100) < protection) damage = 0;
        core.setDamageValue((int)Math.min(core.getMaxDamage(), (long)core.getDamageValue() + damage));
        var updated = Equipment.afterWear(stack, parts);
        if (updated.isEmpty()) return;
        stack.applyComponents(updated.getComponentsPatch());
        // An empty enchantment list equals the product default and has no delta in its patch.
        stack.set(DataComponents.ENCHANTMENTS, updated.getEnchantments());
        if (holder instanceof net.minecraft.server.level.ServerPlayer player && Equipment.broken(updated))
            dev.theancientsouls.combat.Combat.broken(player);
    }
    public static ItemStack core(String id) {
        var pattern = PATTERNS.get(id);
        return pattern == null ? ItemStack.EMPTY : pattern.core.get().getDefaultInstance();
    }

    public static ItemStack assemble(List<ItemStack> parts) {
        return assemble(parts, false);
    }

    static ItemStack assemble(List<ItemStack> parts, boolean wear) {
        return assemble(parts,wear,ItemStack.EMPTY);
    }

    static ItemStack assemble(List<ItemStack> parts, boolean wear, ItemStack old) {
        return assemble(parts,wear,shieldType(old));
    }

    static ItemStack shield(List<ItemStack> parts, EquipmentTemplate type) {
        return type.shield() && !parts.isEmpty() && template(parts.getFirst())==EquipmentTemplate.SHIELD
                ? assemble(parts,false,type) : ItemStack.EMPTY;
    }

    private static ItemStack assemble(List<ItemStack> parts, boolean wear, EquipmentTemplate type) {
        if (parts.size() != 3 || !isCore(parts.getFirst()) || !template(parts.getFirst()).acceptsStored(parts)) return ItemStack.EMPTY;
        ItemStack core = parts.getFirst();
        Pattern pattern = BY_CORE.get(core.getItem());
        if (pattern == null) return ItemStack.EMPTY;
        ItemStack result = new ItemStack(pattern.template.shield()?shieldItem(type):pattern.product.get());
        parts = FittingWear.prepare(parts);
        core = parts.getFirst();
        // Store a single trim on the finished stack, as vanilla smithing does.
        // Equipment.parts transfers that live trim back onto the plate on removal.
        if (result.getItem() instanceof ArmorItem && core.has(DataComponents.TRIM)) {
            result.set(DataComponents.TRIM, core.get(DataComponents.TRIM));
            parts.getFirst().remove(DataComponents.TRIM);
        }
        result.set(Equipment.PARTS.get(), ItemContainerContents.fromItems(parts));
        result.set(DataComponents.MAX_DAMAGE, core.getMaxDamage() + 1);
        result.setDamageValue(core.getDamageValue());
        if (wear) dev.theancientsouls.enchant.Enchanting.applyWear(result, parts, Equipment.broken(result));
        else if (!dev.theancientsouls.enchant.Enchanting.apply(result, parts, Equipment.broken(result))) return ItemStack.EMPTY;
        return result;
    }

    public static int level(ItemStack stack) {
        return fitted(stack) ? Equipment.level(stack) : 0;
    }

    static String skill(ItemStack stack) { return BY_PRODUCT.get(stack.getItem()).skill; }

    public static int deficit(Player player, ItemStack stack) {
        return deficit(player, stack, Equipment.parts(stack));
    }

    static int deficit(Player player, ItemStack stack, List<ItemStack> parts) {
        return SkillEffects.penalty(PartGrades.level(parts) - PlayerState.skill(player, skill(stack)));
    }
}
