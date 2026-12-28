#!/bin/sh
# Receptor da linha K (0.2): bateria, tensao no pino 7, modo K (1) ou SCI (0) -> entrada, limiar e margem
for c in "14.4 2.88 1" "14.4 4.32 1" "14.4 10.08 1" "8 2.4 1" "8 5.6 1" "16 4.8 1" "16 11.2 1" "14.4 0.8 0" "14.4 3.5 0"; do set -- $c
cat > /tmp/kt.cir <<X
* k
.model DR D(IS=1e-9 RS=0.05 N=1.7)
.model SW SW(VT=0.5 VH=0.01 RON=20 ROFF=1G)
Vb b 0 $1
V5 v5 0 5
V33 v33 0 3.3
Vk k 0 $2
S1 b kd c 0 SW
Vc c 0 $3
R1 kd th 330k
R2 v5 th 270k
R3 th 0 30k
Dk kd kk DR
Rk kk k 500
R4 k inp 100k
R5 inp 0 33k
Bio io0 0 V= V(inp)>V(th) ? 3.3 : 0.1
Rio io0 io 1
R6 io inp 1Meg
.op
.print op v(inp) v(th) v(io)
.end
X
echo "$c :" $(ngspice -b /tmp/kt.cir 2>/dev/null | awk '/^0/{print $2,$3,$4}'); done
