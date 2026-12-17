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
    @Inject private net.runelite.client.game.ChatIconManager chatIcons;
    @Inject private net.runelite.client.eventbus.EventBus eventBus;
    private int yesIcon=-1,noIcon=-1,markerCounter;
    private static final java.util.regex.Pattern MARKER=java.util.regex.Pattern.compile("<col=02([0-9a-fA-F]{4})></col>");
    private final Map<Integer,TrackedLine> tracked=new LinkedHashMap<>();
    private final Set<String> actionableIds=new HashSet<>();
    private static final class TrackedLine {
        final String id,marker; final MessageNode node; String text;
        TrackedLine(String id,String marker,MessageNode node,String text){this.id=id;this.marker=marker;this.node=node;this.text=text;}
    }
    private java.awt.image.BufferedImage icon(boolean yes){
        java.awt.image.BufferedImage image=new java.awt.image.BufferedImage(14,12,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=image.createGraphics();g.setColor(new Color(38,33,24));g.fillRoundRect(1,1,12,10,3,3);
        g.setColor(yes?new Color(72,235,84):new Color(245,72,61));g.setStroke(new BasicStroke(2));
        if(yes){g.drawLine(3,6,6,8);g.drawLine(6,8,11,3);}else{g.drawLine(4,3,10,8);g.drawLine(10,3,4,8);}g.dispose();return image;
    }
    private String tag(int index){return "<img="+index+">";}
    private TrackedLine tracked(String text){
        if(text==null)return null;
        java.util.regex.Matcher m=MARKER.matcher(text);
        if(!m.find())return null;
        return tracked.get(Integer.parseInt(m.group(1),16));
    }
    private boolean actionable(TrackedLine line){return line!=null&&actionableIds.contains(line.id)&&!hidden.contains(line.id);}
    private MessageNode addTracked(String id,String text){
        int key=(++markerCounter)&65535;String marker=String.format(java.util.Locale.ROOT,"<col=02%04x></col>",key);
        MessageNode node=client.addChatMessage(ChatMessageType.CLAN_MESSAGE,"",text,"");
        node.setValue(marker+text);node.setRuneLiteFormatMessage(null);
        tracked.put(key,new TrackedLine(id,marker,node,text));
        while(tracked.size()>256)tracked.remove(tracked.keySet().iterator().next());
        client.refreshChat();return node;
    }
    @net.runelite.client.eventbus.Subscribe
    public void onScriptPostFired(net.runelite.api.events.ScriptPostFired event){
        if(event.getScriptId()!=84||!running||!config.partyFinderEnabled())return;
        int yes=chatIcons.chatIconIndex(yesIcon),no=chatIcons.chatIconIndex(noIcon);
        if(yes<0||no<0)return;
        net.runelite.api.widgets.Widget scroll=client.getWidget(net.runelite.api.gameval.InterfaceID.Chatbox.SCROLLAREA);
        if(scroll==null||scroll.isHidden())return;
        net.runelite.api.widgets.Widget[] rows=scroll.getDynamicChildren();
        if(rows==null)return;
        net.runelite.api.clan.ClanChannel channel=client.getClanChannel(net.runelite.api.clan.ClanID.CLAN);
        String clan=channel==null?"Polska":channel.getName();
        if(clan==null||clan.isEmpty())return;
        java.util.regex.Pattern prefix=java.util.regex.Pattern.compile("\\[(?:<[^>]+>)*"+java.util.regex.Pattern.quote(clan)+"(?:<[^>]+>)*\\]",java.util.regex.Pattern.CASE_INSENSITIVE);
        String pair=tag(yes)+tag(no);
        for(int i=0;i+3<rows.length;i+=4){
            net.runelite.api.widgets.Widget msg=rows[i+1];
            if(msg==null||msg.isHidden())continue;
            TrackedLine line=tracked(msg.getText());if(!actionable(line))continue;
            for(int offset:new int[]{2,0}){
                net.runelite.api.widgets.Widget name=rows[i+offset];
                if(name==null||name.isHidden()||name.getText()==null||name.getFont()==null)continue;
                java.util.regex.Matcher m=prefix.matcher(name.getText());
                if(m.find()){
                    // Preserve the original prefix slot; center both native icons inside it.
                    int originalWidth=name.getFont().getTextWidth(m.group());
                    int pairWidth=name.getFont().getTextWidth(pair);
                    int space=Math.max(1,name.getFont().getTextWidth(" "));
                    int pads=Math.max(0,(originalWidth-pairWidth)/space);
                    String centered=" ".repeat(pads/2)+pair+" ".repeat(pads-pads/2);
                    String replacement=m.replaceFirst(java.util.regex.Matcher.quoteReplacement(centered));
                    if(name.getFont().getTextWidth(replacement)>name.getWidth())
                        replacement=m.replaceFirst(java.util.regex.Matcher.quoteReplacement(" ".repeat(pads/2)+pair));
                    if(name.getFont().getTextWidth(replacement)<=name.getWidth()) {name.setText(replacement);name.revalidate();}
                    break;
                }
            }
            if(config.partyFinderTestMode()&&msg.getFont()!=null){
                String original=msg.getText();
                if(!original.contains(pair)&&msg.getFont().getTextWidth(original+" "+pair)<=msg.getWidth()){
                    msg.setText(original+" "+pair);msg.revalidate();
                }
            }
        }
    }
    private void iconHits(net.runelite.api.widgets.Widget widget,Rectangle clip,TrackedLine line,int yes,int no){
        if(widget==null||widget.isHidden()||widget.getText()==null||widget.getFont()==null)return;
        String raw=widget.getText();Rectangle b=widget.getBounds();
        for(int index:new int[]{yes,no}){
            int pos=raw.indexOf(tag(index));if(pos<0)continue;
            int x=b.x+widget.getFont().getTextWidth(raw.substring(0,pos));
            int baseline=widget.getFont().getBaseline();
            int y=b.y+Math.max(0,baseline-12);
            Rectangle rect=new Rectangle(x,y,14,12);
            if(clip.contains(rect)&&b.contains(rect))hitboxes.put(rect,(index==yes?"join:":"hide:")+line.id);
        }
    }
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
    private String syncedTestParty="";
    private volatile String requestNotice="";
    private volatile long noticeUntil;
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
        eventBus.register(this);
        if(yesIcon<0)yesIcon=chatIcons.registerChatIcon(icon(true));
        if(noIcon<0)noIcon=chatIcons.registerChatIcon(icon(false));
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
                    int yes=chatIcons.chatIconIndex(yesIcon),no=chatIcons.chatIconIndex(noIcon);
                    if(yes<0||no<0)return null;
                    for(int i=0;i+3<children.length;i+=4){
                        net.runelite.api.widgets.Widget msg=children[i+1];
                        if(msg==null||msg.isHidden())continue;
                        TrackedLine line=tracked(msg.getText());
                        if(!actionable(line))continue;
                        iconHits(children[i+2],clip,line,yes,no);
                        iconHits(children[i],clip,line,yes,no);
                        if(config.partyFinderTestMode())iconHits(msg,clip,line,yes,no);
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
    public void stop() {
        running=false;
        eventBus.unregister(this);
        if(buttons!=null) overlays.remove(buttons);
        if(mouse!=null) mouseManager.unregisterMouseListener(mouse);
        synchronized(hitboxes){hitboxes.clear();}
        if(executor!=null) executor.shutdownNow();
        SwingUtilities.invokeLater(() -> { if(navigation!=null) toolbar.removeNavigation(navigation); });
        clientThread.invoke(() -> {hidden.clear(); reminders.clear(); messages.clear(); previous.clear(); active.clear(); tracked.clear(); actionableIds.clear(); client.refreshChat();});
    }
    private void submit(String action,String id,String activity,int capacity) {
        if(!running || !config.partyFinderEnabled()) return;
        clientThread.invoke(() -> {
            if(!running) return;
            if(client.getGameState()!=GameState.LOGGED_IN || client.getLocalPlayer()==null) {
                if(wasLoggedIn && client.getGameState()!=GameState.HOPPING && client.getGameState()!=GameState.LOADING) {
                    wasLoggedIn=false;
                    if(lastName!=null && executor!=null && !executor.isShutdown()) executor.execute(() -> request("cancel","","",0,lastName));
                    active.clear(); actionableIds.clear(); tracked.clear();
                }
                return;
            }
            wasLoggedIn=true;world=client.getWorld();
            String name=client.getLocalPlayer().getName();lastName=name;
            if(name==null || executor==null || executor.isShutdown()) return;
            executor.execute(() -> request(action,id,activity,capacity,name));
        });
    }
    private static final int TEST_LIMIT=5;
    private String testSession(int slot){
        return java.util.UUID.nameUUIDFromBytes((testToken+":"+slot).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString().replace("-","")+testToken.substring(0,12);
    }
    private static final class ApiResult {
        final int code;final JsonObject body;
        ApiResult(int code,JsonObject body){this.code=code;this.body=body;}
        boolean ok(){return code>=200&&code<300;}
        JsonArray parties(){return body==null?null:body.getAsJsonArray("parties");}
    }
    private ApiResult call(String action,String id,String activity,int capacity,String name,String session) throws java.io.IOException {
        JsonObject body=new JsonObject();body.addProperty("token",session);body.addProperty("action",action);
        body.addProperty("world",world);body.addProperty("id",id);body.addProperty("activity",activity);body.addProperty("capacity",capacity);body.addProperty("name",name);
        Request req=new Request.Builder().url("https://miednica.site/api/party-finder").post(RequestBody.create(MediaType.parse("application/json"),gson.toJson(body))).build();
        try(Response response=http.newCall(req).execute()){
            JsonObject json=response.body()==null?null:gson.fromJson(response.body().string(),JsonObject.class);
            return new ApiResult(response.code(),json);
        }
    }
    private JsonObject findParty(JsonArray parties,String id){
        if(parties!=null)for(JsonElement e:parties){JsonObject p=e.getAsJsonObject();if(id.equals(p.get("id").getAsString()))return p;}
        return null;
    }
    private boolean joined(JsonArray parties,String id){
        JsonObject p=findParty(parties,id);return p!=null&&p.get("joined").getAsBoolean();
    }
    private String ownParty(JsonArray parties){
        if(parties!=null)for(JsonElement e:parties){JsonObject p=e.getAsJsonObject();if(p.get("owned").getAsBoolean())return p.get("id").getAsString();}
        return "";
    }
    private void reconcileTests(JsonArray parties) throws java.io.IOException {
        String owned=ownParty(parties);
        // Expired and cancelled parties must release every locally reserved test slot.
        testParties.entrySet().removeIf(entry->!entry.getValue().equals(owned));
        if(owned.isEmpty()){syncedTestParty="";return;}
        JsonObject p=findParty(parties,owned);
        Set<String> names=new HashSet<>();
        for(JsonElement n:p.getAsJsonArray("members"))names.add(n.getAsString());
        testParties.entrySet().removeIf(entry->!names.contains("Testowy"+entry.getKey()));
        if(config.partyFinderTestMode()&&!owned.equals(syncedTestParty)){
            // Recover sessions after a plugin restart; verify with each independent token.
            Map<Integer,String> recovered=new HashMap<>();
            for(int i=1;i<=TEST_LIMIT;i++){
                if(!names.contains("Testowy"+i))continue;
                ApiResult check=call("list","","",0,"Testowy"+i,testSession(i));
                if(!check.ok())return;
                if(joined(check.parties(),owned))recovered.put(i,owned);
            }
            testParties.clear();testParties.putAll(recovered);syncedTestParty=owned;
        }
    }
    private int freeTestSlot(){for(int i=1;i<=TEST_LIMIT;i++)if(!testParties.containsKey(i))return i;return 0;}
    private void request(String action,String id,String activity,int capacity,String name) {
        if(!running||!config.partyFinderEnabled())return;
        try{
            boolean test=action.equals("testJoin")||action.equals("testLeave")||action.equals("testReset");
            if(test){
                ApiResult snapshot=call("list","","",0,name,token);
                if(!snapshot.ok()||snapshot.parties()==null){showStatus("Nie udalo sie odswiezyc druzyny");return;}
                reconcileTests(snapshot.parties());
                JsonObject party=findParty(snapshot.parties(),id);
                if(party==null||!party.get("owned").getAsBoolean()){showStatus("Rekrutacja juz nie istnieje");publish(snapshot.parties());return;}
                if(action.equals("testJoin")){
                    if(!config.partyFinderTestMode())return;
                    if(party.getAsJsonArray("members").size()>=party.get("capacity").getAsInt()){showStatus("Druzyna jest pelna");publish(snapshot.parties());return;}
                    boolean added=false;
                    while(freeTestSlot()!=0){
                        int slot=freeTestSlot();ApiResult result=call("join",id,"",0,"Testowy"+slot,testSession(slot));
                        if(result.ok()&&joined(result.parties(),id)){testParties.put(slot,id);added=true;showStatus("Dolaczyl Testowy"+slot);break;}
                        if(result.code==409){
                            ApiResult check=call("list","","",0,"Testowy"+slot,testSession(slot));
                            if(check.ok()&&joined(check.parties(),id)){testParties.put(slot,id);continue;}
                            showStatus("Druzyna pelna lub rekrutacja wygasla");break;
                        }
                        showStatus("Blad dolaczania: "+result.code);break;
                    }
                    if(!added&&freeTestSlot()==0)showStatus("Wykorzystano 5/5 postaci testowych");
                }else{
                    for(int slot=1;slot<=TEST_LIMIT;slot++)if(id.equals(testParties.get(slot))){
                        ApiResult result=call("leave",id,"",0,"Testowy"+slot,testSession(slot));
                        if(result.ok())testParties.remove(slot);else{showStatus("Blad usuwania: "+result.code);break;}
                        if(action.equals("testLeave"))break;
                    }
                }
                ApiResult updated=call("list","","",0,name,token);
                if(updated.ok()&&updated.parties()!=null){reconcileTests(updated.parties());publish(updated.parties());}
                return;
            }
            ApiResult result=call(action,id,activity,capacity,name,token);
            if(!result.ok()){showStatus("Blad API: "+result.code);return;}
            JsonArray parties=result.parties();if(parties==null)return;
            reconcileTests(parties);
            if(!config.partyFinderTestMode()){
                syncedTestParty="";
                for(Map.Entry<Integer,String> entry:new ArrayList<>(testParties.entrySet())){
                    ApiResult left=call("leave",entry.getValue(),"",0,"Testowy"+entry.getKey(),testSession(entry.getKey()));
                    if(left.ok())testParties.remove(entry.getKey());
                }
            }
            publish(parties);
        }catch(Exception e){showStatus("Brak polaczenia z Party Finder");}
    }
    private void publish(JsonArray parties){
        clientThread.invoke(()->{if(running&&config.partyFinderEnabled())announce(parties);});
        SwingUtilities.invokeLater(()->{if(running)render(parties);});
    }
    private void showStatus(String s){
        requestNotice=s;noticeUntil=System.currentTimeMillis()+8000;
        SwingUtilities.invokeLater(()->{if(status!=null)status.setText(s);});
    }
    private String line(JsonObject p) {
        return p.get("organizer").getAsString()+" organizuje ekipe na "+p.get("activity").getAsString()+" ["+p.getAsJsonArray("members").size()+"/"+p.get("capacity").getAsInt()+"]";
    }
    private void announce(JsonArray parties) {
        if(client.getGameState()!=GameState.LOGGED_IN)return;
        long now=System.currentTimeMillis();
        Set<String> before=new HashSet<>(actionableIds);
        actionableIds.clear();active.clear();
        Map<String,String> latest=new HashMap<>();
        Set<String> ids=new HashSet<>();
        for(JsonElement element:parties){
            JsonObject p=element.getAsJsonObject();String id=p.get("id").getAsString(),text=line(p);
            ids.add(id);ids.add("test:"+id);latest.put(id,text);latest.put("test:"+id,text);
            boolean full=p.getAsJsonArray("members").size()>=p.get("capacity").getAsInt();
            boolean owned=p.get("owned").getAsBoolean(),joined=p.get("joined").getAsBoolean();
            if(config.partyFinderTestMode()&&owned&&!full&&testParties.size()<5&&!hidden.contains("test:"+id))actionableIds.add("test:"+id);
            if(!owned&&!joined&&!full&&!hidden.contains(id)){actionableIds.add(id);active.put(text,id);}
        }
        boolean changed=!before.equals(actionableIds);
        Iterator<TrackedLine> it=tracked.values().iterator();
        while(it.hasNext()){
            TrackedLine entry=it.next();
            if(!Objects.equals(entry.node.getValue(),entry.marker+entry.text)){it.remove();continue;}
            String updated=latest.get(entry.id);
            if(updated!=null&&!updated.equals(entry.text)){
                entry.text=updated;entry.node.setValue(entry.marker+updated);entry.node.setRuneLiteFormatMessage(null);changed=true;
            }
        }
        for(JsonElement element:parties){
            JsonObject p=element.getAsJsonObject();String id=p.get("id").getAsString(),text=line(p),testId="test:"+id;
            long interval=Math.max(5,config.partyFinderReminderSeconds())*1000L;
            if(actionableIds.contains(testId)&&(!testMessages.containsKey(id)||now-reminders.getOrDefault(testId,0L)>=interval)){
                testMessages.put(id,addTracked(testId,text));reminders.put(testId,now);
            }
            if(hidden.contains(id))continue;
            if(!actionableIds.contains(id)){
                if(!text.equals(previous.get(id))){client.addChatMessage(ChatMessageType.CLAN_MESSAGE,"",text,"");previous.put(id,text);}
                continue;
            }
            if(!messages.containsKey(id)||now-reminders.getOrDefault(id,0L)>=interval){
                messages.put(id,addTracked(id,text));reminders.put(id,now);
            }
            previous.put(id,text);
        }
        reminders.keySet().retainAll(ids);messages.keySet().retainAll(ids);previous.keySet().retainAll(ids);
        testMessages.keySet().retainAll(ids);hidden.retainAll(ids);
        if(changed)client.refreshChat();
    }
    @net.runelite.client.eventbus.Subscribe
    public void onConfigChanged(net.runelite.client.events.ConfigChanged event){
        if(!"mennica-radio".equals(event.getGroup())||!event.getKey().startsWith("partyFinder"))return;
        if(!event.getKey().equals("partyFinderEnabled")&&!event.getKey().equals("partyFinderTestMode"))return;
        clientThread.invoke(()->{if(!config.partyFinderEnabled()){actionableIds.clear();active.clear();}else if(!config.partyFinderTestMode())actionableIds.removeIf(id->id.startsWith("test:"));client.refreshChat();});
    }
    public void addMenu(String text) {
        String id=active.get(text); if(id==null || hidden.contains(id)) return;
        client.createMenuEntry(-1).setOption("Dolacz do ekipy").setType(MenuAction.RUNELITE).onClick(e -> submit("join",id,"",0));
        client.createMenuEntry(-1).setOption("Ukryj ogloszenie").setType(MenuAction.RUNELITE).onClick(e -> hide(id));
    }
    private void hide(String id){clientThread.invoke(()->{hidden.add(id);for(TrackedLine line:tracked.values())if(line.id.equals(id)&&Objects.equals(line.node.getValue(),line.marker+line.text)){line.node.setValue("");line.node.setRuneLiteFormatMessage(null);}client.refreshChat();});}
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
