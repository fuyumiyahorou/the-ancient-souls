package dev.theancientsouls.bestiary;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.bosses.GuardianIdentity;
import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.ecology.RockBeast;
import dev.theancientsouls.ecology.land.LandPredator;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.Hunters;
import dev.theancientsouls.expedition.TrialSpire;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Fixed, validated roster shipped with the mod. Text pairs are also the cross-language index.
 * Keep the stable species id separate from the entity type (e.g. a guardian and a stray). */
public final class Bestiary {
    private Bestiary() {}
    private static final List<String> PARTS=List.of("vanilla","souls","factions");
    private static final Set<String> DIMENSIONS=Set.of("overworld","nether","end","abyss");
    private static final Set<String> TIERS=Set.of("wild","elite","boss","myth");
    private static final Set<String> WILD_MYTH=Set.of("tamed_redcrag_drake","tamed_frostcrown_drake",
            "tamed_thunderwing_drake","redcrag_drake","frostcrown_drake","thunderwing_drake","deep_drake",
            "griffin","pegasus","unicorn","cockatrice","wyvern","mistkirin","void_dragon","wild_bone_dragon",
            "lava_dragon","magma_behemoth","tidecoil","marshal_wyrm");

    public static final class Entry {
        private final String[] fields;
        private final EntityType<?> type;
        private final List<ItemStack> items;
        private final String search;
        private final int stage;

