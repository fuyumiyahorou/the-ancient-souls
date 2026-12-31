package dev.theancientsouls.myth.east;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.BossRewards;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.BossEvent.BossBarColor;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

public final class EasternMyths {
    static final int STAGE=4;
    private static final DeferredRegister<EntityType<?>> MOBS=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<Feature<?>> FEATURES=DeferredRegister.create(Registries.FEATURE,MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> DATA=DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,MOD_ID);
    static final Supplier<AttachmentType<CompoundTag>> SITE=DATA.register("eastern_territory",
            ()->AttachmentType.builder(()->new CompoundTag()).serialize(CompoundTag.CODEC).build());
    private EasternMyths() {}

    static ResourceLocation key(String id) { return ResourceLocation.fromNamespaceAndPath(MOD_ID,id); }

    public enum Kind {
        PHOENIX("phoenix",1.74f,1.83f,132,8,7,48000,BossBarColor.RED,Items.SUNFLOWER,
                "phoenix_plume","phoenix_heart","cinder_wake"),
        XUANWU("xuanwu",2.6f,1.96f,216,9,19,0,BossBarColor.GREEN,Items.KELP,
                "xuanwu_scute","xuanwu_pearl","jade_rebuke"),
        TIGER("white_tiger",1.65f,1.59f,162,10,9,24000,BossBarColor.WHITE,Items.RABBIT,
                "tiger_whisker","tiger_fang","stripe_rend"),
        JIAO("jiaolong",1.8f,1.62f,174,8,11,24000,BossBarColor.BLUE,Items.SALMON,
                "jiao_scale","jiao_pearl","torrent_edge"),
        ZHU("zhulong",2.16f,2.08f,228,11,13,0,BossBarColor.PURPLE,Items.GLOW_BERRIES,
                "zhu_scale","zhu_heart","cavern_glint");

        public final String id;
        final int health,power,armor,cooldown;
        final Item offering;
        final BossBarColor color;
        final ResourceLocation rune,neck;
        private final Supplier<EntityType<EasternBeast>> type;
        final Supplier<Item> shed,trophy,pendant;

        Kind(String id,float width,float height,int health,int power,int armor,int cooldown,BossBarColor color,
             Item offering,String shed,String trophy,String rune) {
            this.id=id;
            this.health=health;
            this.power=power;
            this.armor=armor;
            this.cooldown=cooldown;
            this.color=color;
            this.offering=offering;
            this.rune=key(rune);
            neck=key(id+"_pendant");
            this.shed=ITEMS.registerSimpleItem(shed);
            this.trophy=ITEMS.registerSimpleItem(trophy,new Item.Properties().fireResistant());
            pendant=ITEMS.registerItem(neck.getPath(),p->Accessories.neckCharm(p.fireResistant(),neck.getPath()));
            type=MOBS.register(id,key->{
                var builder=EntityType.Builder.<EasternBeast>of(
                    (entity,level)->new EasternBeast(entity,level,this),MobCategory.MONSTER)
                    .sized(width,height).eyeHeight(height*.72f).clientTrackingRange(9)
                    .updateInterval(2);
                if (id.equals("phoenix") || id.equals("zhulong")) builder.fireImmune();
                return builder.build(key.toString());
            });
        }

        public EntityType<EasternBeast> type() { return type.get(); }
        boolean aquatic() { return this==XUANWU || this==JIAO; }
        static Kind parse(String id) {
            for (var k:values()) if (k.id.equals(id)) return k;
            return null;
        }
    }

    public static void register(IEventBus bus) {
        var kinds=Kind.values();
        MOBS.register(bus);
        ITEMS.register(bus);
        DATA.register(bus);
        FEATURES.register("eastern_territory",EasternFeature::new);
        FEATURES.register(bus);
        for (var kind:kinds) {
            BossIdentities.registerBoss(key(kind.id),new BossIdentities.Identity(kind.id,
                    kind==Kind.TIGER || kind==Kind.JIAO?3:4,Level.OVERWORLD,false));
            BossRewards.register(kind.id,(mob,stage)->{
                if (mob instanceof EasternBeast beast && beast.kind==kind) EasternGifts.award(beast);
            });
        }
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            for (var k:kinds) {
                if (event.getTabKey()==CreativeModeTabs.INGREDIENTS) {
                    event.accept(k.shed.get());
                    event.accept(k.trophy.get());
                } else if (event.getTabKey()==CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(k.pendant.get());
            }
        });
        bus.addListener((EntityAttributeCreationEvent event)->{
            for (var k:kinds) event.put(k.type(),Monster.createMonsterAttributes()
                    .add(Attributes.MAX_HEALTH,k.health).add(Attributes.ATTACK_DAMAGE,k.power)
                    .add(Attributes.ARMOR,k.armor).add(Attributes.MOVEMENT_SPEED,.28)
                    .add(Attributes.FOLLOW_RANGE,24).add(Attributes.KNOCKBACK_RESISTANCE,k==Kind.XUANWU?1:.65).build());
        });
    }
}
