package io.candy.fableport;

import static org.junit.Assert.*;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=35,qualifiers="w1240dp-h1080dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public final class RadarHarness {
    static void assets(android.content.Context context) {
        android.content.res.AssetManager assets = context.getAssets();
        try {
            String root = System.getProperty("fixture.assets");
            assets.getClass().getMethod("addAssetPath", String.class).invoke(assets, root);
            for (String font : new String[] {"BarlowCondensed-ExtraBold", "Barlow-SemiBold"}) {
                try (java.io.InputStream data = assets.open("type/" + font + ".ttf")) {
                    assertTrue("Missing font data", data.read() >= 0);
                }
            }
        } catch (Exception failure) {
            throw new AssertionError("Could not load the production font assets", failure);
        }
    }

    @org.junit.Before public void loadFonts() {
        assets(RuntimeEnvironment.getApplication());
    }

    private static final int[][] SIZES={{1240,1080},{1080,1240},{720,720},{960,720}};
    private static void contact(RadarModel m,int kind,float x,float y,int area){
        assertTrue(x*x+y*y<=1);
        int i=m.n++;
        m.kind[i]=kind;m.x[i]=x;m.y[i]=y;m.area[i]=area;
    }
    private static RadarModel active(boolean cluster){
        RadarModel m=new RadarModel();
        m.visible=true;
        contact(m,RadarModel.ZOMBIE,-.75f,-.34f,18);
        contact(m,RadarModel.CANDY,.54f,-.57f,15);
        contact(m,RadarModel.COIN,.28f,.78f,19);
        contact(m,RadarModel.ZOMBIE,.83f,.17f,7);
        contact(m,RadarModel.ZOMBIE,.06f,-.96f,12);
        contact(m,RadarModel.COIN,-.75f,.38f,17);
        contact(m,RadarModel.CANDY,-.52f,.69f,14);
        contact(m,RadarModel.ZOMBIE,-.23f,.18f,cluster?340:12);
        return m;
    }
    private static RadarModel actual(String key,boolean reduced)throws Exception{
        String file=System.getProperty(key,"");
        if(file.isEmpty())return null;
        byte[] raw=Files.readAllBytes(new File(file).toPath());
        Bitmap b=BitmapFactory.decodeByteArray(raw,0,raw.length);
        assertNotNull("Unable to decode private reference",b);
        assertEquals("Expected 16:9 source",b.getWidth()*9,b.getHeight()*16);
        if(reduced||(b.getWidth()!=1280)){
            Bitmap source=b;
            if(reduced)source=Bitmap.createScaledBitmap(b,960,540,true);
            Bitmap logical=Bitmap.createScaledBitmap(source,1280,720,false);
            if(source!=b&&source!=logical)source.recycle();
            if(b!=logical)b.recycle();
            b=logical;
        }
        int[] pixels=new int[RadarModel.PACKED_COUNT];
        assertEquals(1060,RadarModel.LEFT);assertEquals(548,RadarModel.TOP);
        assertEquals(128,RadarModel.SIZE);assertEquals(67776,pixels.length);
        b.getPixels(pixels,0,128,1060,548,128,128);
        b.getPixels(pixels,16384,320,152,40,320,80);
        b.getPixels(pixels,41984,208,72,536,208,124);
        RadarModel m=new RadarModel();
        m.scan(pixels);
        assertTrue(key+" missing original HUD",m.visible);
        assertTrue(key+" missing original health",m.showStrip);
        assertTrue(key+" missing original gauge",m.showDial);
        int stripCount=0,dialCount=0;
        for(int i=0;i<m.strip.length;i++)if(m.strip[i]!=0){
            int x=176+i%280,y=58+i/280;
            assertEquals("Health pixels must come from this capture",b.getPixel(x,y)|0xff000000,m.strip[i]);
            stripCount++;
        }
        for(int i=0;i<m.dial.length;i++)if(m.dial[i]!=0){
            int x=88+i%180,y=548+i/180;
            assertEquals("Gauge pixels must come from this capture",b.getPixel(x,y)|0xff000000,m.dial[i]);
            dialCount++;
        }
        assertTrue(stripCount>6000&&dialCount>10500);
        assertEquals(0,m.strip[0]);assertEquals(0,m.dial[0]);
        b.recycle();Arrays.fill(pixels,0);
        assertTrue(m.n>=0&&m.n<=m.x.length);
        int[] classes=new int[4];int largest=0;
        for(int i=0;i<m.n;++i){
            assertTrue(m.x[i]*m.x[i]+m.y[i]*m.y[i]<=1.00001f);
            assertTrue(m.kind[i]>=1&&m.kind[i]<=3);
            ++classes[m.kind[i]];
            largest=Math.max(largest,m.area[i]);
        }
        System.out.println(key+" lowerRes="+reduced+" red="+classes[1]+" pink="+classes[2]+
            " gold="+classes[3]+" largest_area="+largest+" health="+stripCount+" gauge="+dialCount);
        assertEquals(0,classes[2]);assertEquals(0,classes[3]);
        if(key.equals("fixture.frame")&&!reduced){
            assertArrayEquals(new int[]{0,3,0,0},classes);
            assertEquals(190,largest);
        }
        return m;
    }
    private static final class Marks extends Canvas{
        final List<String> text=new ArrayList<>();
        Marks(Bitmap bitmap){super(bitmap);}
        @Override public void drawText(String s,float x,float y,Paint paint){
            text.add(s);
            super.drawText(s,x,y,paint);
        }
    }
    private static int diff(int[] before,int[] after){
        int n=0;
        for(int i=0;i<before.length;++i)if(before[i]!=after[i])++n;
        return n;
    }
    private static int[] render(RadarView view,RadarModel m,int w,int h,boolean show,String name)throws Exception{
        // Only an in-memory test gets a synthetic numeric value. Persisted
        // captures have no measured frame timing and show a dash or no FPS.
        int fps=name==null&&show?47:-1;
        boolean paired="paired".equals(name);
        view.update(m,fps,show,paired?-1:RadarView.HIDDEN);
        view.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                     View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        view.layout(0,0,w,h);
        Bitmap target=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Marks canvas=new Marks(target);
        view.draw(canvas);
        if(name!=null){
            File dst=new File(System.getProperty("fixture.out"),name+"-"+w+"x"+h+".png");
            try(FileOutputStream stream=new FileOutputStream(dst)){
                assertTrue(target.compress(Bitmap.CompressFormat.PNG,100,stream));
            }
        }
        int[] rgb=new int[w*h];
        target.getPixels(rgb,0,w,0,0,w,h);
        target.recycle();
        int opaque=0,detail=0;
        for(int v:rgb){if((v>>>24)==255)++opaque;if(v!=rgb[0])++detail;}
        assertTrue("Opaque radar surface expected",opaque>w*h*.96);
        assertTrue("Blank radar",detail>500);
        assertFalse(canvas.text.contains("Lollipops"));
        for(String legend:new String[]{"Coins","Zombies"})
            assertEquals("Legend "+legend,m.visible,canvas.text.contains(legend));
        for(String label:canvas.text)assertFalse("Unwanted lower heading",label.toUpperCase(java.util.Locale.ROOT).contains("RADAR"));
        if (name == null || !name.startsWith("scene-")) assertEquals("Standby display",!m.visible,canvas.text.contains("On standby"));
        assertEquals("FPS visibility",show,canvas.text.contains("Game FPS"));
        if(show)assertTrue("Counter label",canvas.text.contains(fps==-1?"–":"47"));
        assertEquals(paired,canvas.text.contains("Generated"));
        if(m.visible)checkLocations(rgb,m,w,h);
        if(w==1240&&name!=null)System.out.println(name+" labels="+canvas.text);
        return rgb;
    }
    private static void checkLocations(int[] rgb,RadarModel m,int w,int h){
        float sc=Math.min(w,h)/1080f;
        int[] colors={0,Brand.PINK,Brand.PINK,Brand.YELLOW};
        int r=(int)Math.ceil(25*sc);
        for(int k=0;k<m.n;++k){
            int cx=Math.round(.5f*w+m.x[k]*309*sc);
            int cy=Math.round(.5f*h+(m.y[k]*309-18)*sc);
            assertTrue(cx>=r&&cx+r<w&&cy>=r&&cy+r<h);
            int matches=0;
            for(int y=cy-r;y<=cy+r;++y)for(int x=cx-r;x<=cx+r;++x)
                if(rgb[y*w+x]==colors[m.kind[k]])++matches;
            if(m.kind[k]==RadarModel.CANDY)assertEquals("Unexpected lollipop marker",0,matches);
            else assertTrue("Missing marker "+k+" at "+cx+","+cy,matches>20);
        }
    }
    @Test public void sizesAndStates()throws Exception{
        RadarModel mixed=active(false),cluster=active(true),waiting=new RadarModel(),fight=actual("fixture.frame",false);
        RadarModel low=actual("fixture.damaged",false),meter=actual("fixture.meter",false),
                   small=actual("fixture.damaged",true);
        RadarModel center=new RadarModel();center.visible=true;
        contact(center,RadarModel.ZOMBIE,0,0,110);
        for(int[] size:SIZES){
            int w=size[0],h=size[1];
            RadarView view=new RadarView(RuntimeEnvironment.getApplication());
            view.actions(()->{},()->{},()->{});
            view.generation(3);
            assertFalse(view.isFocusable());
            assertFalse(view.isClickable());
            int[] idle=render(view,waiting,w,h,false,"waiting");
            int[] on=render(view,mixed,w,h,true,"active");
            int[] extra=render(view,mixed,w,h,true,"paired");
            assertTrue("No separate LSFG status",diff(on,extra)>48);
            for(int j=0;j<on.length;++j)if(on[j]!=extra[j])
                assertTrue("Status overlapped a marker or health",j%w>w/2&&j/w<h/4);
            for(int value:new int[]{0,29,30}){
                Bitmap target=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                Marks canvas=new Marks(target);
                view.update(mixed,30,true,value);
                view.draw(canvas);
                assertTrue(canvas.text.contains("30"));
                assertTrue(canvas.text.contains("Game FPS"));
                assertTrue(canvas.text.contains("Generated"));
                assertTrue(canvas.text.contains(Integer.toString(value)));
                target.recycle();
            }
            int[] no=render(view,mixed,w,h,false,"no-fps");
            Bitmap hidden=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            Marks hiddenCanvas=new Marks(hidden);
            view.update(mixed,30,false,29);
            view.draw(hiddenCanvas);
            int[] afterHide=new int[w*h];hidden.getPixels(afterHide,0,w,0,0,w,h);hidden.recycle();
            assertArrayEquals("Hidden counters left stale pixels",no,afterHide);
            assertFalse(hiddenCanvas.text.contains("Game FPS"));
            assertFalse(hiddenCanvas.text.contains("30"));assertFalse(hiddenCanvas.text.contains("29"));
            RadarModel clear=new RadarModel();clear.visible=true;
            int[] beforeCandy=render(view,clear,w,h,false,null);
            contact(clear,RadarModel.CANDY,0,0,16);
            contact(clear,RadarModel.CANDY,-.36f,.25f,17);
            assertArrayEquals("Hidden pickups must not change the player pointer",beforeCandy,render(view,clear,w,h,false,null));
            int[] group=render(view,cluster,w,h,true,"cluster");
            int fpsDiff=diff(on,no),clusterDiff=diff(on,group);
            assertTrue("Numeric FPS not displayed",diff(on,render(view,mixed,w,h,true,null))>30);
            assertTrue("Groups need a distinct marker",clusterDiff>70);
            System.out.println(w+"x"+h+" fps_delta="+fpsDiff+" cluster_delta="+clusterDiff+
                               " contacts_delta="+diff(idle,no));
            assertTrue("FPS switch had no visual effect",fpsDiff>20);
            assertTrue("No visible contact update",diff(idle,no)>150);
            int[] contact=render(view,center,w,h,true,"center");
            int zombie=0,pointer=0;
            for(int y=h/2-53;y<h/2+35;y++)for(int x=w/2-48;x<w/2+48;x++){
                int col=contact[y*w+x];if(col==Brand.PINK)++zombie;if(col==Brand.PAPER)++pointer;
            }
            assertTrue("Overlap must show the player and close contact",zombie>62&&pointer>58);
            if(fight!=null){
                int[] noHealth=render(view,fight,w,h,true,null);
                view.setHealth(true);
                int[] hp=render(view,fight,w,h,true,null);
                assertTrue("Health must start hidden and immediately restore",diff(noHealth,hp)>350);
                float scale=Math.min(w,h)/1080f;
                for(int i=0;i<hp.length;++i)if(hp[i]!=noHealth[i]){
                    int px=i%w,py=i/w;
                    assertTrue("HP overlaps a button or the radar",(px>=40*scale&&px<=330*scale&&py<224*scale&&py>162*scale) || py>=h-136*scale);
                }
                view.setHealth(false);
                assertArrayEquals("HP left stale pixels",noHealth,render(view,fight,w,h,true,null));
                view.setHealth(true);
                int[] real=render(view,fight,w,h,true,"fight40");
                assertTrue("Real frame was not applied",diff(on,real)>150);
                int[] damage=render(view,low,w,h,true,"damaged");
                int[] gauge=render(view,meter,w,h,true,"meter");
                render(view,small,w,h,true,"540p");
                assertTrue("Lost health did not change",diff(fight.strip,low.strip)>400);
                assertTrue("Gauge did not change",diff(fight.dial,meter.dial)>500);
                assertTrue("Scanned states rendered identically",diff(damage,gauge)>1200);
                if(w==1240){
                    int pink=0,green=0,loss=0;
                    for(int y=755;y<890;y++)for(int x=40;x<255;x++){
                        int v=gauge[y*w+x];if((v>>16&255)>200&&(v>>8&255)<140&&(v&255)>62)++pink;
                    }
                    for(int y=163;y<225;y++)for(int x=41;x<329;x++){
                        int v=real[y*w+x],a=damage[y*w+x];
                        if((v>>8&255)>120&&(v&255)<92)++green;
                        if((a>>16&255)>62&&(a>>8&255)<38&&(a&255)<32)++loss;
                    }
                    assertTrue("Live animated gauge and health colors",pink>500&&green>500&&loss>250);
                }
            }
            view.setHealth(false);
            assertArrayEquals("Stale contacts after reset",idle,render(view,waiting,w,h,false,null));
        }
    }

    @Test public void companionStates() throws Exception {
        RadarView view = new RadarView(RuntimeEnvironment.getApplication());
        RadarModel inactive = new RadarModel();
        int[] previous = null;
        for (ThorScreen.Scene state : ThorScreen.Scene.values()) {
            if (state == ThorScreen.Scene.GAME) continue;
            boolean quick = state == ThorScreen.Scene.PAUSED || state == ThorScreen.Scene.SETTINGS;
            view.actions(null, null, quick ? () -> {} : null);
            view.scene(state, "", "");
            int[] pixels = render(view, inactive, 1240, 1080, false,
                    "scene-" + state.name().toLowerCase(java.util.Locale.ROOT));
            if (previous != null) assertTrue("Two states have the same artwork", diff(previous, pixels) > 8000);
            previous = pixels;
        }
    }

    @Test public void hiddenHealthAndStableGaugeDoNotDriveRedraw() {
        int[] data = new int[RadarModel.PACKED_COUNT];
        for (int y=-55; y<=55; y++) for (int x=-55; x<=55; x++) {
            int r=x*x+y*y;
            if(r<=55*55)data[(y+64)*128+63+x]=r>=46*46?0xffd88c25:0xff27491c;
        }
        for (int i=RadarModel.LIFE_AT; i<data.length; i++) {
            data[i] = (i & 1) == 0 ? 0xff000000 : i < RadarModel.METER_AT ? 0xff56e534 : 0xffd88c25;
        }
        RadarModel m = new RadarModel();
        assertTrue(m.scan(data,false));
        assertTrue(m.showDial);
        assertFalse(m.showStrip);
        int previous = m.revision;
        assertFalse(m.scan(data,false));
        assertEquals(previous,m.revision);
        assertTrue(m.scan(data,true));
        assertTrue(m.showStrip);
        assertTrue(m.revision>previous);
        assertFalse(m.scan(data,true));
        assertTrue(m.scan(data,false));
        java.util.Arrays.fill(data,RadarModel.LIFE_AT,RadarModel.METER_AT,0);
        assertFalse("Hidden health work",m.scan(data,false));
        assertFalse(m.scan(data,true));
        assertFalse(m.showStrip);
        java.util.Arrays.fill(data,RadarModel.METER_AT,data.length,0);
        assertTrue(m.scan(data,true));
        assertFalse(m.showDial);
    }

    @Test public void scannerAndReset(){
        int[] crop=new int[128*128];
        for(int y=-55;y<=55;++y)for(int x=-55;x<=55;++x){
            int r=x*x+y*y;
            if(r<=55*55)crop[(y+64)*128+63+x]=r>=46*46?0xffd88c25:0xff27491c;
        }
        RadarModel m=new RadarModel();
        assertTrue(m.scan(crop,false));assertTrue(m.visible);assertEquals(0,m.n);
        assertFalse("Identical scans must not invalidate",m.scan(crop,false));
        // Three disjoint groups. Red is visibly larger than a single marker.
        int[][] regions={{35,41,14,12,0xffdb1217},{82,49,5,4,0xffe82aaf},{74,84,5,5,0xfff6c322}};
        for(int[] a:regions)for(int y=0;y<a[3];++y)for(int x=0;x<a[2];++x)crop[(a[1]+y)*128+a[0]+x]=a[4];
        assertTrue(m.scan(crop,false));assertFalse(m.scan(crop,false));
        assertTrue(m.visible);assertEquals(3,m.n);
        for(int i=0;i<3;++i){
            int[] a=regions[i];
            assertEquals(i+1,m.kind[i]);assertEquals(a[2]*a[3],m.area[i]);
            assertEquals((a[0]+(a[2]-1)*.5f-63)/45f,m.x[i],.0001f);
            assertEquals((a[1]+(a[3]-1)*.5f-64)/45f,m.y[i],.0001f);
        }
        m.scan(null);assertFalse(m.visible);assertEquals(0,m.n);
        m.scan(crop);assertEquals(3,m.n);
        Arrays.fill(crop,0xff181818);
        m.scan(crop);assertFalse(m.visible);assertEquals(0,m.n);
        m.scan(new int[2]);assertFalse(m.visible);assertEquals(0,m.n);
    }
}
