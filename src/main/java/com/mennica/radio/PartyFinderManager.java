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
    private JPanel list,creationForm;
    private JsonArray lastParties=new JsonArray();
    private JTextArea status;
    private JLabel summary;
    private JScrollPane partyScroll;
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
    private final Set<String> hidden = ConcurrentHashMap.newKeySet();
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
        hidden.clear();
        String saved=configManager.getConfiguration("mennica-radio","partyFinderMutedIds");
        if(saved!=null)try{for(JsonElement item:gson.fromJson(saved,JsonArray.class))if(item.isJsonPrimitive()&&item.getAsString().matches("(?:test:)?[a-zA-Z0-9-]{1,80}"))hidden.add(item.getAsString());}catch(RuntimeException ignored){}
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
            buildSidebar();
            java.awt.image.BufferedImage icon = new java.awt.image.BufferedImage(24,24,java.awt.image.BufferedImage.TYPE_INT_ARGB);
            Graphics2D g=icon.createGraphics(); new PartySymbol(24,GOLD,false).paintIcon(null,g,0,0); g.dispose();
            navigation = NavigationButton.builder().tooltip("Party Finder").icon(icon).panel(panel).build();
            toolbar.addNavigation(navigation);
        });
        executor.scheduleWithFixedDelay(() -> submit("list","","",0),2,5,TimeUnit.SECONDS);
    }
    PluginPanel buildSidebar(){
            panel=new PluginPanel(false){};
            panel.setLayout(new BorderLayout());panel.setBackground(PANEL_BG);
            PartyPanelLayout.Stack content=new PartyPanelLayout.Stack();content.setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
            JPanel top=vertical();
            top.setBorder(BorderFactory.createEmptyBorder(0,0,0,0));
            JPanel masthead=new PartyPanelLayout.Row(8);masthead.setOpaque(false);
            JLabel emblem=new JLabel(new PartySymbol(32,GOLD,false));masthead.add(emblem,BorderLayout.WEST);
            JPanel heading=vertical();heading.add(label("PARTY FINDER",21,GOLD,true));heading.add(label("MENNICA / NABOR",14,MUTED,true));masthead.add(heading,BorderLayout.CENTER);
            top.add(masthead);top.add(Box.createVerticalStrut(10));
            JPanel form=vertical();creationForm=form;form.setOpaque(true);form.setBackground(CARD_BG);form.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(2,0,0,0,GOLD),BorderFactory.createEmptyBorder(9,8,9,8)));
            form.add(label("NOWA DRUZYNA",17,GOLD,true));form.add(Box.createVerticalStrut(6));
            form.add(label("Aktywnosc / boss / raid",15,MUTED,false));
            JTextField activity=new JTextField();activity.setFont(FontManager.getRunescapeFont().deriveFont(17f));activity.setPreferredSize(new Dimension(0,32));activity.setToolTipText("Np. Nex, ToB, wycieczka klanowa");form.add(activity);form.add(Box.createVerticalStrut(6));
            JPanel capRow=new PartyPanelLayout.Row(6);capRow.add(label("Liczba miejsc",15,MUTED,false),BorderLayout.CENTER);
            JSpinner capacity=new JSpinner(new SpinnerNumberModel(5,2,100,1));capacity.setFont(FontManager.getRunescapeFont().deriveFont(17f));capacity.setPreferredSize(new Dimension(57,32));capRow.add(capacity,BorderLayout.EAST);form.add(capRow);form.add(Box.createVerticalStrut(8));
            JButton create=actionButton("+ Rozpocznij nabor",GREEN,38);create.addActionListener(e->submit("create","",activity.getText(),(Integer)capacity.getValue()));form.add(create);
            top.add(form);top.add(Box.createVerticalStrut(7));
            summary=label("OCZEKIWANIE NA DANE",15,GOLD,true);top.add(summary);
            status=wrapped("Wlacz Party Finder w ustawieniach",14,MUTED,false);top.add(status);
            content.add(top);content.add(Box.createVerticalStrut(8));
            list=vertical();content.add(list);
            partyScroll=new JScrollPane(content);partyScroll.setBorder(BorderFactory.createEmptyBorder());partyScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);partyScroll.getVerticalScrollBar().setUnitIncrement(20);partyScroll.getVerticalScrollBar().setPreferredSize(new Dimension(11,0));partyScroll.getViewport().setBackground(PANEL_BG);partyScroll.setBackground(PANEL_BG);panel.add(partyScroll,BorderLayout.CENTER);rendered="";
        if(lastParties.size()>0)render(lastParties);
        return panel;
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
                    SwingUtilities.invokeLater(()->render(new JsonArray()));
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
            try{
            reconcileTests(parties);
            if(!config.partyFinderTestMode()){
                syncedTestParty="";
                boolean removed=false;
                for(Map.Entry<Integer,String> entry:new ArrayList<>(testParties.entrySet())){
                    ApiResult left=call("leave",entry.getValue(),"",0,"Testowy"+entry.getKey(),testSession(entry.getKey()));
                    if(left.ok()){testParties.remove(entry.getKey());removed=true;}
                }
                if(removed){ApiResult refreshed=call("list","","",0,name,token);if(refreshed.ok()&&refreshed.parties()!=null)parties=refreshed.parties();}
            }
            }catch(Exception e){showStatus("Blad synchronizacji postaci testowych");}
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
        testMessages.keySet().retainAll(ids);if(hidden.retainAll(ids))saveMuted();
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
        client.createMenuEntry(-1).setOption("Wycisz przypomnienia").setType(MenuAction.RUNELITE).onClick(e -> hide(id));
    }
    boolean isMuted(String id){return hidden.contains(id);}
    // Mute the recruitment, not the MessageNode. Rebuilding chat restores its normal clan prefix.
    void muteRecruitment(String id){
        hidden.add(id);
        actionableIds.remove(id);
        active.values().removeIf(id::equals);
    }
    private void saveMuted(){
        configManager.setConfiguration("mennica-radio","partyFinderMutedIds",gson.toJson(new TreeSet<>(hidden)));
    }
    private void hide(String id){
        clientThread.invoke(()->{
            muteRecruitment(id);
            saveMuted();
            synchronized(hitboxes){hitboxes.values().removeIf(action->action.equals("join:"+id)||action.equals("hide:"+id));}
            client.refreshChat();
            SwingUtilities.invokeLater(()->{if(running)render(lastParties);});
        });
    }
    private static final Color PANEL_BG=new Color(30,30,30),CARD_BG=new Color(40,40,40),INSET=new Color(31,31,31);
    private static final Color GOLD=new Color(240,185,78),MUTED=new Color(165,165,165),GREEN=new Color(64,123,76),RED=new Color(136,62,54),WHITE=new Color(236,234,228);
    private JPanel vertical(){return new PartyPanelLayout.Stack();}
    private JLabel label(String text,int size,Color color,boolean bold){
        JLabel l=new JLabel(text);l.putClientProperty("html.disable",Boolean.TRUE);l.setForeground(color);l.setFont((bold?FontManager.getRunescapeBoldFont():FontManager.getRunescapeFont()).deriveFont((float)size));l.setAlignmentX(Component.LEFT_ALIGNMENT);return l;
    }
    private JTextArea wrapped(String text,int size,Color color,boolean bold){
        JTextArea t=new JTextArea(text);t.setOpaque(false);t.setEditable(false);t.setFocusable(false);
        t.setLineWrap(true);t.setWrapStyleWord(true);t.setForeground(color);t.setBorder(null);
        t.setFont((bold?FontManager.getRunescapeBoldFont():FontManager.getRunescapeFont()).deriveFont((float)size));return t;
    }
    private JButton actionButton(String text,Color color,int height){
        JButton b=new JButton(text);b.setBackground(color);b.setForeground(WHITE);b.setFocusPainted(false);b.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(color.brighter()),BorderFactory.createEmptyBorder(4,5,4,5)));b.setFont(FontManager.getRunescapeBoldFont().deriveFont(16f));b.setAlignmentX(Component.LEFT_ALIGNMENT);b.setMaximumSize(new Dimension(Integer.MAX_VALUE,height));b.setPreferredSize(new Dimension(0,height));b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));return b;
    }
    private void section(String text,int count){
        JPanel p=new PartyPanelLayout.Row(3);p.setOpaque(false);p.setBorder(BorderFactory.createEmptyBorder(8,0,5,0));p.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(label(text,15,GOLD,true),BorderLayout.WEST);p.add(label(String.valueOf(count),15,MUTED,true),BorderLayout.EAST);p.setMaximumSize(new Dimension(Integer.MAX_VALUE,30));list.add(p);
    }
    private void empty(String text){
        JTextArea l=wrapped(text,15,MUTED,false);l.setBorder(BorderFactory.createEmptyBorder(5,4,9,4));list.add(l);
    }
    JPanel card(JsonObject p){
        String id=p.get("id").getAsString();boolean owned=p.get("owned").getAsBoolean(),joined=p.get("joined").getAsBoolean();
        int count=p.getAsJsonArray("members").size(),capacity=p.get("capacity").getAsInt();boolean full=count>=capacity;
        Color accent=owned?GOLD:joined?new Color(115,177,128):full?MUTED:new Color(108,158,115);
        JPanel card=vertical();card.setOpaque(true);card.setBackground(CARD_BG);card.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(2,1,1,1,accent.darker()),BorderFactory.createEmptyBorder(8,7,8,7)));
        JPanel tagRow=new PartyPanelLayout.Row(4);tagRow.setOpaque(false);
        JTextArea state=wrapped(owned?"TWOJA DRUZYNA":joined?"TWOJA EKIPA":full?"PELNA":"NABOR OTWARTY",15,accent,true);tagRow.add(state,BorderLayout.CENTER);
        card.add(tagRow);card.add(Box.createVerticalStrut(5));
        JPanel title=new PartyPanelLayout.Row(6);title.setOpaque(false);
        JLabel emblem=new JLabel(new PartySymbol(24,accent,false));title.add(emblem,BorderLayout.WEST);
        JTextArea activity=wrapped(p.get("activity").getAsString(),20,WHITE,true);title.add(activity,BorderLayout.CENTER);card.add(title);
        JPanel worldBand=new PartyPanelLayout.Row(4);worldBand.setBackground(INSET);worldBand.setBorder(BorderFactory.createEmptyBorder(5,7,5,7));worldBand.add(label("WORLD",17,GOLD,true),BorderLayout.WEST);
        String world=p.has("world")&&!p.get("world").isJsonNull()?p.get("world").getAsString():"?";
        JLabel worldLabel=label(world,30,GOLD,true);worldLabel.setHorizontalAlignment(SwingConstants.RIGHT);worldBand.add(worldLabel,BorderLayout.EAST);card.add(Box.createVerticalStrut(6));card.add(worldBand);
        JPanel countRow=new PartyPanelLayout.Row(4);countRow.setOpaque(false);countRow.add(label("SKLAD",15,MUTED,true),BorderLayout.WEST);countRow.add(label(count+" / "+capacity,18,full?GOLD:WHITE,true),BorderLayout.EAST);
        card.add(Box.createVerticalStrut(8));card.add(countRow);card.add(Box.createVerticalStrut(3));card.add(new PartySlots(count,capacity,accent));
        card.add(Box.createVerticalStrut(7));
        JPanel roster=vertical();roster.setOpaque(true);roster.setBackground(INSET);roster.setBorder(BorderFactory.createEmptyBorder(4,5,4,5));
        String organizer=p.get("organizer").getAsString();
        int memberIndex=0;
        for(JsonElement n:p.getAsJsonArray("members")){
            String name=n.getAsString();boolean leader=memberIndex++==0;
            JPanel row=new PartyPanelLayout.Row(5);row.setOpaque(false);row.setBorder(BorderFactory.createEmptyBorder(3,2,3,2));
            JLabel player=label(name,16,leader?GOLD:WHITE,leader);player.setIcon(new PartySymbol(14,leader?GOLD:new Color(132,170,140),leader));row.add(player,BorderLayout.CENTER);
            if(leader)row.add(label("LIDER",13,GOLD,true),BorderLayout.EAST);
            else if(name.matches("Testowy[1-5]")&&owned&&id.equals(testParties.get(Integer.parseInt(name.substring(7)))))row.add(label("TEST",13,MUTED,true),BorderLayout.EAST);
            roster.add(row);
        }
        card.add(roster);card.add(Box.createVerticalStrut(8));
        JButton main=actionButton(owned?"Anuluj nabor":joined?"Opusc druzyne":full?"Brak miejsc":"Dolacz do druzyny",owned||joined?RED:GREEN,36);
        main.setEnabled(owned||joined||!full);main.addActionListener(e->submit(owned?"cancel":joined?"leave":"join",id,"",0));card.add(main);
        if(owned&&config.partyFinderTestMode()){
            int used=0;for(String party:testParties.values())if(id.equals(party))used++;
            card.add(Box.createVerticalStrut(7));
            JPanel test=vertical();test.setOpaque(true);test.setBackground(INSET);test.setBorder(BorderFactory.createEmptyBorder(6,5,6,5));
            test.add(label("TRYB TESTOWY "+used+"/5",15,GOLD,true));test.add(Box.createVerticalStrut(4));
            JButton add=actionButton("+ Testowy gracz",GREEN,34);add.setEnabled(used<5&&!full);add.addActionListener(e->submit("testJoin",id,"",0));test.add(add);
            if(used>0){test.add(Box.createVerticalStrut(4));JButton remove=actionButton("- Usun jednego",RED,32);remove.addActionListener(e->submit("testLeave",id,"",0));test.add(remove);test.add(Box.createVerticalStrut(4));JButton reset=actionButton("Resetuj testowych",RED,25);reset.addActionListener(e->submit("testReset",id,"",0));test.add(reset);}
            card.add(test);
        }
        if(!owned&&!joined){
            card.add(Box.createVerticalStrut(5));
            if(isMuted(id))card.add(wrapped("Powiadomienia wyciszone",14,MUTED,false));
            else {JButton hide=actionButton("Wycisz przypomnienia",new Color(68,68,68),32);hide.addActionListener(e->hide(id));card.add(hide);}
        }
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        // Keep individual cards naturally sized in the scrolling RuneLite sidebar.
        return card;
    }
    void render(JsonArray parties){
        lastParties=parties;
        if(list==null)return;
        long now=System.currentTimeMillis();
        if(status!=null)status.setText(now<noticeUntil?requestNotice:"Polaczono z miednica.site");
        JsonArray stable=parties.deepCopy();
        for(JsonElement e:stable)e.getAsJsonObject().remove("expires");
        String snapshot=stable.toString()+new TreeMap<>(testParties)+config.partyFinderTestMode()+new TreeSet<>(hidden);
        if(snapshot.equals(rendered))return;
        rendered=snapshot;
        int scroll=partyScroll==null?0:partyScroll.getVerticalScrollBar().getValue();
        java.util.List<JsonObject> mine=new ArrayList<>(),available=new ArrayList<>();
        for(JsonElement e:parties){JsonObject p=e.getAsJsonObject();if(p.get("owned").getAsBoolean()||p.get("joined").getAsBoolean())mine.add(p);else available.add(p);}
        available.sort(Comparator.comparing(p->p.getAsJsonArray("members").size()>=p.get("capacity").getAsInt()));
        if(creationForm!=null)creationForm.setVisible(mine.isEmpty());
        if(summary!=null)summary.setText("AKTYWNE DRUZYNY: "+parties.size());
        list.removeAll();section("MOJA DRUZYNA",mine.size());
        if(mine.isEmpty())empty("Nie nalezysz do zadnej druzyny.");
        for(JsonObject p:mine){list.add(card(p));list.add(Box.createVerticalStrut(8));}
        section("INNE DRUZYNY",available.size());
        if(available.isEmpty())empty("Brak aktywnych rekrutacji.");
        for(JsonObject p:available){list.add(card(p));list.add(Box.createVerticalStrut(8));}
        list.revalidate();list.repaint();if(partyScroll!=null){partyScroll.getViewport().getView().revalidate();partyScroll.revalidate();partyScroll.repaint();SwingUtilities.invokeLater(()->partyScroll.getVerticalScrollBar().setValue(scroll));}
    }
    private static final class PartySlots extends JComponent{
        private final int count,capacity,columns,rows;private final Color accent;
        PartySlots(int count,int capacity,Color accent){
            this.count=count;this.capacity=capacity;this.accent=accent;
            columns=Math.min(12,capacity);rows=(capacity+columns-1)/columns;
            setAlignmentX(Component.LEFT_ALIGNMENT);setPreferredSize(new Dimension(160,rows*17-3));setMaximumSize(new Dimension(Integer.MAX_VALUE,rows*13-2));
            setToolTipText(count+" zajetych z "+capacity+" miejsc");
        }
        @Override protected void paintComponent(Graphics graphics){
            Graphics2D g=(Graphics2D)graphics.create();
            try{
                int gap=3,space=Math.max(columns,getWidth()-(columns-1)*gap);
                for(int i=0;i<capacity;i++){
                    int col=i%columns,x=col*space/columns+col*gap,y=(i/columns)*17,w=(col+1)*space/columns-col*space/columns;
                    Color c=i<count?(i==0?GOLD:accent):new Color(57,57,57);
                    g.setPaint(new GradientPaint(x,y,c.brighter(),x,y+14,c.darker()));g.fillRect(x,y,w,14);
                    g.setColor(i<count?c.brighter():new Color(77,77,77));g.drawRect(x,y,w-1,13);
                    if(i<count&&w>7){g.setColor(c.brighter());g.drawLine(x+2,y+2,x+w-3,y+2);}
                }
            }finally{g.dispose();}
        }
    }
    private static final class PartySymbol implements Icon{
        private final int size;private final Color color;private final boolean crown;
        PartySymbol(int size,Color color,boolean crown){this.size=size;this.color=color;this.crown=crown;}
        public int getIconWidth(){return size;}public int getIconHeight(){return size;}
        public void paintIcon(Component c,Graphics graphics,int x,int y){
            Graphics2D g=(Graphics2D)graphics.create();try{
                g.translate(x,y);g.scale(size/24.0,size/24.0);g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                if(crown){g.setColor(color);g.fillPolygon(new int[]{2,5,11,16,22,19,5},new int[]{6,11,3,11,6,19,19},7);g.setColor(color.darker());g.fillRect(5,19,14,2);}
                else {g.setColor(color.darker().darker());g.fillPolygon(new int[]{12,22,21,17,12,7,3,2},new int[]{1,5,15,20,23,20,15,5},8);g.setColor(color);g.drawPolygon(new int[]{12,22,21,17,12,7,3,2},new int[]{1,5,15,20,23,20,15,5},8);g.fillOval(9,5,6,6);g.fillOval(4,8,5,5);g.fillOval(15,8,5,5);g.fillRoundRect(8,12,8,7,3,3);g.fillRoundRect(3,14,5,4,2,2);g.fillRoundRect(16,14,5,4,2,2);}
            }finally{g.dispose();}
        }
    }
}
