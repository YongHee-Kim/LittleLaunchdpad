# Music player

The child opens "음악" from the launcher and starts a familiar song with one tap. A parent chooses the music folder once. The first release has one player screen.

![Basic music player, stopped](basic-player.svg)

## Playback backend

Embed LibVLC, the VLC playback engine, behind the custom Korean controls. Use the same engine when the separate video player is built. Keep this first release focused on audio. [VideoLAN LibVLC](https://www.videolan.org/vlc/libvlc.html)

Alternatives considered include Jetpack Media3 ExoPlayer. It provides an ordered playlist, automatic transitions, track selection, and shuffle through the same player API. A custom Korean screen can use those functions independently of the library's standard controls. Test the family's actual songs on the target device before committing to format support. [ExoPlayer overview](https://developer.android.com/media/media3/exoplayer) and [playlist guide](https://developer.android.com/media/media3/exoplayer/playlists)

Android's built-in MediaPlayer is another option. It can play a local track without bundling a playback library. The app would have to manage the queue and coordinate track changes with the player's lifecycle. Android recommends Media3 for new apps, and this feature needs a queue from day one. [Android MediaPlayer guide](https://developer.android.com/media/platform/mediaplayer)

## Folder setup

On the first launch of the music feature, open Android's folder picker with ACTION_OPEN_DOCUMENT_TREE. Save the selected tree URI and persist its read grant. Open each song through its content URI. If setup is cancelled, return to the launcher and offer the picker on the next visit. If access is lost later, repeat setup. [Android folder access guide](https://developer.android.com/training/data-storage/shared/documents-files)

Build the queue automatically from audio files directly inside the selected folder. Sort by filename using Korean locale ordering and use the document ID to break ties. Rescan on each opening so added and removed files appear without an import button. Leave subfolders out of the first release. Select the first song and wait for Play. For an empty folder, show "음악이 없어요" with playback controls disabled. If a track fails during playback, advance to the next playable song, stopping when the queue is exhausted.

## Basic screen

Use a cream background, dark Korean text, and a larger central button. Show the track title and artist in fixed positions, one line each. Shorten overflow with trailing dots and expose the full text to accessibility services. Use the filename without its extension for an absent title and "가수 정보 없음" for an absent artist.

| Control | Behavior |
| --- | --- |
| 이전 | Select the previous track from its beginning. Disable at the first track. |
| 재생 / 정지 | One button in a fixed position. Play starts the selected song. While playing, show a square and "정지". Stop goes silent and resets that song to its beginning. |
| 다음 | Select the next track from its beginning. Disable at the last track. |

Previous and Next preserve whether music is playing or stopped. At the natural end of a track, continue to the next. After the last track, stop and select the first, ready for another listen. Keep Home separate from playback controls. When unlocked, Home and Android Back both stop playback and return to the grid.

## Control lock

Place a padlock in the top-right corner of every player layout. Show an open padlock with "잠금" when unlocked and a closed padlock with "잠금 해제" when locked. Keep the hint "5초간 누르기" visible in both states.

Hold the button continuously for five seconds to toggle the lock. Show progress around the icon during the hold. Releasing early or sliding off cancels the gesture. A completed hold toggles once and requires a release before another hold can begin.

While locked, dim and disable every other player button, including Home. Ignore Android Back inside the player. The lock applies to app controls only. Playback and automatic track changes continue normally. Unlocking restores the controls available for the current track.

## Changing the interface later

Keep the queue, current item, position, and playback state in one playback controller owned outside the screen. The basic screen reads its state and sends button actions. When a second layout is needed, add a saved layout choice in the hidden parent menu. Default to Basic. A future layout can display the same queue and request shuffle through the same controller. Switching layouts should preserve the current track, position, and playing state. The child sees only the layout chosen by the parent.

## First device check

Use a folder with two songs, a photo, and a song with a long Korean title. Confirm that setup survives a restart, only songs enter the queue, and long text stays still. Try Stop then Play, skip in both states, let the final song finish, and return home. Add a song and remove another, then reopen the feature and check the queue. Repeat with an empty folder and with folder access revoked.

Check the lock while playing and while stopped. Release just before five seconds, then try a full hold and keep holding. Verify that only the full hold toggles once, all other buttons are disabled while locked, and a fresh five-second hold unlocks them.

