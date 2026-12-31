package dev.theancientsouls.core;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.bosses.BossRecovery;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.infernal.command.BoneMarshal;
import dev.theancientsouls.infernal.command.MarshalRelics;
import dev.theancientsouls.infernal.command.MarshalWyrm;
import dev.theancientsouls.trauma.Trauma;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class BoneMarshalTests {
    private static final BlockPos SITE = new BlockPos(648,210,648);

    @GameTest(template="empty",batch="marshal_relic")
    public static void relicRecipeAndCooldown(GameTestHelper t) {
        var level=t.getLevel();
        var gold=Items.GOLD_INGOT.getDefaultInstance();
        var fire=Items.FIRE_CHARGE.getDefaultInstance();
        var grid=CraftingInput.of(3,3,List.of(gold,ItemStack.EMPTY,gold,
                ItemStack.EMPTY,Items.BLAZE_ROD.getDefaultInstance(),ItemStack.EMPTY,
                fire,MarshalRelics.SIGIL.toStack(),fire));
        var recipe=level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,grid,level).orElseThrow().value();
        var charm=recipe.assemble(grid,level.registryAccess());
        t.assertTrue(charm.is(MarshalRelics.CHARM.get()),"wrong infernal charm");
        try (var p=new Survivor(t)) {
            var rack=NonNullList.withSize(Accessories.SIZE,ItemStack.EMPTY);
            rack.set(2,charm);
            Accessories.replace(p,Accessories.encode(p,rack));
            PlayerState.vitals(p).putFloat("hp_chest",4);
            p.addEffect(new MobEffectInstance(MobEffects.WITHER,80));
            MarshalRelics.ward(new PlayerTickEvent.Pre(p));
            t.assertTrue(!p.hasEffect(MobEffects.WITHER) && Trauma.hp(p,1)==6,"wither removal and healing");
            p.addEffect(new MobEffectInstance(MobEffects.WITHER,80));
            MarshalRelics.ward(new PlayerTickEvent.Pre(p));
            t.assertTrue(p.hasEffect(MobEffects.WITHER) && Trauma.hp(p,1)==6,"missing cooldown");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="marshal_duel",timeoutTicks=360)
    public static void mountedTransferAndTransition(GameTestHelper t) {
        var level=t.getLevel().getServer().getLevel(Level.NETHER);
        var chunk=new ChunkPos(SITE);
        t.startSequence().thenWaitUntil(()->{
            level.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,chunk,0,-31);
            level.getChunkAt(SITE);
            t.assertTrue(level.areEntitiesLoaded(chunk.toLong()),"marshal entity index");
        }).thenExecute(()->encounter(t,level)).thenSucceed();
    }

    private static void encounter(GameTestHelper t, ServerLevel level) {
        var area=new AABB(SITE).inflate(7,14,7);
        var landing=SITE.below();
        var previous=level.getBlockState(landing);
        t.assertTrue(previous.isAir(),"occupied test site");
        level.setBlock(landing,Blocks.NETHER_BRICKS.defaultBlockState(),2);
        try (var ledger=new DelveBattlePressure(level); var p=new Survivor(t);
             var q=new Survivor(t,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"MarshalSecond"))) {
            p.teleportTo(level,SITE.getX()+2.5,SITE.getY(),SITE.getZ()+.5,0,0);
            p.hasChangedDimension();
            q.teleportTo(level,SITE.getX()-2.5,SITE.getY(),SITE.getZ()+.5,0,0);
            q.hasChangedDimension();
            var leader=(BoneMarshal)BoneMarshal.create(level);
            leader.moveTo(SITE.getBottomCenter());
            t.assertTrue(level.addFreshEntity(leader),"marshal join");
            UUID id=leader.getUUID();
            level.tickNonPassenger(leader);
            t.assertTrue(leader.getVehicle() instanceof MarshalWyrm,"missing vehicle");
            var dragon=(MarshalWyrm)leader.getVehicle();
            t.assertTrue(BossIdentities.of(dragon)==null && !BossIdentities.of(leader).apex()
                    && !p.startRiding(dragon),"mount earned a boss identity or allowed a rider");
            float hp=dragon.getHealth();
            var attack=p.damageSources().playerAttack(p);
            t.assertTrue(dragon.hurt(attack,10),"direct hit");
            float loss=hp-dragon.getHealth();
            dragon.invulnerableTime=0;
            hp=dragon.getHealth();
            t.assertTrue(leader.hurt(q.damageSources().playerAttack(q),10)
                    && leader.getHealth()==leader.getMaxHealth() && hp-dragon.getHealth()>loss,
                    "precision transfer");
            dragon.invulnerableTime=0;
            var blast=p.damageSources().explosion(p,p);
            t.assertTrue(leader.hurt(blast,8),"shared blast");
            hp=dragon.getHealth();
            dragon.invulnerableTime=0;
            t.assertTrue(!dragon.hurt(blast,8) && hp==dragon.getHealth(),"double-counted blast");
            var tag=new CompoundTag();
            t.assertTrue(dragon.save(tag),"mount save");
            leader.discard();
            dragon.discard();
            dragon=(MarshalWyrm)EntityType.loadEntityRecursive(tag,level,e->e);
            t.assertTrue(dragon!=null && level.tryAddFreshEntityWithPassengers(dragon)
                    && dragon.getFirstPassenger() instanceof BoneMarshal,"mount reload");
            leader=(BoneMarshal)dragon.getFirstPassenger();
            t.assertTrue(id.equals(leader.getUUID()) && dragon.getHealth()==hp,"changed rider or mount after load");
            dragon.setPos(SITE.getBottomCenter().add(4,8,0));
            dragon.invulnerableTime=0;
            var fatal=level.damageSources().generic();
            t.assertTrue(dragon.hurt(fatal,10000) && !leader.isPassenger() && leader.onFoot()
                    && leader.blockPosition().equals(SITE) && !leader.hurt(fatal,10000)
                    && leader.getHealth()==leader.getMaxHealth() && WorldPressure.bossCount(level)==0,
                    "failed landing, overkill, or duplicate boss");
            var saved=leader.saveWithoutId(new CompoundTag());
            leader.discard();
            leader=(BoneMarshal)BoneMarshal.create(level);
            leader.load(saved);
            t.assertTrue(level.addFreshEntity(leader),"on-foot reload");
            level.tickNonPassenger(leader);
            t.assertTrue(leader.onFoot() && !leader.isPassenger() && id.equals(leader.getUUID()),"phase reset");
            leader.invulnerableTime=0;
            t.assertTrue(leader.hurt(level.damageSources().generic(),10000)
                    && WorldPressure.bossCount(level)==1,"phase-one participants lost on environmental finisher");
            t.assertTrue(level.getEntitiesOfClass(ItemEntity.class,area,e->e.getItem().is(MarshalRelics.SIGIL.get()))
                    .size()==1,"missing sigil from final defeat");
            MarshalRelics.reward(leader,5);
            t.assertTrue(level.getEntitiesOfClass(ItemEntity.class,area,e->e.getItem().is(MarshalRelics.SIGIL.get()))
                    .size()==1,"duplicate sigil");
            leader.discard();
            dragon.discard();
            splitDuel(t,level,p,q,area);
        } finally {
            level.getEntitiesOfClass(Entity.class,area,e->e instanceof BoneMarshal || e instanceof MarshalWyrm
                    || e instanceof ItemEntity || e instanceof dev.theancientsouls.souls.SoulOrb).forEach(Entity::discard);
            level.setBlock(landing,previous,2);
        }
    }

    private static void splitDuel(GameTestHelper t,ServerLevel level,Survivor p,Survivor q,AABB area) {
        var leader=(BoneMarshal)BoneMarshal.create(level);
        leader.moveTo(SITE.getBottomCenter());
        t.assertTrue(level.addFreshEntity(leader),"second fortress marshal");
        level.tickNonPassenger(leader);
        var dragon=(MarshalWyrm)leader.getVehicle();
        t.assertTrue(leader.canAttack(p) && dragon.hurt(p.damageSources().playerAttack(p),10000)
                && leader.onFoot(),"first player did not finish mount");
        p.setPos(SITE.getBottomCenter().add(17,0,0));
        q.setPos(SITE.getBottomCenter().add(-17,0,0));
        leader.setHealth(leader.getMaxHealth()*.9f);
        float wounded=leader.getHealth();
        for (int i=1;i<BossRecovery.DELAY;i++) level.tickNonPassenger(leader);
        t.assertTrue(leader.onFoot() && leader.getHealth()==wounded,"premature healing or remount");
        var saved=leader.saveWithoutId(new CompoundTag());
        leader.discard();
        dragon.discard();
        // The real rest clock is serialized with the wounded rider.
        leader=(BoneMarshal)BoneMarshal.create(level);
        leader.load(saved);
        t.assertTrue(level.addFreshEntity(leader) && !leader.canAttack(p) && !leader.canAttack(q),"cross-border pursuit");
        level.tickNonPassenger(leader);
        float first=leader.getHealth();
        t.assertTrue(leader.onFoot() && Math.abs(first-wounded-leader.getMaxHealth()*BossRecovery.FRACTION)<.001f,
                "missing first pulse after reload or immediate remount");
        for (int i=0;i<19;i++) level.tickNonPassenger(leader);
        t.assertTrue(leader.onFoot() && leader.getHealth()==first,"healed faster than once per second");
        for (int i=0;i<100 && leader.onFoot();i++) level.tickNonPassenger(leader);
        t.assertTrue(leader.getVehicle() instanceof MarshalWyrm && !leader.onFoot()
                && !leader.getPersistentData().contains("the_ancient_souls:hunt_participation"),"stale encounter after timeout");
        p.setPos(SITE.getBottomCenter().add(2,0,0));
        q.setPos(SITE.getBottomCenter().add(-2,0,0));
        t.assertTrue(leader.hurt(p.damageSources().playerAttack(p),10000) && leader.onFoot()
                && leader.hurt(q.damageSources().playerAttack(q),10000) && !leader.isAlive()
                && PlayerState.permanent(q).getBoolean("hunt_boss_bone_marshal")
                && WorldPressure.bossCount(level)==1,"split-phase participation and first-kill deduplication");
        t.assertTrue(level.getEntitiesOfClass(ItemEntity.class,area,e->e.getItem().is(MarshalRelics.SIGIL.get()))
                .size()==2,"expected a single additional reward for the second fortress");
    }
}
