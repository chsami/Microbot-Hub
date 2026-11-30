package net.runelite.client.plugins.microbot.scootslms;
import java.awt.*;
import java.util.*;
import java.util.function.Supplier;
import javax.inject.Inject;
import com.google.gson.*;
import net.runelite.api.*;
import net.runelite.api.coords.*;
import net.runelite.client.ui.overlay.*;
/** Display-only scene diagnostics. Green is geometric cover, not a movement command. */
public final class OpponentTileOverlay extends Overlay {
 private final Client client;private Supplier<Player> target=()->null;
 private Supplier<JsonObject> scene=()->new JsonObject(),labels=()->new JsonObject();
 @Inject public OpponentTileOverlay(Client client){this.client=client;setPosition(OverlayPosition.DYNAMIC);setLayer(OverlayLayer.ABOVE_SCENE);}
 void target(Supplier<Player> supplier){target=supplier;}
 void scene(Supplier<JsonObject> supplier,Supplier<JsonObject> model){scene=supplier;labels=model;}
 private void tile(Graphics2D g,LocalPoint at,Color color,boolean fill){
  if(at==null)return;Polygon poly=Perspective.getCanvasTilePoly(client,at);if(poly==null)return;
  if(fill){g.setColor(new Color(color.getRed(),color.getGreen(),color.getBlue(),40));g.fillPolygon(poly);}
  g.setColor(color);g.setStroke(new BasicStroke(2f));g.drawPolygon(poly);
 }
 private void text(Graphics2D g,String value,net.runelite.api.Point at,Color color){
  if(at==null)return;int x=at.getX()-g.getFontMetrics().stringWidth(value)/2,y=at.getY();
  g.setColor(Color.BLACK);g.drawString(value,x+1,y+1);g.setColor(color);g.drawString(value,x,y);
 }
 private LocalPoint local(JsonObject row){
  if(row==null||row.get("plane").getAsInt()!=client.getPlane())return null;
  return LocalPoint.fromWorld(client.getLocalPlayer().getWorldView(),new WorldPoint(row.get("world_x").getAsInt(),row.get("world_y").getAsInt(),row.get("plane").getAsInt()));
 }
 @Override public Dimension render(Graphics2D graphics){
  Player own=client.getLocalPlayer();if(own==null||own.getLocalLocation()==null)return null;
  Graphics2D g=(Graphics2D)graphics.create();
  try{
   Player p=target.get();
   JsonObject data=scene.get();
   boolean live=p!=null&&p.getName()!=null&&!p.isDead()&&p.getHealthRatio()!=0&&p.getLocalLocation()!=null&&client.getPlayers().stream().anyMatch(actor->actor==p);
   if(live&&data.has("name")&&p.getName().equals(data.get("name").getAsString())&&data.has("los_cover_pairs")){
    Set<String> marked=new HashSet<>();
    for(JsonElement element:data.getAsJsonArray("los_cover_pairs")){
     JsonObject cover=element.getAsJsonObject().getAsJsonObject("cover");if(cover==null)continue;
     WorldPoint point=new WorldPoint(cover.get("world_x").getAsInt(),cover.get("world_y").getAsInt(),cover.get("plane").getAsInt());
     if(own.getWorldLocation().distanceTo(point)>8||!marked.add(point.toString()))continue;
     tile(g,local(cover),new Color(45,235,100),true);if(marked.size()>=16)break;
    }
   }
   tile(g,own.getLocalLocation(),new Color(55,140,255),true);
   if(live){
    tile(g,p.getLocalLocation(),new Color(255,35,35),!own.getWorldLocation().equals(p.getWorldLocation()));
    String label=p.getName()+" | "+own.getWorldLocation().distanceTo(p.getWorldLocation())+" tiles";
    text(g,label,p.getCanvasTextLocation(g,label,45),Color.WHITE);
   }
   JsonObject model=labels.get();Map<String,Integer> stack=new HashMap<>();
   if(data.has("lms_match_active")&&data.get("lms_match_active").getAsBoolean()&&model.has("overlay_upgrades"))for(JsonElement element:model.getAsJsonArray("overlay_upgrades")){
    JsonObject row=element.getAsJsonObject();LocalPoint point=local(row);if(point==null)continue;
    String key=row.get("world_x")+":"+row.get("world_y");int offset=stack.merge(key,1,Integer::sum);
    net.runelite.api.Point at=Perspective.localToCanvas(client,point,client.getPlane(),20);
    if(at!=null)at=new net.runelite.api.Point(at.getX(),at.getY()-14*(offset-1));
    text(g,"+ "+row.get("name").getAsString()+" ["+row.get("distance").getAsInt()+"]",at,new Color(255,220,90));
   }
  }catch(RuntimeException ignored){/* Stale projection must not interrupt the client. */}finally{g.dispose();}
  return null;
 }
}
