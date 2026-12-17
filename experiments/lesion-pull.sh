#!/usr/bin/env bash
# The lesion test again, with a stronger pull toward each ant's preferred heading.
#
# The first lesion run (lesion.sh, RESULTS.md) showed the symbol reaching the ants: about three
# times as many ants preferred the learned direction when the new food appeared. But those ants
# barely walked it more, and the time to find the food differed by only 1.2 standard errors.
# The likely cause named there: trail-following toward the pile that keeps the colony fed
# outweighs the weak pull toward an ant's preferred heading (`ants.headingPull`, default 0.3
# rad/s). This script tests that lever.
#
# Everything else is lesion.sh unchanged: the runner's lesion defaults, the same ten seeds.
# `ants.headingPull` takes three values:
#   0.3  today's default, a control: it must reproduce lesion.sh's numbers exactly;
#   1.0  and 2.0  a stronger pull.
# The values are fixed here, before any run, and are not changed after seeing results.
#
# What to read, besides the intact/flattened difference: a stronger pull also steers ants away
# from trails, so whether the intact colony still finds the food about as fast as at 0.3 says
# whether a bigger lesion effect came at the cost of a weaker colony.
#
# The three values run at the same time, one JVM each (the colony is single-threaded).
#
# Usage: experiments/lesion-pull.sh [JAR] [OUT]
set -euo pipefail

JAR=${1:-build/libs/aunthillary.jar}
OUT=${2:-build/experiments/lesion-pull}

for PULL in 0.3 1.0 2.0; do
  mkdir -p "$OUT/pull-$PULL"
  java -Djava.awt.headless=true -cp "$JAR" net.aprlflwrs.aunthillary.HeadlessKt \
    --lesion --seeds 1,2,3,4,5,6,7,8,9,10 --png-every 0 --set "ants.headingPull=$PULL" \
    --out "$OUT/pull-$PULL" > "$OUT/pull-$PULL/lesion.txt" 2>&1 &
done
wait
tail -n 3 "$OUT"/pull-*/lesion.txt
