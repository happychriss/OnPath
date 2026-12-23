#!/bin/bash
# the check run and each improvement on its own (options only, the code stays frozen)
S=~/onpath-cells-work/search-sim; L=$S/lists; Q=$S/draft/search.tsv; P="postal=$L/postal.bin"
./run.sh check-7-final $Q list=$L/world-all.bin $P ring=1 net=1 &
./run.sh check-1-today $Q list=$L/cities5000.bin old=1 k=1 net=1 &
./run.sh check-2-split $Q list=$L/cities5000.bin k=1 net=1 & wait
./run.sh check-3-postcode $Q list=$L/cities5000.bin $P k=1 net=1 &
./run.sh check-4-neighbours $Q list=$L/cities5000.bin $P ring=1 net=1 &
./run.sh check-5-list1000 $Q list=$L/world-1000.bin $P ring=1 net=1 & wait
./run.sh check-6-list500 $Q list=$L/world-500.bin $P ring=1 net=1; echo done
