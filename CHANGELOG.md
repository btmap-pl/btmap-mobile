# Changelog

All notable changes to BTMap Mobile are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses
[Semantic Versioning](https://semver.org/).

## [Unreleased]

## [2.3.0-beta] - 2027-01-02

### Added
- **The look of stations on the map**, in Settings → Map markers, with the same choices as on btmap.pl:
  dots, pins, labels with the station's number, or signs with the network's logo, number and bands.
  Their size, text and contrast can be chosen too. Texts that would cover another station are left out.
- **Measuring in the background without limits**, in Settings → Measurements. Until now the app always
  slowed down in the background to save the battery, and that stays the default. Without limits it asks
  for a measurement as often as on the screen and keeps GPS on, also with the screen off, at the cost of
  the battery.
- A point of a route says 4G+ when bands were aggregated there. Routes recorded before this version
  show 4G, as it was not saved with them.

### Fixed
- Profile photos set on btmap.pl are shown in the app: in the settings, on the account page, next to
  comments and next to the author of a station photo. The app showed only the first letter of the nick.
- A touch on any part of a pin opens the station, not only near its tip.

## [2.2.0-beta] - 2027-01-02

### Added
- **Egypt.** The app knows Vodafone, Orange, Etisalat and WE: their names and colours, the stations and
  the coverage map of Egypt, and the form for adding a station there, with the bands used in Egypt
  (LTE 700, 900, 1800, 2100 and 2600 TDD, 5G 2600 and 3500, 3G and 2G). There is no public list of
  stations, so users add all of them.

### Fixed
- In the station form the small map stays still when you put the pin. It moved that place to the
  middle before, which looked as if the station had jumped. Only a tap moves the pin.
- The station card shows bands of stations outside Poland the same way as in Poland, for example
  "1800" and "B3", instead of "1800 (b3)" on two lines. Stations added in the app show the frequency
  too, "2600" and "B41"; it used to say "b41 MHz".

## [2.1.0-beta] - 2027-01-02

### Added
- **TAC in routes.** Routes now keep the TAC of every cell (LAC in 2G and 3G), for both SIM cards. In routes sent to
  your btmap.pl account it fills in the station form on the website by itself. Older routes do not have it.
- **Coverage line right on the road.** btmap.pl kept only squares of about 100 m, so on bends the line
  left the road. Users who share coverage are asked once whether the server may also remember the average
  place of the measurements in a square, to about 10 m. Without that consent nothing changes. Settings →
  Measurements turns it on and off.
- **Privacy zone of 50 m**, next to 100, 200 and 300 m. The default stays 100 m. With 50 m the app says
  that where houses are few, the start of the line can give away which one is yours.
- Metres, minutes and hours in Settings → Measurements are written in Ukrainian in the Ukrainian app.

### Fixed
- **Jammed GPS that stays in the country.** Until now a false position was noticed only when it was
  in another country. Now a jump to a place the phone could not have reached, for example from Kyiv
  to Crimea in a second, is dropped as well, and so is a GPS position that the network and Wi-Fi deny
  when recording starts. The position then comes from the network and Wi-Fi, and the map says so.
- A jammed GPS that is also wrong about the time no longer stops routes and coverage from being
  recorded.

## [2.0.0-beta] - 2027-01-01

The version after 0.1.0-beta.23. Betas are no longer counted: the next ones are 2.1, 2.2 and so on.

### Added
- **Cell lock for rooted Qualcomm phones (experimental, at your own risk).** Settings → Cell lock holds
  the phone to chosen 4G and 5G cells, several at once, by channel and PCI. The app first says what can
  go wrong: the phone can lose service, also for emergency calls, and the lock may outlast a restart
  and the app. A new lock comes off by itself when the phone finds no service within a minute. 2G and
  3G cells cannot be locked this way.
- **Signal to a tenth of a decibel, up to four times a second, on rooted Snapdragon phones (experimental).**
  RSRP, RSRQ and SINR on the Live screen, neighbour cells included, come straight from the modem.
  Settings → Measurements sets how often: every 1, 0.5 or 0.25 s, or never. The app only asks the modem
  and changes nothing in it. Without root, or where the modem does not answer, the figures stay as
  Android gives them.
- **Band numbers next to MHz**, for example 1800 B3 or 3500 n78, on the Live screen, in the log and in the
  notification. The dynamic island can show them instead of MHz.
- **Dynamic island: place and size.** Settings → Notification moves it under the status bar, where the clock
  and the phone's icons do not cover it, and sets it small or large.
- Cells sent for checking from the log analyser of btmap.pl have their name in the list of submissions.

### Changed
- New icon for band locking.
- The Modem tab is gone from the two older looks as well: its figures are on their Live screen, and
  Settings → Appearance says whether to show them there.

### Fixed
- **Coverage where GPS is jammed**, as in Ukraine. A jammed phone can see itself in another country, and
  btmap.pl refuses measurements from there. Such a position is now dropped, the one from the network and
  Wi-Fi is used instead, and the map says so. Settings also tell how many measurements btmap.pl did not
  take.
- **4G+ on the coverage map** is marked the same way as on the Live screen, also when Android names it
  without listing the bands.
- **Dynamic island.** It is smaller and only as long as its text. On Samsung the app draws it itself and
  leads to the permission it needs, also when Android has greyed the switch out; with root or Shizuku one
  tap is enough.
- **5G on Samsung.** In NSA the channel and band come from the modem on rooted Snapdragon phones, or from
  the band the phone reports. In SA the gNB and TAC are taken from the network registration when the
  phone gives them there.
- The line of the signal chart on the Live screen no longer crosses the number above it.
- The close button of the route card and the transmitter icon were drawn broken.
- **Ukrainian:** "Auto" in Settings → Appearance was still in English.

## [0.1.0-beta.23] - 2026-12-27

### Added
- **Coverage map by signal and by technology.** Map → Coverage can now be coloured by the network (as
  before), by the signal in dBm, or by 2G, 3G, 4G, 4G+ and 5G, with a legend. Measurements sent from
  this version say whether bands were aggregated, which is what 4G+ shows.
- **Where a station missing from the database may stand, and where its sectors point.** Tap a point of
  a route whose cell has no station and choose "Estimate the station's place": the map shows a circle
  worked out on the phone from all of your routes. Routes now also keep the timing advance, the
  distance from the mast: three or four of them from different places are enough. One straight road
  leaves two places, one on each side. Once the place is known within 300 m, the directions of the
  sectors are drawn as well, with how far off they may be. From there the station can be added. Not
  offered in Poland, where the UKE registry lists the stations.
- **A new look.** Every tab was drawn anew around the network's own colour: the signal with its last
  minute, the bands as wide as they are, the map above it with the station and the direction to it.
  With two SIMs, one tap shows the first, the second or both side by side. There is a light and a
  dark theme. The Modem tab is gone; with root its figures are on the Live screen. The previous
  looks stay in Settings → Appearance.
- **Dynamic island.** While BTMap works in the background, a pill at the top of the screen shows each
  network with its signal and band, and for a moment what a band changed to. On Xiaomi HyperOS 3 and
  Android 16 the system's own island is used, elsewhere the app draws it (Android asks to allow
  "display over other apps"). Off by default: Settings → Notification.
