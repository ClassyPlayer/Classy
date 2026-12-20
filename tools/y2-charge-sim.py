#!/usr/bin/env python3
"""Compares the gains of ChargeAuto on a two-pole model of the Y2's PMIC (fitted by eye to a logged charge from 34 C at full
current: +7 C in 40 s, 5 C over the target before the limit was low): a die term (gain 0.009 C/mA, 25 s) and a board term
(0.03 C/mA, 10 min). The sensor has 0.1 C steps and noise. Prints the peak over the target, the minutes over target + 1 and the
mean current for a 25 min charge. Gains per 10 s update: python3 tools/y2-charge-sim.py"""
import random

def run(KI, KD, UP, DOWN, q=0.1, noise=0.1, seed=1, T0=33.9, target=40.0, g1=0.009, t1=25, g2=0.03, t2=600, dt=10, minutes=25):
    random.seed(seed); x1 = x2 = 0.0; lim = 1100.0; last = None; peak = -99; hot = 0; tot = 0; n = int(minutes * 60 / dt)
    for _ in range(n):
        T = T0 + x1 + x2
        M = round((T + random.gauss(0, noise)) / q) * q
        rise = 0 if last is None else M - last
        lim = max(1.0, min(1100.0, lim + max(-DOWN, min(UP, KI * (target - M) - KD * rise))))
        last = M; peak = max(peak, T - target); hot += (T > target + 1) * dt / 60; tot += lim
        for _ in range(dt):
            x1 += (g1 * lim - x1) / t1; x2 += (g2 * lim - x2) / t2
    return peak, hot, tot / n

if __name__ == "__main__":
    for name, g in (("old (KD 60, fall 67)", (25 / 3, 60, 100 / 3, 200 / 3)), ("now (KD 150, fall 400)", (25 / 3, 150, 100 / 3, 400))):
        r = [run(*g, seed=s) for s in range(8)]
        print("%-24s peak %+.1f C  %.1f min over +1 C  mean %.0f mA" % ((name,) + tuple(sum(x[i] for x in r) / 8 for i in range(3))))
