package io.candy.fableport;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import android.app.Activity;
import android.app.Presentation;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.hardware.display.DisplayManager;
import android.os.Looper;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDisplayManager;
import org.robolectric.shadows.ShadowBuild;

/** Platform API smoke test. No assumptions about physical Thor display IDs. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=35,qualifiers="w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public final class RadarPresentationHarness {
    private final List<Integer> attached=new ArrayList<>();
    private ActivityController<Activity> owner;
    private DisplayManager dm;
    private ThorScreen screen;
    private final Stub feed=new Stub();

    private static final class Stub implements ThorScreen.Feed {
        int enableCount,disableCount,reads,counterReads;
        boolean enabled,fail;
        long serial=1,frames=0,midpoints=-1;
        final int[] hud=new int[RadarModel.PACKED_COUNT];
        Stub(){
            for(int y=-55;y<=55;++y)for(int x=-55;x<=55;++x){
                int r=x*x+y*y;
                if(r<=55*55)hud[(y+64)*128+63+x]=r>=46*46?0xffd88c25:0xff27491c;
            }
            for(int y=42;y<47;++y)for(int x=33;x<40;++x)hud[y*128+x]=0xffd31221;
        }
        public void enable(boolean b){
            assertNotEquals("Duplicate enable/disable",b,enabled);
            enabled=b;
            if(b)++enableCount;else ++disableCount;
        }
        public long read(int[] out){
            assertTrue(enabled);
            ++reads;
            if(fail)throw new IllegalStateException("Synthetic unavailable feed");
            assertEquals(hud.length,out.length);
            System.arraycopy(hud,0,out,0,hud.length);return serial;
        }
        public long originals(){++counterReads;return frames;}
        public long generated(){++counterReads;return midpoints;}
        public int status(){return midpoints<0?0:3;}
    }
    @Before public void open(){
        ShadowBuild.setModel("AYN Thor");
        owner=Robolectric.buildActivity(Activity.class).setup();
        RadarHarness.assets(owner.get());
        dm=owner.get().getSystemService(DisplayManager.class);
        screen=new ThorScreen(owner.get(),feed,true);
    }
    @After public void close(){
        if(screen!=null)screen.pause();
        for(int id:attached)ShadowDisplayManager.removeDisplay(id);
        idle();
        if(owner!=null)owner.pause().stop().destroy();
        assertFalse(feed.enabled);
        assertEquals(feed.enableCount,feed.disableCount);
    }
    private static void idle(){shadowOf(Looper.getMainLooper()).idle();}
    private static void tick(long ms){shadowOf(Looper.getMainLooper()).idleFor(ms,TimeUnit.MILLISECONDS);}
    private Object field(String name)throws Exception{
        Field f=ThorScreen.class.getDeclaredField(name);f.setAccessible(true);
        return f.get(screen);
    }
    private RadarModel model()throws Exception{return (RadarModel)field("model");}
    private Presentation lower()throws Exception{return (Presentation)field("lower");}
    private Display add(String qualifiers,int flags){
        // Unqualified Robolectric displays have TYPE_UNKNOWN, which Android
        // legitimately excludes from the presentation display category.
        int id=ShadowDisplayManager.addDisplay(qualifiers,Display.TYPE_INTERNAL);
        attached.add(id);
        Display display=dm.getDisplay(id);
        assertNotNull(display);
        shadowOf(display).setFlags(flags);
        idle();
        return display;
    }
    private Display panel(){
        return add("w1240dp-h1080dp-land-mdpi",Display.FLAG_PRESENTATION);
    }
    private void remove(Display d){
        assertTrue(attached.remove(Integer.valueOf(d.getDisplayId())));
        ShadowDisplayManager.removeDisplay(d.getDisplayId());idle();
    }
    private void expectOn(Display target)throws Exception{
        Presentation p=lower();
        assertNotNull("Missing production Presentation",p);
        assertTrue(p.isShowing());
        int id=target.getDisplayId();
        assertNotEquals(owner.get().getDisplay().getDisplayId(),id);
        assertEquals(id,p.getDisplay().getDisplayId());
        RadarView v=(RadarView)field("view");
        assertNotNull(v);
        assertSame(p.getContext(),v.getContext());
        assertEquals(id,v.getContext().getDisplay().getDisplayId());
        int flags=WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        assertEquals(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,p.getWindow().getAttributes().flags&flags);
        assertEquals(WindowManager.LayoutParams.TYPE_PRESENTATION,p.getWindow().getAttributes().type);
        assertTrue(feed.enabled);
    }
    private void expectOff()throws Exception{
        assertNull(lower());assertNull(field("view"));assertFalse(feed.enabled);if(model()!=null)assertFalse(model().visible);
    }

    @Test public void selectionAndClock(){
        String m="AYN Thor";
        int f=Display.FLAG_PRESENTATION,on=Display.STATE_ON;
        assertTrue(ThorScreen.candidate(m,0,2,f,on,1240,1080));
        assertTrue(ThorScreen.candidate("ayn thor",0,1,f,on,1080,1240));
        assertFalse(ThorScreen.candidate("Other",0,1,f,on,1240,1080));
        assertFalse(ThorScreen.candidate(m,1,1,f,on,1240,1080));
        assertFalse(ThorScreen.candidate(m,1,0,f,on,1240,1080));
        assertFalse(ThorScreen.candidate(m,-1,1,f,on,1240,1080));
        assertFalse(ThorScreen.candidate(m,0,1,0,on,1240,1080));
        assertFalse(ThorScreen.candidate(m,0,1,f|Display.FLAG_PRIVATE,on,1240,1080));
        assertFalse(ThorScreen.candidate(m,0,1,f,Display.STATE_OFF,1240,1080));
        assertFalse(ThorScreen.candidate(m,0,1,f,on,1920,1080));
        assertFalse(ThorScreen.candidate(m,0,1,f,on,1240,720));
        assertEquals(60,ThorScreen.rate(90,1500));
        assertEquals(30,ThorScreen.rate(30,1000));
        assertEquals(-1,ThorScreen.rate(60,800));
        assertEquals(-1,ThorScreen.rate(132,2600));
        assertEquals(-1,ThorScreen.rate(-1,1000));
        assertEquals(-1,ThorScreen.rate(400,1000));
    }
    @Test public void attachPollAndDetach()throws Exception{
        screen.resume();idle();expectOff();
        Display d=panel();
        expectOn(d);
        assertTrue(model().visible);
        assertEquals(1,model().n);
        assertEquals(RadarModel.ZOMBIE,model().kind[0]);
        screen.resume();idle();
        assertEquals(1,feed.enableCount);
        RadarView view=(RadarView)field("view");
        int w=1240,h=1080;
        view.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                     View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        view.layout(0,0,w,h);
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(b));
        int red=0;
        for(int y=340;y<=420;++y)for(int x=355;x<=445;++x)
            if(b.getPixel(x,y)==Brand.PINK)++red;
        assertTrue("Expected an upper-left contact on the secondary",red>32);
        b.recycle();
        // Automatic layout may run a feed poll before the test clock is paused.
        long elapsed=android.os.SystemClock.elapsedRealtime()-(long)field("arrival");
        assertTrue(elapsed>=0&&elapsed<=300);
        tick(300-elapsed);assertTrue(model().visible);
        tick(100);assertFalse("Stale contact did not disappear",model().visible);
        ++feed.serial;tick(250);assertTrue(model().visible);
        feed.frames=30;tick(450);assertEquals(30,field("fps"));
        screen.pause();idle();expectOff();
        int prior=feed.reads;tick(700);assertEquals(prior,feed.reads);
        screen.resume();idle();expectOn(d);
        Presentation p=lower();p.dismiss();idle();expectOn(d);
        assertNotSame("Unexpected dismissal should reselect the live panel",p,lower());
        remove(d);expectOff();
        Display upright=add("w1080dp-h1240dp-port-mdpi",Display.FLAG_PRESENTATION);
        expectOn(upright);
        feed.fail=true;tick(100);expectOff();
        System.out.println("ThorScreen passed draw, 400 ms expiry, pause, resume, dismiss, reattach and feed failure");
    }
    private Button quick(String text)throws Exception{
        FrameLayout root=(RadarView)field("view");
        for(int i=0;i<root.getChildCount();++i){
            View v=root.getChildAt(i);
            if(v instanceof Button&&v.getVisibility()==View.VISIBLE&&text.contentEquals(((Button)v).getText()))return (Button)v;
        }
        throw new AssertionError("Missing "+text);
    }
    private static void tap(Button target){
        FrameLayout root=(FrameLayout)target.getParent();
        float x=target.getLeft()+target.getWidth()*.5f,y=target.getTop()+target.getHeight()*.5f;
        long now=android.os.SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent event=MotionEvent.obtain(now,now,action,x,y,0);
            assertTrue(root.dispatchTouchEvent(event));
            event.recycle();
        }
        idle();
    }
    @Test public void toggleDuringPlay()throws Exception{
        final int[] menus={0};
        screen.setShortcut(()->++menus[0]);
        feed.midpoints=10;
        Display d=panel();screen.resume();idle();expectOn(d);
        Button fg=quick("Frame settings"),counter=quick("FPS on");
        assertFalse(fg.isFocusable());assertFalse(counter.isFocusable());
        assertTrue(fg.isClickable());assertTrue(counter.isClickable());
        assertEquals("Hide FPS counters",counter.getContentDescription());
        assertTrue(counter.getRight()<fg.getLeft());
        assertEquals(counter.getTop(),fg.getTop());
        assertTrue(counter.getHeight()>=96&&fg.getHeight()>=96);
        assertTrue(fg.getWidth()>counter.getWidth()&&counter.getWidth()>200);
        assertTrue(counter.getBottom()<=((FrameLayout)counter.getParent()).getHeight());
        assertEquals(42,((FrameLayout)fg.getParent()).getWidth()-fg.getRight());
        tap(fg);assertEquals(1,menus[0]);
        feed.frames=30;feed.midpoints+=29;tick(1000);
        assertEquals(30,field("fps"));assertEquals(29,field("generatedFps"));
        RadarView active = (RadarView)field("view");
        assertEquals("LSFG active. Game FPS 30. Generated 29",
                active.createAccessibilityNodeInfo().getStateDescription().toString());
        int prior=feed.counterReads;
        tap(counter);expectOn(d);
        assertSame(counter,quick("FPS off"));
        assertEquals("Show FPS counters",counter.getContentDescription());
        assertEquals("LSFG active",active.createAccessibilityNodeInfo().getStateDescription().toString());
        assertEquals(-1,field("fps"));assertEquals(RadarView.HIDDEN,field("generatedFps"));
        feed.frames=290;feed.midpoints=275;tick(1400);
        ++feed.serial;tick(250);assertTrue(model().visible);
        assertEquals(prior,feed.counterReads);
        tap(fg);assertEquals(2,menus[0]);
        screen.pause();idle();screen.resume();idle();expectOn(d);
        assertEquals(prior,feed.counterReads);
        tap(quick("FPS off"));
        assertEquals(-1,field("fps"));assertEquals(-1,field("generatedFps"));
        long start=(long)field("baseTime");
        feed.frames+=30;feed.midpoints+=28;tick(1100);
        // A user tap can arrive anywhere in the existing 100 ms radar poll.
        long window=(long)field("baseTime")-start;
        assertTrue(window>=1000&&window<=1100);
        assertEquals(ThorScreen.rate(30,window),field("fps"));
        assertEquals(ThorScreen.rate(28,window),field("generatedFps"));
        feed.frames+=30;feed.midpoints+=28;tick(1000);
        assertEquals(30,field("fps"));assertEquals(28,field("generatedFps"));
    }
    @Test public void hiddenHealthToggle()throws Exception{
        screen.setShortcut(()->{});
        Display d=panel();screen.resume();idle();expectOn(d);
        Button hp=quick("Health off");
        assertFalse((boolean)field("showHealth"));
        assertEquals("Show health strip",hp.getContentDescription());
        assertEquals(42,hp.getLeft());
        assertTrue(hp.getWidth()>=200&&hp.getHeight()>=96);
        assertTrue(hp.getRight()<quick("FPS on").getLeft());
        assertEquals(hp.getTop(),quick("FPS on").getTop());
        tap(hp);assertSame(hp,quick("Health on"));
        assertTrue((boolean)field("showHealth"));
        assertEquals("Hide health strip",hp.getContentDescription());
        tap(quick("FPS on"));assertSame(hp,quick("Health on"));
        screen.pause();idle();screen.resume();idle();expectOn(d);
        tap(quick("Health on"));assertFalse((boolean)field("showHealth"));
        assertNotNull(quick("FPS off"));assertNotNull(quick("Frame settings"));
        assertTrue(feed.enabled);
    }
    @Test public void initiallyHiddenToggleWithoutMenu()throws Exception{
        screen=new ThorScreen(owner.get(),feed,false);
        Display d=panel();screen.resume();idle();expectOn(d);
        tick(1000);assertEquals(0,feed.counterReads);
        assertTrue(quick("FPS off").performClick());idle();
        feed.frames+=60;tick(1000);
        assertEquals(60,field("fps"));assertEquals(RadarView.HIDDEN,field("generatedFps"));
        assertTrue(quick("FPS on").performClick());idle();
        assertEquals(-1,field("fps"));
    }
    @Test public void separatesOriginalAndGeneratedRates()throws Exception{
        feed.midpoints=122;
        Display d=panel();screen.resume();idle();expectOn(d);
        assertEquals(-1,field("generatedFps"));
        feed.frames=30;feed.midpoints+=29;
        tick(1000);
        assertEquals(30,field("fps"));assertEquals(29,field("generatedFps"));
        feed.frames+=30;
        tick(1000);
        assertEquals(30,field("fps"));assertEquals(0,field("generatedFps"));
        screen.pause();feed.frames=310;feed.midpoints=412;
        screen.resume();idle();expectOn(d);
        assertEquals(-1,field("generatedFps"));
        feed.frames+=29;feed.midpoints+=28;tick(1000);
        assertEquals(29,field("fps"));assertEquals(28,field("generatedFps"));
        // A reset, an unavailable feed and subsequent startup each get a
        // fresh baseline. Never fill in a successful midpoint by assumption.
        feed.midpoints=0;tick(1000);assertEquals(-1,field("generatedFps"));
        feed.midpoints=-1;tick(1000);assertEquals(RadarView.HIDDEN,field("generatedFps"));
        feed.midpoints=25;tick(1000);assertEquals(-1,field("generatedFps"));
    }
    @Test public void launcherUsesNoFeedOrCounterBuffer() throws Exception {
        screen = new ThorScreen(owner.get());
        screen.resume();
        idle();
        assertNull(lower());
        assertNull(field("sample"));
        Display d = panel();
        assertEquals(d.getDisplayId(), lower().getDisplay().getDisplayId());
        for (ThorScreen.Scene state : ThorScreen.Scene.values()) {
            screen.scene(state, "", "");
            tick(1150);
            assertNotNull(lower());
            assertNull(field("sample"));
            assertNull(model());
        }
        screen.setEnabled(false);
        expectOff();
        screen.setEnabled(true);
        idle();
        assertNotNull(lower());
        assertEquals(0,feed.reads);
        assertEquals(0,feed.counterReads);
    }

    @Test public void pausedAndSettingsHaveNoLiveWork() throws Exception {
        int[] toggles = {0};
        List<Boolean> changes = new ArrayList<>();
        screen.setFpsListener(changes::add);
        screen.setShortcut(() -> ++toggles[0]);
        Display d = panel();
        screen.resume();
        idle();
        expectOn(d);
        tap(quick("FPS on"));
        assertEquals(java.util.Arrays.asList(false),changes);
        int reads = feed.reads, counters = feed.counterReads;
        for (ThorScreen.Scene state : new ThorScreen.Scene[]{ThorScreen.Scene.PAUSED,ThorScreen.Scene.SETTINGS,
                ThorScreen.Scene.PREPARING,ThorScreen.Scene.EXIT}) {
            screen.scene(state, "", "");
            tick(1100);
            assertFalse(feed.enabled);
            assertNotNull(lower());
            assertFalse(model().visible);
            assertEquals(reads,feed.reads);
            assertEquals(counters,feed.counterReads);
            if (state == ThorScreen.Scene.PAUSED) tap(quick("Frame settings"));
            if (state == ThorScreen.Scene.SETTINGS) tap(quick("Cancel changes"));
        }
        assertEquals(2,toggles[0]);
        screen.scene(ThorScreen.Scene.GAME,"","");
        idle();
        expectOn(d);
        assertTrue(feed.reads>reads);
        assertEquals(counters,feed.counterReads);
        tap(quick("FPS off"));
        assertEquals(java.util.Arrays.asList(false,true),changes);
        assertTrue(feed.counterReads>counters);
    }

    @Test public void suppressAmbiguousPanels()throws Exception{
        screen=new ThorScreen(owner.get(),feed,false);
        add("w1240dp-h1080dp-land-mdpi",0);
        add("w1240dp-h1080dp-land-mdpi",Display.FLAG_PRIVATE|Display.FLAG_PRESENTATION);
        add("w1920dp-h1080dp-land-mdpi",Display.FLAG_PRESENTATION);
        screen.resume();idle();expectOff();
        Display first=panel();expectOn(first);
        tick(1200);assertEquals(0,feed.counterReads);
        Display second=panel();expectOff();
        remove(first);expectOn(second);
        shadowOf(second).setState(Display.STATE_OFF);idle();expectOff();
        shadowOf(second).setState(Display.STATE_ON);idle();expectOn(second);
        screen.pause();idle();expectOff();
        ShadowBuild.setModel("Other");
        screen.resume();idle();expectOff();
        System.out.println("ThorScreen passed incompatible, private, duplicate and power-state suppression");
    }
}
