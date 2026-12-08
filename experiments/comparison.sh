#!/usr/bin/env bash
# The colony against the baseline (Timeline & Risks in ProjectPlan.md): the same script run
# twice at a fixed population, once as the colony and once with trail-following off, both
# scored on the plan's three numbers (time with one voice, time with two, shared opening).
#
# This file fixes the comparison before its results are known; it was committed before it
# was first run. Changing any choice below means a new comparison, recorded as such in
# RESULTS.md, not a silent edit.
#
# Usage: experiments/comparison.sh [JAR] [OUT]
#   JAR  the fat JAR to run (default build/libs/aunthillary.jar; run from a copy so a rebuild
#        can't change it mid-run)
#   OUT  output directory (default build/experiments/comparison)
set -euo pipefail

JAR=${1:-build/libs/aunthillary.jar}
OUT=${2:-build/experiments/comparison}

# Five seeds: each seed is a different terrain and a different colony, so one seed's luck
# can't decide the result.
SEEDS=(1 2 3 4 5)

# 10,000 ants: inside the plan's 5,000–30,000 target, and the size the lesion test uses. Fixed,
# because the baseline can't feed itself (see the plan).
POPULATION=10000

# 600 s: long enough for three piles to be found one after another and for voices to overlap.
DURATION=600

# Three piles, the nest at (256, 256). Distances and angles from the nest:
#   A  45°, 120 units, at 0 s:   the first trail.
#   B  60°, 200 units, at 90 s:  beyond A and 15° off it, so a trail to B can branch off A's
#      trail. Without a pair like this the third number (shared opening) has little chance
#      to be anything but zero, whatever the colony does.
#   C  200°, 150 units, at 180 s: the other side of the nest, a trail that shares nothing.
# Staggered times, so voices enter one after another as the plan's arc describes.
FOOD=(--food 340.9,340.9@0 --food 356.0,429.2@90 --food 115.0,204.7@180)

mkdir -p "$OUT"
for seed in "${SEEDS[@]}"; do
  # One seed per process, in parallel: each run is single-threaded and deterministic, so
  # running them side by side changes only how long it takes.
  java -Djava.awt.headless=true -cp "$JAR" net.aprlflwrs.aunthillary.HeadlessKt \
    --seed "$seed" --duration "$DURATION" "${FOOD[@]}" --baseline "$POPULATION" \
    --png-every 60 --out "$OUT/seed$seed" > "$OUT/seed$seed.txt" 2>&1 &
done
wait
for seed in "${SEEDS[@]}"; do
  echo "seed $seed:"
  grep -E '^(colony|baseline) ' "$OUT/seed$seed.txt"
done
