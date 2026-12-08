#!/usr/bin/env bash
# The lesion test (SymbolTracker in ProjectPlan.md): does the heading distribution, the
# colony's symbol, make it faster to bring home food from a direction it has learned?
# Runs the headless runner's --lesion with its defaults (food at 45°, 150 units; 300 s to
# learn, removed, 120 s wait, new food there, found at 100 deliveries; population held at
# 10,000), over ten seeds instead of the default three, since three seeds proved too few to
# tell a ~10 s difference from noise.
#
# Like comparison.sh, this was committed before it was first run, and no lesion option is
# changed after seeing results.
#
# Usage: experiments/lesion.sh [JAR] [OUT]
set -euo pipefail

JAR=${1:-build/libs/aunthillary.jar}
OUT=${2:-build/experiments/lesion}

mkdir -p "$OUT"
java -Djava.awt.headless=true -cp "$JAR" net.aprlflwrs.aunthillary.HeadlessKt \
  --lesion --seeds 1,2,3,4,5,6,7,8,9,10 --png-every 0 --out "$OUT" | tee "$OUT/lesion.txt"
