package dev.theancientsouls.expedition;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Each room teaches one response. The same footprint drives the sparks and the hit. */
enum SpireDrill {
    THRUST, HAMMER, ARCHER, SIGNAL, MOSAIC, TIDE, PINCER;

    static SpireDrill of(int gate,int workshop) {
        return switch (gate) {
            case 1,2 -> gate==workshop ? HAMMER : ARCHER;
            case 3 -> SIGNAL;
            case 4 -> MOSAIC;
            case 5 -> TIDE;
            case 6 -> PINCER;
            default -> THRUST;
        };
    }

    ItemStack weapon(int gate) {
        if (this==ARCHER) return Fittings.assemble(List.of(Fittings.core("bow"),
                new ItemStack(Items.STICK),new ItemStack(Items.STRING)));
        String type=switch (this) {
            case THRUST,TIDE -> "spear";
            case HAMMER,PINCER -> "axe";
            case MOSAIC -> "dagger";
            default -> "sword";
        };
        return Equipment.create(type,gate>=2?"iron":"copper");
    }

    boolean hit(double x,double z,double mx,double mz,double tx,double tz,boolean flip) {
        double dx=x-mx,dz=z-mz;
        return switch (this) {
            case THRUST -> {
                double len=Math.hypot(tx-mx,tz-mz);
                if (len<.1) yield dx*dx+dz*dz<1;
                double along=(dx*(tx-mx)+dz*(tz-mz))/len;
                yield along>=-.5 && along<=4.5 && Math.abs(dx*(tz-mz)-dz*(tx-mx))<.9*len;
            }
            case HAMMER -> dx*dx+dz*dz<8;
            case ARCHER -> (x-tx)*(x-tx)+(z-tz)*(z-tz)<4;
            case SIGNAL -> true; // The timber baffles break line of sight at impact.
            case MOSAIC -> ((((int)Math.floor(x+.5)+(int)Math.floor(z+.5))&1)==0)!=flip;
            case TIDE -> (x*x+z*z<=10)!=flip;
            case PINCER -> (x*z>=0)!=flip;
        };
    }

    void tick(ServerLevel level,Mob mob,ServerPlayer target,BlockPos base,Vec3 center,int gate,int stage) {
        var tag=mob.getPersistentData();
        int timer=tag.getInt("Drill")+1;
        int wind=64-6*stage, impact=wind+32;
        if (timer>=impact+16) {
            tag.remove("Drill");
            tag.putBoolean("Mirror",!tag.getBoolean("Mirror"));
            mob.setNoAi(false);
            return;
        }
        tag.putInt("Drill",timer);
        if (timer<wind || timer>impact) return;
        if (timer==wind) {
            mob.getNavigation().stop();
            mob.lookAt(target,180,60);
            mob.setNoAi(true);
            tag.putDouble("MarkX",target.getX()-center.x);
            tag.putDouble("MarkZ",target.getZ()-center.z);
            tag.putDouble("FromX",mob.getX()-center.x);
            tag.putDouble("FromZ",mob.getZ()-center.z);
            mob.playSound(this==HAMMER?SoundEvents.ANVIL_LAND:SoundEvents.AMETHYST_BLOCK_CHIME,.9f,.75f);
        }
        int left=impact-timer;
        if (left!=0) {
            if (left==32 || left==16 || left==6) trace(level,mob,center,tag,left);
            return;
        }
        mob.swing(InteractionHand.MAIN_HAND,true);
        mob.playSound(SoundEvents.PLAYER_ATTACK_SWEEP,1.1f,.85f);
        for (var player:List.copyOf(level.players())) {
            if (!mob.isAlive() || player.level()!=level || !SpireBattle.inside(player,base,gate)
                    || !mob.hasLineOfSight(player) || !marked(tag,player.getX()-center.x,player.getZ()-center.z)) continue;
            if (!player.hurt(level.damageSources().mobAttack(mob),2+stage+gate/3)) continue;
            if (this==THRUST || this==HAMMER)
                player.knockback(.6,mob.getX()-player.getX(),mob.getZ()-player.getZ());
            if (this==TIDE) player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,35,0));
        }
    }

    private boolean marked(CompoundTag tag,double x,double z) {
        return hit(x,z,tag.getDouble("FromX"),tag.getDouble("FromZ"),
                tag.getDouble("MarkX"),tag.getDouble("MarkZ"),tag.getBoolean("Mirror"));
    }

    private void trace(ServerLevel level,Mob mob,Vec3 center,CompoundTag tag,int left) {
        if (left==6) mob.playSound(SoundEvents.AMETHYST_BLOCK_CHIME,1,1.7f);
        level.sendParticles(ParticleTypes.FLAME,mob.getX(),mob.getEyeY(),mob.getZ(),6,.2,.14,.2,.005);
        for (int x=-4;x<=4;x++) for (int z=-4;z<=4;z++) {
            if (!marked(tag,x,z)) continue;
            if (this==SIGNAL && level.clip(new net.minecraft.world.level.ClipContext(mob.getEyePosition(),
                    center.add(x,1,z),net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE,mob)).getType()
                    !=net.minecraft.world.phys.HitResult.Type.MISS) continue;
            level.sendParticles(this==TIDE?ParticleTypes.SOUL_FIRE_FLAME:ParticleTypes.SMALL_FLAME,
                    center.x+x,center.y+.16,center.z+z,3,.18,.05,.18,.002);
        }
    }
}
