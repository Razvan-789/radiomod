# Radio+ documentation

[Back to the project overview](README.md)

- [Installation](#installation)
- [Broadcasting and audio](#broadcasting-and-audio)
- [Receiving and displays](#receiving-and-displays)
- [Tablet, laptop, and web receivers](#tablet-laptop-and-web-receivers)
- [Signal propagation](#signal-propagation)
- [Aviation](#aviation)
- [Optional integrations](#optional-integrations)

## Installation

Radio+ runs on Minecraft 1.21.1 with NeoForge and Java 21. Install the mod on both the server and the clients for multiplayer.

Install FFmpeg on the machine hosting the world and make it available on its `PATH`. If needed, set the JVM property `-Dradio.ffmpeg.path=/path/to/ffmpeg` to an explicit executable. For multiplayer audio, allow clients to reach the TCP port printed by the server’s audio proxy. It tries port 28080 first and checks ports through 28110 if needed.

For link and CSV imports, manually install the official yt-dlp and QuickJS executables on the host. Put `yt-dlp` and `qjs` on the host's `PATH`, or place those executables or their original platform-specific release files in `radio-tools/youtube` under the game directory. Use the `.exe` versions on Windows. Set executable permission on Linux and macOS if needed. These tools retrieve audio for imports. Valid tools cached by older Radio+ versions can still be used. [yt-dlp releases](https://github.com/yt-dlp/yt-dlp/releases) · [QuickJS releases](https://github.com/quickjs-ng/quickjs/releases)

The host log reports missing dependencies on startup. Run `/radiomod dependencies recheck` as an operator or from the server console after installation. In singleplayer, use **Mods → Radio+ → Config → Recheck dependencies**. The check uses the running host's environment. If you changed the system `PATH` after launching Minecraft, restart the host or use the tools directory.

Find the blocks and tools in the **Radio+** creative tab.

## Broadcasting and audio

### Linking Tool

Use it to connect antennas to transmitters and receivers, DAB transmitters to servers, and ADS-B servers to receivers. While holding it in either hand, nearby confirmed links appear as colored lines: cyan for antenna links and amber for server links. The lines disappear as soon as you put the tool away.

### Transmitter site names

Open any FM, DAB or DRM transmitter and press **SITE NAME** to name its location. The name is shared by transmitters connected through sites no more than 50 blocks apart, including transmitters of different types. Newly added transmitters at that site inherit the name. The name appears in the FM-DX Webserver identification field after PI and PS decode, on Squaremap's transmitter marker and station panel, and in the TX Registry. Site names stay with the transmitter location when presets are loaded; clearing the name makes the site unnamed.

### Recorder and repeating audio

Open the **Recorder → Audio Library** to upload an individual song, create a playlist, or import audio from a public YouTube video, playlist, or YouTube Music album. In **Playlist**, name the playlist and select **Add Entry** for each song or saved playlist in playback order, then select **Create**. Use **Shuffle Order** before saving to randomize the sequence. You can combine multiple imported Spotify playlists, other saved playlists, and individual songs. The Recorder copies the tracks in order and preserves their now-playing metadata. The Recorder saves a playable copy of the sequence, so deleting an original song does not change it. Select a saved playlist and choose **Shuffle Copy** to save a new entry that reshuffles on every playback pass. Load that copy on the transmitters that should share the shuffled playback order. Transmitters using the same copy follow the same order and loop position, including after a restart. Previously saved shuffled copies keep their fixed order.

Open **Library** in FM, FM+/eFM+, DRM, or DAB service setup and load an entry. Individual tracks loop on the station's timeline. Every transmitter using the same playlist entry shares its playback position, including after a server restart or when nobody is listening. Playlists can contain up to 128 songs and are stored on the world host as 128 kbps Opus. The audio proxy converts them to the playback bitrate used by the station. Playlists count toward the player's world storage quota. Individual uploads and single-video imports retain the 128 MiB and two-hour limits.

Leave FM RadioText, DAB DLS, FM+ RadioText, or the DRM message blank to show the current track. On FM and DAB you can also select **Use ICY** for library track metadata. Radio+ uses embedded artist and title when available, or the library name for an untagged upload.

For **Import Links** or **CSV Import**, set up FFmpeg, yt-dlp and QuickJS as described under [Installation](#installation). Saved songs and playlists play through FFmpeg independently of the import tools.

Paste up to eight links separated by spaces, then select **Queue Imports**. YouTube videos, playlists, Music albums, and public Spotify playlists can share the same batch. The Recorder processes them in order and continues with later links if an import fails. You can submit more imports while one is running. Playlist imports skip unavailable or unmatched songs, save the successful tracks in order, and report how many were skipped. Spotify imports read publicly exposed track metadata and look for matching YouTube audio by artist, title, and duration. Imported tracks keep their Spotify artist and title and use the matched video thumbnail for MOT. Public metadata availability and match results can vary. Load the resulting entry from a station’s **Library**. A link with a playlist ID imports that list as one repeating entry in track order. Each imported playlist can contain up to 128 songs. The HUD shows download progress in the upper right, and the server keeps importing after you close the Recorder or disconnect. A server shutdown stops the job. [yt-dlp](https://github.com/yt-dlp/yt-dlp) · [QuickJS](https://github.com/quickjs-ng/quickjs)

Use **Import CSV** in the Recorder to select a UTF-8, comma-separated playlist with **Title** and **Artist** columns. The import uses the filename as the playlist name and matches songs to YouTube audio in CSV order. It runs in the background and supports up to 128 songs per file.

In **DAB Server → Service setup**, use **Upload** next to the SPI or MOT logo field to select a PNG or JPEG. The client resizes the logo to fit within 128 × 128 pixels and the world host stores it. Press **Save** to assign it. Clear the field to remove the assignment or paste a URL to replace it. A blank MOT logo field uses the SPI logo on generated cards.

For playlist stations, automatic RT and DLS use the iTunes artist and title when a track matches. If the lookup finds no match or is unavailable, the station uses the imported track details. Playlist tracks and individual entries use the same artwork priority described under DAB Server.

Uploads are limited to 128 MiB or two hours per file, whichever comes first. The default storage quota is 512 MiB per player per world. Hosts can change it with `maxAudioStorageMiB`.

### Transmitter presets and stream history

- FM, DAB and DRM transmitters have three personal presets. The preset picker shows the saved FM PS and PI, DAB ensemble name and ID, or DRM service and short labels. Loading a preset keeps the transmitter's frequency, power and antenna link.
- On the FM transmitter and in the DAB Server station editor, open **Audio** to choose a Recorder entry or open **Stream history**. DRM has a **History** button beside its stream field. History shows the FM PS/PI, DAB label/SID or DRM service/short label where each URL was used. It is saved per player in the world. On FM, **Audio → Sync stream** copies the most commonly configured stream to all loaded FM transmitters with the same PI, across dimensions. If streams are tied, it favors the current transmitter's stream.

### FM and RDS

- Open **Station** for presets, the site name, and FM+ or eFM+ setup. Open **RDS settings** for the station metadata. Hover over controls or fields for an explanation.

- FM transmitters can be connected to antennas using the linking tool and support realistic RDS controls (by editing the groups)
- FM signal gets weaker gradually and is affected by height and if you're underground (the number and type of blocks above you matters)
- RDS is affected by the signal and its BER (Bit Error Rate) is simulated.
- In RDS group 0A, set the network's PI and press **SYNC NETWORK** beside the AF list. The server finds FM transmitters with that PI across all dimensions, sorts their distinct frequencies, and writes the same AF list to each transmitter. Repeat the sync after adding a transmitter or changing one of its frequencies.
- In the 2A RT URL field, paste a plain text URL, a TuneIn `nowPlaying` JSON URL, or a TuneIn station page link. Saving a URL enables RT URL mode automatically. The server reads `Header.Subtitle` in the background every 10 seconds; SSE sources with a JSON `title` field also work.
- When the FM transmitter has an audio stream URL and no manual RT or RT URL, it reads ICY song text directly from that configured stream. The transmitter screen reports whether ICY metadata is available. `StreamTitle` is used as broadcast; separate `artist` and `title` fields become `Artist - Title`. The check repeats every 10 seconds. Manual RT and RT URLs take priority; **Use audio stream ICY** explicitly selects the stream when you want to override them.
- To broadcast RT+, open RDS group 11A, 12A or 13A and choose **Use for RT+**. This enables the needed 2A, 3A and selected group. When the decoded RadioText contains `Artist - Title`, the DX3 and TechniSat player screens show separate artist and title fields. The 3A page can disable RT+ or change its group.
- RDS Groups:

| Group | Usage |
| --- | --- |
| 0A    | PI, PS, AF, PTY, TP |
| 1A    | ECC, PIN, LIC |
| 2A | RT |
| 3A | ODA signalling for RT+ |
| 4A | CT |
| 10A | PTYN |
| 15A | Long PS |

These are all based on real RDS groups. More information about RDS groups can be found on Wikipedia.

### DAB and DAB+

- On the transmitter, use **Signal → Choose channel** to select a standard channel. Use **Ensemble** to link a DAB Server and set the fallback protection or codec. The **Tools** menu contains presets and the site name. In the DAB Server station editor, choose manual text, a metadata URL, or audio stream metadata from the text-source dropdown.

- DAB Servers are required to create multiplexes and stations. Each station has an optional LIC language field. DAB transmitters can then be linked to a server to broadcast a multiplex from that server. Open **MUX setup** on the DAB Server to set the four-digit hexadecimal ensemble ID (EiD). All transmitters carrying that multiplex use the same EiD and each transmitter keeps its own TII code. Existing multiplexes without a saved EiD start at `03E9`. Select a multiplex and open **TII editor** to manage its transmitters from the server block. Click a map marker or a sidebar row, enter a four-digit hexadecimal TII code, and select **Save**. Drag to pan, scroll to zoom, or use **Fit** to frame the transmitters. The editor uses the existing terrain survey and the loaded transmitters linked to the MUX, including remote transmitters kept loaded by Radio+.
- To copy a whole multiplex, select it in the DAB Server's MUX list and press **Copy MUX**. Open another DAB Server and press **Paste MUX**. The copy keeps the ensemble ID, SPI settings, and all services. It receives a new internal ID so it can be linked independently. If the destination already has the same name, the copy receives a numbered suffix.
- To copy one service, open its station detail and press **Copy station**. Open a different MUX on the same DAB Server and press **Paste station**. The service keeps its SID and settings. The destination must have room for the service and a free SID. Copies are private to the player for the current connection.
- Open a service in the **DAB Server** and choose **Service setup** to set its DAB (MP2) or DAB+ (Opus) rate model, EEP protection, and artwork. A single MUX can carry both types. The service bitrate includes audio, PAD and framing overhead. Select **MOT: Off** to return the PAD allocation to audio while keeping your artwork settings for later. The MUX meter shows the occupied capacity units out of 864, including the SPI stream. Stronger protection uses more capacity.
- Use **MUX SPI** to enable the logo stream and set its protection and bitrate (32, 64 or 128 kbps). Set each station's **SPI station logo URL** in **Service setup**. DX3 and TechniSat DigiTRadio 21 radios decode 128 × 128 logos in 10–20 seconds, depending on the SPI rate and reception. Radios of the same type share the player's cache. Use **Settings → Clear saved SPI logos** to clear it.
- Set PAD to 8, 12, 18 or 24 kbps to enable MOT and reserve that much of the service's bitrate. Higher PAD rates take less time to decode a slide (10–20 seconds per loop). The DX3 shows 0% until the next loop starts and hides progress after decoding. Standard MOT is 320 × 240 and HD MOT is 640 × 480. The handheld DX3 decodes every receivable service on its tuned MUX while it is in your inventory. Returning to a service shows its last decoded slide immediately when available, with the real decode date and time in your local time zone. The pinned HUD uses the full-resolution MOT texture, tints its background from the slide, and falls back to the SPI logo. In DAB mode, the DX3 player and pinned HUD show the measured SNR with a gray, red, yellow, or green status dot. Use **Settings → List view** to switch between the standard station rows and the names-only Compact list.
- Choose **Cover art from DLS** in **Service setup** to look up artwork. The slide uses the first available image in this order: iTunes, the imported thumbnail, MusicBrainz and Cover Art Archive, then the station logo. It accepts `Artist - Title`, `Title - Artist`, or `Station ID - Artist - Title`. When the station logo is used as fallback, the slide can show broadcast DLS, including programme messages. The optional **MOT card logo URL** overrides the **SPI station logo URL** on the slide. If the logo is unavailable, the configured MOT image or a plain background is used.
- After PAD and framing overhead are deducted, DAB+ audio budgets up to 32, 64, 80, 112 and 128 kbps use MP3 output at 64, 96, 128, 192 and 256 kbps respectively. Budgets above 128 kbps use 320 kbps MP3. Regular DAB supports a service bitrate up to 384 kbps and caps MP3 output at 320 kbps.
- DAB signals are more affected by blocks above the player than FM. DAB SNR is capped at 35 dB, with most weaker signals staying below 20 dB. EEP-1A, EEP-2A, EEP-3A, and EEP-4A enter marginal reception at 3, 5, 7, and 9 dB respectively. Lock drops below the corresponding marginal band or the minimum RF level.
- In a station's DLS URL mode, the DLS URL field accepts the same plain text, TuneIn JSON, TuneIn station page, and SSE sources as FM RT.
- When a DAB station has an audio stream URL and no manual DLS or DLS URL, it reads ICY song text directly from that configured stream. The DAB server screen reports whether the stream provides ICY metadata. `StreamTitle` is used directly; separate `artist` and `title` fields become `Artist - Title`. Manual DLS and DLS URLs take priority; **Use ICY** explicitly selects the stream when you want to override them.
- Each station has a DLS+ switch. When enabled, DLS in `Artist - Title` form produces separate artist and title fields on the DX3 and TechniSat player screens. The setting is saved with the station.

### DRM

- DRM implementation is still in an early phase and **will contain bugs**
- DRM signals that propagate realistically and are influenced by frequency and time.
- MW range uses the server's configured kilometres per block. At 0.05 km/block, a 50 kW transmitter around 909 kHz with a linked antenna reaches roughly 4,000 blocks by day and 15,000–18,000 blocks at night in clear conditions; decoder mode, underground cover, antenna direction and receiver noise change the result. LW groundwave is longer and continuous.
- LW and SW also use the configured distance scale. Lower LW frequencies travel farther, with a modest nighttime improvement. SW has a short local groundwave range, a skip zone, then a distant skywave region whose onset and strength depend on frequency and time of day.
- DRM transmitters have an optional LIC language field on their Service / Audio page.

### FM+ and eFM+ hybrid transmitters

Use an **FM+ Transmitter Upgrade** or **eFM+ Transmitter Upgrade** on an FM transmitter. Its frequency, power, antenna links, stream and RDS settings are preserved. Open **FM+ / eFM+** in the transmitter screen to configure digital sidebands and services. The existing stream and RDS remain the analogue programme, which ordinary FM radios continue receiving. The handheld DX3 lists the digital services separately; select one to hear it. FM+ uses an MP3 audio budget and eFM+ uses an Opus budget converted to equivalent MP3 playback.

This is a custom simulated IBOC format. Total digital payload is `0.8 × total bandwidth in kHz × bits per symbol × coding rate` kbps. The 0.8 factor reserves 20% for guard intervals, pilots and signalling. Both sidebands share the stated bandwidth and payload; adding a second sideband does not double the budget. The budget is shared equally across the configured channels.

| Mode | Coding | Total BW | Modulation | Total kbps | Channels | kbps/channel | Minimum SNR |
| --- | --- | --- | --- | --- | --- | --- | --- |
| E | 1/2 | 100 kHz | QPSK | 80 | 1 | 80 | 4 dB |
| E (data only) | 1/2 | 16 kHz | QPSK | 12 | 1 metadata service | Analogue FM audio | 4 dB |
| D | 1/2 | 100 kHz | 16-QAM | 160 | 2 | 80 | 12 dB |
| C | 3/4 | 100 kHz | 16-QAM | 240 | 2 | 120 | 16 dB |
| B | 3/4 | 150 kHz | 16-QAM | 360 | 2 | 180 | 18 dB |
| A | 7/8 | 200 kHz | 64-QAM | 840 | 4 | 210 | 24 dB |
| S | configurable | 20–400 kHz | BPSK–256-QAM | formula above | 1–8 | shared budget | calculated |

Special mode uses 1/2-coded base SNR thresholds of 4/4/12/21/29 dB for BPSK/QPSK/16-QAM/64-QAM/256-QAM. Coding 3/4 adds 4 dB, 7/8 adds 6 dB and uncoded 1/1 adds 8 dB. Injection ranges from −30 to 0 dBc relative to the analogue signal; increasing it raises the digital RF strength and moves/widens the displayed sidebands. Each service has a name (64 characters), stream, RT (256), RT+ toggle (`true`/`false`), PTY (0–31), custom PTY (32), ECC, LIC, operator information and logo URL. The Transmit, Programme, RadioText and Details tabs have visible labels and help tooltips. Click named mode, modulation and error-correction buttons to cycle choices. Custom mode unlocks bandwidth, modulation, protection, sideband and channel settings; preset modes show their fixed values. Edits save automatically, and DONE returns to the FM transmitter. FM+ upgrades and transmitter frames use cyan accents; eFM+ uses purple. Right-click the block with an upgrade to install it; an on-screen message confirms installation.

In the FM+ **RadioText** tab, select **Manual text**, **URL / TuneIn**, or **ICY from audio stream** per service. URL and ICY updates use the shared asynchronous metadata resolver; RT+ splits the resolved `Artist - Title` text. Text is limited to 256 characters.

In **Programme**, check **DATA-ONLY FM+ (analogue audio)** to use digital sidebands for metadata and keep the FM transmitter's original audio stream. This applies to every service and works with narrow 20/40 kHz Custom settings. The digital stream field is ignored in this mode, and ICY comes from the analogue stream. DX3 plays the analogue audio with FM reception quality and keeps playing it if the digital metadata loses lock; FM+ metadata still requires decodable sidebands.

The DX3 lists **FM+** and **eFM+** as their own broadcast types. The **FM+** tab contains both, the **DAB** tab contains only DAB services, and **ALL** includes every type. The player shows the FM frequency and RT/RT+ for FM+ services.

Use **SYNC PI** at the top of the FM+ settings screen to copy the current transmitter's entire digital configuration to other loaded FM transmitters with the same four-digit PI, across dimensions. This includes FM+/eFM+ type, RF mode, digital power ratio, DATA-ONLY, services, streams, logos and RadioText sources. Matching analogue transmitters are upgraded too. Each target keeps its own frequency, analogue power/stream, RDS, site name and antenna links. The button reports how many transmitters were updated; unloaded transmitters are skipped.

FM audio uses the same reception profile on the spectrum analyser, handheld radios, placed receivers and the web tablet. FM has warmer tone shaping and a steep 15 kHz low-pass. Background hiss starts below 50 dBµV and gets louder as the signal weakens. Weak reception adds flutter and clipping while keeping the programme at its normal level until it blends into static near the capture limit. At 5 dBµV or below, receivers switch to mono on the next audio buffer using the same decoded stream. The audio proxy serves stereo at `/fm/<source>` and mono at `/fm/mono/<source>` on demand. DAB bypasses the FM audio effects. Regular radios use a 200 kHz FM passband. The analyser has adjustable bandwidth, and placed receivers apply distance falloff and speaker positioning.

Analogue FM has a gentle bass lift and treble roll-off, plus a quiet static floor even with strong reception. The same coloration runs in handheld radios, the analyser, the web tablet and placed speakers. DAB/DRM and digital FM+/eFM+ bypass this coloration and static floor while decoded; DATA-ONLY FM+ retains the FM sound.

FM+ movement reduces effective SNR quadratically with speed. At 84 blocks/second the losses are 2.5 dB (BPSK), 5 dB (QPSK), 10 dB (16-QAM), 16 dB (64-QAM) and 24 dB (256-QAM). Error correction and mode still determine the minimum decoding SNR, so robust modes remain usable at higher speeds. The same calculation drives DX3 service discovery/playback and the analyser's service lock and constellation.

Select an FM+ or eFM+ service on the handheld DX3 to tune in FM+ mode. The **E (data only)** transmitter preset fixes the two sidebands at 8 kHz each. It keeps E’s QPSK modulation, 1/2 coding and 4 dB minimum SNR, and always uses analogue FM for audio.

## Receiving and displays

### Receiver volume

Use the **Volume** slider from 0% (silent) to 200% (double gain). Handheld radios share your local volume setting. Spectrum and web radio playback each have their own setting, and placed receivers save their volume per block for nearby listeners.

### Radios

- Deepelec DP666 (black and white versions, for FM)
- DX3 Radio/Reciever (not based on a real radio, for FM/DAB); the player tab shows the selected station's LIC language. Its PIN overlay shows decoded RT+/DLS+ song titles in white with artists below in gray.
- DRM Radio/Reciever (for DRM)
- Technisat DIGITRADIO 21 (based on the real version, for FM/DAB/DRM); INFO shows the selected service's LIC language. Its handheld and placed-receiver PIN overlays show decoded RT+/DLS+ titles in white with artists below in gray.
- Pure The Bug (placeable DAB-only speaker): place it and right-click to open its display. Press SCAN to find regular DAB services from channels 5A–13F, MENU to view the saved station list, arrows and ENTER to select, and MUTE to silence the speaker. Its display shows the service label, DLS, channel, bitrate, signal bars and time. It ignores FM and DAB+ broadcasts.
- Pure Evoke-1 (placeable DAB speaker): right-click the block, press **SCAN**, then open **MENU** to select a service. Its green display shows the service name, DLS, channel and reception. It receives legacy DAB, and nearby players can hear its speaker.
- TechniSat DigiTradio 210 (handheld FM, DAB and DAB+): right-click to open the display, use **DAB/FM** to choose a band, then use **AUTO TUNE** to scan digital services or seek the next FM station. In DAB mode, **MENU** opens the scanned list.
- Sony XDR-S41D (white and black handheld versions, for FM/DAB): right-click to open its blue display. DAB/FM switches modes. On FM, the arrows tune in 100 kHz steps and AUTO TUNE seeks the next station. On DAB, AUTO TUNE scans channels 5A–13F, pauses briefly at each receivable multiplex, counts services, and opens a selectable station list; MENU reopens the saved list. The Sony stays on its selected DAB channel and does not automatically switch to a linked channel. FM alternative-frequency switching is disabled. VOL mutes. FM displays decoded PS and RT; DAB displays the selected service label and DLS. Its information screen shows the broadcast LIC language.

On the handheld DX3 and the placed DX3 Receiver, open **Settings → Theme** to choose Violet, Ocean, Forest, Amber, Rose, or Slate. The choice is saved locally and shared between both screens.

Open **TII** while tuned to a DAB service to see its transmitters. Drag the map to pan, scroll over it or use **+** and **−** to zoom, and select **Fit** to show the receiver and detected transmitters. Click a transmitter in the sidebar to center the map on it.

Open **Map** to see transmitters on the tuned FM frequency or the current DAB ensemble. FM shows received strength and estimated RDS BER for each transmitter. DAB shows each detected TII code, relative level, and estimated SNR. Both modes show paths over the surveyed terrain, distance, bearing, and site name or coordinates. TII appears when an individual transmitter reaches 4 dB SNR at the receiver. Drag to pan, scroll or use **+** and **−** to zoom, and press **Fit** to show the receiver and its transmitters together. The placed DX3 uses its antenna position when linked.

On the handheld DX3, select **Pin map** in the **Map** tab. The top-right HUD displays FM strength or DAB SNR and automatically reframes the player and detected transmitters once per second. Keep the DX3 in your inventory to retain the pin.

### Dashboard Radio

Right-click the handheld radio to open its black-and-blue dashboard. **Stations** lists FM and DAB services. Open the dropdowns to choose a band or sort by name or frequency. The waveform button opens direct tuning. Drag the FM marker to tune in 100 kHz steps, or enter an FM frequency or DAB channel directly. Choose a station to open **Playing**, where DAB MOT slides take precedence over logos. Track titles appear in white with the artist below in gray.

The sidebar shows the in-game time and reception bars. Hover over an icon to see its action. The speaker button on **Playing** mutes or restores audio.

Use the heart beside a station to save or remove it. On **Playing**, the **Favorite** button stays blue while the tuned station is saved. The **Favorites** page shows a scrollable grid with the last received station logos. Left-click a tile to tune it and right-click to remove it. Favorites are saved by player UUID in the local client configuration and carry over between Dashboard Radio items. A favorite tunes to its saved frequency or DAB service even outside its coverage area. Without reception, FM plays static and DAB stays silent. Older favorites that only saved a station ID pick up tuning information when the station is next received with the dashboard open. **Scan** advances to the next station every ten seconds while the screen is open. **Pin** keeps a miniature of the last open dashboard page in the top-right HUD after closing.


### Antennas

Use the Linking Tool to connect equipment to an antenna. A directional antenna has eight adjustable 45° sectors. Its gain ranges from −24 to +8 dB, with smooth transitions between sectors. Raising one sector reduces gain in opposing sectors. The 3-, 5-, 7-, and 11-element Yagis face north, east, south, or west and provide 5, 7, 9, and 12 dB forward receive gain, respectively. Loop antennas are for DRM reception.

### Signal Meter and Transmitter Registry

The Signal Meter shows FM and DAB measurements without playing station audio. It can pin reception details to the HUD. Use the Transmitter Registry to look up broadcast sites by mode, frequency, name, PI/SID, and power, and to assign countries to PI/SID prefixes.

### Radio Display

Place one to three full display blocks side by side, facing the same way, for a single joined screen. Use the Linking Tool on a placeable DX3, TechniSat, Pure The Bug or DRM radio, then click any display in the row. The link stays local on moving contraptions. Right-click a display to choose the single-block view (logo, programme and PTY, or signal) and toggle individual fields. A two-block screen shows programme name, scrolling RT/DLS or RT+/DLS+, PTY and signal bars. A three-block screen also shows the logo, signal level and separate title and artist when RT+/DLS+ is available. The artwork area shows a decoded MOT slide when available and falls back to the station logo. Text and signal readings follow the linked radio's current reception; the server sends changes to clients.

### Spectrum Analyser

The handheld Spectrum Analyser shows a spectrum and waterfall for DRM, FM, VOR, DAB/DAB+, and ADS-B. Right-click to open it.

- **Tune:** Enter a frequency in MHz and press **SET**, click the spectrum, use the tuning buttons or arrow keys, or scroll over the display. Crossing a band edge changes mode automatically. FM/OIRT steps by 100 kHz, DAB steps by channel, DRM steps by 5 kHz, and VOR steps by 50 kHz. Red labels along the frequency axis mark the broadcast and navigation bands.
- **Adjust the display:** **SPAN** controls the visible frequency range. **BW** sets the receive bandwidth, marked by dashed lines. The RF reading reflects how much of a station's signal fits within that bandwidth. Enter upper and lower limits in dBµV and press **APPLY** to change the spectrum scale and waterfall colours. Leave either field blank for an automatic limit or press **AUTO** to reset both.
- **Listen:** Click a DRM carrier to play its service and see its label, mode, bitrate, and text. Click a DAB ensemble to see its multiplex, error correction, TII code, and station list. Select a service to hear it and see its bitrate and SID. When DAB or DRM loses reception, the analyser plays static. FM static varies with reception and bandwidth. A narrow filter can add static on strong stations, while a wide filter can add static on weaker ones.
- **Read FM metadata:** The top of the spectrum shows PI, PS, RT, PTY, and the last decoded RDS group. PS and RT fill in as groups arrive at 11.4 groups per second. High BER slows or prevents decoding. The last received RDS stays visible in gray until you retune.
- **Read the traces:** VOR carriers are continuous. ADS-B shows brief, randomly spaced bursts that become more frequent with more receivable transponders. Digital multipath from overhead blocks creates moving peaks and holes, visible as diagonal trails in the waterfall. The server sends signal and service data, and the client draws the traces.

The analyser also shows receiver-site multipath and speed. On DAB, its constellation plots the latest 200 simulated symbols on a PSK circle: blue symbols cluster at four phases and magenta errors appear around the circle. As reception weakens, the correct phase clusters spread and thin out while errors increase. When lock is lost, all new symbols are magenta at the same rate. Movement tilts the pattern, and the transmitter's error correction affects lock. Press **PIN CONST** to keep the plot in the upper-right HUD. DAB audio continues after closing the analyser while it remains in inventory, as FM audio does.

The Spectrum Analyser shows the selected DAB or DRM service's LIC language in its service information.

On FM, the analyser lists **Analogue FM** plus the transmitter's **FM+/eFM+ services**. Click a service to listen. Increase BW until it covers the digital sidebands (up to 1,000 kHz); narrow bandwidth prevents digital lock. DATA-ONLY services continue using analogue FM audio. FM+ decoding loses SNR margin with speed, with higher-order modulation more sensitive to movement.

The analyser automatically shows the FM+ constellation when it detects FM+ and all of its sidebands fit inside the selected bandwidth. Otherwise, FM shows the RDS constellation. RDS uses BPSK, DAB uses QPSK, and FM+ follows its configured BPSK/QPSK/16-/64-/256-QAM modulation. The client plots 200 simulated symbols for BPSK, QPSK and 16-QAM, 512 for 64-QAM, and 1,024 for 256-QAM. QAM grids show 4, 8 or 16 cells per axis. Symbols are generated from server reception measurements; all symbols show as errors when lock is lost. **PIN CONST** pins the constellation to the HUD, where it follows the tuned signal.

FM+ services appear in the analyser list only while their metadata can be decoded; they disappear when out of range or when the receive bandwidth is insufficient.

When tuned to FM, press **MPX** to view the simulated baseband spectrum. It shows audio up to 15 kHz, the 19 kHz pilot, stereo difference sidebands, and 57 kHz RDS when the station broadcasts it. Press **RF** to return to the radio frequency plot.

## Tablet, laptop, and web receivers

### Tablet

The Tablet opens to a launcher with clickable app icons.

- **Webservers** maps FM-DX and Magic DAB receivers. Click a map marker or its sidebar entry to connect.
- **Transmitters** groups nearby transmitters into sites and uses the same power-tier icons as Squaremap. Select a site, then choose a transmitter in the sidebar to display its coverage. The app reads existing Squaremap coverage when that integration is installed and a plot is cached.
- **Flight Tracking** shows ADS-B contacts from the receiver network alongside VORs. Select a contact for its altitude, heading, speed, coordinates, and SNR.
- **Propagation** shows current atmospheric conditions.

The three map apps use the same surveyed world terrain. Drag to pan, scroll over the map to zoom, and use **Fit** to frame the markers in the current dimension. Unsurveyed areas appear blank.

### FM-DX Webserver

Link an antenna, then right-click the block to set its location, background, and theme. Open it from the Tablet to tune FM or DRM remotely. View live signal and SNR, the signal history, and decoded FM station information including alternative frequencies. Viewers connected to the same webserver share its tuning.

### Magic DAB Webserver

Open **Transmitters** for the selected ensemble's TII map. The receiver marker represents the webserver's reception point. Colored lines connect its detected transmitters, and the map includes a relative-level chart and ensemble details. Select a row to center on that transmitter. The map uses the server's existing terrain survey, so unsurveyed ground is blank and opening the map never loads chunks.

Place the block, link a regular, directional, or Yagi antenna with the Linking Tool, and right-click to configure its location, background, or accent. Open **Tablet → Webservers**, then select the Magic DAB entry. Everyone connected to a server shares its tuned DAB channel and service. Playback, volume, and favourites are local to each viewer. The **Scanner** checks channels 5A–13F in the background and can restart a scan or copy the results as CSV. Stations stay listed with their current reception status until a scan checks their channel again. In **Listen**, services with the same SId share a row with clickable multiplex badges and per-multiplex signal bars. Use the switch beside the current station name to see its other multiplexes. **Group by multiplex** shows expandable ensembles. All receivable slides on the tuned multiplex decode in parallel. The purple bar clears when the current slide finishes decoding.

- **Listen** shows MOT, station logos from SPI, DLS, service metadata, the tuned ensemble, and the searchable station directory. Save favourites, group stations by multiplex, or expand the alternate-frequency panel for matching PI and SID entries.
- **Ensemble** shows the ensemble ID, reception, SPI allocation, audio and PAD bitrates, and how the services occupy the 864-CU multiplex. Click a segment or service table row to tune it.
- **Spectrum** shows the receiver's simulated RF spectrum, optional NULL trace or waterfall, a 120-second SNR history, and an antenna alignment tone. The constellation, frequency offset, AGC, error rates, and impulse response are simulations driven by reception and SFN data.

### Radio Laptop

Place it and use the Linking Tool to connect a regular, directional, or Yagi antenna. Right-click the laptop to open SDR Spectrum, Magic DAB, or the FM-DX Webserver. The laptop saves its tuning, DAB scan results, favourites, and display settings in the dropped item, including when broken in Creative. Link an antenna after placing it again.

## Signal propagation

### Local reception

Nearby loaded mountain and forest biomes add multipath below Y=270; above that height the terrain effect fades. Multipath weakens and distorts FM, while modest reflections can help DAB decoding. The standard FM and DAB height gain increases through Y=320 for transmitters and receivers. FM+ also uses the FM height calculation. DAB loses margin as receiver speed increases and stops decoding above 84 blocks per second. The survey only reads chunks already loaded around the receiver.

### Propagation conditions

Sporadic-E affects the whole FM band when an opening's maximum usable frequency (MUF) reaches it. Openings are scheduled for 5–15 real minutes during Minecraft daytime/evening; distant signals between 600 and 1,200 configured mod kilometres waver on a roughly 3.5-second random pattern and usually peak around 20–25 dBµV, rarely 40 dBµV. Tropo affects FM and DAB in clear weather, with its strongest lift near 06:00 Minecraft time. Mild lift is common; rare ducts can extend reception up to 200 mod kilometres and last 3–4 Minecraft days. Aurorascatter affects FM and DAB throughout full-moon nights in cold or snowy biomes, including snowy peaks, and produces weak, unstable signals that waver on a roughly 3-second random pattern, up to roughly 5–8 dBµV. Its intensity varies by night when set to random. The tablet reports whether the player's current biome qualifies. The mod's kilometres-per-block setting controls all these distances. Terrestrial broadcasts require their transmitter chunks to be loaded. See [Karman support](#create-aeronautics-sable-and-karman) for reception in orbit.

Operators can set each dimension's conditions with `/radiomod meteorscatter rate <0–1200>`, `/radiomod tropo rate <0–11>`, `/radiomod sporadic rate <0 or 60–108>`, and `/radiomod aurora rate <0–10>`. Zero selects random conditions. Meteor values are meteors per real hour; sporadic values are MUF in MHz; tropo and aurora values are strength and intensity. Leave off `rate` to read the current status. Rate changes require permission level 2.

Use `/radiomod sporadic enable 1` or `/radiomod aurora enable 1` to force an opening continuously. These commands override the natural schedule and time, weather, moon and biome requirements; distance and signal fading still apply. With a random MUF setting, forced Sporadic-E uses 108 MHz so the FM band opens. Use `enable 0` to return to random openings. The setting persists per dimension and appears as **FORCED** in the tablet's Propagation app.

### Tablet readout

Open the tablet and choose **PROPAGATION** to see the current meteor rate and FM openings, Sporadic-E MUF and opening status, tropo strength and ducting, and aurorascatter intensity. The readout updates once per second. The separate Meteor Forecaster item has been removed.

## Aviation

### VOR/DME

- VOR blocks that allow for navigation using a Navigator item.
- DME modules that attach to the VOR transmitters and allow for a distance reading to be transmitted alongside the directional signal.
- Works great with plane mods and large worlds.

Tune the Navigator’s two VOR frequencies to use these signals. Place the DME module beside a VOR transmitter for a distance reading.

### ADS-B

An ADS-B transponder broadcasts its identifier, operator, position, altitude, heading, and speed. A linked ADS-B receiver detects nearby transponders, and an ADS-B server publishes those contacts to the Tablet’s FlightTracking app. The Navigator also shows nearby transponders. ADS-B has a clear-path range of 280 mod kilometres regardless of transmitter or receiver altitude. Terrain and overhead blocks can reduce reception.

## Optional integrations

### Create Aeronautics, Sable, and Karman

Placeable DX3, TechniSat, Pure The Bug and DRM receivers can receive on Create: Aeronautics airships and other Sable sublevels. Their speaker audio follows the moving block, and FM static follows signal quality. Reception uses the radio or linked antenna's current world position; antenna links remain local to the contraption. ADS-B transponders stored in contraption chests broadcast from the chest's current world position, refreshed every two game seconds. Aeronautics and Sable are optional. With Karman installed, radios in orbit can receive strong analogue FM from the Overworld, with path loss, fading, and heavy multipath distortion. Transmitters in the `karman:orbit` dimension are disabled, including previously saved FM downlinks.

### Satellite text

Satellite data broadcasts are disabled. Placed **Satellite Transmitters** retain their settings. The block faces the player when placed and supports structure rotation and mirroring.

### Terrain survey and local map

On a dedicated server, Radio+ builds a heightmap from the live world's fully generated chunks, including saved chunks that are currently unloaded. While the server is empty, the survey reads continuously through Minecraft's region storage worker, with one read in flight at a time. When a player joins, the current read can finish and the survey pauses until the server is empty again. The survey picks up new chunks and terrain changes once Minecraft has saved them, and keeps its cache in the world's `radio_terrain` directory across restarts.

Existing cached relief is restored at startup while the survey is paused or rebuilding. If a rescan cannot read a heightmap for a chunk still present in the region, the map keeps its last known elevations.

In singleplayer, the survey runs at a reduced rate while the world is open. It samples up to four nearby loaded chunks per tick so local relief can appear before the world saves. Saved chunks farther away are indexed in the background. The survey never loads or generates chunks.

Open [the terrain map](http://127.0.0.1:28120/) on the server machine to see 20-block elevation contours, transmitter coordinates, and live player coordinates. For a remote server, use an SSH tunnel such as `ssh -L 28120:127.0.0.1:28120 user@server`, then open the same address locally. Select a dimension, drag to pan, and scroll to zoom. Unsurveyed areas are blank. Use `terrainMapPort = 0` in `config/radio-common.toml` to disable the local preview or `terrainSurvey = false` to disable the survey and RF terrain loss. Restart the server after changing these settings.

Use **Inspect LoS** on the terrain map to enter transmitter and receiver coordinates or pick them on the map. Selecting a marker also fills in its height. Enter the frequency in MHz and select **Trace path** to see a terrain cross-section, the straight line between the endpoints, obstructing cells, and the estimated terrain loss in dB. The profile uses the same cached heights and endpoint rounding as reception. Gray gaps mark unsurveyed cells. The estimate uses the known part of the path and is marked partial when any checked terrain is missing. The estimate covers terrain loss alone.

In **Inspect LoS**, choose **Follow player radio** and select an online player. The ray, terrain profile, and loss estimate refresh every second as their personal radio or Spectrum Analyser changes station or position. The path starts at the linked transmit antenna when present. For DAB single-frequency networks, it shows the strongest contributing transmitter. The ray clears when the player has no active station stream. Ambient audio from placed receivers and remote webserver audio are outside this mode.

FM, FM+, DAB, the DRM ground path, VOR, and ADS-B can apply cached terrain loss when the existing path model reports more than −20 dB SNR. Reception uses 4×4-block height cells and a bounded per-tick budget. Long paths use evenly spaced samples across the whole route. Unsurveyed cells are skipped so a gap does not erase loss from a ridge elsewhere along the path. Attenuation depends on the strongest obstruction's height and width along the path. Narrow features in the heightmap contribute less than broad ridges, and broad obstructions can exceed 24 dB of loss. Loss blends in near the endpoints and as an obstruction rises above the sightline. While a bounded worker queue refreshes a path, reception can reuse its last result or a nearby trace for the same transmitter and frequency. A first result without a nearby trace uses the baseline signal. Reception and map requests never load chunks. DRM skywave remains separate from ground-path loss.

Operators can run `/radiomod blocksperkm` to see the current distance scale or `/radiomod blocksperkm <blocks>` to change it live. The command accepts 0.1 to 1,000,000 blocks per mod kilometer and saves the reciprocal to `kilometersPerBlock` in `config/radio-common.toml`. For example, `/radiomod blocksperkm 20` sets 0.05 km per block and preserves the previous FM and DAB distance curves. DRM already uses the configured distance scale for its groundwave and skywave models. Higher blocks-per-kilometer values extend the same propagation distances across more blocks. Terrain geometry and the 1-block-per-meter ADS-B speed display keep their own scales.

### Squaremap

Squaremap is not needed to play or host Radio Mod. If a compatible Squaremap build for NeoForge 1.21.1 is installed on a server, Radio Mod adds a **Radio transmitters** layer to each enabled Squaremap world. Transmitters within 50 blocks are represented by one marker; click it to see its FM, DAB/DAB+ and DRM services in the Radio transmitters panel. The marker size follows the highest transmitter power at the site; the supplied low, medium and high power icons are bundled in the mod, including selected variants.

The Squaremap page gains a station panel with simultaneous country, mode, frequency, PI/SID, minimum power and name filters. Click a frequency or PI/SID in the table to filter map transmitters by that value. ERP is displayed in kW with three decimal places (for example, 1.000 for 1 kW); click a station's ERP to show or hide that transmitter's coverage. Click **Network** to show coverage from every transmitter with the same PI/SID, then use **FM coverage** or **DAB coverage** to switch modes. DAB rows have a light-blue background and show the station's SPI logo when available. Their **Services** button opens an ensemble table with status, label, PTY, coding, bitrate, protection, SVCID and MOT Slideshow/DLS+ remarks; the play button opens a public HTTP(S) stream in a new browser tab. Uploaded local audio has no browser link. An open browser checks for updated station data every 20 seconds.

Changing an FM, DAB or DRM transmitter's power queues a background update for that transmitter. Rapid edits are combined, and the worker processes small batches so the update can run while players are online. The previous plot remains visible until its replacement is ready.

Operators can run `/radiomod coverage full` to schedule a faster pass for all registered transmitters in Squaremap-enabled dimensions. It starts when the server is empty, pauses when a player joins, and resumes from its current row when the server empties again. The server log reports start, pause, resume, progress, and skipped transmitters. Completed plots are saved as the pass runs. Operators can also use `/radiomod coverage generate <x> <y> <z>` to queue a refresh for a single transmitter site at the slower background rate.

Coverage samples surveyed ground in 128-block cells up to 8,192 blocks along each map axis. It uses cached terrain loss, transmitter power, antenna directionality, and the distance scale at generation time. Unsurveyed receiver cells stay blank. FM uses four colors from 5 to 75 dBµV, DAB uses purple for the transmitter's fallback protection threshold, and DRM uses teal where the selected mode has sufficient signal. DRM uses the day or night conditions at generation time. Adjacent bands share beveled boundaries, while actual coverage holes and isolated areas remain visible.

Plots survive restarts. A power edit or a command refresh applies current transmitter settings, terrain data, and distance scale to the new plot.


## Project notes

DRM, ADS-B, and VOR/DME are still evolving. Analogue LW/MW/SW AM reception and support for other Minecraft versions are planned.

This project was made with the help of an AI agent. See [LICENSE](LICENSE) for the MIT licence.
