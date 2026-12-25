#!/bin/bash
# staircase-act.sh <SC1|SC2|SC3> <action> [args...]  -> drives a running staircase-open.mjs window (its control port)
# actions: shot NAME | nodes [filter] | click TEXT [nth] | rclick | long | hover | xy X Y | type TEXT | key KEY | goto PATH | wait MS | eval JS
W=$1; shift; A=$1; shift
case $W in SC1) P=7881;; SC2) P=7882;; SC3) P=7883;; *) echo "who?"; exit 2;; esac
python3 -c 'import json,sys; print(json.dumps({"action":sys.argv[1],"args":sys.argv[2:]}))' "$A" "$@" | curl -s --noproxy '*' --data-binary @- http://127.0.0.1:$P/act | python3 -c 'import json,sys; d=json.load(sys.stdin); n=d.pop("nodes",None); print(json.dumps(d)); [print(x) for x in (n or [])]'
