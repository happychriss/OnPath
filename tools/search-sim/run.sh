#!/bin/bash
# run.sh NAME QUESTIONS.tsv [option=value …] – one simulation run; OUT = runs/NAME.tsv
S=~/onpath-cells-work/search-sim; n=$1; q=$2; shift 2; mkdir -p $S/runs
$(cat $S/jdk)/java -Xmx4g -cp "$S/lib/*:${CLASSES:-$S/classes2}" Sim $q $S/runs/$n.tsv "$@" 2>&1 | grep -v "SLF4J"; exit 0
