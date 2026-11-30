# Little Launchpad

A Korean-language Android launcher that grows with one child from 18 months to age 10.

- [Project plan and documentation rules](docs/00_global/project-plan.md)
- [Music player design](docs/00_mucisplayer/design.md)
- [Home screen design](docs/00_global/home-screen.md)
- [Keyboard Playground design and animal sounds](docs/02_KeyboardPlayGround/design.md)

## Project guidelines

### Feature independence

- Give each feature its own module with a small public interface. Keep its implementation private. Put common services behind shared interfaces so features can run independently.
- The launcher owns the home screen and navigation. Initialize each feature separately and handle loading errors at its entry point. If a feature fails, mark it unavailable and keep the home screen and other features usable.
- Check isolation by forcing one feature to fail during startup and verifying that the launcher opens and another feature still works.

### File ownership

- Keep agent-maintained code in an `agent` package within each feature's source tree. Store agent-maintained data in a corresponding assets folder such as `assets/music/agent/`.
- Keep human-curated data and original resources in a sibling folder such as `assets/music/human/`. For example, keep the editable playlist at `assets/music/human/playlist.json` and recordings under `assets/music/human/audio/`. Agents should edit these originals only when explicitly asked. Write generated output to the agent-owned folder.
- Where Android requires a specific resource directory, include the owner and feature in the filename, for example `res/drawable/human_music_cover.png`.
