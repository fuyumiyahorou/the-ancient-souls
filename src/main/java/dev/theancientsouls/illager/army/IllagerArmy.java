package dev.theancientsouls.illager.army;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.expedition.BossIdentities;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Vindicator;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.illager.army.IllagerArmy.Unit.*;

public final class IllagerArmy {
    private IllagerArmy() {}
    static final String MEMBER=MOD_ID+":army";
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    static final EnumMap<Unit,Supplier<EntityType<Officer>>> OFFICERS=new EnumMap<>(Unit.class);

    public enum Unit {
        CAPTAIN(1),KNIGHT(2),TAMER(2),ARCHMAGE(3),GENERAL(4),
        BOWMAN,AXEMAN,SHIELD,RAVAGER,HOUND,EVOKER,HEXER,RIDER;
        final int grade;
        private final String id;
        Unit() { this(0); }
        Unit(int grade) {
            this.grade=grade;
            id=(grade>0?"illager_":"")+name().toLowerCase(Locale.ROOT);
        }
        public boolean officer() { return grade>0; }
        public String id() { return id; }
        /** Retain first-kill credit from vanilla raid captains in pre-army saves. */
        public String encounterId() { return this==CAPTAIN?"raid_captain":id; }
    }

    private static final List<Unit> COMMAND=List.of(CAPTAIN,KNIGHT,TAMER,ARCHMAGE,GENERAL);
    private static final Unit[] ALL=Unit.values();
    // Cumulative percentages. Promotion is chosen once per muster and never changes a living officer.
    private static final int[][] CHANCES={
            {100,100,100,100},{70,100,100,100},{35,75,100,100},
            {15,45,80,100},{0,15,40,75},{0,0,10,35}
    };

    public static Unit choose(int stage,RandomSource random) {
        int roll=random.nextInt(100);
        var row=CHANCES[Math.clamp(stage,0,5)];
        for (int i=0;i<row.length;i++) if (roll<row[i]) return COMMAND.get(i);
        return GENERAL;
    }

    public static List<Unit> company(Unit commander) {
        return switch (commander) {
            case CAPTAIN -> List.of(BOWMAN,BOWMAN,AXEMAN,AXEMAN);
            case KNIGHT -> List.of(SHIELD,SHIELD,RIDER,BOWMAN,BOWMAN,AXEMAN);
            case TAMER -> List.of(HOUND,HOUND,HOUND,RAVAGER,BOWMAN,AXEMAN,CAPTAIN);
            case ARCHMAGE -> List.of(HEXER,EVOKER,HEXER,BOWMAN,BOWMAN,SHIELD,AXEMAN,HOUND,CAPTAIN);
            case GENERAL -> List.of(KNIGHT,CAPTAIN,ARCHMAGE,TAMER,RIDER,SHIELD,SHIELD,HOUND,HOUND,
                    BOWMAN,BOWMAN,BOWMAN,AXEMAN,HEXER,EVOKER);
            default -> throw new IllegalArgumentException("Not an officer: "+commander);
        };
    }

