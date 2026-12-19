# Ant Fugue

An ant colony that composes music as it runs. Thousands of simple ants wander, lay pheromone and carry food home. No ant knows anything or plays anything, yet as trails form the colony's sound shifts from scattered ticks into a fugue of up to four voices. It is a final project for a course on Gödel, Escher, Bach, built around the "Ant Fugue" dialogue: meaning lives at a higher level of description than the parts that produce it. A slider lets you choose which level you watch and hear.

`ProjectPlan.md` has the full design (philosophy, architecture, message formats). `experiments/RESULTS.md` has the recorded experiments.

## Running it

You need **Java 21 or newer** (for example [Eclipse Temurin](https://adoptium.net/)); check with `java -version`. Nothing else is needed, and no internet connection: the page, three.js and the instrument samples are all inside the jar.

```
java -jar aunthillary.jar
```

Then open **http://localhost:8080** in a desktop browser (Chrome, Firefox or Safari) and click **Join (start sound)**. Browsers keep audio off until you click something.

Options go after the jar name:

- `-port=9000` serves on another port.
- `-P:aunthillary.seed=7` starts from another random seed. The same seed and the same actions give the same colony.
- `-P:aunthillary.colony=fake` runs a hand-made stand-in colony instead of the simulation. It was used to build the renderer and sound before the colony existed.

### Building from source

With JDK 21 or newer (Gradle downloads itself):

- `./gradlew run` starts the server at http://localhost:8080.
- `./gradlew buildFatJar` builds `build/libs/aunthillary.jar`.
- `./gradlew check` runs the Kotlin tests, then the JavaScript tests under Node (they are skipped if Node is not installed).
- `./gradlew slowTest` runs the long colony scenario tests.

## Using it

The colony starts with no food. The ants wander, and you hear only soft ticks.

- **Click** the ground to place a pile of food. Ants find it, carry it home and lay a trail back to it. Each strong trail becomes a voice, with up to four at once. Food becomes new ants, so a well-fed colony grows, and when the food runs out it shrinks again.
- **Scroll** to zoom and **drag** to pan.
- **Terrain brush** (top) reshapes the ground. Choose Rock, Clear rock, Raise ground or Lower ground and a brush size, then drag on the map; hold still to keep raising or lowering. Right-drag still pans. Set it back to Off to place food again. Trails bend around rocks and over hills, and so do their melodies.
- **Level** (top left) chooses the level of description, for both picture and sound:
  - **Ants**: every ant, and their ticks.
  - **Signals**: each trail as a coloured ribbon, and its melody. Whenever a voice plays a note, the point on its trail the note was read from pulses in the voice's colour.
  - **Symbols**: the ring around the nest shows the colony's distribution of headings. Each *symbol*, a lasting peak in that distribution, is a glowing lobe, threaded to the trails that feed it and labelled with an observer's reading ("food: north-east"). Each symbol also holds a tone. A symbol can outlive its trails: it turns grey and keeps its tone while the colony unlearns that direction.
- **Tilt** turns the camera to look across the ground. Ants and trails stay on the ground; the symbol ring rises above them, with threads running down to the trails that feed it.
- The **Tuning** panel on the right:
  - **Simulation**: pause, step, speed, reset, and **Flood**, which scatters the ants and wipes the trails so a new organization forms from the same ants.
  - **Presets**: save and reload every setting by name.
  - **View**: drawing options, including switches for highlight on sound and the gloss.
  - **Sound**: tempo, scale, the **mapping** (how a point on a trail becomes a note), **path source**, volumes, and a **mute** for each voice. Setting the path source to **Noise control** replaces the trails with matched random paths played through the same rules, so you can hear what the colony itself contributes.
  - The remaining folders are the colony's own parameters, applied while it runs.
- The **piano roll** along the bottom shows each voice's notes in its trail's colour.

## How it is built

Three parts that know as little about each other as possible:

- **Colony** (`src/main/kotlin/.../core/`, pure Kotlin). Ants, a pheromone grid, terrain, the food economy, and the heading distribution with its symbol tracker. It uses fixed time steps and one seeded random generator, so a run replays exactly.
- **Trail detector** (`.../trails/`). Every half second it finds the strong routes in the food-pheromone grid with one shortest-path search from the nest and traces each pile's route back. The routes become *voices*, which keep their identity while the ants on them change.
- **Server** (`.../server/`, Ktor). One tick loop owns the colony and advances it 30 times a second. Every message to and from the browser passes through it. It streams ant positions, pheromone and terrain as binary frames and the colony state as JSON over a WebSocket.
- **Browser client** (`src/main/resources/static/`, plain ES modules, no build step). `render/` draws the colony with three.js. `audio/` turns voices into notes: a mapping chooses scale degrees from each trail's shape, and a lookahead scheduler plays them on an 8th-note grid with sampled organs. `ui/` holds the controls.

The music is never written into the ants. A mapping may only use a trail's shape and the colony's state, never which voice it is playing, so the colony, not the code, does the composing.

### Headless runner

The colony can run without a browser, as fast as the CPU allows, writing a metrics CSV and pheromone images. This is how the baseline comparison and the lesion test in `experiments/` were run:

```
./gradlew runHeadless --args="--help"
java -cp aunthillary.jar net.aprlflwrs.aunthillary.HeadlessKt --help
```

## Credits

- [three.js](https://threejs.org/) r187 and lil-gui 0.17 (MIT), and [smplr](https://github.com/danigb/smplr) 1.2.0 (MIT). Pinned copies are in `static/vendor/`; see `vendor/VERSIONS.txt`.
- Instrument samples from the FluidR3_GM soundfont by Frank Wen, via [gleitz/midi-js-soundfonts](https://github.com/gleitz/midi-js-soundfonts), CC BY 3.0. Details are in `static/vendor/samples/CREDITS.txt`.
- The concept follows Douglas Hofstadter, *Gödel, Escher, Bach: an Eternal Golden Braid*, "Prelude… Ant Fugue".
