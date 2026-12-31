package dev.theancientsouls.golden.tribe;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.golden.trade.PiglinTrade;
import dev.theancientsouls.golden.trade.PiglinTrade.Role;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class TribalTests {
    private record Spawn(BlockPos pos,Role role) {}
    private static final class MapPlan implements TribalPiece.Plan {
        final Map<BlockPos,Block> blocks=new HashMap<>();
        final List<Spawn> pigs=new ArrayList<>();
        @Override public void block(int x,int y,int z,Block block) {
            blocks.put(new BlockPos(x,y,z),block);
        }
        @Override public void station(int x,int z,Role role) {
            pigs.add(new Spawn(new BlockPos(x,0,z),role));
        }
        @Override public void storage(int x,int z) { block(x,0,z,Blocks.BARREL); }
        boolean walk(BlockPos p) {
            return blocks.get(p)==Blocks.AIR && blocks.get(p.above())==Blocks.AIR
                    && blocks.containsKey(p.below()) && blocks.get(p.below())!=Blocks.AIR;
        }
    }

    @GameTest(template="empty")
    public static void fiveMarketsAndForeignPatrols(GameTestHelper t) {
        var biomes=t.getLevel().registryAccess().registryOrThrow(Registries.BIOME);
        for (var home:Tribe.ALL) {
            t.assertTrue(Tribe.local(biomes.getHolderOrThrow(home.biome))==home,"biome "+home);
            for (int variant=-1;variant<4;variant++) {
                boolean outpost=variant>=0;
                var tribe=outpost ? home.foreign(variant) : home;
                var piece=new TribalPiece(BlockPos.ZERO,tribe,outpost);
                var plan=new MapPlan();
                piece.build(plan);
                t.assertTrue(plan.blocks.get(new BlockPos(0,outpost?5:7,outpost?7:31))==Blocks.SHROOMLIGHT,
                        "missing lit market entrance "+tribe);
                if (!outpost) for (int sign:new int[]{-1,1})
                    t.assertTrue(plan.blocks.get(new BlockPos(sign*5,0,25))==tribe.roof
                            && plan.walk(new BlockPos(sign*5,0,27)),"counter or stall entrance "+tribe);
                var tag=piece.marker();
                t.assertTrue((tribe!=home)==outpost && tag.getBoolean("Outpost")==outpost
                        && tag.getInt("Tribe")==tribe.ordinal(),"wrong outpost origin "+home);
                t.assertTrue(plan.blocks.keySet().stream().allMatch(piece.getBoundingBox()::isInside)
                        && plan.blocks.containsValue(tribe.post) && plan.blocks.containsValue(tribe.roof),"layout "+tribe);
                for (var pig:plan.pigs) {
                    t.assertTrue(plan.walk(pig.pos),"spawn blocked "+tribe+pig);
                    if (outpost) t.assertFalse(pig.role.ignoresGold(),"hostile camp");
                    if (pig.role.ignoresGold()) t.assertTrue(pig.pos.getZ()<5,"elite at market");
                }
                t.assertTrue(plan.pigs.stream().anyMatch(p->p.role==Role.PATROL)
                        && plan.pigs.stream().anyMatch(p->p.role==(outpost?Role.CARAVAN:Role.TRADER)),"missing patrol/merchant");
                for (int z=0;z<=(outpost?7:31);z++) t.assertTrue(plan.walk(new BlockPos(0,0,z)),"road "+z);
                if (!outpost) for (int x=-7;x<=7;x++)
                    t.assertTrue(plan.walk(new BlockPos(x,0,20)),"market alley "+x);
            }
        }
        t.succeed();
    }

    @GameTest(template="empty")
    public static void foreignSoldiersKeepTheirGear(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(new BlockPos(2,1,2));
        for (var tribe:Tribe.ALL) for (var role:List.of(Role.PATROL,Role.ELITE,Role.CARAVAN)) {
            var pig=EntityType.PIGLIN.create(level);
            pig.setPos(pos.getBottomCenter());
            Garrison.station(pig,pos,tribe,role);
            t.assertTrue(level.addFreshEntity(pig),"join "+tribe);
            var nbt=pig.saveWithoutId(new CompoundTag());
            pig.discard();
            var next=EntityType.PIGLIN.create(level);
            next.load(nbt);
            t.assertTrue(PiglinTrade.role(next)==role && PiglinTrade.tribe(next)==tribe.ordinal(),"changed post");
            var chest=next.getItemBySlot(EquipmentSlot.CHEST);
            var hand=next.getMainHandItem();
            t.assertTrue(Equipment.isEquipment(chest) && !GearPolicy.disabled(chest) && !GearPolicy.disabled(hand)
                    && !hand.isEmpty() && (role.merchant() || ItemStack.isSameItemSameComponents(hand,tribe.weapon(false))),
                    "replacement altered "+tribe+role+" "+chest+" "+hand);
        }
        t.succeed();
    }

    @GameTest(template="empty")
    public static void fiveTelegraphsAndEscapes(GameTestHelper t) {
        var forward=new Vec3(1,0,0);
        var mark=new Vec3(4,0,0);
        var hit=List.of(new Vec3(3,0,1.5),new Vec3(9,0,0),mark,new Vec3(0,0,-4),new Vec3(-4,0,-2));
        var miss=List.of(new Vec3(-1,0,0),new Vec3(4,0,1.5),Vec3.ZERO,new Vec3(2,0,2),Vec3.ZERO);
        for (var tribe:Tribe.ALL) t.assertTrue(TribalChief.catches(tribe,hit.get(tribe.ordinal()),forward,mark)
                && !TribalChief.catches(tribe,miss.get(tribe.ordinal()),forward,mark)
                && !TribalChief.catches(tribe,hit.get(tribe.ordinal()).add(0,4,0),forward,mark),"counter "+tribe);
        t.succeed();
    }

    @GameTest(template="empty")
    public static void crestsCraftExclusiveOaths(GameTestHelper t) {
        var level=t.getLevel();
        var access=level.registryAccess();
        var keys=access.registryOrThrow(Registries.ENCHANTMENT);
        var target=EntityType.PIG.create(level);
        target.setPos(t.absolutePos(new BlockPos(1,1,1)).getBottomCenter());
        var actor=EntityType.ZOMBIE.create(level);
        for (var tribe:Tribe.ALL) {
            var id=ResourceLocation.fromNamespaceAndPath(MOD_ID,tribe.id+"_oath");
            var key=keys.getHolderOrThrow(net.minecraft.resources.ResourceKey.create(Registries.ENCHANTMENT,id));
            var input=CraftingInput.of(3,1,List.of(new ItemStack(PiglinTribes.CRESTS.get(tribe).get()),
                    new ItemStack(Items.BOOK),new ItemStack(Items.LAPIS_LAZULI)));
            var recipe=level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,level).orElseThrow();
            var book=recipe.value().assemble(input,access);
            t.assertTrue(book.is(Items.ENCHANTED_BOOK) && book.get(DataComponents.STORED_ENCHANTMENTS).getLevel(key)==1,
                    "wrong book "+id);
            var weapon=tribe.weapon(true);
            var parts=Equipment.parts(weapon);
            parts.getFirst().enchant(key,1);
            t.assertTrue(dev.theancientsouls.enchant.Enchanting.apply(weapon,parts,false),"oath incompatible with "+id);
            float damage=EnchantmentHelper.modifyDamage(level,weapon,target,level.damageSources().mobAttack(actor),5);
            t.assertTrue(damage==5.5f,"non-native damage "+id+" "+damage);
            for (var other:Tribe.ALL) if (other!=tribe) t.assertFalse(Enchantment.areCompatible(key,
                    keys.getHolderOrThrow(net.minecraft.resources.ResourceKey.create(Registries.ENCHANTMENT,
                            ResourceLocation.fromNamespaceAndPath(MOD_ID,other.id+"_oath")))),"oath stacking");
        }
        t.succeed();
    }
}