        private Entry(String[] columns) {
            fields=columns;
            if (fields.length!=14 || Arrays.stream(fields).anyMatch(String::isBlank)
                    || !id().matches("[a-z0-9_]{1,80}") || !DIMENSIONS.contains(dimension()) || !TIERS.contains(tier()))
                throw new IllegalArgumentException("Invalid bestiary record "+Arrays.toString(fields));
            stage=Integer.parseInt(fields[4]);
            if (stage<1 || stage>6) throw new IllegalArgumentException("Invalid stage "+stage);
            type=BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(fields[1]))
                    .orElseThrow(()->new IllegalArgumentException("Unknown creature "+fields[1]));
            items=fields[13].equals("-")?List.of():Arrays.stream(fields[13].split(",")).map(key->
                    new ItemStack(BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(key))
                            .orElseThrow(()->new IllegalArgumentException("Unknown drop "+key+" on "+id())))).toList();
            search=(id()+" "+String.join(" ",Arrays.copyOfRange(fields,5,9))).toLowerCase(Locale.ROOT);
        }
        public String id() { return fields[0]; }
        public EntityType<?> type() { return type; }
        public String dimension() { return fields[2]; }
        public String tier() { return fields[3]; }
        public int stage() { return stage; }
        public List<ItemStack> drops() { return items.stream().map(ItemStack::copy).toList(); }
        public boolean boss() { return tier().equals("boss") || tier().equals("myth") && !WILD_MYTH.contains(id()); }
        public boolean subtype() { return !BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath().equals(id()); }
        public Set<Affinity> affinities() {
            var set=EnumSet.noneOf(Affinity.class);
            for (var affinity:Affinity.values()) {
                var tag=TagKey.create(Registries.ENTITY_TYPE,ResourceLocation.fromNamespaceAndPath(MOD_ID,
                        "affinity/"+affinity.name().toLowerCase(Locale.ROOT)));
                if (type.is(tag)) set.add(affinity);
            }
            if (set.size()>2) return Set.of();
            // Profiles show the naturally encountered origin, not a player's custom summons.
            // Keep the same nature replacement and two-affinity limit as Affinity.resolve.
            if (type==EntityType.VEX) set.add(Affinity.ILLAGER);
            if (id().equals("illager_hound")) {
                set.remove(Affinity.NATURE);
                set.add(Affinity.ILLAGER);
            }
            if (id().equals("celos") || id().equals("wither_end")) set.add(Affinity.ENDER);
            return set.size()>2?Set.of():set;
        }
        private Component text(int first) {
            return Component.literal(fields[first+("zh".equals(Language.getInstance()
                    .getOrDefault("bestiary."+MOD_ID+".lang"))?0:1)]);
        }
        public Component name() { return text(5); }
        public Component habitat() { return text(7); }
        public Component counter() { return text(9); }
        public Component traits() { return text(11); }
        public String search() {
            var b=new StringBuilder(search);
            for (var affinity:affinities()) b.append(switch (affinity) {
                case ILLAGER -> " 灾厄 illager raider";
                case CURSE -> " 诅咒 curse cursed undead";
                case MYTH -> " 神话 myth mythical";
                case NATURE -> " 自然 nature natural";
                case ENDER -> " 末影 ender";
                case GOLD -> " 黄金 gold golden";
                case AQUATIC -> " 水生 aquatic";
            });
            return b.toString();
        }
    }

    /** Resolve only after the registries have been bound, never from a static mod constructor. */
    private static final class Roster {
        static final Map<String,Entry> BY_ID=new LinkedHashMap<>();
        static final List<Entry> ALL;
        static {
            for (var part:PARTS) {
                var path=ModList.get().getModFileById(MOD_ID).getFile().findResource("data",MOD_ID,"bestiary",part+".tsv");
                try {
                    for (var line:Files.readAllLines(path)) {
                        if (line.startsWith("#") || line.isBlank()) continue;
                        var row=new Entry(line.split("\t",-1));
                        if (BY_ID.putIfAbsent(row.id(),row)!=null)
                            throw new IllegalArgumentException("Duplicate creature "+row.id());
                    }
                } catch (IOException error) { throw new IllegalStateException("Unreadable bestiary "+path,error); }
            }
            ALL=List.copyOf(BY_ID.values());
            if (ALL.size()>BestiarySync.LIMIT) throw new IllegalStateException("Bestiary snapshot limit");
        }
    }
    public static List<Entry> entries() { return Roster.ALL; }
    public static Entry byId(String id) { return Roster.BY_ID.get(id); }

    public static Entry of(Mob mob) {
        var key=BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        if (!key.getNamespace().equals(MOD_ID) && !key.getNamespace().equals("minecraft")) return null;
        if (mob.getType()==EntityType.WOLF && Affinity.ILLAGER.matches(mob)) return byId("illager_hound");
        if (mob instanceof RockBeast beast && beast.denChief()) return byId("rock_den_chief");
        if (mob instanceof RedcragDrake drake && drake.denWatcher()) return byId("deep_drake");
        if (mob instanceof LandPredator beast && beast.relentless()) return byId(key.getPath()+"_relentless");
        if (mob instanceof LandPredator beast && beast.prime()) return byId(key.getPath()+"_prime");
        if (GuardianIdentity.isGuardian(mob))
            return byId(mob.getType()==EntityType.STRAY?"iskar":mob.getType()==EntityType.BLAZE?"volkar":"celos");
        if (mob.getType()==EntityType.STRAY && mob.getPersistentData().contains(MOD_ID+":spire_home"))
            return byId(TrialSpire.isLord(mob) || mob.getPersistentData().contains(MOD_ID+":spire_lord")
                    ?"cinder_warden":"spire_guard");
        if (mob.getType()==EntityType.WITHER) {
            var boss=BossIdentities.of(mob);
            if (boss!=null) return byId(boss.id());
        }
        if (mob.hasCustomName() && mob.getPersistentData().contains(Hunters.HUNTER)) {
            var kind=mob.getPersistentData().getString(Hunters.HUNTER);
            var hunter=byId(kind);
            if (hunter!=null && hunter.tier().equals("elite") && (hunter.type()==mob.getType()
                    || kind.equals("echo_sentry") && mob.getType()==EntityType.STRAY)) return hunter;
        }
        var entry=byId(key.getPath());
        return entry!=null && entry.type()==mob.getType()?entry:null;
    }

    /** Applied only to the UI's private, unspawned model. Never finalizeSpawn or mutate a world mob. */
    public static void configure(Entry e,LivingEntity entity) {
        if (!entity.level().isClientSide() || entity.isAddedToLevel() || entity.getType()!=e.type())
            throw new IllegalArgumentException("Expected isolated preview "+e.id());
        if (entity instanceof Slime slime) slime.setSize(3,true);
        if (entity instanceof LandPredator beast && e.id().endsWith("_relentless")) beast.becomeRelentless();
        else if (entity instanceof LandPredator beast && e.id().endsWith("_prime")) {
            var nbt=new CompoundTag();
            beast.addAdditionalSaveData(nbt);
            nbt.putBoolean("LandPrime",true);
            beast.readAdditionalSaveData(nbt);
            var attack=beast.getAttribute(Attributes.ATTACK_DAMAGE);
            attack.setBaseValue(attack.getBaseValue()+1);
            entity.getAttribute(Attributes.MAX_HEALTH).setBaseValue(entity.getMaxHealth()+8);
        }
        if (entity instanceof RedcragDrake drake) drake.bindNest(BlockPos.ZERO,e.id().equals("deep_drake"));
        switch (e.id()) {
            case "illager_hound" -> {
                entity.setItemSlot(EquipmentSlot.BODY,new ItemStack(Items.WOLF_ARMOR));
                entity.getAttribute(Attributes.MAX_HEALTH).setBaseValue(24);
            }
            case "rock_den_chief" -> entity.getAttribute(Attributes.MAX_HEALTH).setBaseValue(entity.getMaxHealth()+8);
            case "iskar","volkar","celos" -> {
                entity.addTag(MOD_ID+":boss");
                if (entity instanceof Phantom phantom) phantom.setPhantomSize(4);
                if (e.id().equals("iskar")) {
                    entity.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.IRON_SWORD));
                    entity.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.IRON_HELMET));
                }
                entity.getAttribute(Attributes.MAX_HEALTH).setBaseValue(e.id().equals("iskar")?60:e.id().equals("volkar")?80:72);
            }
            case "cinder_warden","spire_guard" -> {
                boolean lord=e.id().equals("cinder_warden");
                entity.getAttribute(Attributes.MAX_HEALTH).setBaseValue(lord?72:20);
                entity.setItemSlot(EquipmentSlot.HEAD,new ItemStack(lord?Items.GOLDEN_HELMET:Items.CHAINMAIL_HELMET));
                entity.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(lord?Items.IRON_AXE:Items.IRON_SWORD));
            }
            case "wither","wither_nether","wither_end" -> entity.getPersistentData().putByte(MOD_ID+":wither_origin",
                    (byte)(e.id().equals("wither")?1:e.id().equals("wither_nether")?2:3));
            case "echo_sentry" -> entity.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.BOW));
            default -> { }
        }
        entity.setHealth(entity.getMaxHealth());
    }
}
