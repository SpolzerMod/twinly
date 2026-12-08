<div align="center">

<img src="src/main/resources/assets/twinly/icon.png" width="112" height="112" alt="">

# Twinly

Several Minecraft accounts online in one game, switched in a keystroke.

[![Release](https://img.shields.io/github/v/release/SpolzerMod/twinly?include_prereleases&label=release&color=5e52f2&labelColor=1c1c1f)](https://github.com/SpolzerMod/twinly/releases)
[![Downloads](https://img.shields.io/github/downloads/SpolzerMod/twinly/total?label=downloads&color=2b2b30&labelColor=1c1c1f)](https://github.com/SpolzerMod/twinly/releases)
[![Minecraft](https://img.shields.io/badge/minecraft-1.21.11-2b2b30?labelColor=1c1c1f)](#requirements)
[![Fabric](https://img.shields.io/badge/loader-fabric-2b2b30?labelColor=1c1c1f)](https://fabricmc.net/use/)
[![License](https://img.shields.io/github/license/SpolzerMod/twinly?color=2b2b30&labelColor=1c1c1f)](LICENSE)

<a href="https://github.com/SpolzerMod/twinly/releases"><img height="40" alt="Download for Fabric" src="https://img.shields.io/badge/Fabric%201.21.11-download%20.jar-5e52f2?style=for-the-badge&labelColor=1c1c1f"></a>

</div>

<br>

Twinly is a Fabric client mod. You log in once per account, connect them to servers, and every
account stays online at the same time inside a single Minecraft window. The one on screen plays
as usual; the rest keep only their connection: no rendering, no world meshing, chunks stored
unparsed until you switch to them. Switching takes a keypress and does not reconnect anyone.

Each account can sit on its own server. The hub lists every account with its server address,
ping and status, so you always see which one is where.

## Features

- **Accounts.** Microsoft sign-in by device code (the password is typed only on Microsoft's
  site) and offline accounts for `online-mode=false` servers. The launcher account is used as is.
- **Switching.** <kbd>Alt</kbd> + <kbd>1</kbd>…<kbd>9</kbd> in game (modifier configurable),
  optional next/previous keys, or the hub on <kbd>`</kbd>. Leaving a server takes only the
  account on screen offline; the others stay connected and wait in the main menu.
- **Per-account chat.** Read and type for any account from the hub, send one message from all
  of them, get a toast when someone mentions one of your names.
- **Server resource packs.** Background accounts accept packs like a normal client; when you
  switch to a server with a different pack, it reloads in the background, without the loading
  screen.
- **Launch profiles.** Save "these accounts on these servers" and start it in one click, or
  automatically when the game opens. Auto-reconnect with a delay, up to 5 attempts in a row.
- **Proxies.** SOCKS5, SOCKS4 and HTTP CONNECT, one global proxy or a separate one per account.
  A broken proxy fails the connection instead of quietly going direct.
- **Automation per account.** Anti-AFK, auto-clicker, auto-eat from the hotbar, and commands on
  join, on death or on a timer.
- **HUD and notifications.** A small accounts panel in game (drag it where you like) and toasts
  for joins, disconnects, deaths, reconnects and pack loads, each one switchable.
- **Crash isolation.** An error in one background account disconnects that account only.

## Requirements

| | |
| :--- | :--- |
| Minecraft | 1.21.11, Java Edition |
| Loader | [Fabric Loader](https://fabricmc.net/use/) 0.19+ and [Fabric API](https://modrinth.com/mod/fabric-api) |
| Java | 21+ (the official launcher already ships it) |

Works alongside Sodium, Iris, Simple Voice Chat, Plasmo Voice, Xaero's Minimap and Xaero's
World Map: voice and maps follow the account on screen and reconnect cleanly on every switch.
Other mods keep working for the account on screen; if one misbehaves with several accounts,
[open an issue](https://github.com/SpolzerMod/twinly/issues/new/choose).

The interface is in English and Russian. Other Minecraft languages are partly translated and
fall back to English for the rest.

## Installation

1. Install [Fabric Loader](https://fabricmc.net/use/) for 1.21.11 and put
   [Fabric API](https://modrinth.com/mod/fabric-api) into `.minecraft/mods`.
2. Download `twinly-<version>.jar` from [Releases](https://github.com/SpolzerMod/twinly/releases)
   and put it next to it.
3. Start the game and press <kbd>`</kbd> (or **Twinly accounts** on the title screen) to add
   accounts.

Settings and accounts live in `.minecraft/twinly/`. Logins in `accounts.json` are encrypted:
with Windows DPAPI on Windows, with AES-GCM and a local `secret.key` elsewhere. Delete the
folder to reset Twinly completely.

## FAQ

#### Is this allowed on servers?

Twinly does not limit how many accounts you run or where. Many servers do: a cap per IP, a ban
on alts or on AFK farming. Their rules are on you; read them before connecting a second account.

#### Where do my logins go?

Twinly has no server of its own, no telemetry and no update checks. It talks to Microsoft and
Mojang to sign in and refresh tokens, as the launcher does, to Mojang for player skins, and to
the Minecraft servers you connect to and their resource packs. Proxies apply to game
connections, not to sign-in.

#### How do I check that a release jar was built from this code?

Releases are built by [GitHub Actions](.github/workflows/build.yml) from the tagged commit,
nothing is uploaded by hand. SHA-1, SHA-256 and SHA-512 are printed in the build log and in the
release notes, and `SHA256SUMS` / `SHA512SUMS` are attached. The build is reproducible: check
out the tag, run `./gradlew build` on JDK 25 (Temurin, like CI), and `build/libs/` gets a
byte-identical jar.

```powershell
Get-FileHash .\twinly-1.0.0-beta.jar -Algorithm SHA256
```

#### Something broke

The log is `.minecraft/logs/latest.log`. Open an
[issue](https://github.com/SpolzerMod/twinly/issues/new/choose), the form tells you what to
attach.

## Contributing

Bugs, mod conflicts and ideas go to [Issues](https://github.com/SpolzerMod/twinly/issues/new/choose).
Pull requests are turned off for this repository: Twinly is developed by one person and code
from outside is not merged. Forks are welcome under the MIT license. A clear issue with steps
to reproduce helps the most.

Security problems (account tokens, proxy credentials, the encrypted store) go to
[Report a vulnerability](https://github.com/SpolzerMod/twinly/security/advisories/new),
not to a public issue.

## Building

```bash
git clone https://github.com/SpolzerMod/twinly
cd twinly
./gradlew build
```

Gradle runs on JDK 25 (Loom needs it); the mod itself targets Java 21. The jar ends up in
`build/libs/`. `./gradlew runClient` starts a development client; `./gradlew runClient -Pcompat`
adds Sodium, Iris and the voice mods and checks every mixin target at startup.

## License

[MIT](LICENSE): use, change and share the code freely, keeping the copyright notice.
Copyright © 2026 Spolzer.

Bundled fonts: [Inter](https://github.com/rsms/inter) under the SIL Open Font License 1.1,
[Codicons](https://github.com/microsoft/vscode-codicons) under CC BY 4.0. Twinly is not an
official Minecraft product and is not approved by or associated with Mojang or Microsoft.
