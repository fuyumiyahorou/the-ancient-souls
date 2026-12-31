package dev.theancientsouls.combat.javelin;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.AbstractArrow;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FieldJavelinTests {
    private static final BlockPos FLOOR=new BlockPos(2,1,2);
    private static final InteractionHand HAND=InteractionHand.MAIN_HAND;

    private static FakePlayer player(GameTestHelper t,boolean creative) {
        var p=new FakePlayer(t.getLevel(),new GameProfile(UUID.randomUUID(),"tas-throw"));
        p.setGameMode(creative?GameType.CREATIVE:GameType.SURVIVAL);
        p.getAbilities().instabuild=creative;
        t.setBlock(FLOOR,Blocks.STONE);
        p.setPos(t.absolutePos(FLOOR.above(2)).getBottomCenter());
        p.setXRot(90);
        return p;
    }

    private static List<JavelinProjectile> flights(FakePlayer p) {
        return p.level().getEntitiesOfClass(JavelinProjectile.class,p.getBoundingBox().inflate(5),
                shot->shot.getOwner()==p && shot.getPickupItemStackOrigin().is(FieldJavelin.ITEM.get()));
    }

    private static void release(FakePlayer p,int charge) {
        var stack=p.getItemInHand(HAND);
        stack.use(p.level(),p,HAND);
        stack.releaseUsing(p.level(),p,stack.getUseDuration(p)-charge);
        p.stopUsingItem();
    }

    @GameTest(template="empty")
    public static void fieldJavelinRecipeImpactAndRecovery(GameTestHelper t) {
        var world=t.getLevel();
        var grid=CraftingInput.of(2,2,List.of(new ItemStack(Items.STICK),Materials.STONE_BLANK.toStack(),
                new ItemStack(Items.STICK),Materials.PLANT_FIBER.toStack()));
        var stack=world.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,grid,world).orElseThrow()
                .value().assemble(grid,world.registryAccess());
        t.assertTrue(stack.is(FieldJavelin.ITEM.get()) && stack.getCount()==1 && stack.getMaxDamage()==3,"survival 2x2 recipe");
        var p=player(t,false);
        stack.set(DataComponents.CUSTOM_NAME,Component.literal("Scout"));
        p.setItemInHand(HAND,stack);
        release(p,9);
        t.assertTrue(flights(p).isEmpty() && !stack.isDamaged() && !stack.isEmpty(),"premature release");
        var cow=t.spawn(EntityType.COW,FLOOR.above());
        cow.setNoAi(true);
        float before=cow.getHealth();
        release(p,10);
        var shots=flights(p);
        t.assertTrue(shots.size()==1 && p.getMainHandItem().isEmpty() &&
                p.getCooldowns().isOnCooldown(FieldJavelin.ITEM.get()),"only projectile owns stack");
        var shot=shots.getFirst();
        t.assertTrue(shot.getDeltaMovement().y()<-1.8 && shot.getPickupItemStackOrigin().getDamageValue()==1,"charged throw");
        t.runAfterDelay(35,()->{
            t.assertTrue(Math.abs(before-cow.getHealth()-5)<.01,"single base hit "+before+" -> "+cow.getHealth());
            var other=player(t,false);
            shot.playerTouch(other);
            t.assertTrue(!shot.isRemoved() && other.getInventory().isEmpty(),"non-owner pickup");
            for(int i=0;i<36;i++) p.getInventory().setItem(i,new ItemStack(Items.STONE,64));
            shot.playerTouch(p);
            t.assertTrue(!shot.isRemoved(),"lost with full inventory");
            p.getInventory().setItem(0,ItemStack.EMPTY);
            shot.playerTouch(p);
            p.getInventory().setItem(1,ItemStack.EMPTY);
            shot.playerTouch(p); // even with room, a repeated collision must not award a second stack
            var found=p.getInventory().getItem(0);
            t.assertTrue(shot.isRemoved() && p.getInventory().countItem(FieldJavelin.ITEM.get())==1 &&
                    found.getDamageValue()==1 && found.getHoverName().getString().equals("Scout"),"single worn return removed="+shot.isRemoved()+" pos="+shot.position()+" found="+found+" wear="+found.getDamageValue()+" ground="+shot.onGround()+" pickup="+shot.pickup+" shake="+shot.shakeTime);
            t.succeed();
        });
    }

    @GameTest(template="empty")
    public static void fieldJavelinLastThrowAndCreative(GameTestHelper t) {
        var p=player(t,false);
        var last=FieldJavelin.ITEM.toStack();
        last.setDamageValue(2);
        p.setItemInHand(HAND,last);
        release(p,15);
        var broken=flights(p).getFirst();
        var loaded=new JavelinProjectile(FieldJavelin.PROJECTILE.get(),t.getLevel());
        loaded.load(broken.saveWithoutId(new CompoundTag()));
        t.assertTrue(p.getMainHandItem().isEmpty() && loaded.pickup==AbstractArrow.Pickup.DISALLOWED &&
                loaded.getPickupItemStackOrigin().is(FieldJavelin.ITEM.get()),"final throw survives serialization without a pickup");
        var creative=player(t,true);
        creative.setItemInHand(HAND,FieldJavelin.ITEM.toStack());
        release(creative,10);
        var copy=flights(creative).getFirst();
        t.assertTrue(copy.pickup==AbstractArrow.Pickup.CREATIVE_ONLY && !creative.getMainHandItem().isDamaged(),
                "creative ownership");
        t.runAfterDelay(16,()->{
            t.assertTrue(broken.isRemoved(),"spent projectile still visible");
            copy.playerTouch(creative);
            t.assertTrue(p.getInventory().isEmpty() && creative.getInventory().countItem(FieldJavelin.ITEM.get())==1 &&
                    copy.isRemoved(),"no survival or creative duplicate");
            t.succeed();
        });
    }
}
