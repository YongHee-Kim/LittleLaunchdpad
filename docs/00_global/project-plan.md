# Little Launchpad

Little Launchpad is a Korean-language Android app for one child to use from 18 months old until age 10. Its purpose is to give him a familiar place to find the few activities he uses today. The home screen stays recognizable as his interests and abilities change.

## How the app grows

The current phase determines which activities the child can open. A later phase can introduce an activity, keep it in place, or retire it. The parent decides when to move between phases. Birthdays are a good time to review what still fits, and the child can keep using a familiar layout for as long as it works.

| Period | Development plan |
| --- | --- |
| 18 months to about 3 years | Build the home grid and one activity the family already uses together. Watch which picture he recognizes, which tile he reaches for, and whether he can get back home. Adjust those details before adding another activity. |
| After the toddler phase, through age 10 | Start a new phase when the current set of activities needs to change. Decide its contents at that point. Carry familiar activities forward in their existing positions where possible. |

## The child's home screen

- Use a fixed grid of three columns and three rows. Each occupied tile opens one function with one tap anywhere on the tile.
- Give each activity a stable position. Leave unused cells as plain background so they do not look tappable. Retiring an activity frees its slot without shifting the others.
- Pair each icon with a short Korean label. For example, a music activity could use a drum and the label "음악". The picture should be recognizable to a child who cannot read yet.
- Make returning home consistent. Within an activity built for this app, use the same large house icon labeled "홈". Check the return path separately for activities provided by another app.
- Keep settings off the child-facing grid. A hidden cheat code will open the parent page. The parent will specify the code later. Leave the gesture and its implementation undecided until then.

## Toddler visual theme

Use a warm cream background with large, rounded tiles. Give each activity its own bright, consistent accent, such as tangerine, sky blue, leaf green, or sunflower yellow. Draw one familiar object per tile with a bold outline and a simple silhouette. Shape and label should distinguish activities even when their colors look similar.

Let the illustration fill most of the tile. Place the Korean label underneath in a bold Hangul sans serif, starting at 24sp with dark charcoal text. Leave clear space between tiles and around each label. On the family's actual device, check that all nine positions fit without scrolling and that labels stay legible at the chosen system font size.

Keep the home screen still while the child chooses. On touch, briefly darken the pressed tile so he can see which one responded.

## Development guidelines

- Ship one small, usable change at a time. Begin with a real family routine, such as choosing a favorite song together. An empty slot is fine until there is a reason to fill it.
- Keep the activity's identity, grid position, and phase availability separate from its implementation. Changing which tiles appear should require a small configuration change.
- Reuse established open source projects for complex functions. Use LibVLC for the music player and the planned video player. If browsing becomes necessary, evaluate Chromium. At that point, check Android integration, license obligations, update effort, and how the child returns home.
- Write child-facing and parent-facing text in Korean. Keep UI strings in Android resources and developer documentation in English.
- Before accepting a change, try it on the child's device. Check that each visible tile opens the intended activity, retired activities stay out of the child's reach within the app, and the child can return to the same home layout.

## First milestone

Choose one routine the family wants to make easier. Build the Korean 3x3 home screen with one working tile for that routine and try it together. The milestone is complete when the child can tap the picture, the intended activity opens, and the family can return home and repeat it. Use what happens during that trial to choose the next change.

## Where documents belong

Keep shared product decisions, visual guidelines, and project-wide rules in `docs/00_global/`. Give each feature a stable numbered folder under `docs/`. Keep its design, research, and mockups together. The music player uses `docs/00_mucisplayer/`. Use the next unused feature number for later additions and link each feature from the root README.