- **MCS, CQI and the uplink of each band.** MCS comes with MIMO and modulation. For an aggregated
  band the app now says when the phone only receives on it.
- **More from the modem on MediaTek phones without root.** The same measurement now also gives the
  share of blocks received damaged, the modulation of the uplink, the SINR of neighbours, and LTE
  neighbours that Android does not list, for both SIMs. When another app is already recording the
  modem, BTMap reads the end of that recording and leaves it running.
- **Tap a route to see what the phone had there.** A point of the route on the map opens a card with
  the network, band, RSRP, RSRQ and SINR, the cell (eNB, PCI, channel) and its station, linked by a
  dashed line. A strip in the signal colours moves along the whole route; with two SIMs, both can be
  viewed. RSRQ, SINR and the network are in routes recorded since beta.22.
- **MIMO and modulation of every band, without root on MediaTek phones.** On the Live screen, next to
  the PCI and bandwidth of the data SIM's band: for example MIMO 2×2 and 64QAM. The phone measures by
  itself every 10 seconds through Shizuku and the phone's own modem logger. That uses up to 110 MB of
  mobile data an hour with the screen open (none in roaming, or when data flows anyway).
  Rooted Qualcomm phones read the same values straight from the modem. Can be turned off in
  Settings → Appearance.

### Fixed
- **Coverage appears at once after choosing another network or band.** Its tiles were downloaded, but
  drawn only when the map was moved.
