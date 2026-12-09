# Sessions: how to add it to your own Microbot client and launcher

This guide is for people, and for AI coding agents, who want the Sessions features in their own fork of the Microbot client and the Microbot Electron launcher.

## 1. What it is

- **Sessions view.** A page in the launcher (menu entry "Sessions") that lists every client the launcher started. It shows status, alerts, a live preview, and has buttons: Pause/Resume, Stop, Log out, Close, Restart. It also relaunches a crashed client with backoff, and offers walk presets and script settings.
- **Client modes.** Per client: **Game** (Normal), **Minimised** (no game drawing, a low-rate preview; the client calls it "Account overview"), **Headless** (no window, no drawing). Scripts and plugins run the same in every mode.
- **Web dashboard.** The same Sessions as a web page at `http://127.0.0.1:8765`. Every request needs a key. The key is in the link the launcher opens (`#key=...`).
- **Phone access.** Optional. The launcher uses Tailscale Serve to put the dashboard on `https://<your-pc>.<tailnet>.ts.net:8443/`. Only devices on your tailnet can reach it, and they still need the key.
- **Plugin Queue.** Dashboard tabs **Queue**, **Recipes**, **History** and **Guide**. A queue is a list of steps: run a plugin until a goal is met, log in, log out, break, hop world, repeat. Queues survive a launcher restart and a crash relaunch.
- **Login until ready.** The queue's "Log in" step and the client's login route wait until the game is really logged in and the welcome screen is cleared (`LoginManager.loginUntilReady`). It is in the client branch.

**You need both halves.** The launcher talks to a small HTTP server inside the client (the "launcher status server", `ManagedStatusServer`, route `/client`). A launcher with Sessions and an official client shows the client as "not answering". A client with Sessions and an old launcher has nothing to show it. Bring over both branches.

How they connect: the launcher starts each client with three environment variables: `MICROBOT_AGENT_PORT`, `MICROBOT_AGENT_TOKEN` and `MICROBOT_AGENT_PORT_FILE`. The client reads them, binds that port on localhost, and answers only requests that carry the token. The client's separate Agent Server plugin (default port 8081) is not used for this.

## 2. Get the code

| Half | Repo | Branch | Link |
| --- | --- | --- | --- |
| Client | HazeyByte/Microbot | `feat/sessions-client` | https://github.com/HazeyByte/Microbot (branch `feat/sessions-client`) |
| Launcher | HazeyByte/Microbot-Launcher | `feat/sessions-dashboard` | https://github.com/HazeyByte/Microbot-Launcher/pull/8 |

Merge them onto your fork. Do it on a new branch so you can back out.

Client:

```bash
cd <your-microbot-checkout>
git checkout -b add-sessions
git remote add hazey https://github.com/HazeyByte/Microbot.git
git fetch hazey feat/sessions-client
git merge hazey/feat/sessions-client
```

Launcher:

```bash
cd <your-launcher-checkout>
git checkout -b add-sessions
git remote add hazey https://github.com/HazeyByte/Microbot-Launcher.git
git fetch hazey feat/sessions-dashboard
git merge hazey/feat/sessions-dashboard
```

What to expect:

