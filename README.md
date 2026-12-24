# Radio+
> **Audio dependencies:** Install FFmpeg manually on the machine hosting the world. YouTube, Spotify playlist, and CSV imports also need manually installed yt-dlp and QuickJS. Radio+ reports missing tools in the host log and when an import fails. To check again, run `/radiomod dependencies recheck` as an operator or from the server console, or choose **Recheck dependencies** in the singleplayer Radio+ config. See [dependency setup](DOCUMENTATION.md#installation).

**Dedicated servers:** Open TCP port 28080 for the audio proxy if clients need to reach it.

### Roadmap
✅ - Complete
⚠️ - Partially Working (will change)
❌ - Planned, but not implemented

- ✅ FM Radio and transmitters
- ✅ RDS and advanced RDS for FM stations.
- ✅ Sporadic-E, Tropo and Aurorascatter propagation.
- ✅ Meteorscatter
- ❌ LW, MW, SW AM radio.
- ⚠️ DRM30 radio with realistic signal propagation.
- ✅ DAB/DAB+ Radio
- ⚠️ ADS-B
- ⚠️ VOR-DME
- ❌ Support for other versions. (mainly 1.20.1)
- ⚠️ Radios (you can never have enough, more to come)

Radio Mod adds a radio system to Minecraft that currently includes FM, DAB/DAB+, DRM and ADS-B.


Radio+ adds simulated radio broadcasting, reception, and aviation navigation to Minecraft 1.21.1 on NeoForge.

<!-- Add screenshots here. -->

## Features

- **Broadcasting** — Run FM, FM+/eFM+, DAB/DAB+, or DRM stations with stream audio or uploaded tracks.
- **Radios and displays** — Listen on handheld radios or placed speakers and show station information on linked displays.
- **Signal tools** — Explore reception with the Spectrum Analyser, Signal Meter, and Transmitter Registry.
- **Tablet and Radio Laptop** — Find web receivers, transmitter sites, and aircraft on terrain maps, or check propagation conditions.
- **Aviation** — Track ADS-B transponders and navigate with VOR/DME.

## Getting started

Install Radio+ on NeoForge 1.21.1. Install FFmpeg on the machine hosting the world for audio processing.

See **[DOCUMENTATION.md](DOCUMENTATION.md)** for setup instructions, controls, server configuration, and optional integrations.

[MIT licence](LICENSE)
