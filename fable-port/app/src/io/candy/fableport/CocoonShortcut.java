package io.candy.fableport;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import java.util.Collections;

/** Use Cocoon's Android shortcut support. No access to its files or preferences. */
final class CocoonShortcut {
    static final String PLAY="io.candy.fableport.action.PLAY";
    private static final String ID="lollipop-native-play";
    private static final String COCOON="rip.moth.cocoonshell";
    static Intent launch(Activity a){
        return new Intent(a,LauncherActivity.class).setAction(PLAY)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }
    static String request(Activity a){
        try{
            ResolveInfo home=a.getPackageManager().resolveActivity(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                    PackageManager.MATCH_DEFAULT_ONLY);
            if(home==null||home.activityInfo==null||!COCOON.equals(home.activityInfo.packageName))
                return "Set Cocoon as your Home app, then choose Add to Cocoon again.";
            ShortcutManager manager=a.getSystemService(ShortcutManager.class);
            if(manager==null)return "This device does not support Android shortcuts.";
            ShortcutInfo item=new ShortcutInfo.Builder(a,ID)
                    .setShortLabel("Lollipop Native").setLongLabel("Play Lollipop Native")
                    .setIcon(Icon.createWithResource(a,a.getApplicationInfo().icon))
                    .setIntent(launch(a)).build();
            for(ShortcutInfo pinned:manager.getPinnedShortcuts()){
                if(ID.equals(pinned.getId())&&pinned.isEnabled()){
                    manager.updateShortcuts(Collections.singletonList(item));
                    return "The Play shortcut is already pinned. Look for Lollipop Native in Cocoon.";
                }
            }
            if(manager.isRequestPinShortcutSupported()&&manager.requestPinShortcut(item,null))
                return "Shortcut requested. Confirm in Cocoon if prompted. The shortcut goes straight to Play.";
            if(manager.addDynamicShortcuts(Collections.singletonList(item)))
                return "Open Cocoon and choose Lollipop Native from the Android shortcuts list.";
        }catch(IllegalArgumentException|IllegalStateException|SecurityException unavailable){
            // The launcher can change while the request is being made.
        }
        return "Cocoon could not accept a shortcut. Unlock your Home layout or update Cocoon and try again.";
    }
    private CocoonShortcut(){}
}
