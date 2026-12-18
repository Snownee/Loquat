# Loquat

Area management mod for Minecraft map makers.

## Area Workbench

The Area Workbench is an in-game GUI for managing selected areas without leaving the world. It is available to creative-mode players with game master permissions while holding the configured selection item (a spectral arrow by default).

Press **Alt** to open the workbench, even when no area is selected. The world keeps running and stays visible behind the interface. The right panel lists the selected areas and fits its content, so it stays compact even at automatic GUI scale; hover a card to preview the area in the world (the preview is client-only) and click it to open its details in the left panel. Clicking the same card again closes the left panel. Details include the action buttons as a tile grid. Use **Actions** or press **Ctrl+K** to act on all selected areas; clicking **Actions** again closes the panel. While the workbench is open, right-click in the world to select areas and they appear in the list.

Actions include changing outline colors, editing tags, placing a place program, emptying areas, deleting areas, clearing events or restrictions, editing restriction rules (for all players via `*` or for a named player), and starting a Lychee spawner when Lychee is installed. Destructive actions ask for confirmation first. The outline button in the right panel toggles the persistent show-all-outlines mode.

**Alt** closes the workbench and **Esc** goes back one layer. The workbench remembers the open panel, focused area, scroll positions, search text and dismissed tip between sessions in `config/loquat-workbench.json`. The existing `/loquat` commands remain available alongside the GUI.
