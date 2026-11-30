# Scoots LMS

Last Man Standing automation with tick-aware combat, equipment switching, protection prayers,
healing, special attacks, freeze-aware cover/repositioning, key/crate upgrades and safe-area navigation.

## Requirements

- Windows, Microbot 2.6.66 or newer, and **Python 3.10 or newer installed from python.org**.
- No pip packages, account registration or external reporting service is required.
- Enable only one LMS controller plugin. Disable LMS Beta 3/Line-of-Sight before enabling Scoots LMS.
- Start in the LMS lobby with the standard inventory/prayer/spellbook tabs available.

## Starting

1. Install Python if it is not already installed, then restart Microbot.
2. Enable **Scoots LMS** in the Hub. The plugin extracts its bundled controller and starts it **paused**.
3. Press **F8 inside Microbot** to resume or pause. Microbot's global pause also blocks inputs.
4. Watch the overlay for status. Stop the plugin to terminate its controller.

The bundled Python controller is part of the plugin: no developer project checkout or virtual
environment is needed. The launcher checks local Python installations/PATH. Advanced users can
set `-Dscoots.lms.python=C:/path/to/python.exe` in their JVM options.

## Local data and privacy

Files live under `%USERPROFILE%/.microbot/scoots-lms/1.0.0/`:

- `runtime/`: local bridge/status files and authentication tokens; keep these private.
- `controller/controller_logs/`: controller diagnostics.
- `controller/fight_reports/` and `controller/replays/`: local match reports and bounded replay recordings.

Reports can include opponent names, equipment and sampled gameplay. They stay on the user's machine.
The plugin does not send reports to Discord, a developer or an external analytics service.
The read-only local observer and authenticated input transport use loopback/named pipes.
Python is a separate local process started and managed by the Java plugin.

## Limitations

- This is a first public release. It does not guarantee wins, perfect switches or successful navigation.
- Opponent freeze estimates are not authoritative. Movement is limited to fresh, validated recovery windows.
- Gas escape and incoming attacks take precedence over crate/ground looting. Only verified redundant gear is discarded.
- Pauses on stale state/heartbeat failures require explicit user resume; the controller never silently re-arms itself.
- Windows-only controller; macOS/Linux are not supported by this release.
- Combat requires an active LMS instance. This plugin is not a general Wilderness/PK controller.
- Changing the Python sources does not hot-reload a running controller. Stop the plugin before updating it.

## Development and validation

The Java source includes offline movement, combat, transport and controller-extraction regression checks.
`ScootsReleaseTest` runs these without sending game inputs. Controller source files are bundled with
SHA-256 checksums and use only the Python standard library. Combat submissions, observed animations
and damage are recorded separately; a submitted click is never treated as proof of damage.
