package dev.theancientsouls.realms;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.enchant.BookPlan;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class RealmRuneEffectsTests {
    private static final String BATCH = "realm_rune_effects";
    private RealmRuneEffectsTests() {}

    private static ItemStack weapon(GameTestHelper test,String type,int rune) {
        boolean sword = type.equals("sword");
        var part = sword ? Equipment.parts(Equipment.create("sword","iron")).getFirst() : Fittings.core(type);
        if (rune != 0) {
            var plan = new BookPlan(part,RealmRunes.book(test.getLevel(),rune),Rules.server());
            part = plan.output("");
            test.assertTrue(!part.isEmpty(),"book rejected by " + type + ": " + plan.issue());
        }
        var grip = Items.STICK.getDefaultInstance();
        var tie = Items.STRING.getDefaultInstance();
        var result = sword ? EquipmentTemplate.SWORD.assemble(List.of(part,grip,Equipment.guard("iron"),tie))
                : Equipment.assemble(part,grip,tie);
        test.assertTrue(Equipment.isEquipment(result) && !Equipment.broken(result)
                && result.isEnchanted()==(rune!=0),"inactive " + type + "/" + rune);
        return result;
    }

    private static Cow target(GameTestHelper test,ServerLevel level,BlockPos at,int armor) {
        var cow = EntityType.COW.create(level);
        cow.setPos(at.getBottomCenter());
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(80);
        cow.getAttribute(Attributes.ARMOR).setBaseValue(armor);
        cow.setHealth(cow.getMaxHealth());
        test.assertTrue(level.addFreshEntity(cow),"missing target");
        return cow;
    }

    private static float strike(GameTestHelper test,BlockPos at,ItemStack gear,int armor,boolean burning,boolean weaken) {
        return strike(test,test.getLevel(),at,gear,armor,burning,weaken);
    }

    private static float strike(GameTestHelper test,ServerLevel level,BlockPos at,ItemStack gear,int armor,
            boolean burning,boolean weaken) {
        var attacker = EntityType.VINDICATOR.create(level);
        attacker.setPos(at.north().getBottomCenter());
        attacker.setItemSlot(EquipmentSlot.MAINHAND,gear.copy());
        var cow = target(test,level,at,armor);
        try {
            if (burning) cow.igniteForSeconds(5);
            test.assertTrue(cow.isOnFire()==burning,"wrong pre-hit fire state");
            test.assertTrue(attacker.doHurtTarget(cow) && cow.isAlive() && cow.getHealth()<cow.getMaxHealth(),
                    "no main-hand damage");
            var effect = cow.getEffect(MobEffects.WEAKNESS);
            test.assertTrue(weaken ? effect!=null && effect.getDuration()==60 && effect.getAmplifier()==1 : effect==null,
                    "wrong weakness for burning=" + burning + " with " + gear);
            test.assertTrue(!cow.hasEffect(MobEffects.GLOWING) && !cow.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),
                    "ranged effect on direct damage");
            return cow.getMaxHealth()-cow.getHealth();
        } finally {
            cow.discard();
        }
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void brineArmorReduction(GameTestHelper test) {
        var level = test.getLevel();
        var at = test.absolutePos(new BlockPos(16,8,16));
        var original = level.getBiome(at).unwrapKey().orElseThrow();
        var state = level.getBlockState(at);
        var plain = weapon(test,"sword",0);
        var echo = weapon(test,"sword",1);
        try {
            test.setBiome(Biomes.PLAINS);
            test.assertTrue(level.getFluidState(at).isEmpty() && !level.getBiome(at).is(BiomeTags.IS_OCEAN),"wet baseline");
            float raw = strike(test,at,plain,0,false,false);
            float dry = strike(test,at,plain,20,false,false);
            float inactive = strike(test,at,echo,20,false,false);
            test.assertTrue(raw > dry && Math.abs(dry-inactive)<.001,"dry armour control");
            level.setBlock(at,Blocks.WATER.defaultBlockState(),2);
            float underwater = strike(test,at,echo,20,false,false);
            float wetPlain = strike(test,at,plain,20,false,false);
            // Armour effectiveness is the fraction absorbed, before the final damage multiplier.
            test.assertTrue(Math.abs(wetPlain-dry)<.001 && Math.abs(underwater-dry-.25F*raw)<.001,
                    "wet armour mismatch: raw=" + raw + " plain=" + dry + " wet=" + underwater);
            level.setBlock(at,state,2);
            test.setBiome(Biomes.OCEAN);
            test.assertTrue(level.getFluidState(at).isEmpty() && level.getBiome(at).is(BiomeTags.IS_OCEAN),
                    "dry ocean fixture");
            float ocean = strike(test,at,echo,20,false,false);
            test.assertTrue(Math.abs(ocean-underwater)<.001,"ocean did not match wet hit");
        } finally {
            level.setBlock(at,state,2);
            test.setBiome(original);
        }
        test.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void quenchBurningVictim(GameTestHelper test) {
        var at = test.absolutePos(new BlockPos(8,5,8));
        var blade = weapon(test,"sword",2);
        strike(test,at,blade,0,false,false);
        strike(test,at,weapon(test,"sword",0),0,true,false);
        strike(test,at,blade,0,true,true);
        test.succeed();
    }

    private static void shoot(GameTestHelper test,ServerLevel level,BlockPos start,String type,boolean enchanted,
            int distance,boolean active) {
        var gear = weapon(test,type,enchanted ? 3 : 0);
        var shooter = type.equals("bow") ? EntityType.SKELETON.create(level) : EntityType.PILLAGER.create(level);
        shooter.setPos(start.getBottomCenter());
        shooter.setItemSlot(EquipmentSlot.MAINHAND,gear);
        var cow = target(test,level,start.south(distance),0);
        try {
            if (shooter instanceof Skeleton skeleton) skeleton.performRangedAttack(cow,1);
            else {
                gear.set(DataComponents.CHARGED_PROJECTILES,ChargedProjectiles.of(Items.ARROW.getDefaultInstance()));
                ((CrossbowItem)gear.getItem()).performShooting(level,shooter,InteractionHand.MAIN_HAND,gear,3,0,null);
            }
            var arrows = level.getEntitiesOfClass(AbstractArrow.class,shooter.getBoundingBox().inflate(3),
                    arrow -> arrow.getOwner()==shooter);
            test.assertTrue(arrows.size()==1,"no single " + type + " projectile");
            var arrow = arrows.getFirst();
            try {
                // Remove spread only. Let vanilla integrate the flight, collision and weapon-sourced post-attack.
                arrow.setPos(start.getCenter());
                arrow.setNoGravity(true);
                arrow.setDeltaMovement(0,0,3);
                shooter.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);
                for (int i=0;i<9 && !arrow.isRemoved() && cow.getHealth()==cow.getMaxHealth();i++) arrow.tick();
                test.assertTrue(cow.isAlive() && cow.getHealth()<cow.getMaxHealth(),"arrow did not connect");
                var glow = cow.getEffect(MobEffects.GLOWING);
                var slow = cow.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
                test.assertTrue(active ? glow!=null && glow.getDuration()==100 && glow.getAmplifier()==0
                                && slow!=null && slow.getDuration()==40 && slow.getAmplifier()==0 : glow==null && slow==null,
                        "rift effects " + type + " enchanted=" + enchanted + " distance=" + distance
                                + " glow=" + glow + " slow=" + slow);
            } finally {
                arrow.discard();
            }
        } finally {
            cow.discard();
        }
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void riftArrowBoundary(GameTestHelper test) {
        var start = test.absolutePos(new BlockPos(12,6,6));
        for (var type : List.of("bow","crossbow")) {
            shoot(test,test.getLevel(),start,type,false,17,false);
            shoot(test,test.getLevel(),start,type,true,15,false);
            shoot(test,test.getLevel(),start,type,true,16,true);
        }
        test.succeed();
    }

    @GameTest(template="empty",batch="realm_rune_dimensions",timeoutTicks=400)
    public static void realmConditionsWithoutFireOrDistance(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var nether = server.getLevel(Level.NETHER);
        var end = server.getLevel(Level.END);
        var start = new BlockPos(8,224,5);
        var chunk = new ChunkPos(start);
        for (var level : List.of(nether,end)) {
            level.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,chunk,0,-1);
            level.getChunkAt(start);
        }
        test.startSequence().thenWaitUntil(() -> {
            for (var level : List.of(nether,end)) {
                level.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,chunk,0,-1);
                test.assertTrue(level.areEntitiesLoaded(chunk.toLong()),"waiting for " + level.dimension());
            }
        }).thenExecute(() -> {
            var blade = weapon(test,"sword",2);
            strike(test,nether,start,weapon(test,"sword",0),0,false,false);
            strike(test,nether,start,blade,0,false,true);
            strike(test,end,start,blade,0,false,false);
            for (var type : List.of("bow","crossbow")) {
                shoot(test,nether,start,type,true,4,false);
                shoot(test,end,start,type,false,4,false);
                shoot(test,end,start,type,true,4,true);
            }
        }).thenSucceed();
    }
}
