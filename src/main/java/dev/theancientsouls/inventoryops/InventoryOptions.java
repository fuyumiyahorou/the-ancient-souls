package dev.theancientsouls.inventoryops;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Only the client consumes these switches. Server validation never depends on client settings. */
public final class InventoryOptions {
    static ModConfigSpec.BooleanValue shortcuts, reverse, buttons, keys, wheel, drag;

    private InventoryOptions() {}

    public static void configure(ModConfigSpec.Builder builder) {
        shortcuts=builder.comment("Show inventory buttons and enable keyboard, sweep and wheel transfers. Disable when using IPN.")
                .translation("the_ancient_souls.configuration.inventoryShortcuts").define("inventoryShortcuts",true);
        buttons=toggle(builder,"inventoryButtons","Show sorting and transfer buttons.");
        keys=toggle(builder,"inventoryKeys","Enable the configurable sort and transfer shortcuts.");
        wheel=toggle(builder,"inventoryWheel","Use the mouse wheel for storage transfers.");
        drag=toggle(builder,"inventoryDrag","Move stacks by dragging with Shift and the left mouse button.");
        reverse=builder.comment("Scroll down to deposit and up to withdraw.")
                .translation("the_ancient_souls.configuration.reverseTransferWheel").define("reverseTransferWheel",false);
    }

    private static ModConfigSpec.BooleanValue toggle(ModConfigSpec.Builder builder,String name,String comment) {
        return builder.comment(comment).translation("the_ancient_souls.configuration."+name).define(name,true);
    }
}
