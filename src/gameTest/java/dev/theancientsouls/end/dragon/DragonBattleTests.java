package dev.theancientsouls.end.dragon;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.enchant.RuneTiers;
import dev.theancientsouls.events.EventEncounters;
import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.entity.projectile.DragonFireball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.crafting.SmithingTransformRecipe;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.levelgen.feature.SpikeFeature;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DragonBattleTests {
    private static final String BATCH="dragon_battle";

    private static EnderDragon guardian(ServerLevel end,boolean previous) {
        var dragon=EntityType.ENDER_DRAGON.create(end);
        dragon.setDragonFight(new EndDragonFight(end,end.getSeed(),new EndDragonFight.Data(
                false,false,previous,false,Optional.of(dragon.getUUID()),Optional.empty(),Optional.empty())));
        dragon.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
        dragon.setSilent(true);
        return dragon;
    }

    @GameTest(template="empty",batch=BATCH)
    public static void dragonThresholdPersistenceAndNewIdentity(GameTestHelper t) {
        var end=t.getLevel().getServer().getLevel(Level.END);
        var first=guardian(end,false);
        t.assertTrue(DragonBattle.active(first) && Affinity.ENDER.matches(first) && Affinity.MYTH.matches(first),"guardian identity");
        first.setHealth(140);
        t.assertTrue(DragonBattle.phase(first)==1,"early 70%");
        first.setHealth(139);
        t.assertTrue(DragonBattle.phase(first)==2,"missing phase two");
        first.setHealth(60);
        t.assertTrue(DragonBattle.phase(first)==2,"early 30%");
        first.setHealth(59);
        t.assertTrue(DragonBattle.phase(first)==3,"missing phase three");
        first.setHealth(200);
        var state=DragonBattle.state(first);
        state.putInt("Clock",129);
        state.putInt("Mode",2);
        var copy=EntityType.ENDER_DRAGON.create(end);
        copy.load(first.saveWithoutId(new CompoundTag()));
        t.assertTrue(DragonBattle.phase(copy)==3 && DragonBattle.state(copy).getInt("Clock")==129
                && DragonBattle.state(copy).getInt("Mode")==2,"heal/save rewound phase or flight");
        var ritual=guardian(end,true);
        t.assertTrue(DragonBattle.active(ritual) && DragonBattle.phase(ritual)==1 &&
                !DragonBattle.state(ritual).contains("Clock"),"old phase on respawn");
        ritual.setHealth(20);
        t.assertTrue(DragonBattle.phase(ritual)==3,"two-threshold hit");
        ritual.getPhaseManager().setPhase(EnderDragonPhase.DYING);
        t.assertTrue(!DragonBattle.active(ritual),"death flight intercepted");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH,timeoutTicks=350)
    public static void dragonLiveCrystalsAndHealing(GameTestHelper t) {
        var end=t.getLevel().getServer().getLevel(Level.END);
        var spike=SpikeFeature.getSpikesForLevel(end).getFirst();
        var at=new BlockPos(spike.getCenterX(),spike.getHeight()+10,spike.getCenterZ());
        var chunk=new ChunkPos(at);
        t.startSequence().thenWaitUntil(()->{
            end.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,chunk,0,-1);
            end.getChunkAt(at);
            t.assertTrue(end.areEntitiesLoaded(chunk.toLong()),"waiting for spike");
        }).thenExecute(()->{
            int prior=DragonBattle.crystals(end);
            var extras=new ArrayList<EndCrystal>();
            var dragon=guardian(end,false);
            dragon.setPos(at.getCenter().add(0,6,0));
            // The isolated guardian is never added. Apply the real join scaling before measuring loss.
            dev.theancientsouls.expedition.PressureCombat.join(
                    new net.neoforged.neoforge.event.entity.EntityJoinLevelEvent(dragon,end));
            var p=new FakePlayer(end,new GameProfile(UUID.randomUUID(),"Crystal"));
            p.setGameMode(GameType.SURVIVAL);
            p.setPos(at.getCenter().add(4,6,0));
            try {
                for (int i=0;i<10;i++) {
                    var crystal=EntityType.END_CRYSTAL.create(end);
                    crystal.setPos(at.getCenter().add(0,i*.5,0));
                    t.assertTrue(end.addFreshEntity(crystal),"crystal join");
                    extras.add(crystal);
                }
                for (int count:new int[]{10,5,0}) {
                    while (extras.size()>count) extras.removeLast().discard();
                    int live=DragonBattle.crystals(end);
                    t.assertTrue(live==prior+count,"stale crystal count "+live+" initial "+prior);
                    dragon.invulnerableTime=0;
                    float before=dragon.getHealth();
                    dragon.hurt(dragon.head,end.damageSources().playerAttack(p),10);
                    float loss=before-dragon.getHealth();
                    t.assertTrue(Math.abs(loss-DragonBattle.remaining(10,live))<.001 && loss>0,"unexpected reduction "+loss);
                    if (count==10) dragon.nearestCrystal=extras.getFirst();
                    if (count!=5) {
                        dragon.tickCount+=10;
                        float damaged=dragon.getHealth();
                        dragon.aiStep();
                        t.assertTrue(dragon.getHealth()==damaged+(count==10?1:0),"crystal healing "+count);
                    }
                }
            } finally { for (var c:extras) c.discard(); }
        }).thenSucceed();
    }

    @GameTest(template="empty",batch=BATCH,timeoutTicks=400)
    public static void dragonAlternationAcrossHealthStages(GameTestHelper t) {
        var end=t.getLevel().getServer().getLevel(Level.END);
        for (int x=-2;x<=1;x++) for (int z=-2;z<=1;z++) end.getChunk(x,z);
        var player=new FakePlayer(end,new GameProfile(UUID.randomUUID(),"DragonWalk"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(0,75,0);
        for (int stage=1;stage<=3;stage++) {
            var dragon=guardian(end,stage>1);
            dragon.setHealth(stage==3?50:stage==2?100:200);
            dragon.setPos(0,101,0);
            var tag=DragonBattle.state(dragon);
            boolean landed=false,walked=false,flew=false;
            Vec3 start=null;
            for (int i=0;i<680;i++) {
                DragonFlight.advance(end,dragon,tag,DragonBattle.phase(dragon),player);
                if (tag.getInt("Mode")==2) {
                    if (!landed) start=dragon.position();
                    landed=true;
                    if (dragon.position().subtract(start).horizontalDistanceSqr()>.01) walked=true;
                } else if (landed && tag.getInt("Clock")>18 && dragon.getY()>start.y+4) {
                    flew=true;
                    break;
                }
            }
            for (var fire:end.getEntitiesOfClass(DragonFireball.class,new AABB(-80,0,-80,80,160,80),f->f.getOwner()==dragon))
                fire.discard();
            t.assertTrue(landed && walked && flew && DragonBattle.phase(dragon)==stage,"flight stage "+stage+
                    " landing="+landed+" moving="+walked+" takeoff="+flew);
        }
        t.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void dragonGravityAndSmithing(GameTestHelper t) {
        var level=t.getLevel();
        var p=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"DragonEdge"));
        p.setGameMode(GameType.SURVIVAL);
        var at=t.absolutePos(new BlockPos(7,5,7));
        p.setPos(at.getBottomCenter());
        p.setOnGround(true);
        for (int i=0;i<4;i++) level.setBlock(at.east(i).below(),Blocks.END_STONE.defaultBlockState(),2);
        Vec3 push=DragonArts.impulse(new Vec3(2,0,0));
        Vec3 pull=DragonArts.impulse(new Vec3(10,0,0));
        t.assertTrue(push.x>0 && pull.x<0 && DragonArts.impulse(new Vec3(15,0,0)).lengthSqr()==0,"gravity direction");
        t.assertTrue(EventEncounters.safePull(level,p,push),"safe path denied");
        level.setBlock(at.east().below(),Blocks.AIR.defaultBlockState(),2);
        t.assertTrue(!EventEncounters.safePull(level,p,push),"forced off a ledge");
        var id=ResourceLocation.fromNamespaceAndPath(MOD_ID,"expedition/oath_wings");
        var recipe=(SmithingTransformRecipe)level.getRecipeManager().byKey(id).orElseThrow().value();
        var base=new ItemStack(Items.ELYTRA);
        base.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,Component.literal("Carried"));
        var input=new SmithingRecipeInput(new ItemStack(Items.SPIRE_ARMOR_TRIM_SMITHING_TEMPLATE),base,
                new ItemStack(DragonRelics.SCALE.get()));
        var result=recipe.assemble(input,level.registryAccess());
        t.assertTrue(recipe.matches(input,level) && result.is(DragonRelics.WINGS.get()) && result.getMaxDamage()==864
                && result.getHoverName().getString().equals("Carried") && result.canElytraFly(p),"lost glider or components");
        var key=level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(DragonRelics.SKYBOUND);
        t.assertTrue(RuneTiers.tier(key).equals(RuneTiers.PINNACLE),"missing pinnacle budget");
        t.succeed();
    }
}
