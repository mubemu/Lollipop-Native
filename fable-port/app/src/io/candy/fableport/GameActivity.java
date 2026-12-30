package io.candy.fableport;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.system.Os;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.WindowManager;
import java.io.IOException;
import org.libsdl.app.SDLActivity;
import org.libsdl.app.SDLControllerManager;
import org.libsdl.app.SDLSurface;
import static io.candy.fableport.PlayerOptions.Option.*;

/** SDL owns the actual gamepad, surface, input queue and native main thread. */
public final class GameActivity extends SDLActivity {
    private SessionFiles.Session session;
    private String failure;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private static native long nativeFrames();
    private static native long generatedFrames();
    private boolean showGenerated,hasResource;
    private int sourceRate=30;
    private static native boolean setFrameOptions(int enabled,int rate,int pacing,int history,int lead,int flow,int quality);
    private static native int frameStatus();
    private static native int frameRepair(int enabled);
    private FramePanel frameMenu;
    private final ThorShortcut modeShortcut=new ThorShortcut(ThorShortcut.Route.MODE_IF_DELIVERED);
    private final android.util.SparseBooleanArray menuDown=new android.util.SparseBooleanArray();
    private SDLSurface gameSurface;
    private boolean rateHint;
    private boolean backHeld;
    private long lastBack=-1000;
    private static boolean thor(){
        return "AYN Thor".equals(android.os.Build.MODEL)&&"kalama".equals(android.os.Build.BOARD);
    }
    // The lower-right Return button can arrive through the built-in pad,
    // an Android BACK event without a scan code, or the activity callback.
    // Never consume the B face button, volume, Home or unrecognized inputs.
    private boolean backControl(KeyEvent e){
        if(!thor()||e.getKeyCode()!=KeyEvent.KEYCODE_BACK||e.getScanCode()==305||
                e.isFromSource(InputDevice.SOURCE_MOUSE))return false;
        if(e.getAction()==KeyEvent.ACTION_DOWN){
            if(!e.isCanceled()&&e.getRepeatCount()==0&&!backHeld){
                backHeld=true;returnMenu();
            }
        }else if(e.getAction()==KeyEvent.ACTION_UP)backHeld=false;
        return true;
    }
    private void returnMenu(){
        long now=android.os.SystemClock.uptimeMillis();
        if(now-lastBack<220)return;
        lastBack=now;

        toggleFrameMenu();
    }
    @Override public void onBackPressed(){
        if(frameMenu!=null&&thor()&&!isFinishing()&&!isDestroyed()){
            returnMenu();return;
        }
        super.onBackPressed();
    }
    private void requestOutput(boolean fast){
        if(!thor()||gameSurface==null||fast==rateHint)return;
        android.view.Surface surface=gameSurface.getHolder().getSurface();
        if(!surface.isValid())return;
        try{
            // Only the live game layer opts into high-rate presentation.
            // Do not switch the display mode or change any system setting.
            surface.setFrameRate(fast?120f:0f,android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                    android.view.Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS);
            rateHint=fast;

        }catch(IllegalArgumentException|IllegalStateException rejected){
            // The system keeps the current display mode.
        }
    }
    private static native long readRadar(int[] frame);
    private static native void enableRadar(boolean on);
    private ThorScreen lower;