- The Ukrainian name of the Settings tab no longer breaks into two lines in the previous looks.
- **Ukrainian:** about 40 sentences built around a number or a name (settings, database download, band
  locking, log, station card) were still in English.
- **Crash on Android 9 and 10** when GPS was switched on or off, or lost and found its satellites.
- The notification no longer goes back to "Starting the network monitor…" each time the app is opened.
- The map no longer draws over the screen's title.
- **Neighbour cells matched by eNB.** The station database lacks the PCI of about half of the
  cells, and the nearest station that happened to have the same PCI was shown instead of the real
  one. Every eNB around that transmits on the channel is now weighed, by its distance and by its
  other cells; for N!, T-Mobile's and Orange's cells on one mast help each other. 5G neighbours of
  N! need one database refresh.
- **Wrong and far neighbour stations in cities.** How far a cell is looked for now follows how
  densely the network is built around the phone, neighbours are matched every ~500 m instead of
  2 km, and the PCI rules follow each network's own numbering (only Play repeats a PCI on another
  band; Plus was matched wrongly because of that). A cell the phone was once connected to is known
  by its real eNB, also when the same PCI was seen in several places. Cells that cannot be told
  apart stay on the list without a station name instead of an "uncertain" one, 5G included.
- **Bands of aggregated carriers on Samsung with Shizuku.** Samsung's MediaTek modems (Galaxy A22
  5G) leave the band out of the carrier list, so with Shizuku the app showed "?" where it had shown
  bands without it. The band now comes from the same modem's list of measured cells, else from the
  carriers the phone has used on this eNB (marked "estimate"). The PCell shows its own PCI.
- **Privacy zone.** It could miss places it promises to hide: a stop was not noticed when the phone
  got no position indoors, the zone could sit up to 150 m from the house, home was forgotten after
  200 other places, "Forget remembered places" left home unprotected until the next trip, and the
  map square with the house could still be coloured from its edge. All of these are fixed, and
  routes use the same places even when coverage is off.
- **5G SA matched to another city.** A Play 5G SA cell in Warsaw could be shown on a station in
  Łódź, as PCIs repeat between cities. Play's gNB number is its eNB number with one more digit, so
  the station is now found by eNB, also where no database lists the gNB. 5G stations further than
  35 km away are never shown, and gNB numbers above 65535 (e.g. in Białystok) are read correctly.
- **5G without a gNB number gets its station.** Samsung lists the 5G part of NSA only by channel
  and PCI; the live screen and the log now show its station too, marked when it is uncertain. The
  match knows which 5G bands repeat the PCI of the station's LTE cells (Play all, T-Mobile 2100).
- **Orange's 5G 700 is n28.** The A22 modem calls it n14, a US band, which also gave a wrong uplink.
- **Stations in the log** are judged from where the cell was caught, not from where the phone is now.
- **Look-alike station numbers.** The online search no longer returns a station of another network.
- **Shizuku shown as not installed.** On Android 11 and newer the app could not see Shizuku until
  its service was running and offered to install it again. It now says that the service is not
  running and opens Shizuku.

## [0.1.0-beta.22] - 2026-12-24

### Added
- **Routes on btmap.pl.** Settings → Measurements → "Send routes to btmap.pl" (off by default)
  sends finished routes with the signal to your account, for the log analyser on the website. Only
  you can see them; the start, the end and private places are cut out before sending.
- **Both SIMs on a route.** Each point keeps the reading of the second SIM on its own network, so
  the log analyser can switch between the two operators.
- **Ranking.** You can choose to be listed among the top contributors on btmap.pl.

### Fixed
- **Neighbours named after the wrong station.** A neighbour is known only by channel and PCI, which
  repeat across the country. The likeliest station is now chosen: nearer ones first, and masts that
  several measured cells fit. Nothing is hidden by distance: every neighbour stays listed, with the
  distance to its station, and a doubtful match is marked "uncertain". Learned cells no longer
  rename neighbours in another town.

