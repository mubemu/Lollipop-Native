package io.candy.fableport;

import android.content.Context;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;

final class Card {
    static final SessionFiles.Identity BUILD=new SessionFiles.Identity(
        BuildInfo.TITLE_SHA,BuildInfo.TITLE_LENGTH,BuildInfo.XEX_SHA,BuildInfo.XEX_LENGTH,BuildInfo.CACHE_KEY);
    final Path root;
    final String volume;
    private Card(Path root,String volume){this.root=root;this.volume=volume;}

    static Card select(Context context,String expected) throws IOException {
        StorageManager storage=context.getSystemService(StorageManager.class);
        Card selected=null;
        if(storage!=null)for(File dir:context.getExternalFilesDirs(null)){
            if(dir==null || Environment.isExternalStorageEmulated(dir)
                    || !Environment.isExternalStorageRemovable(dir)
                    || !Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(dir)))continue;
            StorageVolume v=storage.getStorageVolume(dir);
            if(v==null || v.getUuid()==null || !v.isRemovable() || v.isEmulated())continue;
            String uuid=v.getUuid().toUpperCase(Locale.ROOT);
            if(!uuid.matches("[A-Z0-9-]{1,36}") || (expected!=null&&!expected.equals(uuid)))continue;
            if(!BuildInfo.VOLUME.isEmpty()&&!BuildInfo.VOLUME.equals(uuid))continue;
            SessionFiles.check(selected==null,"Leave only the game microSD card mounted.");
            selected=new Card(dir.getCanonicalFile().toPath(),uuid);
        }
        SessionFiles.check(selected!=null,"Insert the microSD card that holds your Xbox 360 ISO.");
        return new Card(SessionFiles.card(selected.root),selected.volume);
    }
    SessionFiles.Identity identity(Context context)throws IOException{
        return BuildReceipt.read(privateRoot(context),volume,BuildInfo.RECIPE,BUILD);
    }
    Path privateRoot(Context context){return context.getNoBackupFilesDir().toPath();}
}
