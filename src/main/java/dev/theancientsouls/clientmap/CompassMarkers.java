package dev.theancientsouls.clientmap;

import dev.theancientsouls.cartography.MapMarkers;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.events.EventKind;
import dev.theancientsouls.myth.king.DragonCourt;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/** A bounded, read-only projection of the same discoveries as MapInk. No extra map or world scan. */
public final class CompassMarkers {
    public record Symbol(int x,int z,String icon,boolean pinned,int count) {}
    private static final EventKind[] EVENTS=EventKind.values();
    private CompassMarkers() {}

    public static List<Symbol> nearby(Player p,int radius) {
        if (radius<=0 || !MapSurvey.ready()) return List.of();
        int x=p.getBlockX(),z=p.getBlockZ();
        var out=new ArrayList<Symbol>();
        for (var pin:MapSurvey.pins()) {
            if (near(p,pin.x(),pin.z(),radius) && MapSurvey.canMark(pin.x(),pin.z()))
                out.add(new Symbol(pin.x(),pin.z(),MapInk.ICONS[pin.icon()],false,1));
        }
        // Reuse the cartography inbox, including its per-connection, dimension and abyss-site checks.
        for (var entry:MapMarkers.visible(x-radius,z-radius,x+radius,z+radius)) {
            var mark=entry.mark();
            boolean stone=mark.kind()==0;
            if (!near(p,mark.x(),mark.z(),radius)) continue;
            if (stone?MapSurvey.explored(mark.x(),mark.z()):MapSurvey.canMark(mark.x(),mark.z()))
                out.add(new Symbol(mark.x(),mark.z(),stone?"stone":"grave",mark.pinned(),entry.count()));
        }
        var crown=DragonCourt.marker(Minecraft.getInstance().getConnection(),p.level());
        if (crown!=null && near(p,crown.getX(),crown.getZ(),radius))
            out.add(new Symbol(crown.getX(),crown.getZ(),"dragon_court",false,1));
        var tag=PlayerState.event(p);
        if (tag.getInt("seconds")>0 && tag.getInt("radius")>0 && tag.contains("centerX") && tag.contains("centerZ")) {
            int ex=tag.getInt("centerX"),ez=tag.getInt("centerZ");
            if (near(p,ex,ez,radius) && MapSurvey.explored(ex,ez)) {
                for (var kind:EVENTS) if (kind.dimension()==p.level().dimension() && kind.id().equals(tag.getString("kind"))) {
                    out.add(new Symbol(ex,ez,"event",false,1));
                    break;
                }
            }
        }
        return out;
    }

    private static boolean near(Player p,int x,int z,int radius) {
        double dx=x+.5-p.getX(),dz=z+.5-p.getZ();
        return dx*dx+dz*dz<=(double)radius*radius;
    }
}