## [0.1.0-beta.21] - 2026-12-20

### Added
- **Ukrainian.** The app speaks Ukrainian (Settings → Appearance → Language → UA), picked
  automatically on Ukrainian, Russian and Belarusian phones; texts without a translation stay in
  English.
- **LTE B40.** The Ukrainian band plan has B40 (2300 TDD) when adding a station.
- **Band-only cells and more photos.** A cell can be sent with only its band (PCI, channel and
  cell id are optional), and a submission takes up to 10 photos instead of 3.
- **Main photo proposals.** Any signed-in user can propose which photo is the main one; an
  administrator approves it.

### Fixed
- **Aggregated carriers.** A modem that lists one SCell several times (seen on Samsung) no longer
  shows repeated carriers: never more SCells than the bandwidths Android reports, and each gets a
  bandwidth its band can carry (no more "900 MHz · 15 MHz").
- **Station lookup.** When btmap.pl cannot be reached the Live screen says so instead of
  "Looking up the station…" forever; the lookup waits up to 15 s on slow networks.
- **Cell details at large font sizes.** Labels sit above their values and values stay on one
  line, so a long CI or frequency no longer pushes the grid apart.
- **Editing a community station** loads all of its bands.

## [0.1.0-beta.20] - 2026-12-20

### Added
- **Two APKs: modern and legacy.** `BTMap-…-modern.apk` is for Android 12 and newer (the full
  feature set, as before). `BTMap-…-legacy.apk` installs on Android 9, 10 and 11 (e.g. Galaxy J4):
  cells, signal, map, coverage, routes, account and contributions all work; 5G (Android 10+) and
  modem registration details such as "emergency calls only" (Android 11+) appear where the
  system provides them. Both are the same app, so a phone can move from one to the other.
- **Stations without cells.** A station can be sent with only its place, address and photos
  (up to three, joining the station once it is approved); cells can be added later.
- **BTMap account in the app.** Sign in with Google (Settings → BTMap account), the same account
  as on btmap.pl, with points, level and the status of your submissions.
- **Station photos.** The main photo across the top of the station card and a Photos tab with
  the whole gallery: swipe through full screen with the caption, author and the month taken; add
  a photo with a caption and the month (read from the photo itself when it has it), set the main
  photo, edit or delete your own. New photos and comments, edits and deletions wait for an
  administrator's approval, like stations do.
- **Contributing from the phone.** Add a station from the map (cells filled in from the network
  the phone is on), edit a BTMap station or add a UKE one to BTMap, link the eNB/gNB you are on to
  a station with one tap, report a problem, and comment with photos on the station card.
- **Station card.** Tapping a station on the map opens a Material 3 sheet: operator, station ID,
  address and distance, the other operators on the same mast, buttons to navigate, share, open on
  btmap.pl and copy the position, and tabs with the details (height, structure, sector azimuths),
  the bands per technology (new UKE entries marked) and the linked eNB/gNB and cells. Networks are
  shown with their logos: Plus, Play, Orange, T-Mobile and Telekom, Vodafone, Digi, Kyivstar and
  lifecell (the Romanian and Ukrainian ones from Wikimedia Commons, public domain).

### Changed
- **BTMap is online.** The BTMap database is no longer downloaded: the map loads BTMap's own
  stations (not the UKE registry) live from btmap.pl, up to 1000 even zoomed far out, and cells not found on
  the phone are looked up there. Only BTSearch is still downloaded; when it is, the map can switch
  to it, for example offline. The old downloaded BTMap copy is deleted to free space.

## [0.1.0-beta.19] - 2026-12-19

### Added
- **Privacy zone for coverage.** Measurements within 100, 200 or 300 m (Settings → Measurements)
  of where a trip starts and of places where the phone stays over ten minutes (home, work) are
  never sent. Every measurement waits 15 minutes on the phone before upload, so the end of a trip
  is protected as well. The remembered places stay on the phone and can be forgotten in the
  settings.
- **When coverage is sent.** Every 10 min, 15 min, 30 min or 1 h, and over mobile data (4G/5G)
  or only on Wi-Fi. Timestamps are kept on the phone and never sent.
