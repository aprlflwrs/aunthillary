# Experiment results

What the scripts in this folder gave, with the build they ran on. Each script was committed
before its first run (see `git log -- experiments/`), so its choices were fixed before its
results were known. A changed script is a new experiment, recorded here as a new section; old
sections are not rewritten.

Runs used a copy of the fat JAR built from the named commit (`./gradlew buildFatJar`, then
`experiments/<script>.sh <copy of the jar> <out dir>`), so a rebuild during a run could not
change it.

## Baseline comparison (`comparison.sh`), 2026-12-08

Build `2002b77`. Five seeds, 10,000 ants fixed, 600 s, three piles: A at 45°, 120 units (0 s);
B at 60°, 200 units (90 s), beyond A so a trail to it could branch off A's; C at 200°,
150 units (180 s). The plan's three numbers, over every detection (twice a second):

| Seed | Colony: ≥ 1 voice | ≥ 2 voices | Shared opening | Baseline: ≥ 1 voice | ≥ 2 | Shared opening |
|---|---|---|---|---|---|---|
| 1 | 95.4% | 44.6% | 0.0 | 0.0% | 0.0% | undefined |
| 2 | 95.6% | 49.4% | 0.0 | 0.0% | 0.0% | undefined |
| 3 | 95.3% | 47.0% | 0.0 | 0.0% | 0.0% | undefined |
| 4 | 95.6% | 45.8% | 0.0 | 0.0% | 0.0% | undefined |
| 5 | 95.3% | 32.2% | 0.0 | 0.0% | 0.0% | undefined |

Food delivered over the run: 22,017–25,392 by the colony, 7,825–9,281 by the baseline.

**Reading.** Following trails is what makes voices exist: without it there is never a single
voice. The third number is undefined for the baseline (never two voices at once), as the plan
says it must be reported, so the first two numbers carry the comparison.

**What the layout did not test.** Pile B never got a trail in any seed (51–94 of its 40,000
units were taken; A and C were linked within about 25 s and 90–195 s of being placed). Ants
heading B's way meet A first, pick up there and turn back, so no trail reaches past A. The
only voices at once were therefore A and C, on opposite sides of the nest, which can share no
opening; the colony's 0.0 says nothing about branching. The plan's open decision "encourage
new trails to branch off existing ones" is this problem in the colony itself, not in the
detector.

**Disclosed:** before this script was written, one ad hoc run on a different three-pile layout
(seed 1, 10,000 ants, 600 s) gave the colony 93.8% / 28.0% / 0.0 and the baseline
0.0% / 0.0% / undefined.

## Lesion test (`lesion.sh`), 2026-12-08

Build `2002b77`. The runner's defaults over ten seeds: food at 45°, 150 units, learned for
300 s, removed, new food at the same spot 120 s later, found at 100 deliveries, population
fixed at 10,000, a second pile opposite keeps the colony fed. Every pair was bit-identical at
the lesion, and in every run the old trail had faded before the new food appeared.

| Seed | Found, intact (s) | Found, flattened (s) | Share toward it, intact / flat | Ants preferring it, intact / flat | Searchers out there, intact / flat |
|---|---|---|---|---|---|
| 1 | 50.1 | 64.5 | 0.195 / 0.039 | 0.207 / 0.071 | 0.021 / 0.013 |
| 2 | 50.3 | 43.2 | 0.202 / 0.039 | 0.216 / 0.068 | 0.019 / 0.027 |
| 3 | 46.9 | 70.0 | 0.185 / 0.030 | 0.195 / 0.061 | 0.025 / 0.014 |
| 4 | 41.4 | 46.0 | 0.215 / 0.063 | 0.220 / 0.089 | 0.033 / 0.026 |
| 5 | 43.6 | 46.6 | 0.256 / 0.130 | 0.253 / 0.145 | 0.042 / 0.031 |
| 6 | 21.6 | 57.1 | 0.191 / 0.035 | 0.198 / 0.069 | 0.069 / 0.015 |
| 7 | 52.3 | 57.1 | 0.205 / 0.040 | 0.211 / 0.078 | 0.020 / 0.025 |
| 8 | 45.0 | 46.7 | 0.078 / 0.031 | 0.115 / 0.040 | 0.024 / 0.032 |
| 9 | 43.4 | 46.4 | 0.196 / 0.033 | 0.201 / 0.069 | 0.047 / 0.025 |
| 10 | 66.9 | 44.3 | 0.209 / 0.036 | 0.214 / 0.070 | 0.014 / 0.021 |

(An even spread is 0.0625 for each share.) Mean time to find: 46.1 s intact, 52.2 s flattened;
intact faster in 8 of 10 seeds; paired difference (flattened − intact) 6.1 s, standard
deviation 15.8 s, **standard error 5.0 s**.

**Reading.** The symbol survives the wait and reaches the ants: when the new food appears,
about three times as many ants prefer its direction as after flattening. Whether that finds the
food faster is not shown: the difference is 1.2 standard errors, and two seeds of ten go the
other way. The chain weakens between preferring a direction and walking it: searchers actually
out in that direction are only slightly more common in the intact runs (0.031 against 0.023 on
average). A likely cause is that trail-following toward the sustaining pile outweighs the weak
pull toward an ant's preferred heading (`ants.headingPull`); that is the lever to try if the
symbol should matter more.

