# Mapart Maker (Fabric, Minecraft 26.3)

## Build
Easiest, nothing to install: put this folder in a new GitHub repository (include the hidden
`.github` folder), open the Actions tab, run "build", and download the `mapartmaker` artifact.

Or locally, with JDK 25 and Gradle 9.6: `gradle build`. The jar is in `build/libs/`
(use the one without `-sources`).

## Install
Put the jar and Fabric API (26.3) in your `mods` folder. Needs Fabric Loader 0.19.5 or newer.

## Use
1. Press K in game (change it under Options > Controls), or type `/mapart`.
2. Drag an image onto the window, or type its path. The preview updates as you change settings.
3. Adjust size, flat/staircase, dithering, fit, zoom, position, brightness, contrast, saturation,
   sharpness, rotation, mirroring and which blocks are used.
4. Press Save .litematic. It goes to `.minecraft/schematics/mapart/`.

## Building it with Litematica
- Install Litematica and MaLiLib for 26.3. Press M, choose Load Schematics, open the `mapart` folder.
- The schematic has one extra cobblestone row on the north edge, needed for correct shading.
- Maps snap to a 128-block grid. Place the north-west corner where (X + 64) and (Z + 65) are
  multiples of 128, and do not rotate or mirror the placement.
- Large staircase pictures can be very tall; check the height shown against your build limit.
