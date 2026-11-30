package net.runelite.client.plugins.microbot.scootslms;

/** Known weapon-name families; unknown equipment must stay unknown. */
public final class EnemyWeaponStyle {
    public static String fromName(String value){
        String name=value==null?"":value.toLowerCase(java.util.Locale.ROOT);
        if(name.contains("staff")||name.contains("wand"))return "MAGIC";
        for(String part:new String[]{"bow","blowpipe","knife","knives","dart","javelin","ballista","atlatl"})
            if(name.contains(part))return "RANGED";
        for(String part:new String[]{"whip","tentacle","sword","scimitar","dagger","claws","maul","mace",
                "macuahuitl","rapier","fang","blade of saeldor","lance","scythe","hasta","spear","halberd","bludgeon","voidwaker","axe","hammer","flail","bulwark","tzhaar-ket-om"})
            if(name.contains(part))return "MELEE";
        return "NONE";
    }
}
