# Pack files

Files the CurseForge playtest pack ships next to the mods. A pack build copies `overrides/` into the pack zip's
`overrides/` (beside `overrides/mods/`, which holds our jar). CurseForge applies overrides on install and on every
pack update.

- `overrides/config/xaerohud.txt`: Xaero's minimap in the top-right corner. Xaero's default is the top left, where
  the System's status capsule and quest cards are. The System's HUD makes room for the minimap in either top corner
  (`client.hud.HudSpace`).
- `overrides/config/iris.properties` (from 0.2.1): shaders on, with Complementary Reimagined picked (the pack has it
  in `shaderpacks/`). A player turns them off in Options > Video Settings > Shader Packs, or with Iris's toggle key
  (K, unless the System moved it); a pack update turns them back on. The mod's effects stay visible under a pack
  (`client.render.LateFx`, docs/ARCHITECTURE.md "Shader packs and Distant Horizons").

Not on players' PCs: Chunky (from 0.2.1 the server pregenerates with it). With Distant Horizons on a client, DH's
Chunky hook asks Chunky for every chunk the server sends; Chunky isn't running there and the client drops with
"Network Protocol Error".
