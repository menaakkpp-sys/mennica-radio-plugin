package com.mennica.radio;

import com.google.gson.*;
import java.awt.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import javax.inject.Inject;
import javax.swing.*;
import net.runelite.api.*;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.ui.*;
import okhttp3.*;

public class PartyFinderManager {
    @Inject private Client client;
    @Inject private ClientThread clientThread;
    @Inject private ConfigManager configManager;
    @Inject private ClientToolbar toolbar;
    @Inject private OkHttpClient http;
    @Inject private Gson gson;
    @Inject private MennicaRadioConfig config;
    @Inject private net.runelite.client.ui.overlay.OverlayManager overlays;
    @Inject private net.runelite.client.input.MouseManager mouseManager;
    private net.runelite.client.ui.overlay.Overlay buttons;
    private net.runelite.client.input.MouseAdapter mouse;
    private final Map<Rectangle,String> hitboxes = new LinkedHashMap<>();
    private String pressed;
    private ScheduledExecutorService executor;
    private NavigationButton navigation;
    private PluginPanel panel;
    private JPanel list;
    private JLabel status;
    private String token;
    private volatile int world;
    private volatile boolean wasLoggedIn;
    private volatile String lastName;
    private String rendered="";
    private String testToken;
    private final Map<Integer,String> testParties=new ConcurrentHashMap<>();
    private final Map<String,MessageNode> testMessages=new HashMap<>();
    private final Map<String,String> testPrevious=new HashMap<>();
    private volatile boolean running;
    private final Set<String> hidden = new HashSet<>();
    private final Map<String,Long> reminders = new HashMap<>();
    private final Map<String,MessageNode> messages = new HashMap<>();
    private final Map<String,String> previous = new HashMap<>();
    private final Map<String,String> active = new HashMap<>();

