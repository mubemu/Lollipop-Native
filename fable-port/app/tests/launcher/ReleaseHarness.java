package io.candy.fableport;

import android.content.*;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowBuild;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static io.candy.fableport.PlayerOptions.Option.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=35,qualifiers="w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public final class ReleaseHarness {
    private LauncherActivity app;
    private ActivityController<LauncherActivity> activity;
    private ReleaseMenu menu;
    private Object get(String field)throws Exception{
        java.lang.reflect.Field f=LauncherActivity.class.getDeclaredField(field);f.setAccessible(true);return f.get(app);
    }
    private ReleaseMenu.Model model()throws Exception{return (ReleaseMenu.Model)get("model");}
    private void fonts(Context c)throws Exception{
        android.content.res.AssetManager a=c.getAssets();
        a.getClass().getMethod("addAssetPath",String.class).invoke(a,System.getProperty("fixture.assets"));
        for(String f:new String[]{"Barlow-SemiBold","BarlowCondensed-BlackItalic","BarlowCondensed-ExtraBold"})
            try(InputStream input=a.open("type/"+f+".ttf")){assertTrue(input.read()>=0);}
    }
    private void settle()throws Exception{
        for(int i=0;i<500;i++){
            shadowOf(Looper.getMainLooper()).idle();
            if(get("task")==null)return;
            Thread.sleep(5);
        }
        fail("storage did not finish");
    }
    private void launch(Fixture.State state)throws Exception{
        Fixture.reset(state);ShadowBuild.setBoard("kalama");ShadowBuild.setModel("AYN Thor");
        fonts(RuntimeEnvironment.getApplication());
        activity=Robolectric.buildActivity(LauncherActivity.class);
        app=activity.get();fonts(app);app.setTheme(android.R.style.Theme_Material_NoActionBar_Fullscreen);
        activity.setup();menu=(ReleaseMenu)get("menu");settle();
    }
    @After public void close(){if(activity!=null)activity.pause().stop().destroy();}
    private void shot(String name)throws Exception{shot(name,1280,720);}
    private void shot(String name,int w,int h)throws Exception{
        for(int i=0;i<menu.getChildCount();i++){View v=menu.getChildAt(i);v.animate().cancel();v.setTranslationX(0);}
        menu.animate().cancel();menu.setAlpha(1);
        menu.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        menu.layout(0,0,w,h);
        for(int i=0;i<menu.getChildCount();i++){
            View v=menu.getChildAt(i);
            if(v.getVisibility()==View.VISIBLE){
                assertTrue(name,v.getWidth()>0&&v.getLeft()>=0&&v.getRight()<=w+1);
                assertTrue(name,v.getHeight()>0&&v.getTop()>=0&&v.getBottom()<=h+1);
                assertNotNull(v.getContentDescription());
            }
        }
        Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        menu.draw(new Canvas(image));
        try(FileOutputStream out=new FileOutputStream(new File(System.getProperty("fixture.out"),name+".png"))){
            assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,out));
        }
        image.recycle();
    }
    private void key(int key){
        for(int action:new int[]{0,1})assertTrue(app.dispatchKeyEvent(new KeyEvent(action,key)));
    }
    @Test public void coverAndSections()throws Exception{
        launch(Fixture.State.READY);
        assertTrue(model().cover);assertEquals(8,model().rows.size());
        shot("main");shot("main-thor",1920,1080);shot("compact",960,540);
        String[] pages={"","graphics","frames","saves","drivers","settings","about"};
        for(int i=1;i<=6;i++){
            app.choose(i,1);shot(pages[i]);
            if(i==3){app.choose(3,1);shot("xendroid");app.back();}
            if(i==5){app.choose(3,1);shot("confirmation");app.back();}
            if(i==6){app.choose(2,1);shot("driver-info");app.back();}
            key(KeyEvent.KEYCODE_BUTTON_B);assertTrue(model().cover);
        }
        key(KeyEvent.KEYCODE_DPAD_DOWN);
        assertTrue(menu.getChildAt(7).isSelected());
        shot("cocoon");key(KeyEvent.KEYCODE_BUTTON_A);shot("cocoon-help");
        app.back();app.back();shot("exit");app.back();
        assertFalse(app.isFinishing());
    }
    @Test public void launchDefaultsAndCancellation()throws Exception{
        launch(Fixture.State.READY);
        SharedPreferences settings=app.getSharedPreferences("launcher",0);
        PlayerOptions p=PlayerOptions.read(settings);
        assertEquals(30,p.rate());assertEquals(60,p.output(true));assertEquals(30,p.output(false));
        assertEquals(3,p.lead());assertEquals(100,p.flow());assertTrue(p.on(GUARD)&&p.on(QUALITY));
        assertFalse(p.on(PACE)||p.on(HISTORY)||p.on(GRAIN)||p.on(DEPTH)||p.on(DETAIL)||p.on(AA)||p.on(RES));
        assertTrue(p.on(PANEL)&&p.on(FPS)&&PlayerOptions.local(settings));
        app.choose(1,1);app.choose(0,1);app.back();
        assertFalse(PlayerOptions.read(settings).on(RES));
        app.choose(1,1);app.choose(0,1);app.choose(1,1);app.choose(1,1);app.apply();
        p=PlayerOptions.read(settings);assertTrue(p.on(RES));assertEquals(60,p.rate());assertFalse(p.wantsFrames());
        app.choose(2,1);app.defaults();app.apply();
        p=PlayerOptions.read(settings);assertFalse(p.on(RES));assertEquals(30,p.rate());assertTrue(p.wantsFrames());
        Intent intent=p.attach(new Intent());
        PlayerOptions quick=PlayerOptions.from(intent);
        quick.panel(app,1,30,1,1,1,75,0);quick.toggle(app,FPS,false);quick.toggle(app,GUARD,false);
        PlayerOptions.collect(app,settings);p=PlayerOptions.read(settings);
        assertTrue(settings.getAll().toString(),p.on(PACE)&&p.on(HISTORY));
        assertFalse(settings.getAll().toString(),p.on(GUARD)||p.on(FPS)||p.on(QUALITY));
        assertEquals(75,p.flow());assertEquals(1,p.lead());
        settings.edit().putInt("rate",0).putBoolean("grain",true).putBoolean("localSave",false)
                .putString("driver","turnipz050").commit();
        assertFalse(PlayerOptions.local(settings));assertTrue(PlayerOptions.read(settings).on(GRAIN));
        assertEquals(60,PlayerOptions.read(settings).rate());
        assertEquals(SessionFiles.Driver.TURNIP_Z,DriverChoice.wanted(settings));
        Intent shortcut=CocoonShortcut.launch(app);
        assertEquals(CocoonShortcut.PLAY,shortcut.getAction());assertNull(shortcut.getExtras());
        assertEquals(LauncherActivity.class.getName(),shortcut.getComponent().getClassName());
    }
    @Test public void liveFocusAndTouch()throws Exception{
        launch(Fixture.State.READY);
        shot("wide",1600,720);
        assertTrue(menu.getChildAt(1).performClick());
        assertEquals("GRAPHICS",model().id);
        key(KeyEvent.KEYCODE_DPAD_RIGHT);assertEquals("960 × 540",model().rows.get(0).value);
        key(KeyEvent.KEYCODE_BUTTON_START);
        assertEquals("HOME",model().id);assertTrue(menu.getChildAt(1).isSelected());
        app.choose(1,1);key(KeyEvent.KEYCODE_BUTTON_X);
        assertEquals("1280 × 720",model().rows.get(0).value);key(KeyEvent.KEYCODE_BUTTON_B);
        assertTrue(model().summary.contains("960"));
        app.choose(5,1);app.choose(3,1);app.choose(0,1);
        assertEquals("SETTINGS",model().id);assertTrue(PlayerOptions.read(app.getSharedPreferences("launcher",0)).on(RES));
        app.choose(3,1);app.choose(1,1);app.back();app.back();
        assertFalse(PlayerOptions.read(app.getSharedPreferences("launcher",0)).on(RES));
    }
    @Test public void gameSetupAndResumeChoice()throws Exception{
        launch(Fixture.State.READY);
        Path dir=app.getNoBackupFilesDir().toPath();
        save(1).commit(dir);save(2).commit(dir);
        Files.write(dir.resolve("saves/import.pending"),save(3).encode(false));
        java.lang.reflect.Method refresh=LauncherActivity.class.getDeclaredMethod("prepare");
        refresh.setAccessible(true);refresh.invoke(app);settle();
        assertTrue(model().id.startsWith("message-"));app.back();
        assertEquals("SAVES",model().id);shot("recovery");
        app.choose(7,1);settle();shot("import-confirm");
        assertEquals("Cancel",model().rows.get(0).name);app.choose(0,1);settle();
        assertArrayEquals(save(2).encode(false),SaveTransfer.export(dir,false));
        app.choose(7,1);settle();app.choose(1,1);settle();
        assertEquals("message-Save ready",model().id);app.back();
        assertArrayEquals(save(3).encode(false),SaveTransfer.export(dir,false));
        assertArrayEquals(save(2).encode(false),SaveTransfer.previous(dir).encode(false));
        assertFalse(SaveTransfer.details(dir).pending);
        assertTrue(model().intro.startsWith("Last saved"));
        app.choose(1,1);shot("temporary");assertFalse(PlayerOptions.local(app.getSharedPreferences("launcher",0)));
    }
    @Test public void fallback()throws Exception{
        launch(Fixture.State.NATIVE);assertTrue(model().summary.contains("missing"));
        app.choose(2,1);shot("no-lsfg");app.back();
        app.choose(3,1);app.choose(2,1);
        app.onActivityResult(43,0,null);assertEquals("SAVES",model().id);
    }
    @Test public void buildInstalledGame()throws Exception{
        launch(Fixture.State.BUILD);assertEquals("Build game",model().rows.get(0).name);
        shot("build");app.choose(0,1);settle();
        assertEquals("Play game",model().rows.get(0).name);
        assertFalse(menu.getKeepScreenOn());assertEquals(1,Fixture.installs);
    }
    @Test public void storage()throws Exception{
        launch(Fixture.State.REMOVED);shot("error");app.back();assertTrue(model().cover);
        Fixture.state=Fixture.State.EMPTY;app.choose(0,1);settle();shot("setup");assertEquals("Select ISO",model().rows.get(0).name);
        app.choose(0,1);app.onActivityResult(42,-1,new Intent().setData(android.net.Uri.parse("content://fake/disc")));
        for(int i=0;i<100&&!Fixture.progressPosted;i++)Thread.sleep(5);
        shadowOf(Looper.getMainLooper()).idle();shot("install");assertTrue(menu.getKeepScreenOn());app.back();settle();
        assertFalse(menu.getKeepScreenOn());app.back();settle();assertEquals("Select ISO",model().rows.get(0).name);
        assertEquals(1,Fixture.installs);
    }
    private SaveTransfer save(int n)throws Exception{
        byte[] data=new byte[24768];
        ByteBuffer.wrap(data).putInt(0x01330232).putInt(n);
        return SaveTransfer.open(new ByteArrayInputStream(data));
    }
    @Test public void syntheticSaveRotationAndRecovery()throws Exception{
        Path dir=Files.createTempDirectory("save-fixture-");
        SaveTransfer one=save(1),two=save(2);
        assertFalse(one.commit(dir));assertTrue(two.commit(dir));
        assertArrayEquals(one.encode(false),SaveTransfer.previous(dir).encode(false));
        assertArrayEquals(two.encode(false),SaveTransfer.open(new ByteArrayInputStream(SaveTransfer.export(dir,true))).encode(false));
        assertTrue(SaveTransfer.previous(dir).commit(dir));
        assertArrayEquals(one.encode(false),SaveTransfer.export(dir,false));
        Files.write(dir.resolve("saves/import.pending"),two.encode(false));
        assertTrue(SaveTransfer.details(dir).pending);
        assertTrue(SaveTransfer.pending(dir).commit(dir));
        assertFalse(SaveTransfer.details(dir).pending);
        assertArrayEquals(two.encode(false),SaveTransfer.export(dir,false));
        Files.write(dir.resolve("saves/import.pending"),two.encode(false));
        assertFalse(SaveTransfer.details(dir).pending);
        byte[] damaged=one.encode(true);damaged[0]=0;
        try{SaveTransfer.open(new ByteArrayInputStream(damaged));fail();}catch(IOException expected){}
        assertArrayEquals(two.encode(false),SaveTransfer.export(dir,false));
    }
}
