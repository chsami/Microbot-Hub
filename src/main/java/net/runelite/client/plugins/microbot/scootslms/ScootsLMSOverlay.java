package net.runelite.client.plugins.microbot.scootslms;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.*;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetInfo;
import net.runelite.client.ui.overlay.*;

/** Display-only chatbox companion. No mouse handlers or game input. */
public class ScootsLMSOverlay extends Overlay {
    private final Client client;
    private final Path statusPath = ScootsRuntime.root().resolve("runtime/status.json");
    private volatile JsonObject snapshot;
    private ScheduledExecutorService reader;
    @Inject public ScootsLMSOverlay(Client client){
        this.client=client;
        setPosition(OverlayPosition.DYNAMIC);
        setLayer(OverlayLayer.ABOVE_WIDGETS);
        setPriority(OverlayPriority.HIGH);
    }
    public void start(){
        stop();
        reader=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"lms-companion-status");t.setDaemon(true);return t;});
        reader.scheduleWithFixedDelay(()->{
            try{
                if(Files.size(statusPath)>16384)return;
                JsonObject data=new JsonParser().parse(new String(Files.readAllBytes(statusPath),StandardCharsets.UTF_8)).getAsJsonObject();
                if(data.get("version").getAsInt()==1 && data.get("process_id").getAsLong()==ProcessHandle.current().pid()
                        && data.get("model").isJsonObject())snapshot=data;
            }catch(Exception ignored){ /* Missing/partial status becomes offline, not a game failure. */ }
        },0,200,TimeUnit.MILLISECONDS);
    }
    public void stop(){if(reader!=null){reader.shutdownNow();reader=null;}snapshot=null;}
    JsonObject sceneModel(){
        JsonObject data=snapshot;if(data==null)return new JsonObject();
        long age=System.currentTimeMillis()-data.get("timestamp_ms").getAsLong();
        return age>=-250&&age<3000?data.getAsJsonObject("model"):new JsonObject();
    }
    @Override public Dimension render(Graphics2D graphics){
        Widget chat=client.getWidget(WidgetInfo.CHATBOX);
        if(chat==null||chat.isHidden())return null;
        Rectangle bounds=chat.getBounds();
        Widget input=client.getWidget(WidgetInfo.CHATBOX_FULL_INPUT);
        if(input==null||input.isHidden())input=client.getWidget(WidgetInfo.CHATBOX_INPUT);
        Rectangle panel=cardBounds(bounds,input!=null&&!input.isHidden()?input.getBounds():null);
        if(panel==null)return null;
        JsonObject data=snapshot,model=new JsonObject();
        boolean fresh=false;
        if(data!=null){
            long age=System.currentTimeMillis()-data.get("timestamp_ms").getAsLong();
            fresh=age>=-250&&age<3000;
            model=data.getAsJsonObject("model");
        }
        Graphics2D g=(Graphics2D)graphics.create();
        try{g.translate(panel.x,panel.y);drawCard(g,panel.width,panel.height,model,fresh);}finally{g.dispose();}
        return null;
    }
    static Rectangle cardBounds(Rectangle chat,Rectangle input){
        if(chat==null||chat.width<288||chat.height<120)return null;
        int bottom=chat.y+chat.height-4;
        if(input!=null&&input.width>0&&input.height>0)
            bottom=Math.min(chat.y+chat.height,Math.max(chat.y+116,input.y+input.height+2));
        // One full-width information panel also covers the username input row.
        return new Rectangle(chat.x+4,chat.y+4,chat.width-8,bottom-chat.y-4);
    }
    private static String value(JsonObject model,String key,String fallback){
        try{return model.get(key).getAsString();}catch(Exception ignored){return fallback;}
    }
    private static String fit(Graphics2D g,String text,int width){
        if(g.getFontMetrics().stringWidth(text)<=width)return text;
        while(text.length()>0&&g.getFontMetrics().stringWidth(text+"â€¦")>width)text=text.substring(0,text.length()-1);
        return text+"â€¦";
    }
    private static void label(Graphics2D g,String text,int x,int y,int width){g.drawString(fit(g,text,Math.max(0,width)),x,y);}
    public static void drawCard(Graphics2D g,int width,JsonObject model,boolean fresh){
        drawCard(g,width,112,model,fresh);
    }
    public static void drawCard(Graphics2D g,int width,int height,JsonObject model,boolean fresh){
        int extra=Math.max(0,height-112);
        Color teal=new Color(91,225,190),white=new Color(244,241,247),muted=new Color(164,170,190);
        Color ruby=new Color(237,68,108),gold=new Color(246,199,111);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0,0,new Color(53,19,39),width,height,new Color(13,22,39)));
        g.fillRoundRect(0,0,width,height,12,12);
        g.setPaint(new GradientPaint(0,0,ruby,width,0,new Color(108,101,235)));
        g.fillRoundRect(10,0,width-20,3,3,3);
        g.setColor(new Color(112,65,91));g.drawRoundRect(0,0,width-1,height-1,12,12);
        g.setFont(new Font("Segoe UI",Font.BOLD|Font.ITALIC,23));g.setColor(ruby);g.drawString("LMS",11,25);
        String status=fresh?value(model,"status","Waiting"):"Offline";
        Color statusColor="Running".equals(status)?teal:"Offline".equals(status)?muted:gold;
        int column=(width-24)/4;
        int statusX=78;
        int killsX=width>=400?184:166,pointsX=width>=400?292:242;
        {
            g.setColor(new Color(statusColor.getRed(),statusColor.getGreen(),statusColor.getBlue(),25));
            g.fillRoundRect(statusX,9,Math.min(83,column-8),19,19,19);
            g.setColor(statusColor);g.fillOval(statusX+7,16,5,5);
            g.setFont(new Font("Segoe UI",Font.BOLD,10));label(g,status,statusX+17,22,Math.min(60,column-27));
        }
        g.setFont(new Font("Segoe UI",Font.PLAIN,10));g.setColor(muted);
        label(g,"SESSION KILLS",killsX,15,pointsX-killsX-10);label(g,"POINTS",pointsX,15,width-pointsX-12);
        g.setFont(new Font("Segoe UI",Font.BOLD,13));g.setColor(gold);
        label(g,value(model,"kills","0"),killsX,29,pointsX-killsX-10);
        boolean stale=!fresh||"true".equals(value(model,"points_stale","false"));
        String points=value(model,"points","--");
        label(g,points+(stale&&!"--".equals(points)?"*":""),pointsX,29,width-pointsX-12);
        g.setColor(white);g.setFont(new Font("Segoe UI",Font.BOLD,13));
        label(g,fresh?value(model,"action","Waiting for a match"):"Start the controller to connect",12,47+extra/3,width-24);
        g.setFont(new Font("Segoe UI",Font.PLAIN,11));g.setColor(muted);
        int hpX=Math.min(240,width-124);
        label(g,fresh?value(model,"opponent","No opponent selected"):"Controller is not connected",12,63+extra/2,hpX-24);
        label(g,"Enemy HP  "+(fresh?value(model,"hp","--"):"--"),hpX,63+extra/2,width-hpX-12);
        if(fresh){
            g.setColor(new Color(219,215,232));
            String[] details={"Attack  "+value(model,"style","None"),"Protect  "+value(model,"prayer","None"),
                    "Food  "+value(model,"food","--"),"Special  "+value(model,"energy","--")};
            int x=12;
            for(String detail:details){
                int space=g.getFontMetrics().stringWidth(detail)+22;
                label(g,detail,x,80+extra,Math.min(space-8,width-x-12));x+=space;
                if(x>=width-24)break;
            }
        }
        double health=0;
        if(fresh)try{health=Math.max(0,Math.min(1,model.get("health").getAsDouble()));}catch(Exception ignored){}
        g.setColor(new Color(49,43,64));g.fillRoundRect(12,88+extra,width-24,4,4,4);
        g.setPaint(new GradientPaint(12,88,health>.4?new Color(166,91,232):ruby,width-12,88,health>.4?teal:gold));
        g.fillRoundRect(12,88+extra,(int)((width-24)*health),4,4,4);
        g.setFont(new Font("Segoe UI",Font.PLAIN,10));g.setColor(muted);label(g,"Scoots LMS Â· F8 pause",12,105+extra,145);
        String tickTiming=value(model,"tick_timing","");
        if(!tickTiming.isEmpty())label(g,tickTiming,168,105+extra,width-180);
        else if("--".equals(points))label(g,"Open Justine's shop to load points",150,105+extra,width-162);
        else if(stale)label(g,"* Last checked; open shop to refresh",150,105+extra,width-162);
    }
}
