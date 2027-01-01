/*
 * Copyright (c) 2026, DRO (droplugins).
 * SPDX-License-Identifier: BSD-2-Clause
 * Free and open source. Retain this notice and the LICENSE.txt terms.
 * Developed with OpenAI Codex; see CREDITS.txt. Third-party notices follow.
 */
package net.runelite.client.plugins.microbot.drofirecape.core;

/** Prayer-first scheduling for optional tab/healer actions, not a prayer predictor. */
public final class JadActionWindow {
    public static final int LENGTH=4;
    private int consumedAttack=-1000;
    public void reset(){consumedAttack=-1000;}
    public boolean available(int tick,int lastAttack,boolean overheadConfirmed) {
        int age=tick-lastAttack;
        return overheadConfirmed && lastAttack>=0 && age>=1 && age<=LENGTH && consumedAttack!=lastAttack;
    }
    public int ticksUntilOpen(int tick,int lastAttack) {
        if(available(Math.max(tick,lastAttack+1),lastAttack,true))return 0;
        return lastAttack<0?1:Math.max(1,lastAttack+FcModel.Kind.JAD.speed+1-tick);
    }
    public void consumed(int lastAttack){consumedAttack=lastAttack;}
}
