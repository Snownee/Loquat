# Loquat

Area management mod for Minecraft map makers.

## Area Workbench

The Area Workbench is an in-game GUI for managing selected areas without leaving the world. It is available to creative-mode players with game master permissions while holding the configured selection item (a spectral arrow by default).

Press the **Open Area Workbench** key (mouse button 4, a mouse side button, by default) to open the workbench, even when no area is selected. The key can be rebound under **Options > Controls > Key Binds** in the **Loquat** category. The world keeps running and stays visible behind the interface. The right panel lists the selected areas and fits its content, so it stays compact even at automatic GUI scale; hover a card to preview the area in the world (the preview is client-only) and click it to open its details in the left panel. Clicking the same card again closes the left panel. Details include the action buttons as a tile grid. Use **Actions** or press **Ctrl+K** to act on all selected areas; clicking **Actions** again closes the panel. While the workbench is open, right-click in the world to select areas and they appear in the list.

Actions include changing outline colors, editing tags, placing a place program, emptying areas, deleting areas, clearing events or restrictions, editing restriction rules (for all players via `*` or for a named player), and starting a Lychee spawner when Lychee is installed. Destructive actions ask for confirmation first. The outline button in the right panel toggles the persistent show-all-outlines mode.

The **Commands** action edits commands that run when a player enters or leaves an area. All command groups of an area live in one ordered list; each group has its own trigger (enter or leave), execution position (defaulting to the area center and following the area when it is copied, rotated or placed) and ordered list of commands. The All/Enter/Leave tabs above the list only filter it. Creating a group opens a draft detail page directly, where the trigger, position and commands are edited; the group is only persisted once its first command is added. New commands are saved automatically as you edit them; commands are validated by the server and stored without a leading `/`. Groups and commands reorder by dragging their handles. Commands run as a silent server source anchored at the group position with the triggering player available as `@s`; a failing command aborts the rest of its group but later groups still run. Spectators do not trigger commands, and removing an area does not run its leave commands. Up to 16 groups per trigger and 32 commands per group are supported.

The **Open Area Workbench** key closes the workbench and **Esc** goes back one layer. The workbench remembers the open panel, focused area, scroll positions, search text and dismissed tip between sessions in `config/loquat-workbench.json`. The existing `/loquat` commands remain available alongside the GUI.