- **Modem and SIM problems on screen.** The Live screen, the notification and the cell history
  show what the modem reports as wrong: emergency calls only, no service, searching, the network
  rejecting the registration (with its 3GPP reject cause, e.g. "#15 no suitable cells in this
  area"), mobile data or voice rejected, SIM missing, waiting for PIN, blocked (PUK), SIM lock or
  card error, airplane mode, and mobile data or data roaming turned off. Serious problems are red,
  the others orange, with a hint what to do where there is one.

### Changed
- **BTMap is public at btmap.pl.** The app talks to `https://btmap.pl` instead of a local test
  server, so coverage measurements (Poland, Romania and Ukraine) and the BTMap station source now
  work on every phone. Installs still pointing at the old local address move over once; an
  address set by hand to anything else is kept.

### Fixed
- **Routes with gaps.** With the screen off the app used no GPS of its own and dropped the
  inexact network positions, so a drive could have no points for kilometres. The route now follows
  every position fix (not only cell reports), and with the screen off GPS runs at a route pace
  (every 5 s once the phone has moved 20 m). Settings → Measurements → *Route with the screen off*
  turns this off to save battery.
- **A route that never ended.** A trip ended only after ten minutes without any point, which GPS
  drift and cells switching at home never allowed. Staying within 150 m for ten minutes now ends
  the trip where the stop began; the points of the stop belong to no trip, and the next trip starts
  there. Trips shorter than 200 m (GPS drift, not a ride) are no longer listed.
- **5G SA and NSA told apart reliably.** SA or NSA is now decided by the technology the phone is
  registered on for data, not by CellInfo alone. Phones that mark the NSA leg as a registered cell
  (Xiaomi) no longer show "PCell 1800 → 5G 2600" every few seconds, log the leg as a primary cell
  or call LTE "5G SA". On 5G SA the NR cell is the serving cell on the Live screen, in the log and
  on the route, and LTE cells are listed as neighbours.

## [0.1.0-beta.18] - 2026-12-05

### Fixed
- **Aggregated cells missing from the log.** An SCell or NR leg the modem reports only by channel
  and PCI (no cell id) was shown on the Live screen but never logged; it is now logged by SIM,
  channel and PCI. A cell seen for the first time is also saved right away instead of at the next
  periodic save, so a short visit survives the app being stopped.
- **"0:0" as an aggregated cell.** Some modems report a cell id of 0 for an SCell they do not
  identify; it is now treated as unknown instead of a station "0:0".
- **2G screen labels.** A GSM cell no longer shows its CI twice under "RNC:CID", 2G neighbours
  and carriers show BSIC (3G: PSC) instead of "PCI", and the band reads "GSM900" instead of
  "GSM900 · 900".
- **Squeezed carrier tile.** A carrier still waiting for a measurement no longer squeezes its cell
  name down to a few letters.
- **Notification.** The *Stop* button follows the app language, bands that are not known yet are
  left out instead of shown as "?" (an NSA leg still reads "5G"), and 2G/3G cells are labelled
  CI/RNC instead of eNB.

### Added
- **Where a cell was caught** in its details from the log: a small map with the last place it was
  seen, the place of the best reception and the station when it is known.
- **Cell changes against the station database.** When the network reports a different TAC/LAC, PCI
  or channel for a cell than the station database (BTSearch, BTMap or your own .ntm) lists, the
  Live screen, the log and the cell details show the database value struck through in red next
  to the current one. A cell the database does not list yet is marked as new in its details.
- **Romania and Ukraine on the coverage map.** The coverage chips on the Map tab list the networks
  of the country under the map centre (Kyivstar, Vodafone UA, lifecell in Ukraine, where 3Mob
  counts as Vodafone, whose network it uses; Orange,
  Vodafone, Telekom, Digi in Romania), and measurements on their networks are sent to BTMap too.
- Romanian and Ukrainian operators are shown by name and brand colour.

## [0.1.0-beta.17] - 2026-11-29

### Added
- **Material 3 look**, on by default: tonal colours from the BTMap green in light and dark themes,
  borderless cards, the Material navigation bar, switches, segmented buttons and buttons.
  Settings → Appearance → *Style* switches back to the classic look. On Android 12+ *Wallpaper
  colours* (Material You) takes the interface colours from the wallpaper; signal colours never
  change.
- **Routes menu** on the Map tab: the ☰ button on the *Route* pill lists every recorded trip,
  newest first, with its date and times, length, duration, number of cell changes, average signal
  and a strip of the signal along the way. Tap a trip to show it on the map, or delete one trip or
  all of them. Dots on the route mark where the serving cell changed.

### Changed
- **Live modem data has its own tab.** With root, the bottom bar gets a *Modem* tab next to Live
  instead of the page under Settings; tapping the modem card on the Live screen opens it.
- **A new serving cell is saved at once.** As soon as Android reports a new cell on the data SIM,
  a route point is added where it happened (no longer held back until 25 m or a minute passed),
  and the route, cell log and history are written to storage straight away. The map redraws the
  route as soon as a point is added instead of every 15 s.

### Fixed
- **5G throughput capped at ~260 Mb/s** on wide carriers: the transport block size of the NR PDSCH
  log was read from 14 bits, so a 100 MHz n78 slot (up to ~160 kB) was cut short. All 21 bits are
  read now.

## [0.1.0-beta.16] - 2026-11-27

### Added
- **5G NR on the live modem screen and the Live card** (root, Qualcomm): Mb/s, MCS, BLER, MIMO rank,
  RBs, retransmissions and the modulation mix for the 5G carrier, next to LTE; in 5G NSA both are
  shown with the total. Core decodes the NR5G MAC PDSCH status log (0xB887, format 3.13), worked
  out from a Galaxy S25 recording on Digi RO; the transport block sizes match the 3GPP TS 38.214
  calculation.

### Changed
- The MIMO figure is labelled *MIMO rank* everywhere (it was "Layers (rank)" on the live modem
  screen and "Rank"/"MIMO" on the card), and the Live card no longer squeezes its figures on narrow
  screens.

## [0.1.0-beta.15] - 2026-11-24

### Added
- **Export** in Settings → Data now writes the cell log as a NetMonster (.ntm)
  cell file, which BTSearch's log analyzer and NetMonster read. BTSearch rejected the CSV export
  because it reads every .csv as a Netmonitor file.
- **Modem card on the Live screen** (root, Qualcomm): Mb/s, MCS, BLER, MIMO rank, RBs and the
  modulation mix below the SIM cards, refreshed twice a second. It can be switched off in
  Settings → Live modem → *Show on the Live screen*.

### Fixed
- The live modem screen called the MIMO figure "2×2"; it now shows the MIMO rank (spatial
  layers): average, highest and the share of rank 1–4, so 4×4 MIMO shows up correctly.

## [0.1.0-beta.14] - 2026-11-22

### Fixed
- **Live modem screen showed no data** on the Galaxy S25: the modem answers seconds late and drops
  a request sent while an earlier one is pending, so the log mask was lost. Every command now waits
  for its reply, the mask is repeated until the modem confirms it and re-sent when data stops, and
  the screen shows the connection stage and what arrived.

## [0.1.0-beta.13] - 2026-11-22

### Added
- **Live modem screen** (root, Qualcomm): Settings → *Live modem* shows LTE downlink figures
  straight from the modem's own logs, refreshed twice a second: throughput (Mb/s), MCS (average
  and last), BLER, resource blocks, MIMO 2×2 share, retransmissions and the modulation mix
  (QPSK / 16QAM / 64QAM / 256QAM). The session runs only while the screen is open.
