/*
 * Copyright (c) 2026, DRO (droplugins).
 * SPDX-License-Identifier: BSD-2-Clause
 * Free and open source. Retain this notice and the LICENSE.txt terms.
 * Developed with OpenAI Codex; see CREDITS.txt. Third-party notices follow.
 */
package net.runelite.client.plugins.microbot.drofirecape;

import java.util.*;
import net.runelite.api.Actor;
import net.runelite.api.NPC;
import net.runelite.api.Projectile;
import net.runelite.api.events.ProjectileMoved;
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
    private static CollisionGrid rocks(Random random,int count) {
        int[][] flags=new int[64][64];
        for(int n=0;n<count;n++) {
            int width=2+random.nextInt(3),height=2+random.nextInt(3),x=14+random.nextInt(38),y=12+random.nextInt(38);
            if(x+width>37&&x<48&&y+height>27&&y<38)continue;
            for(int a=x;a<x+width;a++)for(int b=y;b<y+height;b++)flags[a][b]=CollisionGrid.OBJECT|CollisionGrid.PROJECTILE_OBJECT;
        }
        return new CollisionGrid(flags);
    }
    private static int ticksToTagWholeGroup(int seed,int rocks,boolean running) {
        Random random=new Random(seed);CollisionGrid grid=rocks(random,rocks);
        Mob boss=new Mob(45,Kind.JAD,new Tile(40,30),5,29,30,98,Protection.MAGIC,true);
        Tile player;
        do player=new Tile(24+random.nextInt(25),20+random.nextInt(25));
        while(!grid.open(player)||boss.distance(player)<2);
        List<Mob> mobs=new ArrayList<>();
        while(mobs.size()<4) {
            Mob healer=healer(mobs.size()+1,37+random.nextInt(11),27+random.nextInt(11),mobs.isEmpty());
            if(!boss.occupies(healer.tile())&&mobs.stream().noneMatch(m->m.occupies(healer.tile())))mobs.add(healer);
        }
        mobs.add(boss);
        JadActionWindow actions=new JadActionWindow();
        int lastAttack=92+random.nextInt(8),pending=-1,sent=0,step=0;
        List<Tile> path=List.of();boolean pass=false;
        for(int tick=100;tick<230;tick++) {
            if(tick==lastAttack+Kind.JAD.speed)lastAttack=tick;
            int attack=lastAttack,acknowledged=tick-sent>=3?pending:-1;
            mobs.replaceAll(m->new Mob(m.index(),m.kind(),m.tile(),m.size(),m.healthRatio(),m.healthScale(),
                m.kind()==Kind.JAD?attack:-1,m.lastStyle(),m.attackingPlayer()||m.index()==acknowledged));
            if(acknowledged>=0)pending=-1;
            if(mobs.stream().allMatch(Mob::attackingPlayer))return tick-100;
            Snapshot scene=new Snapshot(tick,player,grid,mobs,100,running,7,Protection.MAGIC);
            if(step<path.size()-1) {
                Tile goal=path.get(path.size()-1);Protection protection=CombatPlanner.protectionForNextTick(scene,player);
                Plan rest=pass?MinimapMovement.healerChecked(scene,goal,goal,protection,"continue"):
                    MinimapMovement.checked(scene,goal,goal,protection,"continue");
                if(!CombatPlanner.actionable(rest,false)){path=List.of();step=0;}
            } else if(pending<0||tick>sent) {
                int window=actions.ticksUntilOpen(tick,lastAttack);
                Plan tag=HealerTactics.tag(pending<0?scene:HealerTactics.landing(scene,pending),false,pending<0?window:Math.max(1,window));
                if(tag!=null&&tag.nextStep().equals(player)) {
                    if(pending<0&&actions.available(tick,lastAttack,true)){pending=tag.targetIndex();sent=tick;actions.consumed(lastAttack);}
                } else if(tag!=null) {
                    pass=tag.reason().equals(HealerTactics.PASS_CONTACT);
                    Plan click=pass?MinimapMovement.healerChecked(scene,tag.destination(),tag.nextStep(),tag.protection(),tag.reason()):
                        MinimapMovement.route(scene,tag.destination(),tag.nextStep(),tag.protection(),false,tag.reason());
                    if(CombatPlanner.actionable(click,false)){path=MinimapMovement.path(scene,click.nextStep());step=0;}
                }
            }
            if(step<path.size()-1){step=Math.min(step+(running?2:1),path.size()-1);player=path.get(step);}
            mobs=new ArrayList<>(CombatPlanner.advance(grid,mobs,player,Protection.MAGIC));
        }
        return Integer.MAX_VALUE;
    }
    @Test public void wholeGroupIsTaggedOnAnOpenGridAndAroundRocks() {
        for(int rocks:new int[]{0,26,40})for(boolean running:new boolean[]{true,false})for(int seed=0;seed<15;seed++) {
            int ticks=ticksToTagWholeGroup(seed,rocks,running);
            assertTrue(ticks<=90,"rocks="+rocks+" running="+running+" seed="+seed+" ticks="+ticks);
        }
    }
    @Test public void requiredApproachWhileHealersAreInContactIsNotAOneTileHop() {
        Snapshot base=scene(new CollisionGrid(new int[64][64]),true,healer(1,36,35,true),healer(2,35,34,true),
            healer(3,42,28,false),healer(4,43,28,false));
        Snapshot scene=new Snapshot(base.tick(),new Tile(35,35),base.grid(),base.mobs(),100,true,7,Protection.MAGIC);
        Plan tag=HealerTactics.tag(HealerTactics.landing(scene,3),false,6);assertNotNull(tag);assertEquals(4,tag.targetIndex());
        Plan click=tag.reason().equals(HealerTactics.PASS_CONTACT)?
            MinimapMovement.healerChecked(scene,tag.destination(),tag.nextStep(),tag.protection(),tag.reason()):
            MinimapMovement.route(scene,tag.destination(),tag.nextStep(),tag.protection(),false,tag.reason());
        assertTrue(CombatPlanner.actionable(click,false));
        assertTrue(click.nextStep().distance(scene.player())>=3,"click="+click.nextStep());
        assertEquals(tag.destination(),click.nextStep());
    }
    @Test public void playerSealedInByTaggedHealersRunsPastThem() {
        int[][] flags=new int[64][64];
        for(int y=20;y<=34;y++)for(int x:new int[]{29,31})flags[x][y]=CollisionGrid.OBJECT|CollisionGrid.PROJECTILE_OBJECT;
        flags[30][20]=CollisionGrid.OBJECT|CollisionGrid.PROJECTILE_OBJECT;
        Snapshot scene=scene(new CollisionGrid(flags),true,healer(1,30,31,true),healer(2,30,32,true),healer(3,42,36,false));
        Plan tag=HealerTactics.tag(scene,false,4);assertNotNull(tag);assertEquals(3,tag.targetIndex());
        assertEquals(HealerTactics.PASS_CONTACT,tag.reason());assertEquals(tag.destination(),tag.nextStep());
        assertTrue(MinimapMovement.path(scene,tag.destination()).contains(new Tile(30,32)));
        assertTrue(CombatPlanner.actionable(MinimapMovement.healerChecked(scene,tag.destination(),tag.nextStep(),
            tag.protection(),tag.reason()),false));
        assertFalse(CombatPlanner.actionable(MinimapMovement.checked(scene,tag.destination(),tag.nextStep(),
            tag.protection(),tag.reason()),false));
    }
    @Test public void onlyAPlayerProjectileAtThePendingHealerCountsAsLaunched()throws Exception {
        FirecapeTestClient game=new FirecapeTestClient();
        DroFirecapeScript script=new DroFirecapeScript();
        FirecapeTestClient.set(script,"client",game.client);FirecapeTestClient.set(script,"enabled",true);
        Snapshot scene=scene(new CollisionGrid(new int[64][64]),healer(1,34,30,false),healer(2,36,33,false));
        script.healers.observe(scene,Set.of());script.healers.tagRequested(2,100);game.tick=101;
        NPC first=npc(1),second=npc(2);
        script.onProjectileMoved(shot(game.player,first));assertFalse(script.healers.pendingLaunched());
        script.onProjectileMoved(shot(first,second));assertFalse(script.healers.pendingLaunched());
        script.onProjectileMoved(shot(game.player,second));assertTrue(script.healers.pendingLaunched());
    }
    private static NPC npc(int index) {
        return FirecapeTestClient.proxy(NPC.class,(method,args)->method.equals("getIndex")?index:null);
    }
    private static ProjectileMoved shot(Actor source,Actor target) {
        ProjectileMoved event=new ProjectileMoved();
        event.setProjectile(FirecapeTestClient.proxy(Projectile.class,(method,args)->
            method.equals("getSourceActor")?source:method.equals("getTargetActor")?target:null));
        return event;
    }
    @Test public void healerMovementKeepsItsOwnStatusText() {
        assertEquals("Moving away from tagged healers until the next safe tag",DroFirecapeScript.healerStepStatus(HealerTactics.LEAVE_CONTACT));
        assertEquals("Running past tagged healers to reach the next healer",DroFirecapeScript.healerStepStatus(HealerTactics.PASS_CONTACT));
        assertEquals("Finishing healer tag approach",DroFirecapeScript.healerStepStatus(null));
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
