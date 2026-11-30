# Music player

The child opens "음악" from the launcher and starts a familiar song with one tap. A parent chooses the music folder once. The first release has one player screen.

![Basic music player, stopped](basic-player.svg)

## Playback backend

Embed LibVLC, the VLC playback engine, behind the custom Korean controls. Use the same engine when the separate video player is built. Keep this first release focused on audio. [VideoLAN LibVLC](https://www.videolan.org/vlc/libvlc.html)

Alternatives considered include Jetpack Media3 ExoPlayer. It provides an ordered playlist, automatic transitions, track selection, and shuffle through the same player API. A custom Korean screen can use those functions independently of the library's standard controls. Test the family's actual songs on the target device before committing to format support. [ExoPlayer overview](https://developer.android.com/media/media3/exoplayer) and [playlist guide](https://developer.android.com/media/media3/exoplayer/playlists)

Android's built-in MediaPlayer is another option. It can play a local track without bundling a playback library. The app would have to manage the queue and coordinate track changes with the player's lifecycle. Android recommends Media3 for new apps, and this feature needs a queue from day one. [Android MediaPlayer guide](https://developer.android.com/media/platform/mediaplayer)

## Folder setup

On the first launch of the music feature, open Android's folder picker with ACTION_OPEN_DOCUMENT_TREE. Save the selected tree URI and persist its read grant. Open each song through its content URI. If setup is cancelled, return to the launcher and offer the picker on the next visit. If access is lost later, repeat setup. [Android folder access guide](https://developer.android.com/training/data-storage/shared/documents-files)

Build the queue automatically from audio files directly inside the selected folder. Sort by filename using Korean locale ordering and use the document ID to break ties. Rescan on each opening so added and removed files appear without an import button. Leave subfolders out of the first release. On reopening, start the last song played in that folder from its beginning. If there is no saved song in the queue, select the first song and wait for Play. For an empty folder, show "음악이 없어요" with playback controls disabled. If a track fails during playback, advance to the next playable song, stopping when the queue is exhausted.

## Basic screen

Use a cream background, dark Korean text, and a larger central button. Show the track title and artist in fixed positions, one line each. Use smaller, dimmer text for the artist. Shorten overflow with trailing dots and expose the full text to accessibility services. Read the title and artist from filenames such as `Title_artist.mp3`. Strip the extension and split at the last underscore. If the artist is missing, display "가수 정보 없음". Below the lock button, show the current song number and total, such as `2 / 5`.

Above the title, show one drum-kit instrument chosen by hashing the full filename. The selection stays the same when the song is revisited or the playlist order changes. Tap the instrument to play a short hit while the selected song is playing or stopped. The kit includes a kick, snare, high tom, mid tom, floor tom, hi-hat, crash, and ride. Show the kick face-on with its pedal and the other instruments directly overhead. The recorded hits use trimmed mono clips from Big Rusty Drums by Karoryfer Samples, released under CC0 1.0. [Big Rusty Drums source](https://github.com/sfzinstruments/karoryfer.big-rusty-drums/tree/f07ce00df34a46b6b08375be56fe116cf15782bc)

| Control | Behavior |
| --- | --- |
| 이전 | Select the previous track from its beginning. Wrap to the last track from the first. |
| 재생 / 정지 | One button in a fixed position. Play starts the selected song. While playing, show a square and "정지". Stop goes silent and resets that song to its beginning. |
| 다음 | Select the next track from its beginning. Wrap to the first track from the last. |

Previous and Next preserve whether music is playing or stopped. At the natural end of a track, continue to the next. After the last track, stop with that track still selected. Keep the screen awake while music is playing and the player has window focus. Keep Home separate from playback controls. When unlocked, Home and Android Back both stop playback and return to the grid.

## Control lock

Show an open padlock with "잠금" and the hint "3초간 누르기" in the top-right corner when unlocked. Hold it for three seconds to lock and hide the button. Show progress around the icon during the hold. To unlock, hold the same top-right spot for five seconds. Releasing early or sliding off cancels the gesture. A completed hold toggles once and requires a release before another hold can begin.

While locked, dim and disable every other player button, including Home and the instrument. Ignore Android Back inside the player. The lock applies to app controls only. Playback and automatic track changes continue normally. Unlocking restores the controls available for the current track.

## Changing the interface later

Keep the queue, current item, position, and playback state in one playback controller owned outside the screen. The basic screen reads its state and sends button actions. When a second layout is needed, add a saved layout choice in the hidden parent menu. Default to Basic. A future layout can display the same queue and request shuffle through the same controller. Switching layouts should preserve the current track, position, and playing state. The child sees only the layout chosen by the parent.

## First device check

Use a folder with two songs, a photo, and a song with a long Korean title. Confirm that setup survives a restart, only songs enter the queue, and long text stays still. Use a filename that differs from the song's tags and confirm what is displayed. Try Stop then Play, wrap in both directions while playing and while stopped, and let the final song finish. Check that the song counter follows playback and navigation. Check that the screen stays awake during focused playback and uses its normal timeout after playback stops or the player loses focus. Return home while playing and reopen to check that the same song starts again. Add a song and remove another, then reopen the feature and check the queue. Repeat with an empty folder and with folder access revoked.

Check the lock while playing and while stopped. Release before three seconds, then try a full hold and keep holding. Verify that the button disappears, the other controls are disabled, and a fresh five-second hold in the same spot brings them back.