- Core decodes the modem's multi-SIM wrapper and the LTE PDSCH statistics log (0xB173, format 50),
  checked against a recording from a Galaxy S25 and the 3GPP TBS table.

### Fixed
- Modem log recording counted no packets on dual-SIM phones: logs inside the multi-SIM wrapper are
  now recognised.

## [0.1.0-beta.12] - 2026-11-22

### Changed
- **Modem log recording tries harder.** The first recording got no reply to the log mask, so it
  now tries both forms of the SET_MASK request, reads the mask back, switches on event reports
  as a check that data flows, and logs every command with the modem's reply. The second half of
  the 30 s records through Qualcomm's own `diag_mdlog` with a mask file, as a second way; its
  .qmdl files are shared too.

## [0.1.0-beta.11] - 2026-11-22

### Added
- **Record modem logs** (root, Qualcomm): Settings → Tools → *Record modem logs (30 s)* switches on
  the modem's LTE and 5G radio logs (PDSCH MCS/modulation/TBS, CQI/RI, measurements, RRC) through
  diag_socket_log, records them to a .qmdl file in Downloads with a summary, switches logging off
  and opens the share sheet.

## [0.1.0-beta.10] - 2026-11-22

### Added
- **DIAG through diag_socket_log** in modem diagnostics (root): BTMap listens on 127.0.0.1, starts
  Qualcomm's `diag_socket_log` pointed at it, asks the modem for its version and build ID and
  prints the replies, then stops the tool. Read-only.

