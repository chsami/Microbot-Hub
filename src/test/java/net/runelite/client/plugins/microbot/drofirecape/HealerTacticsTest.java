/*
 * Copyright (c) 2026, DRO (droplugins).
 * SPDX-License-Identifier: BSD-2-Clause
 * Free and open source. Retain this notice and the LICENSE.txt terms.
 * Developed with OpenAI Codex; see CREDITS.txt. Third-party notices follow.
 */
package net.runelite.client.plugins.microbot.drofirecape;

import java.util.*;
import net.runelite.client.plugins.microbot.drofirecape.core.*;
import net.runelite.client.plugins.microbot.drofirecape.core.FcModel.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class HealerTacticsTest {
    private static Mob healer(int index,int x,int y,boolean tagged) {
        return new Mob(index,Kind.HEALER,new Tile(x,y),1,tagged?1:10,10,-1,Protection.MELEE,tagged);
    }
    private static Snapshot scene(CollisionGrid grid,boolean running,Mob...healers) {
        List<Mob> mobs=new ArrayList<>(Arrays.asList(healers));
        mobs.add(new Mob(45,Kind.JAD,new Tile(40,30),5,29,30,98,Protection.MAGIC,true));
        return new Snapshot(100,new Tile(30,30),grid,mobs,100,running,7,Protection.MAGIC);
    }
    private static Snapshot scene(CollisionGrid grid,Mob...healers) {
        return scene(grid,false,healers);
    }
    @Test public void remainingTagOutranksAnAlreadyTaggedLowHealthHealer() {
        Snapshot scene=scene(new CollisionGrid(new int[64][64]),healer(1,28,30,true),healer(2,34,30,false));
        Plan tag=HealerTactics.tag(scene,false,0);assertNotNull(tag);assertEquals(2,tag.targetIndex());
        assertEquals(scene.player(),tag.nextStep());
    }
    @Test public void unreachableHealerRequiresApproachInsteadOfKillingCollectedHealer() {
        Snapshot scene=scene(new CollisionGrid(new int[64][64]),healer(1,28,30,true),healer(2,48,33,false));
        Plan tag=HealerTactics.tag(scene,false,0);assertNotNull(tag);assertEquals(2,tag.targetIndex());
        assertNotEquals(scene.player(),tag.nextStep());assertTrue(CombatPlanner.actionable(tag,false));
        assertTrue(TacticalMovement.clearOfJad(scene,scene.mobs(),tag.nextStep()));
        assertTrue(TacticalMovement.clearOfJad(scene,scene.mobs(),tag.destination()));
    }
    @Test public void impossibleRemainingTagNeverFallsBackToAnAlreadyTaggedKill() {
        int[][] flags=new int[64][64];
        for(int y=0;y<64;y++)flags[38][y]=CollisionGrid.FULL|CollisionGrid.PROJECTILE_OBJECT;
        Snapshot scene=scene(new CollisionGrid(flags),healer(1,28,30,true),healer(2,48,33,false));
        assertNull(HealerTactics.tag(scene,false,0));
    }
    @Test public void allTaggedMeansNoMoreTagProposal() {
        assertNull(HealerTactics.tag(scene(new CollisionGrid(new int[64][64]),healer(1,34,30,true)),false,0));
    }
    @Test public void meleeModeUsesItsContactTagWithoutRangedDistanceRule() {
        Snapshot ranged=scene(new CollisionGrid(new int[64][64]),healer(1,31,30,false));
        Snapshot melee=new Snapshot(ranged.tick(),ranged.player(),ranged.grid(),ranged.mobs(),100,false,1,Protection.MAGIC,true);
        Plan tag=HealerTactics.tag(melee,false,4);assertNotNull(tag);assertEquals(1,tag.targetIndex());
        assertEquals(melee.player(),tag.nextStep());
    }
    @Test public void closedTagWindowLeavesTaggedHealersInContactForACheckedTagStand() {
        Snapshot scene=scene(new CollisionGrid(new int[64][64]),true,
            healer(1,29,30,true),healer(2,30,29,true),healer(3,36,33,false));
        Plan tag=HealerTactics.tag(scene,false,4);assertNotNull(tag);assertEquals(3,tag.targetIndex());
        assertNotEquals(scene.player(),tag.nextStep());assertTrue(CombatPlanner.actionable(tag,false));
        Mob remaining=scene.mobs().get(2);
        assertTrue(CombatPlanner.playerCanAttack(scene,tag.destination(),remaining));
        assertTrue(TacticalMovement.clearOfJad(scene,scene.mobs(),tag.destination()));
        for(Mob mob:scene.mobs())if(mob.kind()==Kind.JAD)
            assertNotEquals(0,CombatPlanner.threats(scene.grid(),mob,tag.destination(),Protection.MAGIC));
        Plan command=MinimapMovement.route(scene,tag.destination(),tag.nextStep(),tag.protection(),false,tag.reason());
        assertTrue(CombatPlanner.actionable(command,false));
        assertTrue(command.nextStep().distance(scene.player())>=3);
    }
    @Test public void openTagWindowStillTagsFromContactSoCollectionCannotStall() {
        Snapshot scene=scene(new CollisionGrid(new int[64][64]),true,
            healer(1,29,30,true),healer(2,30,29,true),healer(3,36,33,false));
        Plan tag=HealerTactics.tag(scene,false,0);assertNotNull(tag);assertEquals(3,tag.targetIndex());
        assertEquals(scene.player(),tag.nextStep());assertFalse(tag.safe());
    }
    @Test public void distantTaggedHealerDoesNotForceAMoveBetweenTags() {
        Snapshot scene=scene(new CollisionGrid(new int[64][64]),true,healer(1,24,30,true),healer(2,34,30,false));
        Plan tag=HealerTactics.tag(scene,false,4);assertNotNull(tag);assertEquals(2,tag.targetIndex());
        assertEquals(scene.player(),tag.nextStep());
    }
    @Test public void boxedInPlayerKeepsTheTagPlanInsteadOfLosingIt() {
        int[][] flags=new int[64][64];
        for(int x=29;x<=31;x++)for(int y=29;y<=31;y++)if(x!=30||y!=30)flags[x][y]=CollisionGrid.OBJECT;
        flags[29][30]=0;
        Snapshot scene=scene(new CollisionGrid(flags),true,healer(1,29,30,true),healer(2,34,30,false));
        Plan tag=HealerTactics.tag(scene,false,4);assertNotNull(tag);assertEquals(2,tag.targetIndex());
        assertEquals(scene.player(),tag.nextStep());
    }
    private static final class Run {
        private Tile player=new Tile(30,30);
        private List<Mob> mobs;
        private int lastAttack,contacts,firstTag=-1,moves;
        private final int pending;
        private Run(int lastAttack,int pending,Mob...healers) {
            this.lastAttack=lastAttack;this.pending=pending;
            mobs=new ArrayList<>(Arrays.asList(healers));
            mobs.add(new Mob(45,Kind.JAD,new Tile(40,30),5,29,30,lastAttack,Protection.MAGIC,true));
        }
        private Snapshot at(int tick) {
            return new Snapshot(tick,player,new CollisionGrid(new int[64][64]),mobs,100,true,7,Protection.MAGIC);
        }
        private Run play(int ticks,boolean allowMove,boolean consumed) {
            JadActionWindow actions=new JadActionWindow();
            if(consumed)actions.consumed(lastAttack);
            List<Tile> path=List.of();int step=0;boolean moving=false;
            for(int tick=100;tick<100+ticks;tick++) {
                if(tick==lastAttack+Kind.JAD.speed)lastAttack=tick;
                Snapshot scene=at(tick);
                if(!moving&&allowMove) {
                    int window=actions.ticksUntilOpen(tick,lastAttack);
                    Plan tag=HealerTactics.tag(pending<0?scene:HealerTactics.landing(scene,pending),false,pending<0?window:Math.max(1,window));
                    assertNotNull(tag);
                    if(!tag.nextStep().equals(player)) {
                        Plan command=MinimapMovement.route(scene,tag.destination(),tag.nextStep(),tag.protection(),false,tag.reason());
                        assertTrue(CombatPlanner.actionable(command,false),command.reason());
                        path=MinimapMovement.path(scene,command.nextStep());step=0;moving=true;moves++;
                    } else if(pending<0&&actions.available(tick,lastAttack,true)){firstTag=tick;return this;}
                }
                if(moving) {
                    if(step==path.size()-1)moving=false;
                    else {step=Math.min(step+2,path.size()-1);player=path.get(step);}
                }
                mobs=CombatPlanner.advance(scene.grid(),mobs,player,Protection.MAGIC);
                for(Mob mob:mobs)if(mob.kind()==Kind.HEALER&&CombatPlanner.threats(scene.grid(),mob,player,Protection.MAGIC)!=0)contacts++;
            }
            return this;
        }
    }
    @Test public void stepAwayNeverMissesTheNextTagWindowWhileHealersWalkBackToJad() {
        for(int lead=1;lead<=4;lead++) {
            Run run=new Run(100+lead-9,-1,healer(1,31,30,true),healer(2,30,29,true),
                healer(3,36,33,false),healer(4,37,28,false)).play(20,true,false);
            assertTrue(run.firstTag>=100+lead&&run.firstTag<=100+lead+3,"lead="+lead+" tagged at "+run.firstTag);
        }
    }
    @Test public void stepAwayStandReachesTheHealerAtItsPredictedPosition() {
        Snapshot base=scene(new CollisionGrid(new int[64][64]),true,healer(1,31,30,true),healer(2,30,29,true),healer(3,32,36,false));
        Plan tag=HealerTactics.tag(base,false,4);assertNotNull(tag);assertNotEquals(base.player(),tag.nextStep());
        List<Mob> future=base.mobs();
        for(int tick=0;tick<4;tick++)future=CombatPlanner.advance(base.grid(),future,tag.destination(),Protection.MAGIC);
        assertTrue(CombatPlanner.playerCanAttack(base,tag.destination(),future.get(2)));
    }
    @Test public void launchedTagLetsThePlayerLeaveContactBeforeTheAcknowledgement() {
        Mob[] healers={healer(1,31,30,true),healer(2,30,29,true),healer(3,36,33,false),healer(4,37,28,false)};
        Run held=new Run(98,3,healers).play(6,false,true),away=new Run(98,3,healers).play(6,true,true);
        assertTrue(away.moves>0);
        assertTrue(away.contacts*2<=held.contacts,"held="+held.contacts+" away="+away.contacts);
    }
    @Test public void lastPendingTagStillLeavesContact() {
        Snapshot scene=scene(new CollisionGrid(new int[64][64]),true,healer(1,31,30,true),healer(2,30,29,true),healer(3,36,33,false));
        assertSame(scene,HealerTactics.landing(scene,3));
        Plan tag=HealerTactics.tag(HealerTactics.landing(scene,3),false,7);
        assertNotNull(tag);assertNotEquals(scene.player(),tag.nextStep());assertEquals(HealerTactics.LEAVE_CONTACT,tag.reason());
    }
    @Test public void tagWindowCountdownFollowsJadsAttackCycle() {
        JadActionWindow actions=new JadActionWindow();
        assertEquals(1,actions.ticksUntilOpen(100,-1000));
        assertEquals(0,actions.ticksUntilOpen(100,100));assertEquals(0,actions.ticksUntilOpen(104,100));
        assertEquals(4,actions.ticksUntilOpen(105,100));assertEquals(1,actions.ticksUntilOpen(120,100));
        actions.consumed(100);assertEquals(7,actions.ticksUntilOpen(102,100));
    }
}