    private SessionFiles.Driver driver;
    private PlayerOptions options;
    private boolean presented;
    private final Runnable confirmDevice=new Runnable(){
        public void run(){
            if(isFinishing()||isDestroyed()||mBrokenLibraries||presented)return;
            if(nativeFrames()==0){handler.postDelayed(this,500);return;}
            presented=true;
            DriverChoice.presented(GameActivity.this,driver);
            gameplayScene();
        }
    };
    private void gameplayScene(){
        if(lower==null||frameMenu!=null&&frameMenu.open())return;
        if(presented)lower.scene(ThorScreen.Scene.GAME,"","");
        else lower.scene(ThorScreen.Scene.PREPARING,"Starting game","Preparing graphics");
    }
    private static void env(String name,int value)throws android.system.ErrnoException{
        Os.setenv("THOR_"+name,Integer.toString(value),true);
    }
    private static void env(String name,boolean value)throws android.system.ErrnoException{
        env(name,value?1:0);
    }
    private void configure() throws Exception {
        options=PlayerOptions.from(getIntent());
        String volume=getIntent().getStringExtra("volume");
        if(volume==null)throw new IOException("Start from Lollipop Native.");
        Card card=Card.select(this,volume);
        session=SessionFiles.claim(card.privateRoot(this),getCacheDir().toPath(),card.root,card.volume,
                getIntent().getStringExtra("ticket"),card.identity(this),getIntent().getBooleanExtra("localSave",true));
        Os.setenv("REX_ANDROID_STORAGE_DIR",session.user.toString(),true);
        Os.setenv("SDL_ANDROID_BLOCK_ON_PAUSE","0",true);
        Os.setenv("SDL_ORIENTATIONS","LandscapeLeft",true);
        env("GAMEPLAY",true);
        // 540p changes scene percentage. The swapchain and HUD remain at 720p.
        env("LOW_RESOLUTION",false);
        env("SCENE_PROFILE",options.on(RES));
        env("SKELETAL_DETAIL",options.on(DETAIL));
        env("GRAIN",options.on(GRAIN));
        env("DOF",options.on(DEPTH));

        try{
            java.nio.file.Path data=SessionFiles.privateFrameGen(card.privateRoot(this));
            if(data!=null){
                Os.setenv("THOR_LSFG_RESOURCE",data.toString(),true);
                hasResource=true;
            }
        }catch(IOException|SecurityException unavailable){hasResource=false;}
        sourceRate=options.rate();
        showGenerated=hasResource&&options.wantsFrames();
        env("FXAA",options.on(AA));
        env("FRAME_LIMIT",sourceRate);
        env("LSFG_MODE",showGenerated?2:0);
        env("LSFG_PANEL",true);
        env("LSFG_PACING",options.get(PACE));
        env("LSFG_HISTORY",options.get(HISTORY));
        env("LSFG_LEAD",options.lead());
        env("LSFG_FLOW",options.flow());
        env("LSFG_QUALITY",options.get(QUALITY));
        env("LSFG_REPAIR",options.on(GUARD)?2:1);
        env("PANEL_CLOCK",thor());
        env("PAIR_TIMING",thor());
        env("PAIR_PHASE",thor());

        // Scene and shader correctness switches. LOG here refers to the GPU logarithm.
        env("LIGHT_CUT",3);
        env("BACKED_NULLS",true);
        env("HUD_LOG",true);
        env("SHADOW_LOG",true);
        env("DEPTH_DIRECT",true);
        env("FENCE_COHERENT",true);
        env("DUAL_HDR",2);
        env("STATIC_UBO",3);
        env("PIPELINE_BIND",true);
        env("XFER_BOUNDS",2);
        env("FINAL",true);
        env("RESOLVE_FIXED",6);
        env("RECT_SCOPE",2);
        env("TRANSFER_LOAD",false);
        env("EXPORT_DIRECT",2);
        env("EXPORT_COMPACT",true);
        env("GPU_MOVE",2);
        env("MOVE_REUSE",2);
        env("MOVE_TICKETS",2);
        env("MOVE_CERTIFY",true);

        driver=DriverChoice.begin(this,SessionFiles.Driver.select(getIntent().getStringExtra("driver")));
        Os.setenv("THOR_CUSTOM_DRIVER",driver.id,true);
        boolean enhanced=driver==SessionFiles.Driver.THOR_360;
        // The command processor rechecks the initialized Vulkan device and driver version.
        env("QA_TAIL",0);
        env("POINT_RUN",0);
        env("POINT_FAST",0);
        env("SAMPLE_SIG",0);
        env("QA_DEPTH_MODE",enhanced?2:0);
        env("POINT_PLAYER",enhanced);
        env("SAMPLE_PLAYER",enhanced);
        env("RECIPE_UNION",enhanced);
        env("SCENE_TUNING",enhanced?4:0);
    }
    @Override protected void onCreate(Bundle state){
        try {configure();}
        catch(Exception error){
            failure="Could not start the game. Reopen Lollipop Native.";
            Log.e("Lollipop","Game preparation failed",error);
        }
        getWindow().setDecorFitsSystemWindows(false);
        super.onCreate(state);
        if(mBrokenLibraries)return;
        LauncherActivity.fullscreen(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(!hasResource)showGenerated=false;
        if(session!=null){
            frameMenu=new FramePanel(this,new FramePanel.Host(){
                public boolean change(int enabled,int rate,int pacing,int history,int lead,int flow,int quality){
                    if(!setFrameOptions(enabled,rate,pacing,history,lead,flow,quality))return false;
                    options.panel(GameActivity.this,enabled,rate,pacing,history,lead,flow,quality);
                    showGenerated=enabled!=0;sourceRate=rate;
                    requestOutput(showGenerated&&sourceRate==60);
                    return true;
                }
                public int status(){return frameStatus();}
                public int repair(int enabled){
                    int result=frameRepair(enabled);
                    if(enabled>=0&&result==1)options.toggle(GameActivity.this,GUARD,enabled!=0);
                    return result;
                }
                public long originals(){return nativeFrames();}
                public long midpoints(){return generatedFrames();}
                public void dismiss(){closeFrameMenu();}
            },hasResource,sourceRate,showGenerated);
            frameMenu.configure(options.get(PACE),options.get(HISTORY),options.lead(),options.flow(),options.get(QUALITY));
            frameMenu.setFps(options.on(FPS));
            addContentView(frameMenu,new android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        }
        if(session!=null&&options.on(PANEL)){
            lower=new ThorScreen(this,new ThorScreen.Feed(){
                public void enable(boolean on){enableRadar(on);}
                public long read(int[] destination){return readRadar(destination);}
                public int status(){return frameStatus();}
                public long originals(){return nativeFrames();}
                public long generated(){return showGenerated?generatedFrames():-1;}
            },options.on(FPS));
            lower.setShortcut(this::toggleFrameMenu);
            lower.setFpsListener(enabled->{
                options.toggle(this,FPS,enabled);
                frameMenu.setFps(enabled);
            });
            gameplayScene();
        }
    }
    private void closeFrameMenu(){
        if(frameMenu!=null)frameMenu.closePanel();
        gameplayScene();
    }
    private void cancelPanelInput(){
        backHeld=false;modeShortcut.cancel();menuDown.clear();closeFrameMenu();
    }
    private void toggleFrameMenu(){
        if(frameMenu==null||mBrokenLibraries||isFinishing()||isDestroyed())return;
        if(frameMenu.open()){closeFrameMenu();return;}

        int pad=controller();
        if(pad>=0)for(int axis=0;axis<4;axis++)SDLControllerManager.onNativeJoy(pad,axis,0f);
        frameMenu.showPanel();
        if(lower!=null)lower.scene(ThorScreen.Scene.SETTINGS,"Frame generation","B to return to the game");
    }
    @Override protected void onResume(){
        super.onResume();
        if(lower!=null){lower.setShortcut(this::toggleFrameMenu);gameplayScene();lower.resume();}
        if(!presented&&!mBrokenLibraries&&session!=null)handler.postDelayed(confirmDevice,400);
        requestOutput(showGenerated&&sourceRate==60);
    }
    @Override protected void onPause(){
        handler.removeCallbacks(confirmDevice);
        cancelPanelInput();
        requestOutput(false);
        if(lower!=null){
            lower.scene(isFinishing()?ThorScreen.Scene.EXIT:ThorScreen.Scene.PAUSED,
                    isFinishing()?"Back to menu":"Game suspended","");
            lower.setShortcut(null);
        }
        super.onPause();
    }
    @Override protected void onStop(){
        if(lower!=null)lower.pause();
        super.onStop();
    }
    @Override public void loadLibraries(){
        if(failure!=null||session==null)throw new IllegalStateException(failure);
        super.loadLibraries();
        System.load(session.module.toString());
    }
    @Override protected String[] getLibraries(){return new String[]{"c++_shared","SDL3","rexruntime"};}
    @Override protected String getMainSharedObject(){return session.module.toString();}
    @Override protected String[] getArguments(){return session.arguments();}
    @Override protected SDLSurface createSDLSurface(Context context){
        SDLSurface surface=super.createSDLSurface(context);
        gameSurface=surface;
        surface.getHolder().addCallback(new android.view.SurfaceHolder.Callback(){
            public void surfaceCreated(android.view.SurfaceHolder h){requestOutput(showGenerated&&sourceRate==60);}
            public void surfaceChanged(android.view.SurfaceHolder h,int f,int w,int b){}
            public void surfaceDestroyed(android.view.SurfaceHolder h){rateHint=false;}
        });
        // SDL adds the view to a RelativeLayout. Without explicit MATCH_PARENT
        // the holder's buffer size becomes the measured view size on the Thor.
        surface.setLayoutParams(new android.widget.RelativeLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        surface.getHolder().setFixedSize(1280,720);
        return surface;
    }
    private static boolean gamepad(InputDevice d){
        return d!=null && !d.isVirtual() && (d.supportsSource(InputDevice.SOURCE_GAMEPAD)
                                           || d.supportsSource(InputDevice.SOURCE_JOYSTICK));
    }
    private static int controller(){
        for(int id:InputDevice.getDeviceIds()){
            InputDevice d=InputDevice.getDevice(id);
            if(gamepad(d)&&SDLControllerManager.isDeviceSDLJoystick(id))return id;
        }
        return -1;
    }
    // Keyboard controls use an existing SDL pad. Physical pad events go directly to SDL.
    static int button(int code){
        switch(code){
            case KeyEvent.KEYCODE_A:case KeyEvent.KEYCODE_ENTER:return KeyEvent.KEYCODE_BUTTON_A;
            case KeyEvent.KEYCODE_B:case KeyEvent.KEYCODE_ESCAPE:return KeyEvent.KEYCODE_BUTTON_B;
            case KeyEvent.KEYCODE_X:return KeyEvent.KEYCODE_BUTTON_X;
            case KeyEvent.KEYCODE_Y:return KeyEvent.KEYCODE_BUTTON_Y;
            case KeyEvent.KEYCODE_SPACE:return KeyEvent.KEYCODE_BUTTON_START;
            case KeyEvent.KEYCODE_Q:return KeyEvent.KEYCODE_BUTTON_L1;
            case KeyEvent.KEYCODE_E:return KeyEvent.KEYCODE_BUTTON_R1;
            case KeyEvent.KEYCODE_DPAD_UP:case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_BUTTON_A:case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BUTTON_X:case KeyEvent.KEYCODE_BUTTON_Y:
            case KeyEvent.KEYCODE_BUTTON_START:case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_BUTTON_L1:case KeyEvent.KEYCODE_BUTTON_R1:return code;
            default:return 0;
        }
    }
    @Override public void onWindowFocusChanged(boolean focused){
        if(!focused){cancelPanelInput();}
        super.onWindowFocusChanged(focused);
        if(focused && !mBrokenLibraries) {
            // This targets only joystick motion in this game's focused view.
            android.view.View target=getCurrentFocus();
            if(target!=null && target.isAttachedToWindow()){
                target.requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_JOYSTICK);
            }
        }
    }
    @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent e){
        if(frameMenu!=null&&frameMenu.open()&&e.isFromSource(InputDevice.SOURCE_JOYSTICK)){
            if(e.getActionMasked()==android.view.MotionEvent.ACTION_MOVE)frameMenu.motion(e);
            return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(frameMenu!=null){
            final int code=e.getKeyCode();
            final boolean active=!mBrokenLibraries&&session!=null&&hasWindowFocus()&&!isFinishing()&&!isDestroyed();
            if((active||backHeld)&&backControl(e))return true;
            int route=modeShortcut.dispatch(e,active);
            if(route==ThorShortcut.TOGGLE)returnMenu();
            if(route!=ThorShortcut.PASS)return true;
            if(e.getAction()==KeyEvent.ACTION_UP&&menuDown.get(code)){
                menuDown.delete(code);return true;
            }
            if(frameMenu.open()&&(!e.isSystem() || code==KeyEvent.KEYCODE_BACK)){
                if(e.getAction()==KeyEvent.ACTION_DOWN){
                    menuDown.put(code,true);
                    if(e.getRepeatCount()==0)frameMenu.key(code);
                    return true;
                }
                // A release for a button pressed before opening still belongs to SDL.
            }
        }
        if(!mBrokenLibraries && !gamepad(e.getDevice()) && !e.isFromSource(InputDevice.SOURCE_GAMEPAD)
                && !e.isFromSource(InputDevice.SOURCE_JOYSTICK)){
            int button=button(e.getKeyCode());
            int id=button!=0?controller():-1;
            if(id>=0){
                if(e.getAction()==KeyEvent.ACTION_DOWN){
                    if(e.getRepeatCount()==0)SDLControllerManager.onNativePadDown(id,button,0);
                    return true;
                }
                if(e.getAction()==KeyEvent.ACTION_UP){
                    SDLControllerManager.onNativePadUp(id,button,0);
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(e);
    }
    @Override protected void onDestroy(){
        cancelPanelInput();
        if(lower!=null){lower.pause();lower=null;}
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
        if(session!=null)try {session.close();} catch(IOException error) {Log.w("FableBoot","Lease close",error);}
        // The SDL singleton and native static state belong to this short-lived child only.
        if(isFinishing()&&getPackageName().concat(":game").equals(android.app.Application.getProcessName()))
            android.os.Process.killProcess(android.os.Process.myPid());
    }
}