    public static void register(IEventBus bus) {
        OfficerMarks.register(bus);
        for (var unit:COMMAND) {
            OFFICERS.put(unit,TYPES.register(unit.id,key->EntityType.Builder.<Officer>of(
                    (type,level)->new Officer(type,level,unit),MobCategory.MONSTER)
                    .sized(.6f,1.95f).eyeHeight(1.62f).clientTrackingRange(8).build(key.toString())));
            BossIdentities.registerBoss(ResourceLocation.fromNamespaceAndPath(MOD_ID,unit.id),
                    new BossIdentities.Identity(unit.encounterId(),unit.grade,Level.OVERWORLD,false));
        }
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event)->OFFICERS.forEach((unit,type)->
                event.put(type.get(),Vindicator.createAttributes()
                        .add(Attributes.MAX_HEALTH,36+unit.grade*18)
                        .add(Attributes.ARMOR,unit==KNIGHT?10:unit.grade)
                        .add(Attributes.ATTACK_DAMAGE,unit==GENERAL?5:2)
                        .add(Attributes.KNOCKBACK_RESISTANCE,unit==KNIGHT?.65:.2)
                        .add(Attributes.FOLLOW_RANGE,32).build())));
    }

    public static Unit unit(Mob mob) {
        if (mob instanceof Officer leader) return leader.unit;
        if (!mob.getTags().contains(MEMBER)) return null;
        String id=mob.getPersistentData().getString(MEMBER);
        for (var unit:ALL) if (!unit.officer() && unit.id.equals(id)) return unit;
        return null;
    }

    public static List<Mob> raid(ServerLevel level,BlockPos rally,int command) {
        Unit commander=COMMAND.get(command);
        var leader=create(level,rally,commander);
        if (leader==null) return List.of();
        var army=new ArrayList<Mob>();
        army.add(leader);
        for (Unit unit:company(commander)) {
            var member=create(level,rally,unit);
            if (member!=null) army.add(member);
        }
        return List.copyOf(army);
    }

    /** Unplaced and fully equipped. Callers position the root, then add it with its passengers once. */
    public static Mob create(ServerLevel level,BlockPos pos,Unit unit) {
        return create((ServerLevelAccessor)level,pos,unit);
    }

    public static Mob create(ServerLevelAccessor level,BlockPos pos,Unit unit) {
        EntityType<? extends Mob> type=switch(unit) {
            case HOUND -> EntityType.WOLF;
            case BOWMAN -> EntityType.PILLAGER;
            case AXEMAN,SHIELD -> EntityType.VINDICATOR;
            case RAVAGER,RIDER -> EntityType.RAVAGER;
            case EVOKER -> EntityType.EVOKER;
            case HEXER -> EntityType.ILLUSIONER;
            default -> OFFICERS.get(unit).get();
        };
        Mob mob=type.create(level.getLevel());
        if (mob==null) return null;
        mob.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
        mob.addTag(MEMBER);
        mob.getPersistentData().putString(MEMBER,unit.id);
        mob.getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        EventHooks.finalizeMobSpawn(mob,level,level.getCurrentDifficultyAt(pos),MobSpawnType.STRUCTURE,null);
        if (mob.isSpawnCancelled()) return null;
        mob.setPersistenceRequired();
        mob.setCanPickUpLoot(false);
        if (mob instanceof Raider raider) {
            raider.setCanJoinRaid(false);
            if (raider.isPatrolLeader()) raider.setPatrolLeader(false);
            equip(mob,EquipmentSlot.HEAD,ItemStack.EMPTY);
        }
        switch (unit) {
            case BOWMAN -> equip(mob,EquipmentSlot.MAINHAND,kit("crossbow"));
            case AXEMAN -> equip(mob,EquipmentSlot.MAINHAND,Equipment.create("axe","iron"));
            case SHIELD -> {
                equip(mob,EquipmentSlot.MAINHAND,Equipment.create("spear","iron"));
                equip(mob,EquipmentSlot.OFFHAND,kit("shield"));
            }
            case HEXER -> equip(mob,EquipmentSlot.MAINHAND,kit("bow"));
            case HOUND -> {
                var wolf=(net.minecraft.world.entity.animal.Wolf)mob;
                wolf.setBaby(false);
                // WorldGenRegion can run on a worker. ArmyTactics.join handles proto-chunk arrivals.
                if (level instanceof ServerLevel && !Affinity.markFaction(wolf,Affinity.ILLAGER)) return null;
                wolf.setItemSlot(EquipmentSlot.BODY,new ItemStack(Items.WOLF_ARMOR));
                wolf.setDropChance(EquipmentSlot.BODY,0);
                wolf.getAttribute(Attributes.MAX_HEALTH).setBaseValue(24);
                wolf.setHealth(24);
            }
            case RIDER -> {
                var rider=create(level,pos,BOWMAN);
                if (rider==null || !rider.startRiding(mob,true)) return null;
            }
            default -> { if (mob instanceof Officer commander) commander.arm(); }
        }
        if (unit==SHIELD || unit==RIDER || unit==HOUND || unit==HEXER)
            mob.setCustomName(Component.translatable("army."+MOD_ID+"."+unit.id));
        return mob;
    }

    static void equip(Mob mob,EquipmentSlot slot,ItemStack item) {
        mob.setItemSlot(slot,item);
        mob.setDropChance(slot,0);
    }

    static ItemStack kit(String id) {
        return Equipment.assemble(Fittings.core(id),new ItemStack(Items.STICK),new ItemStack(Items.STRING));
    }

    /** Called on a verified boss kill irrespective of assignment as captain, subordinate or garrison. */
    public static void reward(Mob mob) {
        if (mob.level() instanceof ServerLevel level)
            reward(mob,dev.theancientsouls.expedition.WorldPressure.stage(level));
    }

    public static void reward(Mob mob,int stageBeforeKill) {
        if (mob instanceof Officer officer && officer.isDeadOrDying()) ArmySpoils.reward(officer,stageBeforeKill);
    }
}
