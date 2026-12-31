package dev.theancientsouls.illager.army;

import dev.theancientsouls.enchant.RuneTiers;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.illager.army.IllagerArmy.Unit;
import dev.theancientsouls.materials.Materials;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class ArmySpoils {
    private ArmySpoils() {}

    static ItemStack book(ServerLevel level,boolean advanced) {
        var id=ResourceLocation.fromNamespaceAndPath(MOD_ID,advanced?"advanced_illager_slayer":"illager_slayer");
        return level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(id)
                .filter(key->(advanced?RuneTiers.ADVANCED:RuneTiers.STANDARD).equals(RuneTiers.tier(key)))
                .map(key->EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key,1)))
                .orElseGet(()->new ItemStack(Items.EMERALD));
    }

    static ItemStack part(Unit officer) {
        var weapon=Equipment.create(switch (officer) {
            case KNIGHT -> "spear";
            case TAMER -> "dagger";
            default -> "axe";
        },"steel");
        return Equipment.parts(weapon).getFirst().copy();
    }

    static void reward(Officer officer,int stageBeforeKill) {
        if (!(officer.level() instanceof ServerLevel level)) return;
        officer.spawnAtLocation(part(officer.unit));
        officer.spawnAtLocation(OfficerMarks.mark(officer.unit));
        if (officer.unit==Unit.ARCHMAGE || officer.unit==Unit.GENERAL || officer.getRandom().nextInt(4)==0)
            officer.spawnAtLocation(book(level,stageBeforeKill>=3 && officer.unit.grade>=3));
    }

    @SubscribeEvent public static void drops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || !mob.getTags().contains(IllagerArmy.MEMBER) || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)
                || !(event.getSource().getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer
                || player.isCreative() || player.isSpectator()) return;
        var unit=IllagerArmy.unit(mob);
        if (unit==null || unit.officer()) return;
        var stack=switch(unit) {
            case HOUND -> Materials.SINEW.toStack();
            case RAVAGER,RIDER -> Materials.HARD_HORN.toStack();
            case EVOKER,HEXER -> book(level,false);
            case SHIELD -> new ItemStack(Items.IRON_INGOT);
            default -> new ItemStack(mob.getRandom().nextBoolean()?Items.LEATHER:Items.STRING,2);
        };
        var item=new ItemEntity(level,mob.getX(),mob.getY()+.25,mob.getZ(),stack);
        item.setDefaultPickUpDelay();
        event.getDrops().add(item);
    }
}
