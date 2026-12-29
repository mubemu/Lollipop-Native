package io.candy.fableport;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.util.Locale;

/** Optional UI adapter. Run install on a single background worker, never on the Android main thread. */
public final class IsoPicker {
    public static Intent choose() {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").putExtra(Intent.EXTRA_LOCAL_ONLY,true)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }
    static String volume(Context app,Uri uri)throws IOException{
        IsoIndex.require(uri!=null && "content".equals(uri.getScheme()) &&
                "com.android.externalstorage.documents".equals(uri.getAuthority()) &&
                DocumentsContract.isDocumentUri(app,uri),"Select the original local ISO on the microSD card.");
        String doc=DocumentsContract.getDocumentId(uri);
        int separator=doc.indexOf(':');
        IsoIndex.require(separator>0 && doc.length()>separator+1,"Expected a removable storage document.");
        String id=doc.substring(0,separator).toUpperCase(Locale.ROOT);
        StorageManager sm=app.getSystemService(StorageManager.class);
        if(sm!=null)for(StorageVolume v:sm.getStorageVolumes()){
            if(v.isRemovable()&&!v.isEmulated() && id.equalsIgnoreCase(v.getUuid()))return id;
        }
        throw new IOException("Choose the original ISO on the game's removable microSD card.");
    }
    public static IsoImport.Result install(Context context,Uri selected,IsoImport.Progress progress)
            throws Exception {
        if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())
            throw new IllegalStateException("Use a background thread.");
        Context app=context.getApplicationContext();
        Card card=Card.select(app,volume(app,selected));
        try(ParcelFileDescriptor fd=app.getContentResolver().openFileDescriptor(selected,"r")){
            IsoIndex.require(fd!=null && fd.getStatSize()==IsoIndex.IMAGE_BYTES,
                             "Select a complete local, seekable ISO.");
            try(ParcelFileDescriptor.AutoCloseInputStream input=new ParcelFileDescriptor.AutoCloseInputStream(fd)){
                FileChannel ch=input.getChannel();
                return IsoImport.run(ch,card.root,card.privateRoot(app),card.volume,progress);
            }
        }
    }
    private IsoPicker(){}
}
