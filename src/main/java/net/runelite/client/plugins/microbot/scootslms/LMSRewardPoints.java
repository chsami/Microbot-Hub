package net.runelite.client.plugins.microbot.scootslms;

import java.util.regex.*;

/** Parse only the reward shop's total label, never item prices or kill counts. */
public final class LMSRewardPoints {
    private static String clean(String text){
        return text.replaceAll("(?i)<br\\s*/?>"," ").replaceAll("<[^>]*>","")
                .replace('\u00a0',' ').replaceAll("\\s+"," ").replaceAll("\\s+([.!])","$1").trim();
    }
    private static final Pattern TOTAL=Pattern.compile("(?i)\\bpoints\\s*:\\s*([0-9][0-9,]*)\\b");
    public static Integer parse(String text){
        if(text==null)return null;
        Matcher match=TOTAL.matcher(clean(text));
        if(!match.find())return null;
        try{return Integer.valueOf(match.group(1).replace(",",""));}
        catch(NumberFormatException ignored){return null;}
    }
    private static final Pattern CHAT_TOTAL=Pattern.compile("(?i)^you (?:now )?have (?:a total of )?([0-9][0-9,]*) (?:last man standing |lms |reward )?points?(?:[.!]|$)");
    private static final Pattern AWARD_TOTAL=Pattern.compile("(?i)^you (?:have )?earned (?:no|[0-9][0-9,]*) points?[.!]\\s*total:\\s*([0-9][0-9,]*)(?:[.!])?$");
    public static Integer chatTotal(String text){
        if(text==null)return null;
        String clean=clean(text).replaceAll("\\s+"," ").trim();
        Matcher match=AWARD_TOTAL.matcher(clean);
        if(!match.find()){match=CHAT_TOTAL.matcher(clean);if(!match.find())return null;}
        try{return Integer.valueOf(match.group(1).replace(",",""));}
        catch(NumberFormatException ignored){return null;}
    }
    private static final Pattern AWARD=Pattern.compile("(?i)^you (?:have )?(?:been )?(?:earned|awarded|received|gained) ([0-9][0-9,]*) (?:last man standing |lms |reward )?points?(?:[.!]|$)");
    public static Integer award(String text){
        if(text==null)return null;
        Matcher match=AWARD.matcher(clean(text).replaceAll("\\s+"," ").trim());
        if(!match.find())return null;
        try{int value=Integer.parseInt(match.group(1).replace(",",""));return value>=0&&value<=100?value:null;}
        catch(NumberFormatException ignored){return null;}
    }
}
