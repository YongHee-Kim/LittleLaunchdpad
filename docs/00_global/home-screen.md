# Home screen

![First-release home screen with the drum tile at the top left](home-screen.svg)

## Layout

Use three equal columns and three equal rows inside the Android safe area. In the 400 x 560 portrait reference, allow 20 units of outer padding and 12 between cells. Each cell is 112 x 165 units, rounded to the nearest unit. On other screen sizes, divide the available space evenly and keep the drum illustration proportional. All three rows fit on one screen.

| Position | Left | Center | Right |
| --- | --- | --- | --- |
| Top | 음악 | 키보드놀이 | 하모니카 |
| Middle | Empty | Empty | Empty |
| Bottom | Empty | Empty | Empty |

Empty cells show the cream background and take no taps or accessibility focus. Keep the music button in the top-left cell as other activities arrive. The [Keyboard Playground](../02_KeyboardPlayGround/design.md) tile sits next to it, in sky blue with a toy keyboard. The [harmonica](../03_Instruments/design.md) tile fills the top-right cell, in leaf green with a toy harmonica. Labels too long for a tile shrink from 24sp to fit on one line. Parent settings use the hidden entry specified in the project plan.

## Music button

Use a tangerine tile on the same cream background as the player. Center a toy drum above the bold Korean label "음악". Make the entire tile one button with the accessible name "음악". Darken the tile while pressed. A single tap opens the [music player](../00_mucisplayer/design.md), including its folder setup on first use. Returning home restores the same grid.
