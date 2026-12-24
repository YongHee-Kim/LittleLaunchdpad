# Hidden parent settings

[Open the Korean UI mockup](settings.html). It opens at the settings menu. Choose "홈으로" to try the hidden gesture on the home grid.

## Android settings appearance

Use the standard Android Settings preference layout and the device theme throughout the parent menu. Use a standard top app bar with back navigation, plain preference rows, system typography, and system light and dark colors. Let Android handle touch feedback and text scaling. The home grid keeps its launcher styling.

## Entry and navigation

On the launcher, swipe from left to right across the first row, starting on either a tile or the empty cell. As a starting threshold, require horizontal travel of at least one third of the row width and at least twice the vertical travel. Recognize the gesture on release and suppress the tile tap. Short drags cancel. Ordinary taps still launch the activity. Swipes beginning in other rows do nothing. Keep the home grid free of settings controls.

Show "설정" with three rows in order: "전체 설정", "음악 플레이어", and "키보드놀이". Each opens its own page. The header back button and Android Back return to the menu, then to the launcher. The global page has a switch labeled "역방향 세로 모드" (reverse portrait). It defaults to off. Enabling it requests a 180-degree portrait rotation across all app screens and saves the choice across restarts. Turning it off restores device-controlled orientation. A second switch, "뒤로 가기 막기" (block Back), also defaults to off and persists. While on, Android Back (the edge swipe, button or key) does nothing on the home grid and in every activity, so the child leaves an activity with 홈. Back keeps working in these settings pages. Android's own Home and Recents gestures cannot be blocked by an app; use Android app pinning for those. The keyboard page shows "아직 설정 항목이 없어요." The shell owns navigation and global settings. Each feature supplies its own settings page. If one fails to load, show "설정을 열 수 없어요." on that page and keep Back available.

## Music folder

Under "음악 폴더", show the selected folder's display name, or "선택한 폴더 없음". Tapping the entire "음악 폴더" preference row opens the same Android folder picker used by the [music player](../00_mucisplayer/design.md). Both entry points read and write the same saved folder. App-owned labels use Korean string resources. The Android picker follows the device language.

On confirmation, obtain persistent read access and verify the folder can be listed before replacing the saved selection. Cancel preserves the current folder and playback. If access fails, keep the previous selection and show "폴더를 열 수 없어요. 다시 선택해 주세요." If the folder changes, stop old playback and rebuild the queue using the player's existing rules. An empty readable folder is valid. Persist the choice across restarts.

## Acceptance checks

Try a tap, a reverse swipe, and a swipe across the second row before testing the first-row gesture. Visit all three pages and back out to home. Turn on "뒤로 가기 막기", swipe from both edges on the grid and in each activity, and check that nothing closes and 홈 still works. Turn it off and check that Back works again. In music settings, cancel a change during playback, then select a different folder and reopen the player after restarting. Check that only the new folder's songs appear. Repeat with an empty folder and an unreadable folder.
