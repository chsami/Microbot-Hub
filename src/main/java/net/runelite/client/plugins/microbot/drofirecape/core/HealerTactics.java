/*
 * Copyright (c) 2026, DRO (droplugins).
 * SPDX-License-Identifier: BSD-2-Clause
 * Free and open source. Retain this notice and the LICENSE.txt terms.
 * Developed with OpenAI Codex; see CREDITS.txt. Third-party notices follow.
 */
package net.runelite.client.plugins.microbot.drofirecape.core;

import java.util.*;
import net.runelite.client.plugins.microbot.drofirecape.core.FcModel.*;

/** Reach an untagged healer while retaining every live NPC in the safety model. */
public final class HealerTactics {
    public static final String LEAVE_CONTACT="Leave tagged healers before the next remaining healer tag";
    public static final String PASS_CONTACT="Run past tagged healers to the next remaining healer tag";
    private static final int CONTACT_HORIZON=6,FORECAST=24;
    private HealerTactics(){}

    private static final class Stand {
        private final Tile tile;
        private final int target,contacts;
        private final boolean late;
        private Stand(Tile tile,int target,int contacts,boolean late) {
            this.tile=tile;this.target=target;this.contacts=contacts;this.late=late;
        }
    }

    public static Snapshot landing(Snapshot scene,int pending) {
        if(scene.mobs().stream().noneMatch(m->untagged(m)&&m.index()!=pending))return scene;
        List<Mob> mobs=new ArrayList<>();
        for(Mob m:scene.mobs())mobs.add(m.index()!=pending?m:
            new Mob(m.index(),m.kind(),m.tile(),m.size(),m.healthRatio(),m.healthScale(),m.lastAttackTick(),m.lastStyle(),true));
        return new Snapshot(scene.tick(),scene.player(),scene.grid(),mobs,scene.runEnergy(),scene.running(),
            scene.weaponRange(),scene.jadStyle(),scene.meleeMode());
    }
    public static Plan tag(Snapshot scene,boolean strict,int ticksUntilWindow) {
        List<Mob> remaining=new ArrayList<>();
        for(Mob mob:scene.mobs())if(untagged(mob))remaining.add(mob);
        remaining.sort(Comparator.comparingInt((Mob mob)->mob.distance(scene.player())).thenComparingInt(Mob::index));
        if(remaining.isEmpty())return null;
        CombatPlanner planner=new CombatPlanner();
        Protection protection=CombatPlanner.protectionForNextTick(scene,scene.player());
        Plan here=null;
        for(Mob healer:remaining)if(planner.attackAllowed(scene,healer,protection,strict)) {
            int risk=CombatPlanner.immediateExposure(scene,scene.player(),protection);
            here=new Plan(scene.player(),scene.player(),protection,healer.index(),risk==0,0,0,risk,"Tag remaining healer");
            break;
        }
        List<Tile> stay=List.of(scene.player());
        if(here!=null&&(ticksUntilWindow==0||healerContacts(scene,stay,1)==0))return here;
        int stayContacts=here==null?Integer.MAX_VALUE:healerContacts(scene,stay,CONTACT_HORIZON);
        List<List<Mob>> forecast=forecast(scene,remaining);
        List<Stand> stands=stands(scene,scene.mobs(),forecast,ticksUntilWindow,here!=null,stayContacts);
        Plan indirect=null;
        for(int i=0;i<Math.min(100,stands.size());i++) {
            Stand stand=stands.get(i);Plan route=planner.route(scene,stand.tile);
            if(!CombatPlanner.actionable(route,strict))continue;
            boolean direct=direct(scene,stand.tile,route.protection(),strict);
            if(!direct&&(here!=null||indirect!=null))continue;
            Plan move=new Plan(route.destination(),route.nextStep(),route.protection(),stand.target,
                route.safe(),route.blockedMobs(),route.exposedStyles(),route.risk(),
                here==null?"Approach remaining healer tag":LEAVE_CONTACT);
            if(direct)return move;
            indirect=move;
        }
        if(here!=null)return here;
        Plan pass=pass(scene,forecast,ticksUntilWindow,protection,strict);
        return pass==null?indirect:pass;
    }
    private static Plan pass(Snapshot scene,List<List<Mob>> forecast,int ticksUntilWindow,Protection protection,boolean strict) {
        List<Mob> blocked=new ArrayList<>();
        for(Mob mob:scene.mobs())if(mob.kind()!=Kind.HEALER||untagged(mob))blocked.add(mob);
        if(scene.meleeMode()||blocked.size()==scene.mobs().size())return null;
        List<Stand> stands=stands(scene,blocked,forecast,ticksUntilWindow,false,Integer.MAX_VALUE);
        for(int i=0;i<Math.min(100,stands.size());i++) {
            Stand stand=stands.get(i);
            Plan click=MinimapMovement.healerRoute(scene,stand.tile,protection,PASS_CONTACT);
            if(CombatPlanner.actionable(click,strict)&&stand.tile.equals(click.nextStep()))return new Plan(stand.tile,stand.tile,protection,stand.target,
                click.safe(),click.blockedMobs(),click.exposedStyles(),click.risk(),PASS_CONTACT);
        }
        return null;
    }
    private static List<Stand> stands(Snapshot scene,List<Mob> blocked,List<List<Mob>> forecast,int ticksUntilWindow,boolean optional,int stayContacts) {
        int stride=stride(scene);
        // A healer behind Jad or cover needs a checked firing approach, not the
        // ordinary planner's preferred kill on an already-tagged healer.
        CollisionGrid.PathTree paths=scene.grid().pathsFrom(scene.player(),blocked,
            tile->TacticalMovement.clearOfJad(scene,scene.mobs(),tile));
        ArrayList<Stand> stands=new ArrayList<>();
        for(int x=1;x<scene.grid().width-1;x++)for(int y=1;y<scene.grid().height-1;y++) {
            Tile stand=new Tile(x,y);
            if(stand.equals(scene.player())||stand.distance(scene.player())>48||!scene.grid().open(stand)
                ||!TacticalMovement.clearOfJad(scene,scene.mobs(),stand))continue;
            List<Tile> path=paths.to(stand);
            if(path.isEmpty())continue;
            int shot=Math.max(ticksUntilWindow,(path.size()-2+stride)/stride+1);
            boolean late=ticksUntilWindow>0&&shot>=ticksUntilWindow+JadActionWindow.LENGTH;
            if(optional&&late)continue;
            for(Mob healer:forecast.get(Math.min(shot,FORECAST)))if(tagRange(scene,stand,healer)) {
                int count=jadReaches(scene,stand)?healerContacts(scene,path,CONTACT_HORIZON):Integer.MAX_VALUE;
                if(!optional||count<stayContacts)stands.add(new Stand(stand,healer.index(),count,late));
                break;
            }
        }
        stands.sort(Comparator.comparing((Stand stand)->stand.late).thenComparingInt(stand->stand.contacts)
            .thenComparingInt(stand->stand.tile.distance(scene.player()))
            .thenComparingInt(stand->stand.tile.x()).thenComparingInt(stand->stand.tile.y()));
        return stands;
    }
    private static boolean direct(Snapshot scene,Tile stand,Protection protection,boolean strict) {
        Plan click=MinimapMovement.route(scene,stand,null,protection,strict,LEAVE_CONTACT);
        return CombatPlanner.actionable(click,strict)&&stand.equals(click.nextStep());
    }
    private static boolean untagged(Mob mob){return mob.kind()==Kind.HEALER&&!mob.attackingPlayer();}
    private static int stride(Snapshot scene){return scene.running()&&scene.runEnergy()>0?2:1;}
    private static boolean tagRange(Snapshot scene,Tile stand,Mob healer) {
        return (scene.meleeMode()||healer.distance(stand)>=3)&&CombatPlanner.playerCanAttack(scene,stand,healer);
    }
    private static boolean jadReaches(Snapshot scene,Tile stand) {
        if(scene.meleeMode())return true;
        for(Mob mob:scene.mobs())if(mob.kind()==Kind.JAD
            &&CombatPlanner.threats(scene.grid(),mob,stand,scene.jadStyle())==0)return false;
        return true;
    }
    private static List<List<Mob>> forecast(Snapshot scene,List<Mob> remaining) {
        Mob jad=scene.mobs().stream().filter(m->m.kind()==Kind.JAD).findFirst().orElse(null);
        List<List<Mob>> result=new ArrayList<>();List<Mob> mobs=scene.mobs();
        for(int tick=0;tick<=FORECAST;tick++) {
            List<Mob> healers=new ArrayList<>();
            for(Mob healer:remaining)for(Mob mob:mobs)if(mob.index()==healer.index())healers.add(mob);
            result.add(healers);
            List<Mob> next=new ArrayList<>(CombatPlanner.advance(scene.grid(),mobs,scene.player(),scene.jadStyle()));
            for(int i=0;i<next.size();i++)
                if(untagged(mobs.get(i))&&jad!=null&&jad.distance(mobs.get(i).tile())<=1)next.set(i,mobs.get(i));
            mobs=next;
        }
        return result;
    }
    private static int healerContacts(Snapshot scene,List<Tile> path,int ticks) {
        if(scene.meleeMode()||scene.mobs().stream().noneMatch(m->m.kind()==Kind.HEALER&&m.attackingPlayer()))return 0;
        int stride=stride(scene),at=0,count=0;
        List<Mob> mobs=scene.mobs();
        for(int tick=0;tick<ticks;tick++) {
            at=Math.min(at+stride,path.size()-1);Tile tile=path.get(at);
            mobs=CombatPlanner.advance(scene.grid(),mobs,tile,scene.jadStyle());
            for(Mob mob:mobs)if(mob.kind()==Kind.HEALER&&CombatPlanner.threats(scene.grid(),mob,tile,scene.jadStyle())!=0)count++;
        }
        return count;
    }
}