- **The client branch is large** (about 240 files, 43,000 lines against chsami's `development`). Most of it is not Sessions: it also carries walker changes (`util/walker/`, `util/nav/`, `shortestpath/`), walker QA docs under `docs/walker-qa/`, `doors.tsv`, login rework (`LoginManager`, `LoginHandler`, `LoginFinisher`) and tests. If you want only Sessions, merge the whole branch and accept it, or cherry-pick the files listed in section 6.
- **Likely conflict spots in the client:** `RuneLite.java` (the `--client-mode` option), `ClientUI.java`, `ClientPanel.java`, `DrawManager.java` (hidden window, no-draw mode), `MicrobotPlugin.java`, `MicrobotConfig.java` ("Client mode" setting), `AgentServerPlugin.java`, `Script.java`, `ScriptPauseController.java`, and the login classes. Keep both sides' changes. After a merge, check that `RuneLite.java` still has `parser.accepts("client-mode", ...)` and calls `ClientModeManager.setLaunchMode(...)`.
- **Likely conflict spots in the launcher:** `main.js`, `renderer.js`, `index.html`, `preload.js`, `css/styles.css`, `libs/ipc-handlers.js`, `libs/jar-executor.js`, `libs/profile-launcher.js`, `package.json`, `package-lock.json`. For `package-lock.json`, take your side and run `npm install` again.
- The launcher branch also contains the custom-theme work and a native Rust launcher merge (see the PR description). The Sessions parts are the files in section 6.

## 3. Build

### Client

Needs JDK 17 or newer to build (the code targets Java 11).

```bash
./gradlew :client:assemble
```

The jar is written to `runelite-client/build/libs/microbot-<version>.jar`. `<version>` is `microbot.version` from `gradle.properties` unless you override it. A shaded jar named `*-shaded.jar` is also produced next to it; use the `microbot-<version>.jar` one.

**The launcher runs the official jar unless you select yours.** The launcher keeps client jars in its Microbot folder (`~/.microbot`, `%USERPROFILE%\.microbot` on Windows) as `microbot-<version>.jar`, and runs the one picked in the client version drop-down. To make your build selectable:

1. Give it a version that is not a plain number, so it can never be mistaken for an official release:

   ```bash
   ./gradlew :client:assemble -Pmicrobot.version=2.6.72-sessions
   ```

   This produces `microbot-2.6.72-sessions.jar`. A file named `microbot-<version>.jar` whose version is not purely digits and dots is treated as a custom jar. Names starting with `launcher` or `nightly` are ignored.
2. Either copy the jar into the launcher's Microbot folder, or in the launcher use **Load custom client JAR…** (button under the client drop-down; it asks you to pick the file). A loaded jar appears in the drop-down as `<name> (custom)`.
3. Select it in the drop-down before pressing Play.

### Launcher

Needs Node.js 20 or newer.

```bash
npm install        # or: npm ci
npm start          # runs electron-forge start
npm run dev        # alternative: Electron with debug logging
npm test           # jest
npx electron-builder --win     # installer, lands in dist/ (use `npm run linux` / `npm run mac` on those systems)
```

The web dashboard files (`libs/web-dashboard*.js`, `.html`, `.css`) and the `qrcode` dependency must be in the packaged app. They are listed under `build.files` in `package.json` if you maintain that list yourself: check that the merge kept them.

## 4. Use it

1. Start the launcher, add an account, choose your custom client jar, press Play. The client starts with the three `MICROBOT_AGENT_*` variables.
2. Open the ☰ menu (top bar) and choose **Sessions**. Your client appears with a preview, status and buttons. At the login screen it shows "Not logged in yet"; log in, or start a plugin that handles login.
3. **Switch mode:** on the client's detail panel use the display row: **Game**, **Minimised**, **Headless**. The same setting exists in the client's Microbot settings under "Client mode", and `--client-mode=normal|minimised|headless` sets it at launch.
4. **Open the web dashboard:** ☰ → **Open web dashboard**. It opens your browser at `http://127.0.0.1:8765/#key=...`. Works on this PC only. Bookmark it or use the menu again.
5. **Phone access:**
   1. Install Tailscale on the PC and on the phone. Sign in to the same account on both.
   2. In the Tailscale admin console, turn on **MagicDNS** and **HTTPS certificates** for the tailnet (the launcher says "Turn on HTTPS certificates for your tailnet" if they are off). If Tailscale prints an admin link saying Serve must be enabled, open it and enable it.
   3. In the launcher: ☰ → **Phone access…**, confirm **Share with my phone**.
   4. A QR code opens in your browser and the link is copied. Scan it with the phone (Tailscale on). The link looks like `https://<your-pc>.<tailnet>.ts.net:8443/#key=...`. Treat it like a password.
   5. To end it: ☰ → **Phone access…** → **Stop phone access**. This also replaces the key, so every old link stops working. Sharing is also switched off when the launcher quits.
6. **Plugin Queue** (web dashboard):
   1. Open **Queue** and pick the account at the top.
   2. Add steps with the **+** buttons: Plugin (with goals such as level, XP, item count or time), Log in, Log out, Break, Hop world, Repeat. Click a step to edit it, drag to reorder.
   3. Choose what happens **When finished**, check **Pre-flight**, press **Start**.
   4. While it runs: Pause, Skip step, +30 min, Stop. Stopping never logs out by itself.
   5. **Save as recipe** keeps a queue; **Recipes** lists them, **History** shows past runs. The **Guide** tab has the full rules.

## 5. Troubleshooting

- **"This page has lost its key."** The browser lost its stored key, or sent a wrong one (any 403). Reopen the page from the launcher (☰ → Open web dashboard) or reopen the phone link or QR code. If you pressed Stop phone access, old links are dead on purpose.
- **Black thumbnail and gameState UNKNOWN.** The client started while the Jagex servers were down, so it never reached the login screen. Close the client and start it again.
- **The dashboard shows no clients, or the launcher says the client is not answering.** The client jar has no status server (it is the official jar, or your build lacks the client branch). Check in the launcher's client drop-down that your custom jar is selected, and that the jar contains `ManagedStatusServer` and `ClientModeManager` (`jar tf microbot-<version>.jar | grep -E "ManagedStatusServer|ClientModeManager"`).
- **Port 8765 is taken.** The dashboard picks a free port and logs it; use ☰ → Open web dashboard, which uses the real one. For phone access the Tailscale side stays on 8443.
- **"Install Tailscale…" or "Tailscale is installed but not connected".** Install it in the default location, sign in, and try again. On Windows the launcher only looks for `%ProgramFiles%\Tailscale\tailscale.exe`.
- Launcher logs: ☰ → Open → Launcher Logs. Client log: `~/.runelite/logs/client.log`.

## 6. For AI agents: porting checklist

Work in order. Do not skip the verify steps.

**A. Client** (Microbot checkout, new branch)

1. Merge `feat/sessions-client` from the HazeyByte/Microbot remote (section 2). If you must cherry-pick instead, bring these, all under `runelite-client/src/main/java/net/runelite/client/`:
   - `plugins/microbot/clientmode/` (all files)
   - `plugins/microbot/queue/` (all files)
   - `plugins/microbot/agentserver/ManagedStatusServer.java`, `ClientLogTail.java`, `handler/ClientHandler.java`, `handler/ScriptConfig.java`, `handler/WalkControl.java`
   - edits to `RuneLite.java` (`--client-mode`), `ui/ClientUI.java`, `ui/ClientPanel.java`, `ui/DrawManager.java`, `plugins/microbot/MicrobotPlugin.java`, `MicrobotConfig.java`, `Script.java`, `ScriptPauseController.java`, `agentserver/AgentServerPlugin.java`, `agentserver/handler/LoginHandler.java`, `util/security/LoginManager.java`, `util/security/LoginFinisher.java`, `alerts/ClientAlertReporter.java`
   - matching tests under `runelite-client/src/test/`
2. Resolve conflicts keeping both sides. Never drop your own changes to the files above.
3. Compile: `./gradlew :client:compileJava`.
4. Run the tests for the new areas: `./gradlew :client:runUnitTests` (see `AGENTS.md`; tests are opt-in). Look at the clientmode, queue, agentserver and security test classes in the result.
5. Build with a custom version: `./gradlew :client:assemble -Pmicrobot.version=<X.Y.Z>-sessions`.
6. Verify the jar: `runelite-client/build/libs/microbot-<X.Y.Z>-sessions.jar` exists and contains `ManagedStatusServer` and `ClientModeManager`.

**B. Launcher** (Electron checkout, new branch)

1. Merge `feat/sessions-dashboard` from the HazeyByte/Microbot-Launcher remote. If you must cherry-pick, bring: `client-manager.js`, `libs/client-manager.js`, `libs/queue-store.js`, `libs/tailscale.js`, `libs/web-dashboard.js`, `libs/web-dashboard-app.js`, `libs/web-dashboard-queue.js`, `libs/web-dashboard.html`, `libs/web-dashboard.css`, `libs/dashboard-session.js`, `libs/client-alerts.js`, `libs/privacy.js`, the Sessions edits in `main.js`, `preload.js`, `renderer.js`, `index.html`, `css/styles.css`, `libs/jar-executor.js`, `libs/profile-launcher.js`, `libs/ipc-handlers.js`, `package.json` (adds `qrcode`), and the matching `tests/`.
2. In `main.js`, confirm the block that creates `libs/tailscale.js` and `libs/web-dashboard.js`, and the IPC handlers `web-dashboard:open` and `web-dashboard:phone`.
3. In `index.html`, confirm the menu entries `data-action="clients"`, `"web-dashboard"` and `"phone-access"`.
4. `npm install`, then `npm test`. Run the full jest suite and read the result; do not filter it.
5. `npm run dev` and check that the launcher starts.

**C. Verify together** (ask the user before starting a real client; this uses a real account)

1. Build the client jar (A5), load it with **Load custom client JAR…**, select it, press Play.
2. Open ☰ → Sessions. The client must show as answering, with a preview and a game state.
3. Switch Game → Minimised → Headless → Game. The window must hide and return.
4. ☰ → Open web dashboard. The client must be listed. Load the page with a wrong key: it must answer 403 and show "This page has lost its key."
5. Build a one-step queue, press Pre-flight, and Start only if the user agrees.
6. Phone access needs Tailscale and a phone; skip it if unavailable and say so.

**D. Report** what you merged, which tests ran and their counts, and anything not verified.
