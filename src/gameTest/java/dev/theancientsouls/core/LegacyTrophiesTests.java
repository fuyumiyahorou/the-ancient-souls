package dev.theancientsouls.core;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.ecology.RockBeast;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.expedition.trophies.LegacyTrophies;
import dev.theancientsouls.illager.army.IllagerArmy;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class LegacyTrophiesTests {
    private record Path(String boss,String ingredient,String rune,int level,String charm) {}
    private static final List<Path> PATHS=List.of(
            new Path("guardian_snow","frost_plate","frost_walker",1,null),
            new Path("guardian_fire","ember_scale","fire_protection",3,null),
            new Path("guardian_sky","wind_membrane","feather_falling",3,null),
            new Path("delve_1","ring_basalt","protection",2,null),
            new Path("delve_2","censer_heart","fire_aspect",2,null),
            new Path("delve_3","folded_star","infinity",1,null),
            new Path("spire_cinder_warden","spire_seal","power",4,null),
            new Path("raid_ravager","ravager_horn","knockback",2,"horn_pendant"),
            new Path("raid_evoker","evoker_sigil","looting",2,"fang_pendant"),
            new Path("elder_guardian","prism_lens","respiration",3,"prism_pendant"),
            new Path("den_chief","den_crest","blast_protection",2,"den_pendant"));
    private static ItemStack item(String name) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,name)).getDefaultInstance();
    }
    private static ItemStack craft(GameTestHelper t,CraftingInput grid) {
        var level=t.getLevel();
        return level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,grid,level)
                .map(holder->holder.value().assemble(grid,level.registryAccess())).orElse(ItemStack.EMPTY);
    }
    @GameTest(template="empty",batch="legacy_trophies")
    public static void allElevenPathsAndNeckSlots(GameTestHelper t) {
        var level=t.getLevel();
        var runes=level.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var damage=level.damageSources();
        var sources=List.of(damage.mobAttack(EntityType.RAVAGER.create(level)),damage.mobAttack(EntityType.VEX.create(level)),
                damage.drown(),damage.inWall());
        var empty=ItemStack.EMPTY;
        try(var p=new Survivor(t)) {
            int slot=0;
            for(var path:PATHS) {
                var grid=CraftingInput.of(3,1,List.of(new ItemStack(Items.BOOK),new ItemStack(Items.LAPIS_LAZULI),item(path.ingredient)));
                var book=craft(t,grid);
                var rune=runes.getHolder(ResourceLocation.withDefaultNamespace(path.rune)).orElseThrow();
                t.assertTrue(book.is(Items.ENCHANTED_BOOK)
                        && book.get(DataComponents.STORED_ENCHANTMENTS).getLevel(rune)==path.level,"book "+path.boss);
                if(path.charm==null) continue;
                var copper=new ItemStack(Items.COPPER_INGOT);
                var neck=craft(t,CraftingInput.of(3,3,List.of(empty,new ItemStack(Items.STRING),empty,copper,empty,
                        copper.copy(),empty,item(path.ingredient),empty)));
                t.assertTrue(!neck.isEmpty() && neck.is(item(path.charm).getItem()),"charm "+path.boss);
                Accessories.replace(p,Accessories.encode(p,List.of(empty,empty,neck,empty,empty)));
                for(int i=0;i<sources.size();i++) {
                    var event=new LivingIncomingDamageEvent(p,new DamageContainer(sources.get(i),20));
                    LegacyTrophies.wearer(event);
                    t.assertTrue(event.getAmount()==(i==slot?15:20),"wrong ward "+path.charm+"/"+i);
                }
                slot++;
            }
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch="legacy_trophies")
    public static void ledgerOnlyAwardsEligibleChiefs(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(new BlockPos(8,8,8));
        var area=new AABB(pos).inflate(6);
        var loot=level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
        boolean original=loot.get();
        try(var pressure=new DelveBattlePressure(level);var p=new Survivor(t)) {
            loot.set(true,level.getServer());
            p.setPos(pos.getCenter().add(0,0,3));
            for(var path:PATHS) if(path.charm!=null) for(boolean eligible:new boolean[]{false,true}) {
                var old=Set.copyOf(level.getEntitiesOfClass(ItemEntity.class,area));
                Mob mob=switch(path.boss) {
                    case "raid_ravager"->IllagerArmy.create(level,pos,IllagerArmy.Unit.RAVAGER);
                    case "raid_evoker"->IllagerArmy.create(level,pos,IllagerArmy.Unit.EVOKER);
                    case "elder_guardian"->EntityType.ELDER_GUARDIAN.create(level);
                    default->RockBeast.TYPE.get().create(level);
                };
                mob.setPos(pos.getCenter());
                if(eligible && path.boss.startsWith("raid_")) {
                    mob.addTag(MOD_ID+":siege");
                    mob.getPersistentData().putUUID(MOD_ID+":siege",UUID.randomUUID());
                }
                if(eligible && mob instanceof RockBeast) {
                    var tag=mob.saveWithoutId(new CompoundTag());
                    tag.putLong("GuardDen",pos.asLong());
                    mob.load(tag);
                }
                t.assertTrue(level.addFreshEntity(mob),"spawn "+path.boss);
                var source=!eligible && mob.getType()==EntityType.ELDER_GUARDIAN
                        ?level.damageSources().generic():level.damageSources().playerAttack(p);
                mob.hurt(source,10000);
                var drops=level.getEntitiesOfClass(ItemEntity.class,area,e->!old.contains(e));
                int count=drops.stream().map(ItemEntity::getItem).filter(stack->stack.is(item(path.ingredient).getItem()))
                        .mapToInt(ItemStack::getCount).sum();
                t.assertTrue(mob.isDeadOrDying() && count==(eligible?1:0) && WorldPressure.hasSlain(level,path.boss)==eligible,
                        "credit "+path.boss+" eligible="+eligible+" count="+count);
                drops.forEach(ItemEntity::discard);
                mob.discard();
            }
        } finally { loot.set(original,level.getServer()); }
        t.succeed();
    }
}