## [0.1.0-beta.9] - 2026-11-22

### Changed
- **Modem diagnostics look at diag-router.** On newer Snapdragons the modem's DIAG channel is
  owned by the vendor daemon diag-router, so the DIAG ping (which could not get a reply) is
  replaced by a read-only look at diag-router: its client tools and their options, the sockets it
  serves, what it has open, and Samsung's modem log folders (*#9900# Silent Log).
- Leaner report: fewer unrelated device nodes and system properties.

## [0.1.0-beta.8] - 2026-11-22

### Added
- **DIAG ping in modem diagnostics** (root): newer Snapdragons have no /dev/diag; the modem's
  diagnostic channel is an MHI pipe. The check finds it, shows which process holds it and sends
  the harmless version request in both DIAG framings, printing any reply. Nothing in the modem is
  changed.

### Fixed
- Diagnostics run through root came out empty for large outputs (system properties, telephony
  registry): the output is now read while the command runs instead of after it.

## [0.1.0-beta.7] - 2026-11-22

### Added
- **Modem diagnostics**: Settings → Tools → *Check and send*. Checks every way to reach the modem
  (root, SELinux, the Qualcomm diagnostic interface /dev/diag and whether it opens, related device
  nodes and drivers, USB mode properties, vendor service apps, what the telephony registry
  reports), saves the report to Downloads and opens the share sheet. Settings → About → *Save
  diagnostics* includes the same check. No IMEI, SIM or phone numbers are included.

## [0.1.0-beta.6] - 2026-11-22

### Fixed
- **Wrong bands on Samsung** with modem access (root or Shizuku): the modem reports channel 0
  for carriers it does not fill in, which was read as band 1 (2100). Channel 0 now counts as
  unknown and the band comes from the measured cell.
- **Holes in recorded coverage** along a drive: a short gap (up to ~800 m and 90 s) on the same
  band, after a moment of poor GPS or a stale reading, is filled with readings interpolated along
  the way.

### Added
- **Routes with signal** on the Map tab: the *Route* pill shows the latest trip as a line coloured
  by the data SIM's signal (green strong → red weak, grey without service), with its length and
  start time; ‹ › go to earlier trips. Routes are recorded on the phone only; a pause over
  10 minutes starts a new trip.

## [0.1.0-beta.5] - 2026-11-22

### Added
- **Root support** as an alternative to Shizuku: Settings → Tools → Root → *Use root*. On a
  rooted phone (Magisk, KernelSU, APatch) BTMap grants itself modem access (DUMP) and can change
  the network mode without Shizuku. Locking individual bands still needs Shizuku.

## [0.1.0-beta.4] - 2026-11-22

### Changed
- The Live screen starts straight with the SIM cards: no title bar and no GPS coordinates line.

## [0.1.0-beta.3] - 2026-11-22

### Added
- **Import your own NetMonster database (.ntm)** in Settings → Database → Own database. It works
  in any country, and its stations take priority over the downloaded database. Rows without
  coordinates are skipped.
- **Bands worldwide.** Full 3GPP band tables for LTE (B1–B88), 5G NR (FR1 and FR2), UMTS and
  GSM 850, so bands are right abroad and in roaming, not only in Poland. Bands outside the
  UKE labels get their common name, e.g. "700 B12" or "600 n71".
- **Uplink frequency** in the cell details (hidden for TDD, where it equals the downlink).

