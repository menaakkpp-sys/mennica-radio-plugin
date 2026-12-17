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
import net.runelite.client.config.ConfigManager;
import net.runelite.client.ui.*;
import net.runelite.client.ui.overlay.*;
import okhttp3.*;

public class AnnouncementBoardManager {
    @Inject private Client client;
    @Inject private ConfigManager settings;
    @Inject private MennicaRadioConfig config;
    @Inject private OkHttpClient http;
    @Inject private Gson gson;
    @Inject private OverlayManager overlays;
    @Inject private ClientToolbar toolbar;
    @Inject private net.runelite.client.input.MouseManager mouseManager;
    @Inject private net.runelite.client.input.KeyManager keyManager;
    private ScheduledExecutorService executor;
    private Overlay overlay;
    private NavigationButton navigation;
    private net.runelite.client.input.MouseAdapter mouse;
    private net.runelite.client.input.KeyListener keys;
    private volatile boolean open, running, loading, manual;
    private volatile long openedAt;
    private volatile String error="";
    private volatile java.util.List<JsonObject> events=Collections.emptyList();
    private volatile int page;
    private int boardX=-1,boardY=-1;
    private java.awt.Point dragOffset;
    private Rectangle header=new Rectangle(), frame=new Rectangle();
    private final Map<Rectangle,Runnable> hits=new LinkedHashMap<>();
    private static final ZoneId ZONE=ZoneId.of("Europe/Warsaw");
    private static final Color GOLD=new Color(232,189,101), PAPER=new Color(48,39,28), INK=new Color(238,220,183);
    private String today(){return LocalDate.now(ZONE).toString();}
    public void start(){
        running=true;
        try{boardX=Integer.parseInt(settings.getConfiguration("mennica-radio","boardX"));boardY=Integer.parseInt(settings.getConfiguration("mennica-radio","boardY"));}catch(Exception ignored){}
        executor=Executors.newSingleThreadScheduledExecutor();
        overlay=new Overlay(){
            {setPosition(OverlayPosition.DYNAMIC);setLayer(OverlayLayer.ABOVE_WIDGETS);}
            @Override public Dimension render(Graphics2D g){return paintBoard(g);}
        };
        overlays.add(overlay);
        mouse=new net.runelite.client.input.MouseAdapter(){
            @Override public MouseEvent mousePressed(MouseEvent e){
                synchronized(hits){if(e.getButton()!=1)return e;for(Map.Entry<Rectangle,Runnable> h:hits.entrySet())if(h.getKey().contains(e.getPoint())){e.consume();h.getValue().run();return e;}if(open&&header.contains(e.getPoint())){dragOffset=new java.awt.Point(e.getX()-frame.x,e.getY()-frame.y);e.consume();}else if(open&&frame.contains(e.getPoint()))e.consume();}
                return e;
            }
            @Override public MouseEvent mouseDragged(MouseEvent e){if(dragOffset!=null){boardX=Math.max(0,e.getX()-dragOffset.x);boardY=Math.max(0,e.getY()-dragOffset.y);e.consume();}return e;}
            @Override public MouseEvent mouseReleased(MouseEvent e){if(dragOffset!=null){dragOffset=null;settings.setConfiguration("mennica-radio","boardX",boardX);settings.setConfiguration("mennica-radio","boardY",boardY);e.consume();}return e;}
        };
        keys=new net.runelite.client.input.KeyListener(){
            public void keyPressed(KeyEvent e){if(open&&e.getKeyCode()==KeyEvent.VK_ESCAPE){open=false;e.consume();}}
            public void keyReleased(KeyEvent e){}
            public void keyTyped(KeyEvent e){}
        };
        mouseManager.registerMouseListener(mouse);keyManager.registerKeyListener(keys);
        SwingUtilities.invokeLater(()->{
            if(!running)return;
            BufferedImage icon=new BufferedImage(24,24,BufferedImage.TYPE_INT_ARGB);
            Graphics2D g=icon.createGraphics();g.setColor(GOLD);g.fillRoundRect(4,2,16,20,3,3);g.setColor(PAPER);for(int y=7;y<20;y+=4)g.drawLine(7,y,17,y);g.dispose();
            PluginPanel panel=new PluginPanel(){};
            JButton button=new JButton("Otworz tablice ogloszen");button.addActionListener(e->load(true));panel.add(button);
            navigation=NavigationButton.builder().tooltip("Tablica ogloszen").icon(icon).panel(panel).build();toolbar.addNavigation(navigation);
        });
        executor.scheduleWithFixedDelay(()->{
            if(!running||!config.announcementBoardEnabled()||client.getGameState()!=GameState.LOGGED_IN){open=false;return;}
            if(config.announcementBoardDaily()&&!today().equals(settings.getConfiguration("mennica-radio","announcementBoardLastDay")))load(false);
        },2,5,TimeUnit.SECONDS);
    }
    private synchronized void load(boolean requested){
        if(!running||!config.announcementBoardEnabled()||loading)return;
        loading=true;manual=requested;
        executor.execute(()->{
            try(Response response=http.newCall(new Request.Builder().url("https://miednica.site/api/discord/calendar").build()).execute()){
                if(!response.isSuccessful()||response.body()==null)throw new IllegalStateException();
                JsonArray rows=gson.fromJson(response.body().string(),JsonObject.class).getAsJsonArray("events");
                java.util.List<JsonObject> result=new ArrayList<>();
                for(JsonElement e:rows)result.add(e.getAsJsonObject());
                result.sort(Comparator.comparing(e->e.get("start").getAsString()));
                events=result;error="";page=0;
                if(running&&(requested||!result.isEmpty()||config.announcementBoardEmpty())){
                    openedAt=System.currentTimeMillis();open=true;
                }
                settings.setConfiguration("mennica-radio","announcementBoardLastDay",today());
            }catch(Exception e){if(requested){error="Nie udalo sie pobrac wydarzen.";openedAt=System.currentTimeMillis();open=true;}}
            finally{loading=false;}
        });
    }
    private String value(JsonObject e,String key){return e.has(key)&&!e.get(key).isJsonNull()?e.get(key).getAsString():"";}
    private void label(Graphics2D g,String s,int x,int y,Color color){g.setColor(color);g.drawString(s,x,y);}
    private void button(Graphics2D g,String s,Rectangle r,Runnable action){g.setColor(new Color(82,67,41));g.fillRoundRect(r.x,r.y,r.width,r.height,6,6);g.setColor(GOLD);g.drawRoundRect(r.x,r.y,r.width,r.height,6,6);label(g,s,r.x+(r.width-g.getFontMetrics().stringWidth(s))/2,r.y+17,INK);hits.put(r,action);}
    private int wrap(Graphics2D g,String s,int x,int y,int width,int max){
        String line="";int count=0;
        for(String word:s.replaceAll("\\s+"," ").split(" ")){
            String next=line.isEmpty()?word:line+" "+word;
            if(g.getFontMetrics().stringWidth(next)>width&&!line.isEmpty()){label(g,line,x,y,INK);y+=17;if(++count>=max)return y;line=word;}else line=next;
        }
        if(!line.isEmpty()){while(g.getFontMetrics().stringWidth(line)>width&&line.length()>1)line=line.substring(0,line.length()-1);label(g,line,x,y,INK);y+=17;}return y;
    }
    private Dimension paintBoard(Graphics2D original){
        synchronized(hits){
            hits.clear();
            if(!config.announcementBoardEnabled()||client.getGameState()!=GameState.LOGGED_IN)return null;
            Graphics2D g=(Graphics2D)original.create();
            try{
                g.setFont(new Font("SansSerif",Font.BOLD,12));
                button(g,"Ogloszenia",new Rectangle(12,12,100,26),()->{if(open)open=false;else load(true);});
                if(!open)return null;
                int w=Math.min(540,client.getCanvasWidth()-30),h=Math.min(360,client.getCanvasHeight()-30);
                if(w<220||h<220)return null;
                int x=Math.max(0,Math.min(client.getCanvasWidth()-w,boardX<0?(client.getCanvasWidth()-w)/2:boardX)),y=Math.max(0,Math.min(client.getCanvasHeight()-h,boardY<0?(client.getCanvasHeight()-h)/2:boardY));
                frame=new Rectangle(x,y,w,h);header=new Rectangle(x,y,w,62);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                if(config.announcementBoardAnimation())g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER,Math.min(1f,(System.currentTimeMillis()-openedAt)/250f)));
                g.setColor(new Color(0,0,0,140));g.fillRoundRect(x+5,y+6,w,h,12,12);g.setPaint(new GradientPaint(x,y,new Color(72,55,34),x,y+h,new Color(28,24,19)));g.fillRoundRect(x,y,w,h,10,10);g.setColor(GOLD);g.drawRoundRect(x,y,w,h,10,10);g.drawRect(x+5,y+5,w-10,h-10);
                g.setColor(new Color(23,19,14));g.fillRoundRect(x+9,y+9,w-18,52,8,8);
                g.setFont(new Font("Serif",Font.BOLD,23));String title="TABLICA OGLOSZEN";label(g,title,x+(w-g.getFontMetrics().stringWidth(title))/2,y+32,GOLD);
                g.setFont(new Font("SansSerif",Font.PLAIN,12));button(g,"X",new Rectangle(x+w-34,y+10,24,24),()->open=false);
                label(g,"KLAN POLSKA  |  NADCHODZACE WYDARZENIA",x+18,y+54,GOLD);g.drawLine(x+18,y+62,x+w-18,y+62);
                java.util.List<JsonObject> rows=events;
                if(!error.isEmpty())label(g,error,x+18,y+90,INK);
                else if(rows.isEmpty())label(g,"Brak nadchodzacych wydarzen.",x+18,y+90,INK);
                else{
                    g.setColor(new Color(22,19,15,180));g.fillRoundRect(x+12,y+70,w-24,h-145,8,8);g.setColor(new Color(125,99,58));g.drawRoundRect(x+12,y+70,w-24,h-145,8,8);
                    int index=Math.max(0,Math.min(page,rows.size()-1));JsonObject e=rows.get(index);
                    g.setFont(new Font("Serif",Font.BOLD,17));int yy=wrap(g,value(e,"name"),x+18,y+86,w-36,2);
                    g.setFont(new Font("SansSerif",Font.PLAIN,12));
                    String date=value(e,"start");try{date=Instant.parse(date).atZone(ZONE).format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"));}catch(Exception ignored){}
                    label(g,date,x+18,yy+5,GOLD);yy+=24;
                    label(g,"Zainteresowani: "+value(e,"interested"),x+18,yy,new Color(143,187,114));yy+=20;
                    wrap(g,value(e,"description"),x+18,yy,w-36,Math.max(1,(h-100-(yy-y))/17));
                    String url=value(e,"url");if(url.matches("https://discord\\.com/events/[0-9]+/[0-9]+"))button(g,"Discord",new Rectangle(x+18,y+h-65,90,25),()->{try{Desktop.getDesktop().browse(java.net.URI.create(url));}catch(Exception ignored){}});
                    button(g,"<",new Rectangle(x+w-110,y+h-65,28,25),()->page=Math.max(0,page-1));
                    label(g,(index+1)+"/"+rows.size(),x+w-77,y+h-48,INK);
                    button(g,">",new Rectangle(x+w-43,y+h-65,28,25),()->page=Math.min(rows.size()-1,page+1));
                }
                button(g,"Zamknij",new Rectangle(x+w/2-55,y+h-33,110,25),()->open=false);
            }finally{g.dispose();}
            return null;
        }
    }
    public void stop(){running=false;open=false;if(executor!=null)executor.shutdownNow();if(overlay!=null)overlays.remove(overlay);if(mouse!=null)mouseManager.unregisterMouseListener(mouse);if(keys!=null)keyManager.unregisterKeyListener(keys);SwingUtilities.invokeLater(()->{if(navigation!=null)toolbar.removeNavigation(navigation);});}
}
