package io.candy.fableport;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import java.io.IOException;
import java.nio.file.Path;
import java.text.DateFormat;
import java.util.Date;
import static io.candy.fableport.PlayerOptions.Option.*;
import io.candy.fableport.PlayerOptions.Option;
import io.candy.fableport.ReleaseMenu.Model;
import io.candy.fableport.SessionFiles.Driver;

/** Accept a Play action only. Media paths, launch tickets and runtime options always originate here. */
public final class LauncherActivity extends Activity implements ReleaseMenu.Input {
    private static final int PLAY=41,PICK_ISO=42,PICK_SAVE=43,EXPORT_ZIP=44,EXPORT_RAW=45,PICK_TREE=46;
    private enum Page { HOME,GRAPHICS,FRAMES,SAVES,DRIVERS,SETTINGS,ABOUT,XENDROID }
    private static final String[] HOME={"Play game","Graphics","Frame generation","Saves","Drivers","Settings","About","Add to Cocoon"};
    private static final Driver[] DRIVERS={Driver.THOR_360,Driver.SYSTEM,Driver.TURNIP_Z,Driver.MESA_CONTROL};

    private SharedPreferences settings;
    private PlayerOptions options,draft;
    private ReleaseMenu menu;
    private ThorScreen lower;
    private Page page=Page.HOME;
    private final int[] focus=new int[Page.values().length];
    private Model model;
    private String dialog,body,yes;
    private Runnable accepted;
    private int decision;
    private boolean game,foreground,direct,canImport,hasFrames,cancelling,finishing,recheckAfterPicker;
    private boolean recovering,driverMissing;
    private Thread task;
    private Intent prepared;
    private MobileSetup transfer;
    private boolean canBuild;
    private int setupSerial;
    private long startedAt;
    private int picker,done=-1,stick;
    private String detail="",message="",stage="",jobTitle="",lastDriver="";
    private Driver driver=Driver.SYSTEM;
    private SaveTransfer.Details slot=new SaveTransfer.Details(0,false,false);
    private boolean busy(){return task!=null||picker!=0||game;}
    private boolean alive(){return !isFinishing()&&!isDestroyed();}
    private Path root(){return getNoBackupFilesDir().toPath();}
    private boolean local(){return PlayerOptions.local(settings);}
    private String profile(){return local()?"Local save":"Temporary session";}
    private String lastSaved(){
        if(slot.modified<0)return "Local save unavailable";
        if(slot.modified==0)return "No local save yet";
        return "Last saved  "+DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT)
                .format(new Date(slot.modified));
    }

    static void fullscreen(Activity activity){
        WindowInsetsController ui=activity.getWindow().getInsetsController();
        if(ui!=null){
            ui.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            ui.hide(WindowInsets.Type.systemBars());
        }
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().setDecorFitsSystemWindows(false);
        settings=getSharedPreferences("launcher",MODE_PRIVATE);
        if(state!=null){
            picker=state.getInt("picker");
            recheckAfterPicker=picker!=0;
            game=state.getBoolean("game");
            int saved=state.getInt("page");
            if(saved>=0&&saved<Page.values().length)page=Page.values()[saved];
            focus[page.ordinal()]=Math.max(0,state.getInt("focus"));
        }
        if(!game)PlayerOptions.collect(this,settings);
        options=PlayerOptions.read(settings);
        if(page==Page.GRAPHICS||page==Page.FRAMES)draft=options.copy();
        menu=new ReleaseMenu(this,this);
        setContentView(menu);menu.requestFocus();fullscreen(this);
        lower=new ThorScreen(this);
        lower.setEnabled(options.on(PANEL));
        direct=state==null&&CocoonShortcut.PLAY.equals(getIntent().getAction());
        if(!busy())prepare();else redraw();
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        if(CocoonShortcut.PLAY.equals(intent.getAction())&&page==Page.HOME&&dialog==null&&
                !game&&picker==0&&transfer==null){
            direct=true;
            if(prepared==null&&task==null)prepare();else continueShortcut();
        }
    }
    private void continueShortcut(){
        if(!direct||busy()||!alive()||!foreground||!hasWindowFocus())return;
        direct=false;
        if(prepared!=null&&!recovering&&!slot.pending&&dialog==null&&page==Page.HOME)play();
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;fullscreen(this);
        if(!game){lower.resume();redraw();continueShortcut();}
    }
    @Override protected void onPause(){
        foreground=false;stick=0;
        if(lower!=null)lower.pause();
        super.onPause();
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused){fullscreen(this);continueShortcut();}else stick=0;
    }
    @Override protected void onSaveInstanceState(Bundle state){
        state.putInt("picker",picker);state.putBoolean("game",game);
        state.putInt("page",page.ordinal());state.putInt("focus",focus[page.ordinal()]);
        super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy(){
        if(transfer!=null)transfer.cancel();
        if(lower!=null)lower.pause();
        super.onDestroy();
    }
    private void notice(String title,String text){
        ask(title,text,"OK",null);
    }
    private void ask(String title,String text,String label,Runnable action){
        dialog=title;body=text;yes=label;accepted=action;decision=0;redraw();
    }
    private void dismiss(){
        dialog=null;accepted=null;
        redraw();
        if(recheckAfterPicker&&!busy()){recheckAfterPicker=false;prepare();}
    }
    private void open(Page next){
        page=next;message="";direct=false;
        draft=next==Page.GRAPHICS||next==Page.FRAMES?options.copy():null;
        if(next==Page.DRIVERS){
            for(int i=0;i<DRIVERS.length;i++)if(driver==DRIVERS[i])focus[next.ordinal()]=i;
        }
        redraw();
    }
    private String summary(){
        return options.value(RES)+"    /    "+options.summary(hasFrames)+"    /    "+DriverChoice.label(driver);
    }
    private static String tip(Option option,PlayerOptions p,boolean available){
        switch(option){
            case RES:return "540p reduces scene detail. Menus and the game HUD stay at 720p.";
            case RATE:
                if(p.wantsFrames()&&!available)return "LSFG data is missing. The game will run at "+p.rate()+" FPS until you add it.";
                if(p.wantsFrames())return p.rate()+" game frames plus "+p.rate()+" generated frames target "+
                        p.output(true)+" FPS."+(p.rate()==60?" Requires a 120 Hz surface.":"");
                return "Render each frame in game. Native 60 requires more graphics power.";
            case GRAIN:return "Add a fine noise texture to the image.";
            case DEPTH:return "Blur the foreground or background during focus effects.";
            case AA:return p.wantsFrames()?"LSFG uses Standard. Choose a native frame rate to enable FXAA.":
                    "FXAA smooths edges and can soften small details.";
            case DETAIL:return "High keeps finer character models visible at a distance.";
            case PANEL:return "Show the companion view when a supported second display is available.";
            case FPS:return "Show game and generated frame rates separately on the lower display.";
            case PACE:return "Synced spaces output evenly. Low latency submits the next original slightly earlier.";
            case LEAD:return "Reserve time before presentation. A shorter lead can reduce delay or cause uneven motion.";
            case FLOW:return "Higher scale keeps more detail when estimating motion between frames.";
            case QUALITY:return "Quality favors motion detail. Performance reduces GPU work.";
            case HISTORY:return "Strict discards old motion data sooner after a long frame.";
            case GUARD:return "Reduce double images around moving edges. Available when the motion pass is ready.";
            default:return "";
        }
    }
    private Option[] fields(){return page==Page.GRAPHICS?PlayerOptions.GRAPHICS:PlayerOptions.FRAMES;}
    private void layoutOptions(Model m){
        m.title=page==Page.GRAPHICS?"Graphics":"Frame\ngeneration";
        m.caption="Applies next launch";
        m.intro=draft.wantsFrames()&&!hasFrames?"LSFG unavailable   /   Native fallback":
                draft.summary(hasFrames)+" target";
        m.editor=true;
        m.summary=message.isEmpty()?"Left / right to adjust    ·    Changes are saved on Apply":message;
        for(Option o:fields())m.add(o.label,draft.value(o),tip(o,draft,hasFrames)).adjustable()
                .disabled(o==AA&&draft.wantsFrames());
    }
    private void layoutSaves(Model m){
        m.title="Save data";m.caption="Active  /  "+profile();m.intro=lastSaved();
        m.summary=message.isEmpty()?"Device storage    ·    Player 1":message;
        m.add("Local save","Recommended","Keep your progress on this device. Export a backup before uninstalling.")
                .checked(local());
        m.add("Temporary session","Start fresh each session. Your local progress stays on the device.").checked(!local());
        m.add("Import from file","SAV or ZIP","Choose a single AshGame.sav or a ZIP containing one save.").disabled(slot.pending);
        m.add("Import from Xendroid","Select an accessible Xendroid folder or an existing microSD copy.").disabled(slot.pending);
        m.add("Export backup","ZIP","Create a portable ZIP with the Xbox title folder, save and header.").disabled(slot.modified<=0);
        m.add("Export save file","SAV","Save just the AshGame.sav data. Keep a matching header at the destination.").disabled(slot.modified<=0);
        m.add("Restore previous save",slot.backup?"":"No backup",slot.backup?
                "Replace local progress with the previous backup. You can undo this by restoring again.":
                "Importing over a local save creates a backup automatically.").disabled(!slot.backup||slot.pending);
        if(slot.pending){
            m.add("Resume import","Finish the interrupted transfer after checking the saved copy.");
            m.add("Discard import","Delete only the pending copy. Your local save and backup stay in place.");
        }
    }
    private void layoutDrivers(Model m){
        m.title="Drivers";
        m.caption=recovering?"System recovery":driverMissing?"System fallback":"Next launch";
        m.intro="Last confirmed    /    "+lastDriver;
        m.summary=message.isEmpty()?"Selected    /    "+DriverChoice.label(driver):message;
        boolean supported=DriverChoice.supported();
        m.add(DriverChoice.BRAND,"Built in",supported?
                (recovering?"Select again to verify the bundled driver and leave recovery.":
                "Version 1.0.0 for Adreno. Select to verify the built-in copy for your next game."):
                "Automatic selection is unavailable on this hardware. Use System.").disabled(!supported);
        m.add("System","Use the device driver. This is the recovery option if a custom driver fails.");
        m.add("TurnipZ 0.5.0","microSD","Uses your matching TurnipZ archive on the game card.");
        m.add("Mesa 26.3.3","microSD","Uses your matching Mesa archive on the game card.");
        for(int i=0;i<DRIVERS.length;i++)m.rows.get(i).checked(driver==DRIVERS[i]);
        m.add("Automatic",DriverChoice.label(DriverChoice.recommended()),
                "Choose the bundled driver on recognized devices and System elsewhere.");
    }
    private void layoutHome(Model m){
        m.cover=true;m.title="Main menu";
        m.caption=prepared!=null?"Ready to play":canImport?"First setup":canBuild?"Finish setup":"Check your card";
        String first=prepared!=null?(local()?(slot.modified==0?"Progress will be saved on this device.":lastSaved()):"Temporary session. Progress will not be saved."):
                canImport?"Select your Xbox 360 ISO on the microSD card. The game will build on this device.":
                canBuild?"Your game files are installed. Continue the build from the last completed step.":
                "Insert the microSD card that holds your game, then check again.";
        String[] hints={first,
            "Adjust resolution, effects and character detail.",
            "Choose a frame rate and adjust motion smoothing.",
            "Manage your progress, back up a save or import from Xendroid.",
            "Choose the built-in Vulkan driver or the system driver.",
            "Check storage, change the lower display or reset graphics.",
            "View the app version, controls and credits.",
            "Add a Play shortcut to your Cocoon home screen."};
        for(int i=0;i<HOME.length;i++)
            m.add(i==0&&prepared==null?(canImport?"Select ISO":canBuild?"Build game":"Check card"):HOME[i],hints[i]);
        m.summary=canImport?"Free space needed    6 GiB on microSD    ·    1.5 GiB on device":
                canBuild?"Keep the card inserted during setup.":message.isEmpty()?summary():message;
    }
    private Model layout(){
        Model m=new Model();m.id=page.name();
        if(busy()){
            m.id="progress";m.waiting=true;
            m.title=game?"Starting\ngame":picker!=0?"Choose\na file":transfer!=null?"Game\nsetup":jobTitle;
            m.intro=game?"Opening your game…":picker!=0?"Waiting for the Android file picker.":stage;
            m.progress=transfer==null?-1:done;
            m.status=transfer==null?"":"Keep the app open and the card inserted. Completed work is saved if you pause.";
            if(transfer!=null&&!cancelling&&!finishing)m.add("Pause setup","You can resume later.");
            m.summary=transfer==null?"":finishing?"Finishing setup":"Your original ISO stays unchanged.";
        }else if(dialog!=null){
            m.id="message-"+dialog;m.title=dialog;m.intro=body;
            if(accepted!=null)m.add("Cancel","Leave everything as it is.");
            m.add(yes,accepted!=null?"Confirm this action.":"Return to the menu.");
        }else switch(page){
            case HOME:layoutHome(m);break;
            case GRAPHICS:case FRAMES:layoutOptions(m);break;
            case SAVES:layoutSaves(m);break;
            case XENDROID:
                m.title="Xendroid";m.intro="Choose a profile or 565707D0 folder you can open, or use your microSD copy. Xendroid’s original files stay unchanged.";
                m.add("Choose folder","Android may hide other apps’ private folders. Use an exported copy.");
                m.add("Use microSD copy","Reads LollipopNative/saves/Xendroid.zip on the game card.");
                break;
            case DRIVERS:layoutDrivers(m);break;
            case SETTINGS:
                m.title="Settings";m.caption="Device and storage";
                m.add("Game storage",prepared!=null?"Ready":canImport?"Select ISO":canBuild?"Build game":"Check card",detail);
                m.add("Lower display",options.value(PANEL),tip(PANEL,options,hasFrames)).adjustable();
                m.add("FPS counter",options.value(FPS),tip(FPS,options,hasFrames)).adjustable();
                m.add("Reset graphics and frames","Restore the release defaults. Driver and save settings stay unchanged.");
                m.summary="Display changes are saved immediately.";break;
            case ABOUT:
                m.title="About";m.caption="Version 1.1.0";
                m.add("Game files","microSD","Installation and storage requirements.");
                m.add("Frame generation",hasFrames?"Data ready":"Native fallback","How LSFG uses your existing resources.");
                m.add("Graphics driver","Vulkan","Bundled driver, compatible hardware and safe recovery.");
                m.add("Controls","How to open quick settings and use the lower screen.");
                m.add("Credits and licenses","Open-source components, contributors and font credits.");
                m.summary="ARM64     ·     Android 12 or newer";break;
        }
        return m;
    }
    private int selected(){return busy()?0:dialog!=null?decision:focus[page.ordinal()];}
    private void redraw(){
        if(menu==null||!alive())return;
        model=layout();
        int i=Math.min(selected(),Math.max(0,model.rows.size()-1));
        if(!busy()&&dialog==null)focus[page.ordinal()]=i;
        menu.show(model,i);
        if(lower==null)return;
        if(game)lower.scene(ThorScreen.Scene.PREPARING,"Starting game","Opening the game on microSD");
        else if(busy())lower.scene(transfer!=null?ThorScreen.Scene.PREPARING:ThorScreen.Scene.STARTUP,
                model.title.replace('\n',' '),transfer!=null?"Keep the game card inserted":"");
        else if(page==Page.HOME&&dialog==null)lower.scene(ThorScreen.Scene.MENU,
                model.rows.get(i).name,prepared!=null?options.summary(hasFrames):model.caption);
        else lower.scene(ThorScreen.Scene.SETTINGS,model.title.replace('\n',' '),
                model.rows.isEmpty()?"":model.rows.get(i).name);
    }
    @Override public void choose(int index,int direction){
        if(busy()){if(transfer!=null)cancelImport();return;}
        if(index<0||index>=model.rows.size())return;
        if(dialog!=null){
            Runnable action=index==1?accepted:null;
            if(action==null){dismiss();return;}
            dialog=null;accepted=null;action.run();return;
        }
        focus[page.ordinal()]=index;
        message="";direct=false;
        if(model.rows.get(index).disabled){redraw();return;}
        switch(page){
            case HOME:
                if(index==0){
                    if(prepared!=null)play();
                    else if(canImport)pick(PICK_ISO);
                    else if(canBuild)install(null);
                    else prepare();
                }else if(index==7)notice("Cocoon",CocoonShortcut.request(this));
                else open(Page.values()[index]);
                break;
            case GRAPHICS:case FRAMES:
                draft.step(fields()[index],direction);redraw();break;
            case SAVES:saveAction(index);break;
            case XENDROID:
                if(index==0)pick(PICK_TREE);
                else saveWork(()->{
                    SaveTransfer incoming=SaveTransfer.cardCopy(Card.select(this,null).root);
                    return ()->confirmSave(incoming,"Import\nsave?");
                });
                break;
            case DRIVERS:chooseDriver(index==DRIVERS.length?null:DRIVERS[index]);break;
            case SETTINGS:
                if(index==0)ask("Game\nstorage",detail,canImport?"Select ISO":canBuild?"Build game":"Check again",
                        ()->{if(canImport)pick(PICK_ISO);else if(canBuild)install(null);else prepare();});
                else if(index==3)ask("Restore\ndefaults?",
                        "Restore 720p, 30 game FPS with LSFG 2×, standard graphics and both displays. Saves and driver choices stay unchanged.",
                        "Restore defaults",()->{store(new PlayerOptions());notice("Defaults","Graphics and frame settings restored.");});
                else{
                    options.step(index==1?PANEL:FPS,direction);store(options);redraw();
                }
                break;
            case ABOUT:about(index);break;
        }
    }
    private void about(int i){
        switch(i){
            case 0:notice("Game files","Select your supported USA / Europe Xbox 360 ISO on microSD. The game builds here. Allow 6 GiB free on the card and 1.5 GiB on the device. Export progress in Saves before uninstalling.");break;
            case 1:notice("Frame\ngeneration","LSFG generates intermediate frames using a verified Lossless.dll from your own copy of Lossless Scaling. Place it in LollipopNative/arm64 on microSD. Without it, the game uses its native rate.");break;
            case 2:notice("Drivers","MubEmu Turnip 360 1.0.0 uses Mesa Turnip 26.3.3 for Adreno. Runtime performance is unverified. If startup is interrupted, the next launch uses System until you choose a driver again.");break;
            case 3:notice("Controls","Use the D-pad or left stick, A to select and B to return. In game, use the lower-screen shortcut or the handheld Back button for frame settings. The system may reserve hardware keys.");break;
            default:notice("Credits","Built with FableDroid, ReXGlue, Xenia, SDL, libadrenotools, Mesa and LSFG components. Barlow by Jeremy Tribby, SIL OFL. Full license texts are in the app’s NOTICE and driver assets.");break;
        }
    }
    private void store(PlayerOptions result){
        options=result;options.save(settings);
        lower.setEnabled(options.on(PANEL));lower.setFps(options.on(FPS));
    }
    @Override public void defaults(){
        if(draft==null||busy()||dialog!=null)return;
        draft=new PlayerOptions();
        message="Graphics and frame defaults ready. Apply to save.";redraw();
    }
    @Override public void apply(){
        if(draft==null||busy()||dialog!=null)return;
        store(draft);open(Page.HOME);
    }
    @Override public void back(){
        direct=false;
        if(busy()){if(transfer!=null)cancelImport();return;}
        if(dialog!=null){dismiss();return;}
        if(page==Page.XENDROID){open(Page.SAVES);return;}
        if(page!=Page.HOME){open(Page.HOME);return;}
        ask("Exit game?","Return to your Android launcher.","Exit",()->{
            lower.scene(ThorScreen.Scene.EXIT,"Closing","");finish();
        });
    }
    @Override public void onBackPressed(){back();}
    private void move(int delta){
        if(busy()||model==null||model.rows.isEmpty())return;
        int index=selected();
        for(int i=0;i<model.rows.size();i++){
            index=Math.floorMod(index+delta,model.rows.size());
            if(!model.rows.get(index).disabled)break;
        }
        if(dialog!=null)decision=index;else focus[page.ordinal()]=index;
        redraw();
    }
    private void adjust(int delta){
        if(busy()||model==null||model.rows.isEmpty())return;
        if(model.rows.get(selected()).adjust)choose(selected(),delta);
        else if(dialog!=null)move(delta);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(menu==null||model==null)return super.dispatchKeyEvent(e);
        boolean down=e.getAction()==KeyEvent.ACTION_DOWN&&!e.isCanceled();
        boolean first=down&&e.getRepeatCount()==0;
        switch(e.getKeyCode()){
            case KeyEvent.KEYCODE_DPAD_DOWN:if(down)move(1);break;
            case KeyEvent.KEYCODE_DPAD_UP:if(down)move(-1);break;
            case KeyEvent.KEYCODE_DPAD_LEFT:if(first)adjust(-1);break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:if(first)adjust(1);break;
            case KeyEvent.KEYCODE_ESCAPE:case KeyEvent.KEYCODE_BACK:case KeyEvent.KEYCODE_BUTTON_B:
                if(first)back();break;
            case KeyEvent.KEYCODE_BUTTON_X:case KeyEvent.KEYCODE_X:if(first)defaults();break;
            case KeyEvent.KEYCODE_BUTTON_START:
                if(first){if(draft!=null)apply();else if(dialog==null&&page==Page.HOME&&!busy())choose(0,1);}
                break;
            case KeyEvent.KEYCODE_ENTER:case KeyEvent.KEYCODE_DPAD_CENTER:case KeyEvent.KEYCODE_BUTTON_A:
                if(first)choose(selected(),1);break;
            default:return super.dispatchKeyEvent(e);
        }
        return true;
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent e){
        if(e.getActionMasked()!=MotionEvent.ACTION_MOVE||!e.isFromSource(InputDevice.SOURCE_JOYSTICK))
            return super.dispatchGenericMotionEvent(e);
        float x=e.getAxisValue(MotionEvent.AXIS_HAT_X),y=e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        if(x==0&&y==0){x=e.getX();y=e.getY();}
        float power=Math.max(Math.abs(x),Math.abs(y));
        if(power<.36f)stick=0;
        if(power>=.65f){
            int active=Math.abs(y)>=Math.abs(x)?(y>0?1:-1):(x>0?2:-2);
            if(active!=stick){stick=active;if(Math.abs(active)==1)move(active);else adjust(active/2);}
        }
        return true;
    }
    private void play(){
        if(prepared==null||busy()||!alive())return;
        Intent boot=options.attach(prepared).putExtra("driver",driver.id).putExtra("localSave",local());
        prepared=null;game=true;direct=false;redraw();
        try{startActivityForResult(boot,PLAY);}
        catch(RuntimeException failure){game=false;detail="Unable to open the game. Check your card.";notice("Game files",detail);}
    }
    private void saveAction(int index){
        switch(index){
            case 0:case 1:
                settings.edit().putBoolean("localSave",index==0).apply();redraw();break;
            case 2:pick(PICK_SAVE);break;
            case 3:open(Page.XENDROID);break;
            case 4:case 5:saveWork(()->{
                SaveTransfer.export(root(),false);
                return ()->pick(index==4?EXPORT_ZIP:EXPORT_RAW);
            });break;
            case 6:case 7:saveWork(()->{
                SaveTransfer value=index==6?SaveTransfer.previous(root()):SaveTransfer.pending(root());
                return ()->confirmSave(value,index==6?"Restore\nsave?":"Resume\nimport?");
            });break;
            case 8:ask("Discard\nimport?","Delete the pending import. This keeps the local save and its backup.",
                    "Discard import",()->saveWork(()->{
                        SaveTransfer.discardPending(root());
                        return ()->notice("Save data","Pending import discarded.");
                    }));break;
        }
    }
    private interface SaveJob {Runnable run()throws IOException;}
    private void saveWork(SaveJob job){
        if(busy()||!alive())return;
        start("Save data","Checking save…",()->{
            Runnable action;
            try{action=job.run();}
            catch(IOException|RuntimeException failure){
                String reason=failure instanceof SaveTransfer.Problem?failure.getMessage():
                        SessionFiles.BUSY.equals(failure.getMessage())?"Exit the game before transferring a save.":
                        "Could not complete the transfer. Check the file, available space and folder access.";
                action=()->notice("Save data",reason);
            }
            SaveTransfer.Details updated=readSlot();
            Runnable next=action;
            return ()->{slot=updated;next.run();};
        });
    }
    private SaveTransfer.Details readSlot(){
        try{return SaveTransfer.details(root());}
        catch(IOException|RuntimeException unavailable){return new SaveTransfer.Details(-1,false,false);}
    }
    private void confirmSave(SaveTransfer incoming,String title){
        ask(title,"Switch to Local save and replace your progress? Your current save will become the previous backup. Export first to keep an older backup. The source files stay unchanged.",
                "Use this save",()->saveWork(()->{
                    boolean backedUp=incoming.commit(root());
                    return ()->{
                        settings.edit().putBoolean("localSave",true).apply();
                        open(Page.SAVES);
                        notice("Save ready",backedUp?"Local save installed. Restore previous save to undo the change.":
                                "Local save is ready. Export a backup before uninstalling.");
                    };
                }));
    }
    private void pick(int request){
        if(!alive()||busy())return;
        Intent doc;
        if(request==PICK_ISO)doc=IsoPicker.choose();
        else if(request==PICK_TREE)doc=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        else{
            boolean read=request==PICK_SAVE,zip=request==EXPORT_ZIP;
            doc=new Intent(read?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(read?"*/*":zip?"application/zip":"application/octet-stream");
            if(!read)doc.putExtra(Intent.EXTRA_TITLE,zip?SaveTransfer.ZIP:SaveTransfer.NAME);
        }
        picker=request;redraw();
        try{startActivityForResult(doc,request);}
        catch(RuntimeException unavailable){picker=0;notice("Storage","No Android file picker is available.");}
    }
    private String destination(Uri uri){
        try(android.database.Cursor row=getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(row!=null&&row.moveToFirst()){
                String name=row.getString(0);
                if(name!=null&&!name.isEmpty())return name.replaceAll("[\\p{Cntrl}]"," ");
            }
        }catch(RuntimeException ignored){}
        return "your chosen document";
    }
    private void selectedSave(int request,Uri uri){
        saveWork(()->{
            if(request==PICK_TREE||request==PICK_SAVE){
                SaveTransfer data;
                if(request==PICK_TREE)data=XendroidFolder.read(getContentResolver(),uri);
                else try(java.io.InputStream in=getContentResolver().openInputStream(uri)){data=SaveTransfer.open(in);}
                return ()->confirmSave(data,"Import\nsave?");
            }
            boolean zip=request==EXPORT_ZIP;
            byte[] bytes=SaveTransfer.export(root(),zip);
            try(java.io.OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                if(out==null)throw new IOException();
                out.write(bytes);
            }
            String filename=destination(uri);
            return ()->notice("Exported","Saved "+filename+" in the folder you selected. "+(zip?
                    "The ZIP contains the 565707D0 folder, save and header for Xendroid.":
                    "Keep the original package header when replacing an individual save."));
        });
    }
    private interface Work {Runnable run();}
    private void start(String title,String status,Work job){
        if(busy()||!alive())return;
        jobTitle=title;stage=status;
        task=new Thread(()->{
            Runnable completed;
            try{completed=job.run();}
            catch(RuntimeException unavailable){completed=()->notice("Storage","Could not read app storage. Check free space and try again.");}
            Runnable next=completed;
            runOnUiThread(()->{
                if(!alive())return;
                task=null;next.run();
                redraw();continueShortcut();
            });
        },"Lollipop storage");
        task.start();redraw();
    }
    private void chooseDriver(Driver explicit){
        Driver request=explicit!=null?explicit:DriverChoice.recommended();
        start("Drivers","Verifying "+DriverChoice.label(request)+"…",()->{
            try{
                if(request!=Driver.SYSTEM){
                    Card card=Card.select(this,null);
                    DriverChoice.prepare(this,card.root,request);
                }
                DriverChoice.reset(this);
                return ()->{
                    SharedPreferences.Editor edit=settings.edit();
                    if(explicit==null)edit.remove("driver");else edit.putString("driver",request.id);
                    edit.apply();driver=request;recovering=false;driverMissing=false;
                    message="Next launch    /    "+DriverChoice.label(driver);
                };
            }catch(IOException|RuntimeException unavailable){
                return ()->notice("Drivers",request==Driver.THOR_360||request==Driver.SYSTEM?
                        "Could not prepare this driver. Check device storage or select System.":
                        "The matching "+request.name+" is missing or could not be verified. Your selection has not changed.");
            }
        });
    }
    private void prepare(){
        if(busy()||!alive())return;
        prepared=null;canImport=false;canBuild=false;hasFrames=false;message="";
        recheckAfterPicker=false;
        final Driver wanted=DriverChoice.wanted(settings);
        start("Starting\nup","Checking the game on microSD…",()->{
            SaveTransfer.Details latest=readSlot();
            String previous=DriverChoice.last(this);
            boolean pending=DriverChoice.recovery(this);
            Card candidate=null;
            try{
                Card card=Card.select(this,null);candidate=card;
                String ticket=SessionFiles.prepare(card.privateRoot(this),card.root,card.volume,card.identity(this));
                boolean frames=false;
                try{frames=SessionFiles.frameGen(card.privateRoot(this),card.root)!=null;}
                catch(IOException|RuntimeException absent){ /* Native presentation remains available. */ }
                Driver selected=Driver.SYSTEM;
                if(!pending){
                    try{selected=DriverChoice.prepare(this,card.root,wanted);}
                    catch(IOException|RuntimeException unavailable){ /* Keep the requested preference. */ }
                }
                boolean ready=frames;
                Driver verified=selected;
                return ()->{
                    slot=latest;lastDriver=previous;recovering=pending;
                    driver=verified;driverMissing=verified!=wanted&&!pending;hasFrames=ready;
                    prepared=new Intent(this,GameActivity.class).putExtra("volume",card.volume).putExtra("ticket",ticket);
                    long buildMs=settings.getLong("lastSetupMs",0);
                    if(startedAt>0){
                        buildMs=Math.max(1,android.os.SystemClock.elapsedRealtime()-startedAt);
                        settings.edit().putLong("lastSetupMs",buildMs).apply();
                        startedAt=0;
                    }
                    String elapsed=buildMs>0?String.format(java.util.Locale.ROOT,"Last setup session  %d:%02d. ",buildMs/60000,(buildMs/1000)%60):"";
                    detail=elapsed+"Your game is ready on microSD. Checking again keeps your files and local progress.";
                    if(slot.pending){
                        direct=false;open(Page.SAVES);focus[Page.SAVES.ordinal()]=7;
                        notice("Save data","An import was interrupted. Choose Resume import to finish or Discard import to keep the current local save.");
                    }else if(recovering){
                        direct=false;message="Startup interrupted    /    System driver selected for recovery";
                    }else if(driverMissing)message="Driver unavailable    /    Using System";
                    else if(!ready&&options.wantsFrames())message="Native "+options.rate()+" FPS    ·    LSFG data missing";
                };
            }catch(IOException|RuntimeException problem){
                String reason=problem instanceof IOException&&problem.getMessage()!=null?problem.getMessage():"Could not open game storage.";
                boolean missing=candidate!=null&&SessionFiles.MISSING.equals(reason);
                boolean empty=missing&&ImportFlow.canStart(candidate.root.resolve("game"));
                boolean build=candidate!=null&&!empty&&MobileSetup.canBuild(candidate,reason);
                return ()->{
                    startedAt=0;direct=false;slot=latest;lastDriver=previous;recovering=pending;canImport=empty;canBuild=build;
                    detail=empty?"Choose your Xbox 360 ISO on microSD. The game builds here.":
                            build?"Build from your installed files. Completed steps resume automatically.":
                            missing?"Game files are incomplete. Check the existing game folder.":reason;
                    message=detail;
                    if(!empty&&!build)notice("Game\nstorage",detail);
                };
            }
        });
    }
    private void cancelImport(){
        if(finishing||cancelling||transfer==null)return;
        if(transfer.cancel()){
            cancelling=true;stage="Pausing setup. Keep the card inserted…";redraw();
        }
    }
    private void install(Uri selected){
        stage=selected==null?"Checking the installed game…":"Opening your ISO…";done=-1;
        cancelling=false;finishing=false;
        canImport=false;canBuild=false;message="";prepared=null;
        final int serial=++setupSerial;
        startedAt=android.os.SystemClock.elapsedRealtime();
        menu.setKeepScreenOn(true);
        MobileSetup flow=new MobileSetup(update->{
            runOnUiThread(()->{
                if(serial!=setupSerial||transfer==null||transfer.cancelled()||!alive())return;
                done=update.permille;
                stage=update.label;
                finishing=update.finishing;redraw();
            });
        });
        transfer=flow;
        task=new Thread(()->{
            String failure=null;
            try {flow.run(this,selected);}
            catch(Exception problem){
                if(flow.cancelled())failure="Setup paused. Select the same ISO or choose Build game to resume.";
                else if(problem.getClass()==IOException.class&&problem.getMessage()!=null&&problem.getMessage().length()<=220)
                    failure=problem.getMessage();
                else failure="Setup could not finish. Check storage and resume from the main menu.";
            }
            final String error=failure;
            runOnUiThread(()->{
                if(transfer!=flow||!alive())return;
                menu.setKeepScreenOn(false);
                transfer=null;task=null;
                if(error!=null){startedAt=0;recheckAfterPicker=true;detail=error;notice("Game setup",detail);}
                else prepare();
            });
        },"Prepare game");
        task.start();redraw();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==PLAY){
            game=false;direct=false;
            if(alive()){
                PlayerOptions.collect(this,settings);
                options=PlayerOptions.read(settings);
                lower.setEnabled(options.on(PANEL));
                if(foreground)lower.resume();
                prepare();
            }
        }else if(request==picker&&picker!=0){
            picker=0;
            Uri chosen=result==RESULT_OK&&data!=null?data.getData():null;
            if(chosen==null){
                message="Cancelled. Your files are unchanged.";
                if(recheckAfterPicker)prepare();else redraw();
            }else if(!"content".equals(chosen.getScheme()))notice("Storage","Use the Android document picker.");
            else if(request==PICK_ISO)install(chosen);
            else selectedSave(request,chosen);
        }
    }
}
