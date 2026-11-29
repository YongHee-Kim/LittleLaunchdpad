# 02 Keyboard Playground

[Open the screen mockup](screen.html). It opens directly in a browser. The three panels show the disconnected, ready and playing states of the same screen.

Keep the cream background and the existing 홈 control in the same position throughout. Reserve a fixed strip at the top for the last key. Center the animal picture in the space below, with its Korean name directly underneath. Scale the picture to fit the available height so the label stays visible in landscape.

| State | Screen and sound |
| --- | --- |
| No connected keyboard | Clear the key and animal. Stop audio and center "키보드를 연결해주세요". |
| Keyboard connected | Show "키보드를 눌러보세요" until the first press. |
| Mapped key pressed | Show the key immediately in the top strip. Replace the picture and Korean name together, stop the previous clip and play one file from the sound array. Keep the picture after playback ends. |
| Unassigned ordinary key | Show the key in the same strip and clear the previous animal and sound. Future assignments use the same picture, name and sound behavior. |
| Special key | Show its key label when delivered to the activity. Preserve system navigation and modifier behavior. |

Respond once per physical press, ignoring held-key repeats. Use the physical two-set Korean layout regardless of IME language. For example, R produces ㄱ and Shift+R produces ㄲ. Accept playground events only from a connected physical keyboard, over Bluetooth or USB. A paired but disconnected keyboard, the on-screen IME or a built-in keypad cannot activate play. On disconnection, return immediately to the connection prompt unless another keyboard is still connected. For testing, debug builds also accept a built-in full keyboard, so the PC keyboard works in the Android Emulator. Release builds do not.

## Editing the animals

[Open the resource folder](../../app/src/main/assets/02_KeyboardPlayGround/). Each property in KeyBoardPlayGround.json is a physical key. An uppercase property represents Shift with that key. Each entry contains the displayed key, Korean animal name, image path and a list of sound paths relative to this folder. Each image is a photo of the same species as its recording, stored in the images folder. While image is null, an optional placeholder value such as an emoji is drawn instead. The mockup uses a cat emoji this way.

To change ㄱ to 개, edit the r entry, put the new picture and bark in the resource folder and update its name, image and sound paths together. AudioCredits.json and ImageCredits.json list the source, creator, license and edits for each included recording and picture. Several recordings have noncommercial licenses. Most pictures are CC BY-SA, so a published app must show their credits and license. Review both files before release or commercial use.
