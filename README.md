<p align="center"><img src="docs/banner.svg" alt="DjDeck"></p>

**English** | [Русский](README.ru.md)

**[Download APK](https://github.com/Eastman1734/DjDeck/releases/latest)**

A dual-deck DJ app for Android 11+, designed around the Samsung Galaxy S25 Edge.

## Decks and mixer
<img src="docs/decks.svg" alt="Decks and mixer (illustration)">

- Scratch with the platter, nudge with its rim, ±8% pitch, CUE
- Big faders instead of knobs: one tap turns a platter into 3-band EQ and filter
- One-tap bass swap, level meters, channel faders, crossfader
- Drag a waveform to find the spot
- Waveforms, BPM detection, beat sync
- Split headphone cue (needs a DJ splitter cable)

## Sampler
<img src="docs/sampler.svg" alt="Sampler (illustration)">

- Hold a button to record from a deck, up to 10 seconds
- Two-octave keyboard with multi-touch and glissando
- Reverse, loop, 12-bit sound

The pictures are illustrations of the interface, not screenshots.

## Build
```
.\gradlew.bat assembleDebug
```
The audio core comes from [VinylWatch](https://github.com/Eastman1734/VinylWatch). See [LICENSE](LICENSE).
