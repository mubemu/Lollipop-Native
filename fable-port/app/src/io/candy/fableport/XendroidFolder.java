package io.candy.fableport;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Look only in a user-selected, readable Xbox profile or game directory. */
final class XendroidFolder {
    private final ContentResolver resolver;
    private final Uri tree;
    private int scans;
    private Uri save,header;
    private XendroidFolder(ContentResolver resolver,Uri tree){this.resolver=resolver;this.tree=tree;}
    static SaveTransfer read(ContentResolver resolver,Uri tree)throws IOException{
        XendroidFolder search=new XendroidFolder(resolver,tree);
        search.find(DocumentsContract.getTreeDocumentId(tree),0,false);
        if(search.save==null)throw new SaveTransfer.Problem(
                "No save found. Choose a copied Xendroid profile, its 565707D0 folder or the save file itself.");
        try(InputStream raw=resolver.openInputStream(search.save);
            InputStream meta=search.header==null?null:resolver.openInputStream(search.header)){
            return SaveTransfer.pair(raw,meta);
        }
    }
    private void find(String parent,int depth,boolean metadata)throws IOException{
        if(++scans>48||depth>7)throw new SaveTransfer.Problem("Choose one Xendroid profile or game folder.");
        Uri rows=DocumentsContract.buildChildDocumentsUriUsingTree(tree,parent);
        List<String> folders=new ArrayList<>();
        String headers=null;
        try(Cursor c=resolver.query(rows,new String[]{Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE},null,null,null)){
            if(c==null)throw new IOException();
            int count=0;
            while(c.moveToNext()){
                if(++count>2048)throw new SaveTransfer.Problem("Choose a narrower folder, such as 565707D0.");
                String id=c.getString(0),name=c.getString(1);
                if(name==null||id==null)continue;
                name=name.toLowerCase(Locale.ROOT);
                if(Document.MIME_TYPE_DIR.equals(c.getString(2))){
                    if(name.equals("headers")&&!metadata)headers=id;
                    else if(name.equals("00000001")||name.equals("ashgame.sav")||
                            name.equals("565707d0")||name.equals("content")||name.matches("[0-9a-f]{16}"))
                        folders.add(id);
                }else if(!metadata&&name.equals("ashgame.sav")){
                    if(save!=null)throw new SaveTransfer.Problem("Multiple saves found. Choose one profile folder.");
                    save=DocumentsContract.buildDocumentUriUsingTree(tree,id);
                }else if(metadata&&name.equals("ashgame.sav.header")){
                    if(header!=null)throw new SaveTransfer.Problem("Multiple headers found. Choose one profile.");
                    header=DocumentsContract.buildDocumentUriUsingTree(tree,id);
                }
            }
        }
        // A header belongs only to the data under its own game folder.
        Uri before=save;
        for(String id:folders)find(id,depth+1,metadata);
        if(headers!=null&&save!=null&&(save!=before||depth==0))find(headers,depth+1,true);
    }
}
