package dev.theancientsouls.core;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.curse.king.KingRelics;
import dev.theancientsouls.curse.retinue.GraveGuard;
import dev.theancientsouls.curse.retinue.Retinue;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.SoulSeals;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.illager.king.WarKing;
import dev.theancientsouls.souls.SoulOrb;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class RetinueTests {
    private static final String READY="retinue_ready", UNTIL="retinue_until_", GUARD="retinue_guard_";

    private static BlockPos platform(GameTestHelper t) {
        var base=t.absolutePos(new BlockPos(8,4,8));
        for (int x=-5;x<=5;x++) for (int z=-5;z<=5;z++)
            t.getLevel().setBlock(base.offset(x,-1,z),Blocks.STONE.defaultBlockState(),2);
        return base;
    }

    private static ItemStack blade(String guard) {
        var head=Equipment.parts(Equipment.create("sword","sepulchral")).getFirst();
        return EquipmentTemplate.SWORD.assemble(List.of(head,new ItemStack(Items.STICK),
                Equipment.guard(guard),new ItemStack(Items.STRING)));
    }

    private static void kill(GameTestHelper t,Survivor p,boolean succeeds) {
        // These encounters exercise actual qualified kills, including with endgame blades.
        // A new survivor can deal damage but cannot trigger the blade's summoning effect.
        int required=Equipment.requirement(p.getMainHandItem(),"attack");
        PlayerState.setSkill(p,"attack",required);
        t.assertTrue(Equipment.deficit(p,p.getMainHandItem())==0,"fixture cannot wield blade");
        var enemy=EntityType.ZOMBIE.create(t.getLevel());
        // Choose a real victim on either side of the 30% roll before spawning it.
        while ((Math.floorMod(enemy.getUUID().hashCode(),100)<30)!=succeeds) enemy.setUUID(UUID.randomUUID());
        enemy.moveTo(p.position().add(0,0,2));
        t.assertTrue(t.getLevel().addFreshEntity(enemy),"zombie spawn");
        t.assertTrue(enemy.hurt(p.damageSources().playerAttack(p),1000),"player attack rejected");
        t.assertTrue(enemy.isDeadOrDying(),"player kill, remaining health "+enemy.getHealth());
        enemy.discard();
    }

    private static List<GraveGuard> guards(GameTestHelper t,BlockPos center) {
        return t.getLevel().getEntitiesOfClass(GraveGuard.class,new AABB(center).inflate(6),GraveGuard::isAlive);
    }

    @GameTest(template="site",batch="retinue_quota")
    public static void bladeQuotaRelogAndOwners(GameTestHelper t) {
        var base=platform(t);
        var level=t.getLevel();
        var profile=new GameProfile(UUID.randomUUID(),"Keeper");
        GraveGuard original;
        long now=level.getServer().overworld().getGameTime();
        try (var p=new Survivor(t,profile)) {
            p.setPos(base.getBottomCenter());
            var grid=CraftingInput.of(1,2,List.of(KingRelics.INGOT.toStack(),KingRelics.INGOT.toStack()));
            var recipe=level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,grid,level).orElseThrow();
            t.assertTrue(recipe.id().equals(ResourceLocation.fromNamespaceAndPath(MOD_ID,"equipment/sepulchral_sword_blade"))
                    && !p.getRecipeBook().contains(recipe.id()),"blade recipe or early unlock");
            p.getInventory().setItem(9,KingRelics.INGOT.toStack(2));
            p.inventoryMenu.broadcastChanges();
            var forged=blade("copper");
            t.assertTrue(p.getRecipeBook().contains(recipe.id()) && Retinue.blade(forged) && Equipment.parts(forged).size()==4
                    && recipe.value().assemble(grid,level.registryAccess()).is(Equipment.parts(forged).getFirst().getItem())
                    && forged.getHoverName().getContents() instanceof TranslatableContents key
                    && key.getKey().equals("assembly.the_ancient_souls.sepulchral_sword"),"unlock, modular name or schema");
            p.setItemInHand(InteractionHand.OFF_HAND,forged);
            p.setItemInHand(InteractionHand.MAIN_HAND,Equipment.create("sword","iron"));
            kill(t,p,true);
            var worn=forged.copy();
            worn.setDamageValue(worn.getMaxDamage()-1);
            p.setItemInHand(InteractionHand.MAIN_HAND,worn);
            PlayerState.setSkill(p,"attack",Equipment.requirement(forged,"attack"));
            var protectedTarget=EntityType.ZOMBIE.create(level);
            protectedTarget.moveTo(p.position().add(0,0,2));
            t.assertTrue(Equipment.broken(worn) && level.addFreshEntity(protectedTarget)
                    && !protectedTarget.hurt(p.damageSources().playerAttack(p),1000) && protectedTarget.isAlive(),
                    "broken blade bypassed EquipmentEvents damage cancellation");
            protectedTarget.discard();
            p.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);
            p.setItemInHand(InteractionHand.MAIN_HAND,forged);
            kill(t,p,false);
            t.assertTrue(guards(t,base).isEmpty(),"wrong hand, disabled sword or failed roll summoned a guard");
            kill(t,p,true);
            var state=PlayerState.permanent(p);
            original=guards(t,base).getFirst();
            t.assertTrue(state.getLong(READY)==now+240 && state.getLong(UNTIL+0)==now+600
                    && state.getUUID(GUARD+0).equals(original.getUUID()),"guard claim");
            p.setItemInHand(InteractionHand.MAIN_HAND,blade("iron"));
            kill(t,p,true);
            t.assertTrue(guards(t,base).size()==1,"weapon swap reset cooldown");
        }
        level.tickNonPassenger(original);
        t.assertTrue(original.isAlive() && original.getTarget()==null,"offline duration or combat");
        try (var p=new Survivor(t,profile); var q=new Survivor(t)) {
            p.setPos(base.getBottomCenter());
            q.setPos(base.getBottomCenter().add(-3,0,0));
            p.setItemInHand(InteractionHand.MAIN_HAND,blade("iron"));
            q.setItemInHand(InteractionHand.MAIN_HAND,blade("steel"));
            kill(t,p,true);
            t.assertTrue(guards(t,base).size()==1 && PlayerState.permanent(p).getLong(READY)==now+240,
                    "login reset slot or cooldown");
            var nether=level.getServer().getLevel(Level.NETHER);
            p.teleportTo(nether,8.5,130,8.5,0,0);
            p.hasChangedDimension();
            level.tickNonPassenger(original);
            t.assertTrue(p.level()==nether && original.level()==level && original.isAlive() && original.getTarget()==null
                    && PlayerState.permanent(p).getLong(READY)==now+240
                    && PlayerState.permanent(p).getUUID(GUARD+0).equals(original.getUUID()),"cross-dimension claim");
            p.teleportTo(level,base.getX()+.5,base.getY(),base.getZ()+.5,0,0);
            p.hasChangedDimension();
            kill(t,q,true);
            t.assertTrue(guards(t,base).size()==2 && PlayerState.permanent(q).hasUUID(GUARD+0)
                    && !original.doHurtTarget(q),"second player's independent claim or PvP");
            var state=PlayerState.permanent(p);
            state.putLong(READY,now);
            kill(t,p,true);
            t.assertTrue(guards(t,base).size()==3 && state.hasUUID(GUARD+1),"second slot");
            state.putLong(READY,now);
            kill(t,p,true);
            t.assertTrue(guards(t,base).size()==3 && state.getLong(READY)==now,"cap overflow or paid failed summon");
            var saved=original.saveWithoutId(new CompoundTag());
            original.discard();
            var loaded=Retinue.GUARD.get().create(level);
            loaded.load(saved);
            t.assertTrue(level.addFreshEntity(loaded),"reloaded owner claim");
            level.tickNonPassenger(loaded);
            t.assertTrue(loaded.isAlive() && !loaded.canUsePortal(true)
                    && !loaded.canChangeDimensions(level,level.getServer().getLevel(Level.NETHER)),"copied guard");
            var copy=Retinue.GUARD.get().create(level);
            copy.load(saved);
            copy.setUUID(UUID.randomUUID());
            t.assertTrue(level.addFreshEntity(copy),"duplicate fixture");
            level.tickNonPassenger(copy);
            t.assertTrue(copy.isRemoved() && guards(t,base).size()==3,"unclaimed duplicate survived");
        }
        t.succeed();
    }

    private static int souls(GameTestHelper t,BlockPos base) {
        return t.getLevel().getEntitiesOfClass(SoulOrb.class,new AABB(base).inflate(6)).stream()
                .mapToInt(e->e.saveWithoutId(new CompoundTag()).getInt("SoulValue")).sum();
    }

    @GameTest(template="site",batch="retinue_fade")
    public static void battleDeathAndDeadline(GameTestHelper t) {
        var level=t.getLevel();
        var base=platform(t);
        try (var p=new Survivor(t)) {
            p.setPos(base.getBottomCenter());
            p.setItemInHand(InteractionHand.MAIN_HAND,blade("iron"));
            kill(t,p,true);
            var first=guards(t,base).getFirst();
            var state=PlayerState.permanent(p);
            int before=souls(t,base);
            int items=level.getEntitiesOfClass(ItemEntity.class,new AABB(base).inflate(6)).size();
            var damage=level.damageSources().generic();
            t.assertTrue(first.hurt(damage,1000) && !first.isAlive() && !state.hasUUID(GUARD+0),"combat death");
            first.die(damage);
            t.assertTrue(souls(t,base)==before && items==level.getEntitiesOfClass(ItemEntity.class,new AABB(base).inflate(6)).size(),
                    "allied summon yielded souls or items on combat death");
            kill(t,p,true);
            t.assertTrue(guards(t,base).isEmpty(),"death reset cooldown");
            long now=level.getServer().overworld().getGameTime();
            for (boolean damageFirst:new boolean[]{true,false}) {
                state.putLong(READY,now);
                kill(t,p,true);
                var active=guards(t,base).getFirst();
                var saved=active.saveWithoutId(new CompoundTag());
                active.discard();
                saved.putLong("GuardUntil",now);
                state.putLong(UNTIL+0,now);
                var expired=Retinue.GUARD.get().create(level);
                expired.load(saved);
                t.assertTrue(level.addFreshEntity(expired),"deadline reload");
                before=souls(t,base);
                if (damageFirst) t.assertTrue(!expired.hurt(damage,1000),"lethal hit on expiry tick");
                else level.tickNonPassenger(expired);
                t.assertTrue(expired.isRemoved() && expired.getRemovalReason()==Entity.RemovalReason.DISCARDED
                        && souls(t,base)==before,"expiration triggered death");
            }
        }
        t.succeed();
    }

    private static Mob king(GameTestHelper t,BlockPos base,GraveGuard guard) {
        var king=WarKing.create(t.getLevel());
        king.moveTo(guard.position().add(1,0,0));
        WarKing.bind(king,base);
        king.setNoAi(true);
        t.assertTrue(t.getLevel().addFreshEntity(king),"apex spawn");
        return king;
    }

    private static int seals(GameTestHelper t,BlockPos base) {
        return t.getLevel().getEntitiesOfClass(ItemEntity.class,new AABB(base).inflate(7),
                item->item.getItem().is(SoulSeals.forDimension(Level.OVERWORLD))).size();
    }

    @GameTest(template="site",batch="retinue_hunt")
    public static void noProxyCreditOrChainedSummons(GameTestHelper t) {
        var level=t.getLevel();
        var base=platform(t);
        try (var ledger=new DelveBattlePressure(level); var p=new Survivor(t)) {
            p.setPos(base.getBottomCenter());
            p.setItemInHand(InteractionHand.MAIN_HAND,blade("gold"));
            kill(t,p,true);
            var guard=guards(t,base).getFirst();
            PlayerState.permanent(p).remove(READY);
            var alone=king(t,base,guard);
            alone.setHealth(.05f);
            t.assertTrue(guard.doHurtTarget(alone) && !alone.isAlive() && WorldPressure.bossCount(level)==0
                    && seals(t,base)==0 && guards(t,base).size()==1,"unearned victory or chained summon");
            alone.discard();
            var shared=king(t,base,guard);
            t.assertTrue(shared.hurt(p.damageSources().playerAttack(p),20) && shared.isAlive(),"player contribution");
            p.setLastHurtMob(shared);
            for (int i=0;i<10 && guard.getTarget()==null;i++) level.tickNonPassenger(guard);
            t.assertTrue(guard.getTarget()==shared,"guard did not assist owner");
            shared.setHealth(.05f);
            shared.invulnerableTime=0;
            t.assertTrue(guard.doHurtTarget(shared) && !shared.isAlive() && WorldPressure.bossCount(level)==1
                    && seals(t,base)==1 && guards(t,base).size()==1 && !PlayerState.permanent(p).contains(READY),
                    "eligible player fight was lost, or guard kill triggered another summon");
        }
        t.succeed();
    }
}
