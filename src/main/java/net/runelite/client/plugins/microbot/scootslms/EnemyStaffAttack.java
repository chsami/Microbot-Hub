package net.runelite.client.plugins.microbot.scootslms;

/** Short-lived evidence of an adjacent staff melee attack against the local player. */
public final class EnemyStaffAttack {
    private int weapon=-1,until=-1,animation=-1;
    private long observedMillis;
    public void clear(){weapon=-1;until=-1;animation=-1;observedMillis=0;}
    public void weaponChanged(int current){if(weapon!=-1&&weapon!=current)clear();}
    public void observe(int weaponId,int anim,boolean attackingLocal,int distance,int tick,long millis){
        // RuneLite gameval HUMAN_STAFF[_ORB] attack sequences and bladed staff
        // stab/slash/lunge. Staff BLOCK/DEF sequences are deliberately excluded.
        boolean melee=anim==412||anim==413||anim==414||anim==417||anim==418||anim==419
                ||anim==386||anim==390||anim==392||anim==437||anim==438||anim==439||anim==440;
        if(!attackingLocal||distance>1){clear();return;}
        if(melee){weapon=weaponId;until=tick+6;animation=anim;observedMillis=millis;return;}
        if(anim==-1||anim==415||anim==416||anim==420||anim==421||anim==424)return;
        // Casting, specials, or an unknown new action invalidate the melee guess.
        clear();
    }
    public boolean melee(int weaponId,int distance,int tick){return weapon==weaponId&&distance<=1&&tick<=until;}
    public int animation(){return animation;}
    public long observedMillis(){return observedMillis;}
}
