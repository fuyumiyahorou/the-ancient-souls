package dev.theancientsouls.abyss.scene;

import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.trauma.Trauma;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

public final class AbyssScene implements AbyssPlan.Sink {
    private static final DeferredRegister<EntityType<?>> ENTITIES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> MARKERS=DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,MOD_ID);
    static final Supplier<AttachmentType<CompoundTag>> BUILT=MARKERS.register("abyss_scene",
            ()->AttachmentType.builder(()->new CompoundTag()).serialize(CompoundTag.CODEC).build());
    static final Supplier<EntityType<AbyssWard>> VANGUARD=ward("abyss_vanguard",false);
    static final Supplier<EntityType<AbyssWard>> CANTOR=ward("abyss_cantor",true);
    private static final int FLAGS=Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE;

    private static Supplier<EntityType<AbyssWard>> ward(String name,boolean cantor) {
        return ENTITIES.register(name,id->EntityType.Builder.<AbyssWard>of(
                (type,level)->new AbyssWard(type,level,cantor),MobCategory.MONSTER)
                .sized(.65f,1.99f).eyeHeight(1.74f).clientTrackingRange(8).build(id.toString()));
    }

    public static void register(IEventBus bus) {
        ENTITIES.register(bus);
        MARKERS.register(bus);
        bus.addListener((EntityAttributeCreationEvent event)->{
            event.put(VANGUARD.get(),AbyssWard.attributes(false));
            event.put(CANTOR.get(),AbyssWard.attributes(true));
        });
        AbyssGates.bindScene(AbyssScene::build);
    }

    private final ServerLevel level;
    private final BlockPos origin;

    AbyssScene(ServerLevel level,BlockPos origin) {
        this.level=level;
        this.origin=origin;
    }

    static void build(ServerLevel level,BlockPos origin,int hero,ChunkPos area) {
        if (!level.getServer().isSameThread() || level.dimension()!=AbyssGates.ABYSS
                || origin.getY()!=80 || (origin.getX()&15)!=8 || (origin.getZ()&15)!=8)
            throw new IllegalArgumentException("Invalid abyss scene origin");
        var chunk=level.getChunkSource().getChunkNow(area.x,area.z);
        if (chunk==null || !level.areEntitiesLoaded(area.toLong())) throw new IllegalStateException("Unloaded scene slice");
        var marker=chunk.getExistingDataOrNull(BUILT.get());
        if (marker!=null) {
            if (marker.getLong("Origin")!=origin.asLong() || marker.getInt("Hero")!=hero)
                throw new IllegalStateException("Overlapping abyss scenes");
            return;
        }
        var middle=new ChunkPos(origin);
        AbyssPlan.draw(area.x-middle.x,area.z-middle.z,hero,new AbyssScene(level,origin));
        var stamp=new CompoundTag();
        stamp.putLong("Origin",origin.asLong());
        stamp.putInt("Hero",hero);
        chunk.setData(BUILT.get(),stamp);
        chunk.setUnsaved(true);
    }

    @Override public void place(int x,int y,int z,Block block) {
        level.setBlock(origin.offset(x,y,z),block.defaultBlockState(),FLAGS);
    }

    @Override public void tablet(int x,int y,int z,String name) {
        var pos=origin.offset(x,y,z);
        level.setBlock(pos,Blocks.WARPED_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING,Direction.NORTH),FLAGS);
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) throw new IllegalStateException("Missing memorial");
        var lines=new SignText().setColor(DyeColor.LIGHT_BLUE).setHasGlowingText(true);
        for (int i=0;i<4;i++)
            lines=lines.setMessage(i,Component.translatable("scene."+MOD_ID+"."+name+"."+i));
        var tag=new CompoundTag();
        tag.put("front_text",SignText.DIRECT_CODEC.encodeStart(
                level.registryAccess().createSerializationContext(NbtOps.INSTANCE),lines).getOrThrow());
        tag.putBoolean("is_waxed",true);
        sign.loadCustomOnly(tag,level.registryAccess());
        sign.setChanged();
    }

    @Override public void cache(int x,int z) {
        var pos=origin.offset(x,0,z);
        // The cache may already exist when a previously interrupted slice is recovered.
        if (level.getBlockState(pos).is(Blocks.BARREL)) return;
        level.setBlock(pos,Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING,Direction.UP),FLAGS);
        if (!(level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)) throw new IllegalStateException("Missing supplies");
        barrel.setItem(11,Trauma.BANDAGE.toStack(2));
        barrel.setItem(15,new ItemStack(Items.COOKED_COD,2));
        barrel.setChanged();
    }

    @Override public void sentry(int x,int z,boolean cantor) {
        var pos=origin.offset(x,0,z);
        var id=UUID.nameUUIDFromBytes((MOD_ID+":abyss_sentry:"+level.getSeed()+":"+pos.asLong()).getBytes(StandardCharsets.UTF_8));
        if (level.getEntity(id) instanceof AbyssWard) return;
        var ward=(cantor ? CANTOR : VANGUARD).get().create(level);
        if (ward==null) throw new IllegalStateException("Missing abyss ward");
        ward.setUUID(id);
        ward.guard(origin,pos);
        if (!level.addFreshEntity(ward)) throw new IllegalStateException("Failed to place abyss ward");
    }
}
