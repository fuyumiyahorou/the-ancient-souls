package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.materials.AssemblyMenu;
import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Use the placed table and the same inventory clicks as the survival crafting fixtures. */
final class AssemblyFixture {
    private AssemblyFixture() {}

    static void assembleSelected(ServerPlayer p, BlockPos table) {
        var inv = p.getInventory();
        var head = p.getMainHandItem().copy();
        var template = EquipmentTemplate.forHead(head);
        expect(template == EquipmentTemplate.AXE || template == EquipmentTemplate.PICKAXE
                || template == EquipmentTemplate.SWORD || template == EquipmentTemplate.SHOVEL, "unexpected assembly head " + head);
        expect(p.containerMenu == p.inventoryMenu && p.inventoryMenu.getCarried().isEmpty(), "assembly context");
        OpeningCheck.use(p,table);
        expect(p.containerMenu instanceof AssemblyMenu, "assembly table did not open at " + table);
        var menu = (AssemblyMenu)p.containerMenu;
        ItemStack product;
        try {
            expect(menu.stillValid(p) && menu.stationInputs().isEmpty() && ItemStack.matches(head,p.getMainHandItem()),
                    "opening the table changed the held part");
            for (int column = 0; column < template.size(); column++) {
                int source = switch (template.storageIndex(column)) {
                    case 0 -> inv.selected;
                    case 1 -> OpeningCheck.slot(p,s -> s.is(Items.STICK));
                    case 2 -> OpeningCheck.slot(p,s -> s.is(Materials.PLANT_FIBER.get()));
                    case 3 -> OpeningCheck.slot(p,Equipment::isGuard);
                    default -> throw new IllegalStateException("unexpected component in " + template);
                };
                var before = inv.getItem(source).copy();
                var one = before.copyWithCount(1);
                int from = menu.slots.stream().filter(s -> s.container == inv && s.getContainerSlot() == source)
                        .findFirst().orElseThrow().index;
                if (column == 0) {
                    // Shift-click the freshly crafted head on an empty bench to select its template.
                    menu.clicked(from,0,ClickType.QUICK_MOVE,p);
                } else {
                    // Place just one. The rest of a stack stays available for fuel or the next tool.
                    menu.clicked(from,0,ClickType.PICKUP,p);
                    menu.clicked(2+column,1,ClickType.PICKUP,p);
                    if (!menu.getCarried().isEmpty()) menu.clicked(from,0,ClickType.PICKUP,p);
                }
                var rest = before.getCount()==1 ? ItemStack.EMPTY : before.copyWithCount(before.getCount()-1);
                expect(menu.getCarried().isEmpty() && ItemStack.matches(one,menu.stationInputs().getItem(column))
                                && ItemStack.matches(rest,inv.getItem(source)),
                        "failed to insert " + one + " into " + template + " column " + column);
            }
            var preview = menu.getSlot(6).getItem().copy();
            int destination = inv.getFreeSlot();
            expect(destination >= 0 && EquipmentTemplate.forParts(Equipment.parts(preview)) == template,
                    "missing assembly preview for " + template);
            expect(menu.clickMenuButton(p,menu.confirmationRequest()), "assembly confirmation failed for " + template);
            product = inv.getItem(destination);
            expect(ItemStack.matches(preview,product) && menu.stationInputs().isEmpty() && menu.getCarried().isEmpty(),
                    "assembly consumed the wrong inputs or delivered the wrong result");
            expect(Equipment.parts(product).getFirst().is(head.getItem()), "assembly changed the head material");
            OpeningMetrics.assembled(p,template,head,table,destination);
        } finally {
            if (p.containerMenu == menu) p.closeContainer();
        }
        // A spare pick can be identical to one already carried. Equip the stack just delivered.
        OpeningCheck.select(p,s -> s == product);
        p.inventoryMenu.broadcastChanges();
    }
}