### Fixed
- 5G NSA carriers on MediaTek phones were all shown as n1 (the modem reports band 1 for
  every NR carrier). The band now comes from the NR-ARFCN; the modem's band is used only
  when it matches the frequency. 2600 TDD is shown as n41.

## [0.1.0-beta.2] - 2026-11-22

### Added
- **English language.** The whole interface, the notification and the cell history are
  available in English. Settings → Appearance → Language: Auto (follows the phone; English
  on any phone not set to Polish), Polski or English. The switch applies immediately.

## [0.1.0-beta.1] - 2026-11-22

The first public beta.

### Added
- **Core:** own cell monitoring core for every SIM, covering LTE, 5G NR (NSA and SA), UMTS
  and GSM. It reports band, frequency and bandwidth from (E/NR/U)ARFCN, eNB/gNB:CID, and
  distance from Timing Advance.
- **Carrier aggregation from the modem:** read from PhysicalChannelConfig, with per-carrier
  band, bandwidth, RSRP, RSRQ and SNR. You can switch between the carriers on the Live screen.
- **Station names** for the serving cell and neighbours on 2G, 3G, 4G and 5G.
- **Live screen** with light and dark themes, animations and an optional neighbour list.
- **Map tab:**
  - a station map that highlights the station you are connected to;
  - a crowdsourced coverage map per operator and band.
- **Coverage sharing:** opt-in, asked on first start. Uploads over Wi-Fi or mobile data.
- **Log:**
  - a persistent list of connected cells, with a details screen for each;
  - a history of changes (cell, PCI, band, aggregation, loss of service).
- **Background monitoring:** a foreground service whose notification shows the bands and
  the station. Power modes switch automatically between live, background and idle.
- **Settings** grouped into categories: appearance, Live, notification, database, tools,
  band locking, coverage and about.
- **Station database:**
  - BTSearch or BTMap (without UKE) as the source;
  - per-operator download through the BTSearch API v2 that respects the API's rate limits;
  - scheduled refresh, with a Wi-Fi-only option;
  - operators that are already up to date are skipped.
- **Shizuku integration:** unlocks the modem tools and grants `DUMP` automatically.
- **Band locking (MediaTek):**
  - LTE and NR band masks, using the bands the modem reports as supported;
  - saved named configurations;
  - a reset to the default bands;
  - a check that the modem really applied the lock.
- **Network mode:** 5G/4G/3G/2G combinations, including a real 5G SA mode on MediaTek that
  falls back automatically if the phone loses service.
- **Diagnostics export** and an on-device crash report (Settings → About).

### Fixed
- Vendor placeholder values are filtered out instead of being shown as real measurements:
  - MIUI: TA 1282, −44 dBm, 1.4 MHz bandwidth, NCI 268435455;
  - an unknown CI.
- Crash on Android 13 (Samsung Galaxy A22 5G) when the SIM list changes.

### Known limitations
- The BTMap API points at a development server. Coverage upload, the coverage map and the
  BTMap station source are not available to testers until the API is publicly deployed.
- Band locking targets MediaTek modems.

[2.1.0-beta]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v2.1.0-beta
[2.0.0-beta]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v2.0.0-beta
[0.1.0-beta.23]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.23
[0.1.0-beta.22]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.22
[0.1.0-beta.21]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.21
[0.1.0-beta.20]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.20
[0.1.0-beta.19]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.19
[0.1.0-beta.18]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.18
[0.1.0-beta.17]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.17
[0.1.0-beta.16]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.16
[0.1.0-beta.15]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.15
[0.1.0-beta.14]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.14
[0.1.0-beta.13]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.13
[0.1.0-beta.12]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.12
[0.1.0-beta.11]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.11
[0.1.0-beta.10]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.10
[0.1.0-beta.9]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.9
[0.1.0-beta.8]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.8
[0.1.0-beta.7]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.7
[0.1.0-beta.6]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.6
[0.1.0-beta.5]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.5
[0.1.0-beta.4]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.4
[0.1.0-beta.3]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.3
[0.1.0-beta.2]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.2
[0.1.0-beta.1]: https://github.com/btmap-pl/btmap-mobile/releases/tag/v0.1.0-beta.1
