#!/usr/bin/env bash
# Shared trunks (Open Decisions in ProjectPlan.md): does starting detection closer to the nest
# than the ants' hub (`trails.hubRadius` below `nest.hubRadius`, 12) give voices shared openings?
#
# The colony runs the comparison's layout (comparison.sh: same seeds, piles, population and
# duration), with trail-following on. Only the detector's hub radius changes between runs, and
# nothing the detector produces feeds back into the colony, so each seed's colony is the same
# at every radius (checked by comparing the pheromone images). Any difference is the detector's.
#
# Each run prints the plan's shared opening and, beside it, the part of it farther than the
# ants' hub from the nest. A gain that lies entirely inside the ants' hub, where ants don't
# steer by pheromone and the field is nearly uniform, comes from how the detector breaks ties,
# not from the colony.
#
# Committed before its first run, like the other two.
#
# Usage: experiments/hub-sweep.sh [JAR] [OUT]
set -euo pipefail

JAR=${1:-build/libs/aunthillary.jar}
OUT=${2:-build/experiments/hub-sweep}

SEEDS=(1 2 3 4 5)
# 0 is the default (the nest's 12); then smaller, down to a few cells round the nest.
RADII=(0 8 4 2)
POPULATION=10000
DURATION=600
FOOD=(--food 340.9,340.9@0 --food 356.0,429.2@90 --food 115.0,204.7@180)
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
