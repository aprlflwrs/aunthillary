#!/usr/bin/env bash
# Shared trunks, second layout. The first sweep (hub-sweep.sh) could not answer its question:
# on the comparison's layout the far pile in A's direction never got a trail, so the only voices
# at once ran in opposite directions, which can share nothing at any radius. Here two piles lie
# side by side, both 130 units out, 30 degrees apart (about 68 units between them), so both are
# found and their trails leave the nest in nearby directions: if starting detection closer to
# the nest can give voices a shared opening, it should show here.
#
# Same seeds, population and duration as comparison.sh, trail-following on. Only the
# detector's hub radius changes between runs, and nothing the detector produces feeds back
# into the colony, so each seed's colony is the same at every radius (checked by comparing the
# pheromone images). Any difference is the detector's.
#
# Each run prints the plan's shared opening and, beside it, the part of it farther than the
# ants' hub from the nest. A gain that lies entirely inside the ants' hub, where ants don't
# steer by pheromone and the field is nearly uniform, comes from how the detector breaks ties,
# not from the colony.
#
# Committed before its first run, like the other two.
#
# Usage: experiments/hub-sweep-2.sh [JAR] [OUT]
set -euo pipefail

JAR=${1:-build/libs/aunthillary.jar}
OUT=${2:-build/experiments/hub-sweep-2}

SEEDS=(1 2 3 4 5)
# 0 is the default (the nest's 12); then smaller, down to a few cells round the nest.
RADII=(0 8 4 2)
POPULATION=10000
DURATION=600
# 30 degrees at 0 s, 60 degrees at 60 s (staggered, so the second trail forms beside the first).
FOOD=(--food 368.6,321.0@0 --food 321.0,368.6@60)
# At most this many runs at once (each is single-threaded).
PARALLEL=8

mkdir -p "$OUT"
jobs_running() { jobs -rp | wc -l; }
for radius in "${RADII[@]}"; do
  for seed in "${SEEDS[@]}"; do
    while (( $(jobs_running) >= PARALLEL )); do sleep 1; done
    java -Djava.awt.headless=true -cp "$JAR" net.aprlflwrs.aunthillary.HeadlessKt \
      --seed "$seed" --duration "$DURATION" "${FOOD[@]}" \
      --set nest.initialAnts=$POPULATION --set nest.fixedPopulation=$POPULATION \
      --set trails.hubRadius="$radius" \
      --png-every 300 --out "$OUT/r$radius-seed$seed" > "$OUT/r$radius-seed$seed.txt" 2>&1 &
  done
done
wait
for radius in "${RADII[@]}"; do
  for seed in "${SEEDS[@]}"; do
    echo "radius $radius, seed $seed: $(grep '^Voices:' "$OUT/r$radius-seed$seed.txt")"
    echo "    $(grep '^Shared opening beyond' "$OUT/r$radius-seed$seed.txt" || echo 'no two voices at once')"
  done
done
# The colony must not depend on the detector: every radius's images must match radius 0's.
for radius in "${RADII[@]:1}"; do
  for seed in "${SEEDS[@]}"; do
    for img in "$OUT/r0-seed$seed"/*.png; do
      cmp -s "$img" "$OUT/r$radius-seed$seed/$(basename "$img")" || echo "COLONY DIFFERS: radius $radius seed $seed $(basename "$img")"
    done
  done
done