    public void start() {
        token = configManager.getConfiguration("mennica-radio","partyFinderToken");
        if (token == null || !token.matches("[A-Za-z0-9_-]{40,60}")) {
            byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
            token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            configManager.setConfiguration("mennica-radio","partyFinderToken",token);
        }
        testToken=configManager.getConfiguration("mennica-radio","partyFinderTestToken");
        if(testToken==null || !testToken.matches("[A-Za-z0-9_-]{40,60}")) {
            byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);
            testToken=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            configManager.setConfiguration("mennica-radio","partyFinderTestToken",testToken);
        }
        running = true;
        buttons = new net.runelite.client.ui.overlay.Overlay() {
            { setPosition(net.runelite.client.ui.overlay.OverlayPosition.DYNAMIC); setLayer(net.runelite.client.ui.overlay.OverlayLayer.ABOVE_WIDGETS); }
            @Override public Dimension render(Graphics2D g) {
                synchronized(hitboxes) {
                    hitboxes.clear();
                    if(!running || !config.partyFinderEnabled()) return null;
                    net.runelite.api.widgets.Widget scroll=client.getWidget(net.runelite.api.gameval.InterfaceID.Chatbox.SCROLLAREA);
                    if(scroll==null || scroll.isHidden()) return null;
                    net.runelite.api.widgets.Widget[] children=scroll.getDynamicChildren();
                    if(children==null) return null;
                    Rectangle clip=scroll.getBounds();
                    for(net.runelite.api.widgets.Widget w:children) {
                        if(w==null || w.isHidden() || w.getText()==null) continue;
                        String raw=net.runelite.client.util.Text.removeTags(w.getText());
                        String id=active.get(raw);
                        String matched=raw;
                        if(id==null) {
                            for(Map.Entry<String,String> entry:active.entrySet()) {
                                if(raw.endsWith(entry.getKey()) && raw.substring(0,raw.length()-entry.getKey().length()).contains("]")) {
                                    id=entry.getValue();matched=entry.getKey();break;
                                }
                            }
                        }
                        if(id==null || hidden.contains(id)) continue;
                        Rectangle b=w.getBounds();
                        int x=-1;
                        int clan=raw.toLowerCase(java.util.Locale.ROOT).indexOf("[polska]");
                        if(clan>=0 && clan<raw.length()-matched.length()) {
                            x=b.x+g.getFontMetrics().stringWidth(raw.substring(0,clan));
                        }
                        if(x<0) for(net.runelite.api.widgets.Widget channel:children) {
                            if(channel==null || channel.getText()==null || channel.isHidden()) continue;
                            String label=net.runelite.client.util.Text.removeTags(channel.getText()).trim();
                            Rectangle cb=channel.getBounds();
                            int pos=label.toLowerCase(java.util.Locale.ROOT).indexOf("[polska]");
                            if(pos>=0 && Math.abs(cb.y-b.y)<=5 && cb.x<=b.x && channel!=w) {
                                int candidate=cb.x+g.getFontMetrics().stringWidth(label.substring(0,pos));
                                if(candidate+35<=b.x+2){x=candidate;break;}
                            }
                        }
                        if(x>=0) drawButtons(g,clip,x,b.y,id);
                        if(config.partyFinderTestMode()) {
                            int end=b.x+g.getFontMetrics().stringWidth(raw)+4;
                            int y=b.y;
                            if(end+35>clip.x+clip.width) {end=clip.x+clip.width-36;y=b.y+Math.max(0,b.height-15);}
                            drawButtons(g,clip,end,y,id);
                        }
                    }
                }
                return null;
            }
        };
        overlays.add(buttons);
        mouse=new net.runelite.client.input.MouseAdapter() {
            private String hit(java.awt.event.MouseEvent e) {
                synchronized(hitboxes) { for(Map.Entry<Rectangle,String> h:hitboxes.entrySet()) if(h.getKey().contains(e.getPoint())) return h.getValue(); }
                return null;
            }
            @Override public java.awt.event.MouseEvent mousePressed(java.awt.event.MouseEvent e) {
                if(e.getButton()==1 && (pressed=hit(e))!=null) e.consume(); return e;
            }
            @Override public java.awt.event.MouseEvent mouseReleased(java.awt.event.MouseEvent e) {
                if(pressed!=null) {String action=pressed;pressed=null;e.consume();if(action.equals(hit(e))) {String id=action.substring(5);if(action.startsWith("join:")) {if(id.startsWith("test:")) submit("testJoin",id.substring(5),"",0);else submit("join",id,"",0);}else hide(id);}} return e;
            }
            @Override public java.awt.event.MouseEvent mouseClicked(java.awt.event.MouseEvent e) {if(hit(e)!=null)e.consume();return e;}
        };
        mouseManager.registerMouseListener(mouse);
        executor = Executors.newSingleThreadScheduledExecutor();
        SwingUtilities.invokeLater(() -> {
            if (!running) return;
            panel = new PluginPanel() {};
            panel.setLayout(new BorderLayout());
            JPanel top = new JPanel(new GridLayout(0,1,3,3));
            top.setBorder(BorderFactory.createEmptyBorder(10,8,10,8)); JLabel title=new JLabel("PARTY FINDER");title.setFont(title.getFont().deriveFont(Font.BOLD,18f));top.add(title);
            JTextField activity = new JTextField();
            top.add(new JLabel("Aktywnosc")); top.add(activity);
            JSpinner capacity = new JSpinner(new SpinnerNumberModel(5,2,100,1));
            top.add(new JLabel("Maksymalna liczba graczy")); top.add(capacity);
            JButton create = new JButton("Rozpocznij rekrutacje");
            create.addActionListener(e -> submit("create","",activity.getText(),(Integer)capacity.getValue()));
            create.setBackground(new Color(56,107,64));create.setForeground(Color.WHITE);create.setPreferredSize(new Dimension(180,32));top.add(create);
            status = new JLabel("Wlacz Party Finder w ustawieniach");
            top.add(status); panel.add(top,BorderLayout.NORTH);
            list = new JPanel(); list.setLayout(new BoxLayout(list,BoxLayout.Y_AXIS));
            panel.add(new JScrollPane(list),BorderLayout.CENTER);
            java.awt.image.BufferedImage icon = new java.awt.image.BufferedImage(24,24,java.awt.image.BufferedImage.TYPE_INT_ARGB);
            Graphics2D g=icon.createGraphics(); g.setColor(Color.ORANGE); g.fillOval(3,3,8,8); g.fillOval(13,3,8,8); g.fillRoundRect(2,12,20,10,5,5); g.dispose();
            navigation = NavigationButton.builder().tooltip("Party Finder").icon(icon).panel(panel).build();
            toolbar.addNavigation(navigation);
        });
        executor.scheduleWithFixedDelay(() -> submit("list","","",0),2,5,TimeUnit.SECONDS);
    }
    private void drawButtons(Graphics2D g,Rectangle clip,int x,int y,String id) {
        Rectangle yes=new Rectangle(x,y,17,15),no=new Rectangle(x+18,y,17,15);
        if(!clip.contains(yes)||!clip.contains(no)) return;
        g.setColor(new Color(20,25,20));g.fill(yes);g.fill(no);
        g.setColor(Color.GREEN);g.drawLine(x+3,y+7,x+7,y+11);g.drawLine(x+7,y+11,x+13,y+3);
        g.setColor(Color.RED);g.drawLine(x+21,y+3,x+31,y+12);g.drawLine(x+31,y+3,x+21,y+12);
        hitboxes.put(yes,"join:"+id);hitboxes.put(no,"hide:"+id);
    }
    public void stop() {
        running=false;
        if(buttons!=null) overlays.remove(buttons);
        if(mouse!=null) mouseManager.unregisterMouseListener(mouse);
        synchronized(hitboxes){hitboxes.clear();}
        if(executor!=null) executor.shutdownNow();
        SwingUtilities.invokeLater(() -> { if(navigation!=null) toolbar.removeNavigation(navigation); });
        clientThread.invoke(() -> {hidden.clear(); reminders.clear(); messages.clear(); previous.clear(); active.clear();});
    }
    private void submit(String action,String id,String activity,int capacity) {
        if(!running || !config.partyFinderEnabled()) return;
        clientThread.invoke(() -> {
            if(!running) return;
            if(client.getGameState()!=GameState.LOGGED_IN || client.getLocalPlayer()==null) {
                if(wasLoggedIn && client.getGameState()!=GameState.HOPPING && client.getGameState()!=GameState.LOADING) {
                    wasLoggedIn=false;
                    if(lastName!=null && executor!=null && !executor.isShutdown()) executor.execute(() -> request("cancel","","",0,lastName));
                    active.clear();
                }
                return;
            }
            wasLoggedIn=true;world=client.getWorld();
            String name=client.getLocalPlayer().getName();lastName=name;
            if(name==null || executor==null || executor.isShutdown()) return;
            executor.execute(() -> request(action,id,activity,capacity,name));
        });
    }
    private void request(String action,String id,String activity,int capacity,String name) {
        if(!running || !config.partyFinderEnabled()) return;
        JsonObject body=new JsonObject(); boolean test=action.equals("testJoin")||action.equals("testLeave");
        if(test && action.equals("testJoin") && !config.partyFinderTestMode()) return;
        int slot=0;
        if(test) {
            for(int i=1;i<=5;i++) if(action.equals("testJoin")?!testParties.containsKey(i):id.equals(testParties.get(i))) {slot=i;break;}
            if(slot==0)return;
        }
        String session=test?java.util.UUID.nameUUIDFromBytes((testToken+":"+slot).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString().replace("-","")+testToken.substring(0,12):token;
        body.addProperty("token",session); body.addProperty("action",action.equals("testJoin")?"join":action.equals("testLeave")?"leave":action);
        body.addProperty("world",world);body.addProperty("id",id); body.addProperty("activity",activity); body.addProperty("capacity",capacity); body.addProperty("name",test?"Testowy"+slot:name);
        Request req=new Request.Builder().url("https://miednica.site/api/party-finder").post(RequestBody.create(MediaType.parse("application/json"),gson.toJson(body))).build();
        try(Response response=http.newCall(req).execute()) {
            if(!running) return;
            if(!response.isSuccessful() || response.body()==null) { showStatus("Blad API: "+response.code()); return; }
            if(test) {if(action.equals("testJoin"))testParties.put(slot,id);else testParties.remove(slot);submit("list","","",0);return;}
            if(!config.partyFinderTestMode()) for(String party:new ArrayList<>(testParties.values())) submit("testLeave",party,"",0);
            JsonArray parties=gson.fromJson(response.body().string(),JsonObject.class).getAsJsonArray("parties");
            if(parties==null) return;
            clientThread.invoke(() -> {if(running && config.partyFinderEnabled()) announce(parties);});
            SwingUtilities.invokeLater(() -> {if(running) render(parties);});
        } catch(Exception e) {showStatus("Brak polaczenia z Party Finder");}
    }
    private void showStatus(String s) {SwingUtilities.invokeLater(() -> {if(status!=null) status.setText(s);});}
    private String line(JsonObject p) {
        return p.get("organizer").getAsString()+" organizuje ekipe na "+p.get("activity").getAsString()+" ["+p.getAsJsonArray("members").size()+"/"+p.get("capacity").getAsInt()+"]";
    }
    private void announce(JsonArray parties) {
        if(client.getGameState()!=GameState.LOGGED_IN) return;
        long now=System.currentTimeMillis(); active.clear();
        for(JsonElement element:parties) {
            JsonObject p=element.getAsJsonObject(); String id=p.get("id").getAsString();
            String text=line(p);
            if(config.partyFinderTestMode() && p.get("owned").getAsBoolean()) {
                String testId="test:"+id;
                String testText=text+" ";
                if(!hidden.contains(testId) && p.getAsJsonArray("members").size()<p.get("capacity").getAsInt() && testParties.size()<5) active.put(testText,testId);
                if(!hidden.contains(testId)) {
                    MessageNode old=testMessages.get(id);
                    if(old==null || now-reminders.getOrDefault(testId,0L)>=Math.max(5,config.partyFinderReminderSeconds())*1000L) {
                        testMessages.put(id,client.addChatMessage(ChatMessageType.CLAN_MESSAGE,"",testText,""));
                        testPrevious.put(id,testText);reminders.put(testId,now);
                    } else if(Objects.equals(old.getValue(),testPrevious.get(id))) {
                        old.setValue(testText);old.setRuneLiteFormatMessage(null);testPrevious.put(id,testText);client.refreshChat();
                    }
                }
            }
            if(hidden.contains(id)) continue;
            boolean member=p.get("joined").getAsBoolean()||p.get("owned").getAsBoolean();
            boolean full=p.getAsJsonArray("members").size()>=p.get("capacity").getAsInt();
            if(member||full) {if(!text.equals(previous.get(id))) {client.addChatMessage(ChatMessageType.CLAN_MESSAGE,"",text,"");previous.put(id,text);} continue;}
            if(!p.get("joined").getAsBoolean()) active.put(text,id);
            if(!text.equals(previous.get(id)) || now-reminders.getOrDefault(id,0L)>=Math.max(5,config.partyFinderReminderSeconds())*1000L) {
                messages.put(id,client.addChatMessage(ChatMessageType.CLAN_MESSAGE,"",text,"")); reminders.put(id,now); previous.put(id,text);
            } else if(!text.equals(previous.get(id)) && messages.containsKey(id)) {
                MessageNode node=messages.get(id);
                if(previous.get(id).equals(node.getValue())) {node.setValue(text);node.setRuneLiteFormatMessage(null);client.refreshChat();}
                previous.put(id,text);
            }
        }
        Set<String> ids=new HashSet<>(); for(JsonElement e:parties) {String id=e.getAsJsonObject().get("id").getAsString();ids.add(id);ids.add("test:"+id);} reminders.keySet().retainAll(ids); messages.keySet().retainAll(ids); previous.keySet().retainAll(ids); hidden.retainAll(ids);
    }
    public void addMenu(String text) {
        String id=active.get(text); if(id==null || hidden.contains(id)) return;
        client.createMenuEntry(-1).setOption("Dolacz do ekipy").setType(MenuAction.RUNELITE).onClick(e -> submit("join",id,"",0));
        client.createMenuEntry(-1).setOption("Ukryj ogloszenie").setType(MenuAction.RUNELITE).onClick(e -> hide(id));
    }
    private void hide(String id) {clientThread.invoke(() -> {hidden.add(id); MessageNode n=id.startsWith("test:")?testMessages.remove(id.substring(5)):messages.remove(id); if(n!=null && Objects.equals(n.getValue(),id.startsWith("test:")?testPrevious.get(id.substring(5)):previous.get(id))) {n.setValue("");n.setRuneLiteFormatMessage(null);client.refreshChat();}});}
    private void render(JsonArray parties) {
        if(list==null) return;
        String snapshot=parties.toString().replaceAll("\\\"expires\\\":\\d+","");
        if(snapshot.equals(rendered))return;rendered=snapshot;
        status.setText("Aktywne druzyny: "+parties.size()); list.removeAll();
        for(JsonElement element:parties) {
            JsonObject p=element.getAsJsonObject(); String id=p.get("id").getAsString();
            JPanel card=new JPanel(new GridLayout(0,1,0,5)); card.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,0,1,0,new Color(80,80,80)),BorderFactory.createEmptyBorder(10,8,10,8))); JPanel header=new JPanel(new BorderLayout(4,0));header.setOpaque(false);JLabel heading=new JLabel(p.get("activity").getAsString());heading.setFont(heading.getFont().deriveFont(Font.BOLD,15f));header.add(heading,BorderLayout.CENTER);JLabel worldLabel=new JLabel("WORLD "+(p.has("world")&&!p.get("world").isJsonNull()?p.get("world").getAsString():"?"));worldLabel.setForeground(new Color(233,162,59));worldLabel.setFont(worldLabel.getFont().deriveFont(10f));header.add(worldLabel,BorderLayout.EAST);card.add(header);card.add(new JLabel("Lider: "+p.get("organizer").getAsString()+" | "+p.getAsJsonArray("members").size()+"/"+p.get("capacity").getAsInt()));
            StringJoiner names=new StringJoiner(", "); for(JsonElement n:p.getAsJsonArray("members")) names.add(n.getAsString());
            for(JsonElement n:p.getAsJsonArray("members")) card.add(new JLabel("  "+n.getAsString()));
            boolean owned=p.get("owned").getAsBoolean(),joined=p.get("joined").getAsBoolean();
            JButton action=new JButton(owned?"Anuluj":joined?"Opusc":"\u2713 Dolacz");
            action.setEnabled(owned||joined||p.getAsJsonArray("members").size()<p.get("capacity").getAsInt());
            action.addActionListener(e -> submit(owned?"cancel":joined?"leave":"join",id,"",0)); action.setBackground(owned||joined?new Color(104,51,51):new Color(56,107,64));action.setForeground(Color.WHITE);card.add(action);
            if(owned && testParties.containsValue(id)) {JButton leaveTest=new JButton("Usun testowego gracza");leaveTest.addActionListener(e -> submit("testLeave",id,"",0));card.add(leaveTest);}
            JButton hide=new JButton("\u2717 Ukryj przypomnienia"); hide.addActionListener(e -> hide(id)); card.add(hide); card.setBackground(new Color(43,43,43));card.setMaximumSize(new Dimension(Integer.MAX_VALUE,card.getPreferredSize().height+12));list.add(card);list.add(Box.createVerticalStrut(8));
        }
        list.revalidate(); list.repaint();
    }
}
