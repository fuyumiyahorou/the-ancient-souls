package dev.theancientsouls.abyss.gate;

import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

public final class CityFixture {
    private CityFixture() {}

    public static void withCities(ServerLevel abyss,BiConsumer<BlockPos,BlockPos> action) {
        var storage=abyss.getServer().overworld().getDataStorage();
        var old=GateData.get(abyss.getServer());
        var data=new GateData();
        for (int x:new int[]{0,512}) {
            var city=data.remember(new AbyssGates.Door(new BlockPos(x,-32,0),Direction.SOUTH,0));
            city.mask=7;
            city.built=GateData.FINISHED;
            city.won=1;
        }
        storage.set(GateData.KEY,data);
        try { action.accept(GateData.origin(0),GateData.origin(1)); }
        finally { storage.set(GateData.KEY,old); }
    }
}
