# Little Launchpad

A Korean-language Android launcher that grows with one child from 18 months to age 10.

- [Project plan and documentation rules](docs/00_global/project-plan.md)
- [Music player design](docs/00_mucisplayer/design.md)
- [Home screen design](docs/00_global/home-screen.md)
- [Keyboard Playground design and animal sounds](docs/02_KeyboardPlayGround/design.md)
- [Instruments: harmonica design and sound checks](docs/03_Instruments/design.md), [sound research](docs/03_Instruments/sound-synthesis.md) and [tasks](docs/03_Instruments/tasks.md)

## Project guidelines

### Feature independence

- Give each feature its own module with a small public interface. Keep its implementation private. Put common services behind shared interfaces so features can run independently.
- The launcher owns the home screen and navigation. Initialize each feature separately and handle loading errors at its entry point. If a feature fails, mark it unavailable and keep the home screen and other features usable.
- Check isolation by forcing one feature to fail during startup and verifying that the launcher opens and another feature still works.

### File ownership

- Keep agent-maintained code in an `agent` package within each feature's source tree. Store agent-maintained data in a corresponding assets folder such as `assets/music/agent/`.
- Keep human-curated data and original resources in a sibling folder such as `assets/music/human/`. For example, keep the editable playlist at `assets/music/human/playlist.json` and recordings under `assets/music/human/audio/`. Agents should edit these originals only when explicitly asked. Write generated output to the agent-owned folder.
- Where Android requires a specific resource directory, include the owner and feature in the filename, for example `res/drawable/human_music_cover.png`.

### Debug APK builds and versioning

After implementing or updating a feature, run [build-debug.bat](build-debug.bat) from the repository root. Use `.\build-debug.bat minor` for a new feature, `.\build-debug.bat` for an update or rebuild, and `.\build-debug.bat major` only for an explicitly requested major release. The script builds the APK and records the successful version in [apk-version.properties](apk-version.properties) without using AI tokens.

The debug APKs are in `app/build/outputs/apk/debug/`. Use `app-arm64-v8a-debug.apk` for a 64-bit ARM phone or tablet, or `app-x86_64-debug.apk` for the x86_64 Android emulator. The build also produces `armeabi-v7a` and `x86` APKs for 32-bit devices. If you do not know the device's ABI, use the universal `app-debug.apk`. Each smaller APK contains the same app and only the LibVLC libraries for its ABI.

After each successful debug APK build, stage the changes included in that build and the updated `apk-version.properties` file. Commit them together in Git with a message that describes the change.

Use semantic versioning (`MAJOR.MINOR.PATCH`). Every new APK build must have a higher version than the previous build.

- A new feature, defined by its own subfolder under `docs/`, increments the minor version and resets the patch to zero (for example, `0.2.3` to `0.3.0`).
- An update to an existing feature or a rebuild increments the patch version (for example, `0.2.3` to `0.2.4`).
- Increment the major version only when the user explicitly requests it. Reset the minor and patch to zero (for example, `0.2.3` to `1.0.0`).