Seeds 1–3 reproduce an earlier three-seed run of the same build exactly.

## Detector hub radius, first sweep (`hub-sweep.sh`), 2026-12-08

Build `b697760`. The comparison's layout, colony only, with `trails.hubRadius` at 0 (the
nest's 12), 8, 4 and 2. The shared opening, and its part beyond the ants' hub, were 0.0 at
every radius in every seed; the other two numbers moved by at most 0.5 points. The colony was
bit-identical across radii (every pheromone image matched), confirming the detector feeds
nothing back.

**Reading.** Uninformative, not negative: as above, this layout never has two voices in
nearby directions, so no radius could give them a shared opening. Hence the second sweep.

## Detector hub radius, second sweep (`hub-sweep-2.sh`), 2026-12-08

Build `b697760`. Two piles 130 units out, at 30° (0 s) and 60° (60 s), colony only, same seeds,
population and duration, `trails.hubRadius` at 0 (12), 8, 4 and 2. Colony bit-identical across
radii again.

| Radius | Seeds with two voices at once | Shared opening (plan's number), seeds 1 / 2 | Beyond the ants' hub |
|---|---|---|---|
| 12 (default) | 1, 2 (80.6%, 71.0% of the time) | 0.0 / 0.0 | 0.0 / 0.0 |
| 8 | 1, 2 | 0.0 / 0.0 | 0.0 / 0.0 |
| 4 | 1, 2 | 0.6 / 4.0 | 0.0 / 0.0 |
| 2 | 1, 2 | 6.0 / 6.0 | 0.0 / 0.0 |

In seeds 3–5 the second pile was touched by a trail around 80 s but never held one long enough
to be voiced beside the first (about 650 of its 40,000 units were taken, against about 14,000
in seeds 1 and 2), so those seeds have no pairs to measure.

**Reading.** A smaller detector hub does give voices a shared opening, but all of it lies
inside the ants' hub, where ants don't steer by pheromone and the field is nearly uniform: it
is the detector's tie-breaking, not the colony's trails, and by the project's own rule
(mappings and detection must not compose on the colony's behalf) it doesn't count. Six units is
also only about three points of a voice. Beyond the hub, the colony's trails to two piles 30°
apart leave the nest separately. `trails.hubRadius` stays at 0 (the nest's radius); the
parameter is kept so the experiment can be repeated.

The second pile's fate in seeds 3–5 echoes the comparison's pile B: once one trail is strong,
a second pile nearby in direction often fails to get a lasting trail of its own.

## Lesion test with a stronger heading pull (`lesion-pull.sh`), 2026-12-17

Build `154fa42`. `lesion.sh` unchanged (runner defaults, seeds 1–10), with `ants.headingPull`
at 0.3 (the default, as a control), 1.0 and 2.0 rad/s. Every pair was bit-identical at the
lesion.

| headingPull | Found, intact / flattened (mean s) | Intact faster | Paired difference ± SE | Share toward it at the new food, intact / flat (mean) | Searchers out there, intact / flat (mean) | Seeds whose old trail faded in both runs |
|---|---|---|---|---|---|---|
| 0.3 | 46.1 / 52.2 | 8 of 10 | 6.1 ± 5.0 s | 0.193 / 0.048 | 0.031 / 0.023 | 10 |
| 1.0 | 29.8 / 32.3 | 6 of 10 | 2.5 ± 3.6 s | 0.030 / 0.030 | 0.059 / 0.044 | 2 |
| 2.0 | 22.3 / 23.3 | 7 of 10 | 1.0 ± 0.8 s | 0.030 / 0.030 | 0.103 / 0.097 | 0 |

The 0.3 control reproduced `lesion.sh` seed for seed.

**Reading.** A stronger pull does not make the symbol's effect measurable; it breaks the test's
two preconditions instead. First, the symbol does not survive the wait: at 1.0 and 2.0 the
share of headings toward the old food has fallen to 0.030 in both runs by the time the new
food appears (below an even spread's 0.0625), and the symbol's strength is 0.00, so intact and
flattened colonies hold the same (absent) belief. Second, the old trail does not fade: it is
still linked to the nest in most runs (in 8 of 10 seeds at 1.0 and all 10 at 2.0, in at least
one of the pair), so the new food is found along the old trail, which is why every time is
shorter. The small differences that remain cannot be the symbol's, since there is none left.

A likely mechanism, not separately tested: with a strong pull, ants that prefer the old
direction actually walk it, find nothing, and come home empty-handed, and each empty-handed
return counts against that direction. More evidence arrives sooner, so the colony unlearns
faster. That is the design working as intended (the distribution changes with evidence), but
it means a stronger pull trades the symbol's persistence for its reach. At the default pull the
symbol persists and reaches the ants' preferences, but barely their paths; above it, the paths
follow but the symbol is gone before the test asks anything of it.

`ants.headingPull` stays at 0.3. The lesion result stands as recorded above: a symbol that
survives and steers preferences, with an effect on finding food that is not distinguished from
noise.
