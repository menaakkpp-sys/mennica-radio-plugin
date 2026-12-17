package com.mennica.radio;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import net.runelite.api.Client;
import net.runelite.api.FontID;
import net.runelite.api.IndexDataBase;
import net.runelite.api.SpritePixels;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetModelType;
import net.runelite.api.widgets.WidgetType;
import net.runelite.api.widgets.WidgetPositionMode;
import net.runelite.api.widgets.WidgetSizeMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Reads the installed game's journal definitions; never opens or changes a quest interface. */
final class QuestJournalSkin {
    private static final int INTERFACES=3, FONTS=13;
    private static final Logger LOG=LoggerFactory.getLogger(QuestJournalSkin.class);
    static final class Definition {
        int type,width,height,id=-1,rx,ry,rz,zoom,animation=-1,opacity;
        int offsetX,offsetY,widthMode,heightMode,modelHeightOverride,modelWidthOverride;
        boolean tiling,flipX,flipY,orthogonal;
        static Definition read(byte[] raw) {
            if(raw==null||raw.length<19)return null;
            ByteBuffer b=ByteBuffer.wrap(raw);
            if(b.get()!=-1)return null;
            Definition d=new Definition();
            d.type=b.get()&255;
            b.getShort();b.getShort();b.getShort();
            d.width=b.getShort()&65535;d.height=b.getShort()&65535;
            d.widthMode=b.get();d.heightMode=b.get();b.get();b.get();b.getShort();b.get();
            if(d.type==WidgetType.GRAPHIC){
                d.id=b.getInt();b.getShort();d.tiling=b.get()!=0;d.opacity=b.get()&255;
                b.get();b.getInt();d.flipY=b.get()!=0;d.flipX=b.get()!=0;
            }else if(d.type==WidgetType.MODEL){
                // Revision 237+ uses a 32-bit model id.
                d.id=b.getInt();d.offsetX=b.getShort();d.offsetY=b.getShort();
                d.rx=b.getShort()&65535;d.rz=b.getShort()&65535;d.ry=b.getShort()&65535;
                d.zoom=b.getShort()&65535;d.animation=b.getShort()&65535;
                if(d.animation==65535)d.animation=-1;
                if(b.remaining()>=3){d.orthogonal=b.get()!=0;b.getShort();}
                if(d.widthMode!=0&&b.remaining()>=2)d.modelHeightOverride=b.getShort()&65535;
                if(d.heightMode!=0&&b.remaining()>=2)d.modelWidthOverride=b.getShort()&65535;
            }else if(d.type==WidgetType.TEXT)d.id=b.getShort()&65535;
            return d;
        }
    }
    private final Client client;
    private Definition scroll;
    private BitmapFont title,body;
    private int closeSprite=-1,backSprite=-1;
    private Widget nativeBackground,nativeParent;
    private int lastX=Integer.MIN_VALUE,lastY,lastW,lastH;
    private BufferedImage graphic;
    private boolean modelLoaded;
    private int stableTicks;
    private String diagnostic="";
    private void state(String value){if(!value.equals(diagnostic)){diagnostic=value;LOG.info("[Announcement board] {}",value);}}
    String diagnostic(){return diagnostic;}
    QuestJournalSkin(Client client){this.client=client;}
    private Definition get(int component){
        try {
            IndexDataBase index=client.getIndex(INTERFACES);
            return index==null?null:Definition.read(index.loadData(component>>>16,component&65535));
        }catch(RuntimeException e){return null;}
    }
    boolean load(){
        if(scroll==null){
            Definition d=get(InterfaceID.QuestjournalOverview.SCROLL);
            if(!isBackground(d))d=get(InterfaceID.Questjournal.SCROLL);
            if(!isBackground(d)){state("Waiting for quest journal interface definitions");return false;}
            scroll=d;
            LOG.info("[Announcement board] cache background type={} id={} size={}x{} zoom={} angles={}/{}/{} offsets={}/{} ortho={} animation={} modes={}/{} overrides={}/{}",d.type,d.id,d.width,d.height,d.zoom,d.rx,d.ry,d.rz,d.offsetX,d.offsetY,d.orthogonal,d.animation,d.widthMode,d.heightMode,d.modelHeightOverride,d.modelWidthOverride);
            Definition c=get(InterfaceID.QuestjournalOverview.CLOSE),a=get(InterfaceID.QuestjournalOverview.BACK);
            if(c!=null&&c.type==WidgetType.GRAPHIC)closeSprite=c.id;
            if(a!=null&&a.type==WidgetType.GRAPHIC)backSprite=a.id;
            Definition t=get(InterfaceID.QuestjournalOverview.TITLE);
            int font=t!=null&&t.type==WidgetType.TEXT&&t.id>=0?t.id:FontID.QUILL_8;
            title=BitmapFont.load(client,font);
            if(title==null)title=BitmapFont.load(client,FontID.QUILL_8);
            body=BitmapFont.load(client,FontID.QUILL_8);
            if(body==null)body=title;
        }
        if(scroll.type==WidgetType.GRAPHIC&&graphic==null){
            try{
                SpritePixels[] images=client.getSprites(client.getIndexSprites(),scroll.id,0);
                if(images!=null&&images.length>0&&images[0]!=null)graphic=images[0].toBufferedImage();
            }catch(RuntimeException ignored){}
        }
        if(scroll.type==WidgetType.MODEL){
            if(!modelLoaded){
                try{modelLoaded=client.loadModelData(scroll.id)!=null;}catch(RuntimeException e){LOG.debug("Quest parchment model not available yet",e);}
            }
            if(!modelLoaded){state("Waiting for cache model "+scroll.id);return false;}
            state("Cache model "+scroll.id+" loaded");
            return true;
        }
        if(graphic==null){state("Waiting for cache sprite "+scroll.id);return false;}
        state("Cache sprite "+scroll.id+" loaded");return true;
    }
    private static boolean isBackground(Definition d){
        return d!=null&&d.id>=0&&(d.type==WidgetType.GRAPHIC||d.type==WidgetType.MODEL);
    }
    int closeSprite(){return closeSprite;}
    int backSprite(){return backSprite;}
    BitmapFont title(){return title;}
    BitmapFont body(){return body;}
    boolean isModel(){return scroll!=null&&scroll.type==WidgetType.MODEL;}
    boolean drawGraphic(Graphics2D g,int x,int y,int w,int h){
        if(graphic==null)return false;
        int x0=scroll.flipX?x+w:x,y0=scroll.flipY?y+h:y;
        int x1=scroll.flipX?x:x+w,y1=scroll.flipY?y:y+h;
        g.drawImage(graphic,x0,y0,x1,y1,0,0,graphic.getWidth(),graphic.getHeight(),null);
        return true;
    }
    /** Prefer the actual foreground HUD layer, not a root which may be painted underneath the game. */
    private Widget foreground(Rectangle wanted){
        int top=client.getTopLevelInterfaceId();
        int[] candidates;
        if(top==(InterfaceID.ToplevelOsrsStretch.HUD_CONTAINER_FRONT>>>16))
            candidates=new int[]{InterfaceID.ToplevelOsrsStretch.HUD_CONTAINER_FRONT,InterfaceID.ToplevelOsrsStretch.OVERLAY_HUD};
        else if(top==(InterfaceID.ToplevelPreEoc.HUD_CONTAINER_FRONT>>>16))
            candidates=new int[]{InterfaceID.ToplevelPreEoc.HUD_CONTAINER_FRONT,InterfaceID.ToplevelPreEoc.OVERLAY_HUD};
        else if(top==(InterfaceID.Toplevel.OVERLAY_HUD>>>16))
            candidates=new int[]{InterfaceID.Toplevel.OVERLAY_HUD,InterfaceID.Toplevel.MAINMODAL};
        else return null;
        for(int id:candidates){
            Widget w=client.getWidget(id);
            if(w==null||w.isHidden()||w.getType()!=WidgetType.LAYER||w.getWidth()<=0||w.getHeight()<=0)continue;
            Rectangle bounds=w.getBounds();
            if(bounds!=null&&bounds.contains(wanted))return w;
        }
        return null;
    }
    int parentId(){return nativeParent==null?-1:nativeParent.getId();}
    boolean syncModel(int x,int y,int w,int h){
        if(!isModel()||!modelLoaded)return false;
        Rectangle wanted=new Rectangle(x,y,w,h);
        Widget root=foreground(wanted);
        if(root==null){
            remove();state("Waiting for visible foreground HUD (top="+client.getTopLevelInterfaceId()+", bounds="+wanted+")");return false;
        }
        if(nativeParent!=root||!attached()){
            remove();
            nativeParent=root;
            nativeBackground=root.createChild(-1,WidgetType.MODEL);
            nativeBackground.setModelType(WidgetModelType.MODEL);
            nativeBackground.setModelId(scroll.id);
            nativeBackground.setRotationX(scroll.rx);
            nativeBackground.setRotationY(scroll.ry);
            nativeBackground.setRotationZ(scroll.rz);
            nativeBackground.setAnimationId(scroll.animation);
            nativeBackground.setOpacity(0);
            lastX=Integer.MIN_VALUE;stableTicks=0;
            LOG.info("[Announcement board] created model widget in foreground {} ({}), model {}",root.getId(),root.getBounds(),scroll.id);
        }
        net.runelite.api.Point origin=root.getCanvasLocation();
        if(origin==null){stableTicks=0;return false;}
        int lx=x-origin.getX()+root.getScrollX(),ly=y-origin.getY()+root.getScrollY();
        if(lastX!=lx||lastY!=ly||lastW!=w||lastH!=h||nativeBackground.isHidden()){
            nativeBackground.setPos(lx,ly,WidgetPositionMode.ABSOLUTE_LEFT,WidgetPositionMode.ABSOLUTE_TOP);
            nativeBackground.setSize(w,h,WidgetSizeMode.ABSOLUTE,WidgetSizeMode.ABSOLUTE);
            nativeBackground.setModelZoom(scroll.zoom);
            nativeBackground.setHidden(false);
            nativeBackground.revalidate();
            lastX=lx;lastY=ly;lastW=w;lastH=h;stableTicks=0;
        }
        Rectangle actual=nativeBackground.getBounds();
        if(nativeBackground.isHidden()||actual==null||actual.width<=0||actual.height<=0||!root.getBounds().contains(actual)){
            stableTicks=0;state("Model widget layout not ready: "+actual);return false;
        }
        if(++stableTicks<2)return false;
        state("Model widget layout ready in foreground "+root.getId());return true;
    }
    private boolean attached(){
        if(nativeParent==null||nativeBackground==null)return false;
        Widget[] children=nativeParent.getChildren();
        int i=nativeBackground.getIndex();
        return children!=null&&i>=0&&i<children.length&&children[i]==nativeBackground;
    }
    void remove(){
        if(attached()){
            nativeBackground.setHidden(true);
            Widget[] children=nativeParent.getChildren().clone();
            children[nativeBackground.getIndex()]=null;
            nativeParent.setChildren(children);
        }
        nativeBackground=null;nativeParent=null;stableTicks=0;lastX=Integer.MIN_VALUE;
    }
    /** The cache's own bitmap glyphs and advances, not an approximated desktop font. */
    static final class BitmapFont {
        private final SpritePixels[] glyphs;
        private final byte[] advances;
        private final int ascent;
        private final Map<Integer,BufferedImage[]> colors=new HashMap<>();
        private BitmapFont(SpritePixels[] glyphs,byte[] advances,int ascent){this.glyphs=glyphs;this.advances=advances;this.ascent=ascent;}
        static BitmapFont load(Client c,int font){
            try{
                byte[] metrics=c.getIndex(FONTS).loadData(font,0);
                SpritePixels[] glyphs=c.getSprites(c.getIndexSprites(),font,0);
                if(metrics==null||metrics.length<257||glyphs==null||glyphs.length<256)return null;
                int ascent=metrics.length==257?metrics[256]&255:(metrics[256]&255)+(metrics[512+32]&255);
                if(ascent<=0||ascent>64)return null;
                return new BitmapFont(glyphs,metrics,ascent);
            }catch(RuntimeException e){return null;}
        }
        private int index(char c){return c<256?c:'?';}
        int width(String s){int w=0;for(int i=0;i<s.length();i++)w+=advances[index(s.charAt(i))]&255;return w;}
        void draw(Graphics2D g,String s,int x,int baseline,Color color){
            BufferedImage[] tinted=colors.computeIfAbsent(color.getRGB(),k->new BufferedImage[256]);
            for(int i=0;i<s.length();i++){
                int ch=index(s.charAt(i));SpritePixels glyph=glyphs[ch];
                if(ch!=32&&glyph!=null&&glyph.getWidth()>0&&glyph.getHeight()>0){
                    BufferedImage img=tinted[ch];
                    if(img==null){
                        img=new BufferedImage(glyph.getWidth(),glyph.getHeight(),BufferedImage.TYPE_INT_ARGB);
                        int[] p=glyph.getPixels();
                        for(int j=0;j<p.length&&j<glyph.getWidth()*glyph.getHeight();j++)if(p[j]!=0)img.setRGB(j%glyph.getWidth(),j/glyph.getWidth(),color.getRGB());
                        tinted[ch]=img;
                    }
                    g.drawImage(img,x+glyph.getOffsetX(),baseline-ascent+glyph.getOffsetY(),null);
                }
                x+=advances[ch]&255;
            }
        }
    }
}
