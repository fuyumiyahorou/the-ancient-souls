package dev.theancientsouls.illager.army;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.illager.army.IllagerArmy.Unit;
import dev.theancientsouls.illager.raid.VillageSieges;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.BreakDoorGoal;
import net.minecraft.world.entity.monster.Vindicator;
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.illager.army.IllagerArmy.*;

final class Officer extends Vindicator {
    final Unit unit;
    private int cooldown=35;

    Officer(EntityType<? extends Vindicator> type,Level level,Unit unit) {
        super(type,level);
        this.unit=unit;
        xpReward=8+unit.grade*4;
        setPersistenceRequired();
        setCanPickUpLoot(false);
        setCanJoinRaid(false);
        goalSelector.removeAllGoals(goal->goal instanceof BreakDoorGoal);
    }

    void arm() {
        var base=switch(unit) {
            case CAPTAIN -> Items.CYAN_BANNER;
            case KNIGHT -> Items.BLUE_BANNER;
            case TAMER -> Items.GREEN_BANNER;
            case ARCHMAGE -> Items.PURPLE_BANNER;
            default -> Items.RED_BANNER;
        };
        var motif=switch(unit) {
            case CAPTAIN -> BannerPatterns.CROSS;
            case KNIGHT -> BannerPatterns.STRAIGHT_CROSS;
            case TAMER -> BannerPatterns.STRIPE_CENTER;
            case ARCHMAGE -> BannerPatterns.RHOMBUS_MIDDLE;
            default -> BannerPatterns.SKULL;
        };
        var flag=new ItemStack(base);
        var patterns=registryAccess().registryOrThrow(Registries.BANNER_PATTERN);
        flag.set(DataComponents.BANNER_PATTERNS,new BannerPatternLayers.Builder()
                .add(patterns.getHolderOrThrow(motif),unit==Unit.GENERAL?DyeColor.YELLOW:DyeColor.WHITE)
                .add(patterns.getHolderOrThrow(BannerPatterns.BORDER),DyeColor.BLACK).build());
        IllagerArmy.equip(this,EquipmentSlot.HEAD,flag);
        IllagerArmy.equip(this,EquipmentSlot.MAINHAND,switch(unit) {
            case CAPTAIN -> Equipment.create("axe","iron");
            case KNIGHT -> Equipment.create("spear","steel");
            case TAMER -> Equipment.create("dagger","steel");
            case ARCHMAGE -> new ItemStack(Items.BLAZE_ROD);
            default -> Equipment.create("axe","steel");
        });
        IllagerArmy.equip(this,EquipmentSlot.OFFHAND,switch(unit) {
            case KNIGHT -> kit("shield");
            case TAMER -> new ItemStack(Items.GOAT_HORN);
            case ARCHMAGE -> new ItemStack(Items.ENCHANTED_BOOK);
            case GENERAL -> kit("shield");
            default -> ItemStack.EMPTY;
        });
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("ArmyRest",cooldown);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        cooldown=Math.clamp(tag.getInt("ArmyRest"),0,240);
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (cooldown>0) { cooldown--; return; }
        var foe=getTarget();
        if (foe==null || !foe.isAlive() || !canAttack(foe) || !hasLineOfSight(foe) || distanceToSqr(foe)>256) return;
        cast((ServerLevel)level(),foe);
    }

    void cast(ServerLevel level,LivingEntity foe) {
        swing(InteractionHand.MAIN_HAND);
        cooldown=100;
        switch(unit) {
            case CAPTAIN -> {
                playSound(SoundEvents.PILLAGER_CELEBRATE,1,1);
                for (var ally:companyNearby(level)) if (unit(ally)==Unit.BOWMAN || unit(ally)==Unit.AXEMAN) {
                    if (ally.canAttack(foe) && ally.hasLineOfSight(foe)) ally.setTarget(foe);
                    ally.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,72,0),this);
                }
            }
            case KNIGHT -> {
                if (distanceToSqr(foe)>9 && onGround()) {
                    Vec3 direction=foe.position().subtract(position()).multiply(1,0,1).normalize();
                    push(direction.x*.83,.18,direction.z*.83);
                }
                addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,45,1),this);
                playSound(SoundEvents.SHIELD_BLOCK,.9f,.8f);
                cooldown=80;
            }
            case TAMER -> {
                playSound(SoundEvents.WOLF_HOWL,.85f,.8f);
                for (var ally:companyNearby(level)) {
                    var kind=unit(ally);
                    if (kind!=Unit.HOUND && kind!=Unit.RAVAGER && kind!=Unit.RIDER) continue;
                    if (ally.canAttack(foe) && ally.hasLineOfSight(foe)) ally.setTarget(foe);
                    ally.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED,80,1),this);
                    ally.heal(4);
                    level.sendParticles(ParticleTypes.HEART,ally.getX(),ally.getEyeY(),ally.getZ(),3,.3,.2,.3,.01);
                }
                cooldown=140;
            }
            case ARCHMAGE -> {
                playSound(SoundEvents.EVOKER_CAST_SPELL,1,.9f);
                Vec3 at=foe.position();
                // Restrict the spell to genuine surfaces beside the visible target.
                for (int i=0;i<9;i++) {
                    double theta=i*Math.PI/4;
                    Vec3 point=i==8?at:at.add(1.7*Math.cos(theta),0,1.7*Math.sin(theta));
                    var below=net.minecraft.core.BlockPos.containing(point).below();
                    if (!level.hasChunkAt(below) || !level.getBlockState(below).isFaceSturdy(level,below,net.minecraft.core.Direction.UP)
                            || !level.getBlockState(below.above()).getCollisionShape(level,below.above()).isEmpty()) continue;
                    level.addFreshEntity(new EvokerFangs(level,point.x,below.getY()+1,point.z,(float)theta,i==8?13:5,this));
                }
                cooldown=115;
            }
            case GENERAL -> {
                playSound(SoundEvents.RAVAGER_ROAR,.75f,1.2f);
                level.sendParticles(ParticleTypes.ANGRY_VILLAGER,getX(),getEyeY(),getZ(),8,.7,.4,.7,.05);
                for (var ally:companyNearby(level)) {
                    if (ally.canAttack(foe) && ally.hasLineOfSight(foe)) ally.setTarget(foe);
                    ally.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,65,0),this);
                }
                addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST,65,0),this);
                cooldown=145;
            }
            default -> throw new IllegalStateException(unit.id());
        }
    }

    private List<Mob> companyNearby(ServerLevel level) {
        return level.getEntitiesOfClass(Mob.class,getBoundingBox().inflate(12),m->m!=this && m.isAlive()
                && m.getTags().contains(MEMBER) && !m.isNoAi()
                && VillageSieges.member(this)==VillageSieges.member(m) && hasLineOfSight(m));
    }
}
