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
    private ScheduledExecutorService executor;
    private NavigationButton navigation;
    private PluginPanel panel;
    private JPanel list;
    private JLabel status;
    private String token;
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
        running = true;
        executor = Executors.newSingleThreadScheduledExecutor();
        SwingUtilities.invokeLater(() -> {
            if (!running) return;
            panel = new PluginPanel();
            panel.setLayout(new BorderLayout());
            JPanel top = new JPanel(new GridLayout(0,1,3,3));
            top.add(new JLabel("PARTY FINDER"));
            JTextField activity = new JTextField();
            top.add(new JLabel("Aktywnosc")); top.add(activity);
            JSpinner capacity = new JSpinner(new SpinnerNumberModel(5,2,100,1));
            top.add(new JLabel("Maksymalna liczba graczy")); top.add(capacity);
            JButton create = new JButton("SZUKAJ");
            create.addActionListener(e -> submit("create","",activity.getText(),(Integer)capacity.getValue()));
            top.add(create);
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
        if(executor!=null) executor.shutdownNow();
        SwingUtilities.invokeLater(() -> { if(navigation!=null) toolbar.removeNavigation(navigation); });
        clientThread.invoke(() -> {hidden.clear(); reminders.clear(); messages.clear(); previous.clear(); active.clear();});
    }
    private void submit(String action,String id,String activity,int capacity) {
        if(!running || !config.partyFinderEnabled()) return;
        clientThread.invoke(() -> {
            if(!running || client.getGameState()!=GameState.LOGGED_IN || client.getLocalPlayer()==null) return;
            String name=client.getLocalPlayer().getName();
            if(name==null || executor==null || executor.isShutdown()) return;
            executor.execute(() -> request(action,id,activity,capacity,name));
        });
    }
    private void request(String action,String id,String activity,int capacity,String name) {
        if(!running || !config.partyFinderEnabled()) return;
        JsonObject body=new JsonObject(); body.addProperty("token",token); body.addProperty("action",action);
        body.addProperty("id",id); body.addProperty("activity",activity); body.addProperty("capacity",capacity); body.addProperty("name",name);
        Request req=new Request.Builder().url("https://miednica.site/api/party-finder").post(RequestBody.create(MediaType.parse("application/json"),gson.toJson(body))).build();
        try(Response response=http.newCall(req).execute()) {
            if(!running) return;
            if(!response.isSuccessful() || response.body()==null) { showStatus("Blad API: "+response.code()); return; }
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
            String text=line(p); active.put(text,id);
            if(hidden.contains(id)||p.get("joined").getAsBoolean()||p.getAsJsonArray("members").size()>=p.get("capacity").getAsInt()) continue;
            if(now-reminders.getOrDefault(id,0L)>=Math.max(1,config.partyFinderReminderMinutes())*60000L) {
                messages.put(id,client.addChatMessage(ChatMessageType.CLAN_MESSAGE,"",text,"")); reminders.put(id,now); previous.put(id,text);
            } else if(!text.equals(previous.get(id)) && messages.containsKey(id)) {
                MessageNode node=messages.get(id);
                if(previous.get(id).equals(node.getValue())) {node.setValue(text);node.setRuneLiteFormatMessage(null);client.refreshChat();}
                previous.put(id,text);
            }
        }
        Set<String> ids=new HashSet<>(active.values()); reminders.keySet().retainAll(ids); messages.keySet().retainAll(ids); previous.keySet().retainAll(ids); hidden.retainAll(ids);
    }
    public void addMenu(String text) {
        String id=active.get(text); if(id==null || hidden.contains(id)) return;
        client.createMenuEntry(-1).setOption("Dolacz do ekipy").setType(MenuAction.RUNELITE).onClick(e -> submit("join",id,"",0));
        client.createMenuEntry(-1).setOption("Ukryj ogloszenie").setType(MenuAction.RUNELITE).onClick(e -> hide(id));
    }
    private void hide(String id) {clientThread.invoke(() -> {hidden.add(id); MessageNode n=messages.remove(id); if(n!=null && Objects.equals(n.getValue(),previous.get(id))) {n.setValue("");n.setRuneLiteFormatMessage(null);client.refreshChat();}});}
    private void render(JsonArray parties) {
        if(list==null) return;
        status.setText("Aktywne druzyny: "+parties.size()); list.removeAll();
        for(JsonElement element:parties) {
            JsonObject p=element.getAsJsonObject(); String id=p.get("id").getAsString();
            JPanel card=new JPanel(new GridLayout(0,1)); card.add(new JLabel(line(p)));
            StringJoiner names=new StringJoiner(", "); for(JsonElement n:p.getAsJsonArray("members")) names.add(n.getAsString());
            card.add(new JLabel(names.toString()));
            boolean owned=p.get("owned").getAsBoolean(),joined=p.get("joined").getAsBoolean();
            JButton action=new JButton(owned?"Anuluj":joined?"Opusc":"\u2713 Dolacz");
            action.setEnabled(owned||joined||p.getAsJsonArray("members").size()<p.get("capacity").getAsInt());
            action.addActionListener(e -> submit(owned?"cancel":joined?"leave":"join",id,"",0)); card.add(action);
            JButton hide=new JButton("\u2717 Ukryj przypomnienia"); hide.addActionListener(e -> hide(id)); card.add(hide); list.add(card);
        }
        list.revalidate(); list.repaint();
    }
}
