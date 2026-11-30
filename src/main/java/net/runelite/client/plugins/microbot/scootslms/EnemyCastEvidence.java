package net.runelite.client.plugins.microbot.scootslms;

/** Event-based casting evidence; polling an old animation never refreshes it. */
final class EnemyCastEvidence {
 private int until=-1,animation=-1,attackTick=-1,attackAnimation=-1;
 private String attackStyle="NONE";
 void clear(){until=-1;animation=-1;attackTick=-1;attackAnimation=-1;attackStyle="NONE";}
 void observe(int anim,boolean attackingLocal,int tick){
  if(!attackingLocal)return;
  // Installed gameval: Ancient horizontal/vertical casts, wave and surge.
  if(anim==1978||anim==1979||anim==1167||anim==7855){until=tick+2;animation=anim;attackTick=tick;attackAnimation=anim;attackStyle="MAGIC";return;}
  switch(anim){
   case 4230:case 426:case 7552:case 7218:case 7222:case 7555:case 7556:
    until=-1;animation=-1;attackTick=tick;attackAnimation=anim;attackStyle="RANGED";break;
   case 1658:case 1667:case 451:case 390:case 7514:case 1062:case 11277:
   case 437:case 438:case 439:case 440:
   case 412:case 413:case 414:case 417:case 418:case 419:case 386:case 392:
   case 7644:case 428:case 429:case 7516:case 7045:case 7054:case 10989:
    until=-1;animation=-1;attackTick=tick;attackAnimation=anim;attackStyle="MELEE";break;
   default:break; // Idle, eating and blocking do not invent a new attack.
  }
 }
 boolean magic(int tick){return animation!=-1&&tick<=until;}
 int animation(){return animation;}
 int attackTick(){return attackTick;}
 int attackAnimation(){return attackAnimation;}
 String attackStyle(){return attackStyle;}
}
