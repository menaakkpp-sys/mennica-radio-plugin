package com.mennica.radio;

import com.google.gson.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import javax.inject.Inject;
import javax.swing.*;
import net.runelite.api.*;
import net.runelite.api.gameval.SpriteID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.ui.*;
import net.runelite.client.ui.overlay.*;
import okhttp3.*;

public class AnnouncementBoardManager {
    @Inject private Client client;
    @Inject private ClientThread clientThread;
    @Inject private ConfigManager settings;
    @Inject private MennicaRadioConfig config;
    @Inject private OkHttpClient http;
    @Inject private Gson gson;
    @Inject private OverlayManager overlays;
    @Inject private ClientToolbar toolbar;
    @Inject private SpriteManager sprites;
    @Inject private net.runelite.client.input.MouseManager mouseManager;
    @Inject private net.runelite.client.input.KeyManager keyManager;
    private ScheduledExecutorService executor;
    private Overlay overlay;
    private NavigationButton navigation;
    private net.runelite.client.input.MouseAdapter mouse;
    private net.runelite.client.input.MouseWheelListener wheel;
    private net.runelite.client.input.KeyListener keys;
    private volatile boolean open,running,loading,requestedOpen;
    private volatile long openedAt,retryAfter;
    private volatile String error="";
    private volatile java.util.List<JsonObject> events=Collections.emptyList();
    private volatile int page,scrollY,maxScroll;
    private volatile int boardX=-1,boardY=-1;
    private java.awt.Point dragOffset;
    private boolean captured;
    private Rectangle frame=new Rectangle(),header=new Rectangle(),contentArea=new Rectangle();
    private final Map<Rectangle,Runnable> hits=new LinkedHashMap<>();
    private final Map<Integer,BufferedImage> art=new ConcurrentHashMap<>();
    private static final ZoneId ZONE=ZoneId.of("Europe/Warsaw");
    private static final Color INK=new Color(42,25,11),RED=new Color(126,21,13),BLUE=new Color(26,42,128),PAPER=new Color(213,184,130);
    private String today(){return LocalDate.now(ZONE).toString();}
    public void start(){
        running=true;
        try{boardX=Integer.parseInt(settings.getConfiguration("mennica-radio","boardX"));boardY=Integer.parseInt(settings.getConfiguration("mennica-radio","boardY"));}catch(Exception ignored){}
        executor=Executors.newSingleThreadScheduledExecutor();
        for(int id:new int[]{SpriteID.LETTER,SpriteID.SCROLL_ICON,SpriteID.CloseButtons.PARCHMENT,SpriteID.CloseButtons.PARCHMENT_HOVERED,SpriteID.ScrollbarParchmentV2.UP,SpriteID.ScrollbarParchmentV2.DOWN,SpriteID.ScrollbarParchmentDraggerV2.TOP,SpriteID.ScrollbarParchmentDraggerV2.MIDDLE,SpriteID.ScrollbarParchmentDraggerV2.BOTTOM,SpriteID.ScrollbarParchmentDraggerV2.TRACK}){
            sprites.getSpriteAsync(id,0,image->{if(image!=null)art.put(id,image);});
        }
        overlay=new Overlay(){
            {setPosition(OverlayPosition.DYNAMIC);setLayer(OverlayLayer.ABOVE_WIDGETS);}
            @Override public Dimension render(Graphics2D g){return paintBoard(g);}
        };
        overlays.add(overlay);
        mouse=new net.runelite.client.input.MouseAdapter(){
            @Override public MouseEvent mousePressed(MouseEvent e){
                synchronized(hits){
                    if(e.getButton()!=MouseEvent.BUTTON1||!config.announcementBoardEnabled())return e;
                    captured=false;
                    for(Map.Entry<Rectangle,Runnable> h:hits.entrySet())if(h.getKey().contains(e.getPoint())){captured=true;e.consume();h.getValue().run();return e;}
                    if(open&&header.contains(e.getPoint())){dragOffset=new java.awt.Point(e.getX()-frame.x,e.getY()-frame.y);captured=true;e.consume();}
                    else if(open&&frame.contains(e.getPoint())){captured=true;e.consume();}
                }return e;
            }
            @Override public MouseEvent mouseDragged(MouseEvent e){if(dragOffset!=null){boardX=Math.max(0,e.getX()-dragOffset.x);boardY=Math.max(0,e.getY()-dragOffset.y);e.consume();}else if(captured)e.consume();return e;}
            @Override public MouseEvent mouseReleased(MouseEvent e){if(dragOffset!=null){dragOffset=null;settings.setConfiguration("mennica-radio","boardX",boardX);settings.setConfiguration("mennica-radio","boardY",boardY);}if(captured)e.consume();return e;}
            @Override public MouseEvent mouseClicked(MouseEvent e){if(captured){captured=false;e.consume();}return e;}
        };
        wheel=e->{synchronized(hits){if(open&&frame.contains(e.getPoint())){scroll(e.getWheelRotation()*42);e.consume();}}return e;};
        keys=new net.runelite.client.input.KeyListener(){
            public void keyPressed(KeyEvent e){if(open&&e.getKeyCode()==KeyEvent.VK_ESCAPE){close();e.consume();}}
            public void keyReleased(KeyEvent e){}
            public void keyTyped(KeyEvent e){}
        };
        mouseManager.registerMouseListener(mouse);mouseManager.registerMouseWheelListener(wheel);keyManager.registerKeyListener(keys);
        SwingUtilities.invokeLater(()->{
            if(!running)return;
            BufferedImage icon=new BufferedImage(24,24,BufferedImage.TYPE_INT_ARGB);
            Graphics2D g=icon.createGraphics();g.setColor(PAPER);g.fillRect(4,2,16,20);g.setColor(INK);for(int y=7;y<20;y+=4)g.drawLine(7,y,17,y);g.dispose();
            PluginPanel panel=new PluginPanel(){};
            JButton button=new JButton("Otworz tablice ogloszen");button.addActionListener(e->load(true));panel.add(button);
            navigation=NavigationButton.builder().tooltip("Tablica ogloszen").icon(icon).panel(panel).build();toolbar.addNavigation(navigation);
        });
        executor.scheduleWithFixedDelay(()->clientThread.invoke(()->{
            if(!running||!config.announcementBoardEnabled()||client.getGameState()!=GameState.LOGGED_IN){close();return;}
            if(config.announcementBoardDaily()&&!today().equals(settings.getConfiguration("mennica-radio","announcementBoardLastDay"))&&System.currentTimeMillis()>=retryAfter)load(false);
        }),2,5,TimeUnit.SECONDS);
    }
    private void close(){open=false;requestedOpen=false;}
    private synchronized void load(boolean manual){
        if(!running||!config.announcementBoardEnabled())return;
        if(manual){requestedOpen=true;openedAt=System.currentTimeMillis();open=true;}
        if(loading)return;
        loading=true;error="";
        executor.execute(()->{
            try(Response response=http.newCall(new Request.Builder().url("https://miednica.site/api/discord/calendar").build()).execute()){
                if(!response.isSuccessful()||response.body()==null)throw new IllegalStateException();
                JsonArray rows=gson.fromJson(response.body().string(),JsonObject.class).getAsJsonArray("events");
                java.util.List<JsonObject> result=new ArrayList<>();
                for(JsonElement e:rows){if(e.isJsonObject())result.add(e.getAsJsonObject());}
                result.sort(Comparator.comparing(e->value(e,"start")));
                clientThread.invoke(()->{
                    loading=false;
                    if(!running||!config.announcementBoardEnabled()||client.getGameState()!=GameState.LOGGED_IN)return;
                    events=Collections.unmodifiableList(result);page=0;scrollY=0;error="";
                    if(requestedOpen||(!manual&&(!result.isEmpty()||config.announcementBoardEmpty()))){openedAt=System.currentTimeMillis();open=true;}
                    if(!manual||open)settings.setConfiguration("mennica-radio","announcementBoardLastDay",today());
                    requestedOpen=false;
                });
            }catch(Exception e){loading=false;retryAfter=System.currentTimeMillis()+60000;if(requestedOpen){error="Nie udalo sie pobrac wydarzen.";requestedOpen=false;}}
        });
    }
    private String value(JsonObject e,String key){return e.has(key)&&!e.get(key).isJsonNull()?e.get(key).getAsString():"";}
    private void label(Graphics2D g,String s,int x,int y,Color color){g.setColor(color);g.drawString(s,x,y);}
    private void center(Graphics2D g,String s,int x,int w,int y,Color color){label(g,s,x+(w-g.getFontMetrics().stringWidth(s))/2,y,color);}
    private void sprite(Graphics2D g,int id,Rectangle r){BufferedImage a=art.get(id);if(a!=null)g.drawImage(a,r.x,r.y,r.width,r.height,null);}
    private void textButton(Graphics2D g,String s,Rectangle r,Runnable action){
        g.setColor(new Color(183,149,91));g.fillRect(r.x,r.y,r.width,r.height);
        g.setColor(new Color(109,79,39));g.drawRect(r.x,r.y,r.width-1,r.height-1);
        g.setColor(new Color(239,213,157));g.drawLine(r.x+1,r.y+1,r.x+r.width-2,r.y+1);
        center(g,s,r.x,r.width,r.y+(r.height+g.getFontMetrics().getAscent()-g.getFontMetrics().getDescent())/2,INK);
        hits.put(r,action);
    }
    private void spriteButton(Graphics2D g,int id,String fallback,Rectangle r,Runnable action){
        if(art.containsKey(id)){sprite(g,id,r);hits.put(r,action);}else textButton(g,fallback,r,action);
    }
    private java.util.List<String> wrap(Graphics2D g,String s,int width){
        java.util.List<String> lines=new ArrayList<>();
        for(String paragraph:s.replace("\r","").split("\n",-1)){
            String line="";
            for(String word:paragraph.split("\\s+")){
                if(word.isEmpty())continue;
                if(!line.isEmpty()&&g.getFontMetrics().stringWidth(line+" "+word)>width){lines.add(line);line="";}
                while(g.getFontMetrics().stringWidth(word)>width&&word.length()>1){
                    int n=word.length()-1;while(n>1&&g.getFontMetrics().stringWidth(word.substring(0,n))>width)n--;
                    if(!line.isEmpty()){lines.add(line);line="";}lines.add(word.substring(0,n));word=word.substring(n);
                }
                line=line.isEmpty()?word:line+" "+word;
            }lines.add(line);
        }return lines;
    }
    private void scroll(int delta){scrollY=Math.max(0,Math.min(maxScroll,scrollY+delta));}
    private void next(int delta){page=Math.max(0,Math.min(events.size()-1,page+delta));scrollY=0;}
    private void parchment(Graphics2D g,int x,int y,int w,int h){
        g.setColor(new Color(0,0,0,120));g.fillRect(x+4,y+4,w,h);
        BufferedImage paper=art.get(SpriteID.LETTER);
        if(paper!=null&&paper.getWidth()>70&&paper.getHeight()>70){g.drawImage(paper,x,y,w,h,null);}
        else {
            g.setColor(PAPER);g.fillRect(x,y,w,h);
            g.setColor(new Color(117,80,40));g.drawRect(x,y,w-1,h-1);g.drawRect(x+3,y+3,w-7,h-7);
            g.setColor(new Color(240,213,157));g.drawRect(x+5,y+5,w-11,h-11);
        }
    }
    private Dimension paintBoard(Graphics2D original){
        synchronized(hits){
            hits.clear();
            if(!config.announcementBoardEnabled()||client.getGameState()!=GameState.LOGGED_IN)return null;
            Graphics2D g=(Graphics2D)original.create();
            try{
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g.setFont(FontManager.getRunescapeSmallFont());
                Rectangle launcher=new Rectangle(12,12,100,26);
                if(!open){textButton(g,"Ogloszenia",launcher,()->load(true));return null;}
                int w=Math.min(512,client.getCanvasWidth()-30),h=Math.min(334,client.getCanvasHeight()-30);
                if(w<220||h<220)return null;
                int x=Math.max(0,Math.min(client.getCanvasWidth()-w,boardX<0?(client.getCanvasWidth()-w)/2:boardX)),y=Math.max(0,Math.min(client.getCanvasHeight()-h,boardY<0?(client.getCanvasHeight()-h)/2:boardY));
                frame=new Rectangle(x,y,w,h);header=new Rectangle(x,y,w,48);
                if(config.announcementBoardAnimation())g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,Math.max(0f,Math.min(1f,(System.currentTimeMillis()-openedAt)/180f))));
                parchment(g,x,y,w,h);
                g.setFont(FontManager.getRunescapeBoldFont());
                center(g,"Tablica ogloszen klanu",x,w,y+27,RED);
                spriteButton(g,SpriteID.CloseButtons.PARCHMENT,"X",new Rectangle(x+w-30,y+10,20,20),this::close);
                g.setFont(FontManager.getRunescapeFont());
                center(g,"Nadchodzace wydarzenia",x,w,y+44,INK);
                g.setColor(new Color(128,91,46));g.drawLine(x+19,y+51,x+w-19,y+51);
                java.util.List<JsonObject> rows=events;
                contentArea=new Rectangle(x+23,y+60,w-62,h-110);
                maxScroll=0;
                if(loading)center(g,"Pobieranie wydarzen...",x,w,y+85,INK);
                else if(!error.isEmpty()){center(g,error,x,w,y+85,RED);textButton(g,"Ponow",new Rectangle(x+w/2-45,y+98,90,25),()->load(true));}
                else if(rows.isEmpty())center(g,"Brak nadchodzacych wydarzen.",x,w,y+85,INK);
                else{
                    int index=Math.max(0,Math.min(page,rows.size()-1));JsonObject e=rows.get(index);
                    g.setFont(FontManager.getRunescapeBoldFont());
                    java.util.List<String> titles=wrap(g,value(e,"name"),contentArea.width-6);
                    g.setFont(FontManager.getRunescapeFont());
                    java.util.List<String> desc=wrap(g,value(e,"description").isEmpty()?"Brak opisu wydarzenia.":value(e,"description"),contentArea.width-6);
                    String date=value(e,"start");try{date=Instant.parse(date).atZone(ZONE).format(DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm"));}catch(Exception ignored){}
                    String interested=value(e,"interested");if(interested.isEmpty())interested="brak danych";
                    java.util.List<String> place=wrap(g,value(e,"location"),contentArea.width-6);
                    int total=titles.size()*18+58+desc.size()*16+(value(e,"location").isEmpty()?0:place.size()*16+8);
                    maxScroll=Math.max(0,total-contentArea.height);scroll(0);
                    Graphics2D body=(Graphics2D)g.create();body.clip(contentArea);
                    int yy=contentArea.y+15-scrollY;
                    body.setFont(FontManager.getRunescapeBoldFont());
                    for(String title:titles){center(body,title,contentArea.x,contentArea.width,yy,RED);yy+=18;}
                    body.setFont(FontManager.getRunescapeFont());center(body,"Data: "+date,contentArea.x,contentArea.width,yy+4,BLUE);yy+=21;
                    center(body,"Zainteresowani: "+interested,contentArea.x,contentArea.width,yy,INK);yy+=24;
                    if(!value(e,"location").isEmpty()){for(String p:place){label(body,p,contentArea.x+3,yy,BLUE);yy+=16;}yy+=8;}
                    for(String line:desc){label(body,line,contentArea.x+3,yy,INK);yy+=16;}body.dispose();
                    int sx=x+w-32,sy=contentArea.y,sh=contentArea.height;
                    sprite(g,SpriteID.ScrollbarParchmentDraggerV2.TRACK,new Rectangle(sx,sy+16,16,Math.max(1,sh-32)));
                    spriteButton(g,SpriteID.ScrollbarParchmentV2.UP,"^",new Rectangle(sx,sy,16,16),()->scroll(-48));
                    spriteButton(g,SpriteID.ScrollbarParchmentV2.DOWN,"v",new Rectangle(sx,sy+sh-16,16,16),()->scroll(48));
                    int track=Math.max(1,sh-32),thumb=Math.min(track,Math.max(16,track*contentArea.height/Math.max(contentArea.height,total)));
                    int ty=sy+16+(maxScroll==0?0:(track-thumb)*scrollY/maxScroll);
                    g.setColor(new Color(152,115,67));g.fillRect(sx+2,ty,12,thumb);
                    sprite(g,SpriteID.ScrollbarParchmentDraggerV2.MIDDLE,new Rectangle(sx,ty,16,thumb));
                    String url=value(e,"url");
                    if(url.matches("https://discord\\.com/events/[0-9]+/[0-9]+"))textButton(g,"Otworz Discord",new Rectangle(x+22,y+h-36,126,24),()->SwingUtilities.invokeLater(()->{try{Desktop.getDesktop().browse(java.net.URI.create(url));}catch(Exception ignored){}}));
                    textButton(g,"<",new Rectangle(x+w-121,y+h-36,28,24),()->next(-1));
                    center(g,(index+1)+" / "+rows.size(),x+w-90,53,y+h-20,INK);
                    textButton(g,">",new Rectangle(x+w-34,y+h-36,24,24),()->next(1));
                }
            }finally{g.dispose();}
            return null;
        }
    }
    public void stop(){running=false;close();if(executor!=null)executor.shutdownNow();if(overlay!=null)overlays.remove(overlay);if(mouse!=null)mouseManager.unregisterMouseListener(mouse);if(wheel!=null)mouseManager.unregisterMouseWheelListener(wheel);if(keys!=null)keyManager.unregisterKeyListener(keys);SwingUtilities.invokeLater(()->{if(navigation!=null)toolbar.removeNavigation(navigation);});}
}
