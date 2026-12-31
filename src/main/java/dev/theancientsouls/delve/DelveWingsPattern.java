package dev.theancientsouls.delve;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Foot coordinates relative to the lodestone. The warning and impact share one geometry. */
enum DelveWingsPattern {
    EAST, WEST, QUAKE, CROSS,
    HEARTH, RING, VENTS_X, VENTS_Z,
    ECHO, DIAGONALS, ANCHOR, CENTER;

    static DelveWingsPattern choose(int rank,int wing,boolean alternate) {
        return switch ((rank-1)*3+wing) {
            case 0 -> alternate ? WEST : EAST;
            case 1 -> QUAKE;
            case 2 -> CROSS;
            case 3 -> HEARTH;
            case 4 -> RING;
            case 5 -> alternate ? VENTS_Z : VENTS_X;
            case 6 -> ECHO;
            case 7 -> DIAGONALS;
            case 8 -> alternate ? CENTER : ANCHOR;
            default -> throw new IllegalArgumentException("Invalid wing");
        };
    }

    boolean hit(double x,double height,double z,double markX,double markZ) {
        double ax=Math.abs(x), az=Math.abs(z), r=x*x+z*z;
        return switch (this) {
            case EAST -> x >= -.5;
            case WEST -> x <= .5;
            case QUAKE -> height < .35;
            case CROSS -> Math.min(ax,az) < 1.6;
            case HEARTH -> r < 9;
            case RING -> r < 1.5*1.5 || r > 3.25*3.25;
            case VENTS_X -> square(ax-2.5)+z*z > 1.55*1.55;
            case VENTS_Z -> square(az-2.5)+x*x > 1.55*1.55;
            case ECHO -> square(x-markX)+square(z-markZ) <= 4;
            case DIAGONALS -> Math.abs(ax-az) < 1.35;
            case ANCHOR -> square(x-markX)+square(z-markZ) > 1.5*1.5;
            case CENTER -> r > 2.25*2.25;
        };
    }

    private static double square(double x) { return x*x; }

    // Marks are private. A second participant cannot fill someone else's safe spot
    // with a personal echo. A sparse lattice keeps the packet count bounded.
    void trace(ServerLevel level,ServerPlayer player,Vec3 base,double markX,double markZ,int ticksLeft) {
        // On the high chime, lift a few sparks above the otherwise entirely unsafe floor.
        if (this==QUAKE && ticksLeft==6) {
            for (int side=-1;side<=1;side+=2) {
                level.sendParticles(player,ParticleTypes.END_ROD,false,player.getX()+side,base.y+.15,player.getZ(),0,0,1,0,.23);
                level.sendParticles(player,ParticleTypes.END_ROD,false,player.getX(),base.y+.15,player.getZ()+side,0,0,1,0,.23);
            }
        }
        if (this==ECHO || this==ANCHOR) {
            double r=this==ECHO ? 2 : 1.5;
            for (int i=0;i<16;i++) {
                double angle = i*Math.PI/8;
                double x=markX+r*Math.cos(angle), z=markZ+r*Math.sin(angle);
                if (Math.abs(x)<=4.5 && Math.abs(z)<=4.5) point(level,player,base,x,z,this==ECHO);
            }
            point(level,player,base,markX,markZ,this==ECHO);
            return;
        }
        for (int x=-4;x<=4;x+=2) for (int z=-4;z<=4;z+=2)
            point(level,player,base,x,z,hit(x,0,z,markX,markZ));
    }

    private static void point(ServerLevel level,ServerPlayer player,Vec3 base,double x,double z,boolean danger) {
        level.sendParticles(player,danger ? ParticleTypes.FLAME : ParticleTypes.HAPPY_VILLAGER,false,
                base.x+x,base.y+.12,base.z+z,2,.12,.03,.12,0);
    }
}
