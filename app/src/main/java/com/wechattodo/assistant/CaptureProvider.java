package com.wechattodo.assistant;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

/** Only a single randomly named camera output may be granted, never the attachment directory. */
public final class CaptureProvider extends ContentProvider {
    static File file(Context c,Uri uri) throws FileNotFoundException {
        String name=uri.getLastPathSegment();
        if(name==null||!name.matches("[a-f0-9-]{36}\\.jpg")||uri.getPathSegments().size()!=1)
            throw new FileNotFoundException();
        return new File(c.getCacheDir(),"capture-"+name);
    }
    public boolean onCreate(){return true;}
    public String getType(Uri uri){return "image/jpeg";}
    public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        File f=file(getContext(),uri);
        if(!f.isFile())throw new FileNotFoundException();
        return ParcelFileDescriptor.open(f,ParcelFileDescriptor.parseMode(mode)&~ParcelFileDescriptor.MODE_CREATE);
    }
    public Cursor query(Uri uri,String[] columns,String selection,String[] args,String sort){
        try{
            File f=file(getContext(),uri);
            MatrixCursor c=new MatrixCursor(columns==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:columns);
            var row=c.newRow();
            for(String col:c.getColumnNames())row.add(OpenableColumns.SIZE.equals(col)?f.length():OpenableColumns.DISPLAY_NAME.equals(col)?uri.getLastPathSegment():null);
            return c;
        }catch(FileNotFoundException ignored){return null;}
    }
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] a){return 0;}
    public int update(Uri u,ContentValues v,String s,String[] a){return 0;}
}
