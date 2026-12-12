package com.wechattodo.assistant;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;

/** Immutable encrypted images. Only the ordered IDs are attached when the user saves. */
final class PhotoStore {
    static final ExecutorService io=Executors.newSingleThreadExecutor();
    private static NoteCipher cipher;
    private static File dir(Context c){return new File(c.getNoBackupFilesDir(),"photos");}
    private static SharedPreferences index(Context c){return c.getSharedPreferences("photo_index",0);}
    static List<String> ids(Context c,String owner){
        String value=index(c).getString(owner,"");
        return value.isEmpty()?List.of():Arrays.asList(value.split(","));
    }
    static String badge(Context c,String owner){
        int n=ids(c,owner).size();
        return n==0?"":"  图 "+n;
    }
    static void clear(Context c,String owner){save(c,owner,List.of());}
    static void save(Context c,String owner,List<String> items){
        List<String> old=new ArrayList<>(ids(c,owner));
        if(old.equals(items))return;
        var edit=index(c).edit();
        if(items.isEmpty())edit.remove(owner);else edit.putString(owner,String.join(",",items));
        if(!edit.commit())throw new IllegalStateException("图片索引保存失败");
        old.removeAll(items);
        for(String id:old)discard(c,id);
    }
    static void discard(Context c,String id){
        File folder=dir(c);
        io.execute(()->{
            for (String owner : index(c).getAll().keySet()) if (ids(c, owner).contains(id)) return;
            new File(folder,id).delete();new File(folder,id+".small").delete();
        });
    }
    private static NoteCipher key(){
        if(cipher==null)cipher=NoteCipher.open("hedgehog.photos.v1",true);
        return cipher;
    }
    static Bitmap load(Context c,String id,boolean small)throws IOException{
        String name=id+(small?".small":"");
        byte[] bytes=key().decrypt(0,name,Files.readAllBytes(new File(dir(c),name).toPath()));
        return BitmapFactory.decodeByteArray(bytes,0,bytes.length);
    }
    static byte[] exportCloud(Context context, String id) throws IOException {
        return key().decrypt(0, id, Files.readAllBytes(new File(dir(context), id).toPath()));
    }
    static boolean hasCloudPhoto(Context context, String id) {
        return new File(dir(context), id).isFile() && new File(dir(context), id + ".small").isFile();
    }
    static void importCloud(Context context, String id, byte[] bytes) throws IOException {
        if (!id.matches("[0-9a-f-]{36}")) throw new IOException("Invalid attachment ID");
        var bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (!"image/webp".equals(bounds.outMimeType) || bounds.outWidth <= 0 || bounds.outHeight <= 0
                || (long) bounds.outWidth * bounds.outHeight > 6_100_000L) throw new IOException("Invalid attachment");
        var sample = new BitmapFactory.Options();
        sample.inSampleSize = Math.max(1, Integer.highestOneBit(Math.max(bounds.outWidth, bounds.outHeight) / 240));
        Bitmap thumbnail = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, sample);
        if (thumbnail == null) throw new IOException("Invalid attachment");
        try {
            dir(context).mkdirs();
            Files.write(new File(dir(context), id).toPath(), key().encrypt(0, id, bytes));
            write(context, id + ".small", thumbnail);
        } finally {
            thumbnail.recycle();
        }
    }
    private static Bitmap resize(Bitmap b,int limit){
        int w=b.getWidth(),h=b.getHeight();
        float scale=Math.min(1f,(float)limit/Math.max(w,h));
        return Bitmap.createScaledBitmap(b,Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)),true);
    }
    private static void write(Context c,String name,Bitmap b)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        if(!b.compress(Bitmap.CompressFormat.WEBP_LOSSY,94,out))throw new IOException();
        Files.write(new File(dir(c),name).toPath(),key().encrypt(0,name,out.toByteArray()));
    }
    static String copy(Context c,Uri uri)throws IOException{
        if(!"content".equals(uri.getScheme()))throw new IOException();
        dir(c).mkdirs();
        String id=UUID.randomUUID().toString();
        Bitmap b=ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.getContentResolver(),uri),(decoder,info,src)->{
            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
            double scale=Math.min(1,Math.min(4096d/Math.max(w,h),Math.sqrt(6000000d/w/h)));
            decoder.setTargetSize(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
        try{
            write(c,id,b);
            Bitmap thumb=resize(b,240);
            write(c,id+".small",thumb);
            if(thumb!=b)thumb.recycle();
            return id;
        }catch(IOException|RuntimeException e){discard(c,id);throw e;}
        finally{b.recycle();}
    }

    // Run once before the first import in this process, never while a draft is being edited.
    private static boolean started;
    static synchronized void start(Context context){
        if(started)return;
        started=true;
        Context c=context.getApplicationContext();
        io.execute(()->{
            Set<String> live=new HashSet<>();
            for(String owner:index(c).getAll().keySet())live.addAll(ids(c,owner));
            File[] files=dir(c).listFiles();
            if(files!=null)for(File f:files)if(!live.contains(f.getName().replace(".small","")))f.delete();
            File[] shots=c.getCacheDir().listFiles((dir,n)->n.matches("capture-[a-f0-9-]{36}\\.jpg"));
            if(shots!=null)for(File f:shots)if(System.currentTimeMillis()-f.lastModified()>86400000L)f.delete();
        });
    }
}
