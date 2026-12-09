# VOID launcher (macOS, Tauri) + VOID Fabric mod

STATUS: source complete but NOT yet compiled or run by the author. Expect to fix small compile errors on first build.

## Get VOID.app without installing dev tools (GitHub Actions)
1. Create a GitHub repo, upload this folder, open Actions > "Build VOID.app" > Run workflow.
2. Add a repo secret VOID_MS_CLIENT_ID first (see Microsoft sign-in below).
3. Download the VOID-macOS artifact, unzip, drag VOID.app to Applications.
The workflow builds the mod, bundles it, and produces a universal (Intel + Apple Silicon) ad-hoc-signed app.

## Build locally on a Mac
    brew install node rustup gradle openjdk@21
    rustup target add aarch64-apple-darwin x86_64-apple-darwin
    ./build-mod.sh && npx tauri icon assets/icon.png
    export VOID_MS_CLIENT_ID=<your id>
    npm install && npm run build      # src-tauri/target/universal-apple-darwin/release/bundle/macos/VOID.app

## First launch (app is not notarized)
Right-click VOID.app > Open > Open. If macOS says it is damaged: `xattr -dr com.apple.quarantine /Applications/VOID.app`.

## Microsoft sign-in
portal.azure.com > App registrations > New (personal accounts only) > Authentication > allow public client flows.
Copy the client ID. New IDs need Mojang approval (aka.ms/AppRegInfo) before Minecraft login works.

## Using it
Accounts > sign in. Versions > install a release with Fabric. Play. In game: Right Shift = VOID Menu.
Settings live in the instance's config/void.json (and ~/Library/Application Support/VOID is never wiped by updates).

## Implemented (untested)
Launcher: 7-page UI, version list/install with SHA-1 checks, Fabric profile, Microsoft device-code login (Keychain), library/asset/Java download, launch, hardware-based RAM recommendation, module toggles synced to the mod config.
Mod (Minecraft 1.21.4): VOID Menu (categories, expandable settings, search, rebindable keys, autosave, profiles), Chest/Player/Entity ESP, Hitbox ESP (outline, IGN, hearts), Ore ESP (11 ores, chunk-cached), Freecam, Flight, Armor Switch, Trade Finder + Trade Assistance (explicit double approval, fixed delay, cap, stop key), FPS HUD, adaptive ESP range.
Visual and automation modules run in single-player or on servers you explicitly allow; Flight and Armor Switch are single-player only.

## Incomplete / needs work
- Minecraft 1.21.11: the mod targets 1.21.4 APIs. 1.21.5+ rewrote rendering and input classes, so the mod needs a port (Esp.java and the key binding category). The launcher itself can install 1.21.11 + Fabric.
- Forge loader, Sodium/Lithium/FerriteCore auto-install and the one-click optimizer, launcher auto-update, notarization and a .dmg.
- Minecraft older than 1.19 cannot launch.
- Nothing has been run on a Mac. See TESTING.md.
