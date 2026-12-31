package dev.theancientsouls.myth.west.beasts;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.BossRewards;
import dev.theancientsouls.expedition.SealDrop;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

public final class WesternBeasts {
    private WesternBeasts() {}
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);

    public enum Kind {
        CHIMERA(2.1f,1.8f,3,115,7,"ember_mane","threefold_sting"),
        HYDRA(2.65f,3.2f,4,170,8,"hydra_fang","marsh_venom"),
        LEVIATHAN(2.95f,2.1f,5,265,10,"abyssal_scute","trench_cutter"),
        CYCLOPS(2.2f,3.6f,3,135,8,"cyclops_lens","fault_splitter"),
        MEDUSA(1.4f,2.5f,4,148,7,"gorgon_opal","gorgon_stare"),
        MINOTAUR(1.9f,2.95f,4,185,9,"maze_horn","labyrinth_charge"),
        KRAKEN(2.8f,2.3f,4,192,8,"ink_pearl","black_current"),
        CERBERUS(2.55f,2.25f,5,250,10,"styx_chain","hellhound_pursuit");

        public final String id;
        final int grade,hp,attack;
        final ResourceKey<Enchantment> rune;
        final DeferredItem<Item> material,charm;
        private final Supplier<EntityType<WesternBoss>> type;

        Kind(float width,float height,int grade,int hp,int attack,String relic,String inscription) {
            id=name().toLowerCase(java.util.Locale.ROOT);
            this.hp=hp;
            this.grade=grade;
            this.attack=attack;
            rune=ResourceKey.create(Registries.ENCHANTMENT,ResourceLocation.fromNamespaceAndPath(MOD_ID,inscription));
            material=ITEMS.registerSimpleItem(relic,new Item.Properties().fireResistant());
            String name=id+"_pendant";
            charm=ITEMS.registerItem(name,p->Accessories.neckCharm(p.fireResistant(),name));
            type=TYPES.register(id,key->{
                var builder=EntityType.Builder.<WesternBoss>of((t,level)->new WesternBoss(t,level,this),MobCategory.MONSTER)
                        .sized(width,height).eyeHeight(height*.76f).clientTrackingRange(10).updateInterval(2);
                if (id.equals("cerberus")) builder.fireImmune();
                return builder.build(key.toString());
            });
        }

        public EntityType<WesternBoss> type() { return type.get(); }
        boolean sea() { return this==KRAKEN || this==LEVIATHAN; }
        boolean wild() { return this==CHIMERA || this==HYDRA || this==LEVIATHAN; }

        void reward(WesternBoss boss,int stage) {
            if (!(boss.level() instanceof ServerLevel level) || boss.kind()!=this) return;
            SealDrop.place(level,boss,null,new net.minecraft.world.item.ItemStack(material.get(),2));
            if (stage>=(grade==5?4:3))
                level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(rune).ifPresent(holder->
                        SealDrop.place(level,boss,null,EnchantedBookItem.createForEnchantment(new EnchantmentInstance(holder,1))));
        }
    }

    public static void register(IEventBus bus) {
        for (var k:Kind.values()) {
            BossIdentities.registerBoss(ResourceLocation.fromNamespaceAndPath(MOD_ID,k.id),
                    new BossIdentities.Identity(k.id,k.grade,k==Kind.CERBERUS?Level.NETHER:Level.OVERWORLD,k.grade==5));
            BossRewards.register(k.id,(mob,stage)->{
                if (mob instanceof WesternBoss boss) k.reward(boss,stage);
            });
        }
        TYPES.register(bus);
        ITEMS.register(bus);
        bus.addListener((EntityAttributeCreationEvent e)->{
            for (var k:Kind.values()) e.put(k.type(),Monster.createMonsterAttributes()
                    .add(Attributes.MAX_HEALTH,k.hp).add(Attributes.ATTACK_DAMAGE,k.attack)
                    .add(Attributes.FOLLOW_RANGE,48).add(Attributes.MOVEMENT_SPEED,k.sea()?.2:.29)
                    .add(Attributes.STEP_HEIGHT,1).add(Attributes.KNOCKBACK_RESISTANCE,.87)
                    .add(Attributes.ARMOR,k.grade+1).build());
        });
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            for (var k:Kind.values()) {
                if (e.getTabKey()==CreativeModeTabs.INGREDIENTS) e.accept(k.material.get());
                if (e.getTabKey()==CreativeModeTabs.COMBAT) e.accept(k.charm.get());
            }
        });
    }
}
