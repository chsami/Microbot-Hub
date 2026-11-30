package net.runelite.client.plugins.microbot.scootslms;

import net.runelite.api.coords.WorldPoint;

/** Keep one travel hop fixed while a moving directional hint updates around it. */
public final class FogTravelTarget {
    private WorldPoint target;
    public void reset(){target=null;}
    public WorldPoint refreshBlocked(WorldPoint origin,WorldPoint observed){
        if(observed!=null&&observed.getPlane()==origin.getPlane()&&origin.distanceTo(observed)<=128
                &&(target==null||target.distanceTo(observed)>8))target=observed;
        return target;
    }
    public WorldPoint select(WorldPoint origin,WorldPoint observed){
        if(observed==null){reset();return null;}
        boolean replace=target==null || target.getPlane()!=origin.getPlane()
                || origin.distanceTo(target)>128 || origin.distanceTo(target)<=3
                || origin.distanceTo(observed)<=3;
        if(!replace && observed.distanceTo(target)>32){
            double ax=target.getX()-origin.getX(),ay=target.getY()-origin.getY();
            double bx=observed.getX()-origin.getX(),by=observed.getY()-origin.getY();
            // A destination now pointing substantially behind the held hop is a
            // real direction change, unlike a marker shifting as we walk.
            replace=ax*bx+ay*by < -0.5*Math.hypot(ax,ay)*Math.hypot(bx,by);
        }
        if(replace)target=observed;
        return target;
    }
}
