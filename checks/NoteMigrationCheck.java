package com.wechattodo.assistant;

import android.database.sqlite.SQLiteDatabase;
import java.security.KeyStore;
import java.util.UUID;

public final class NoteMigrationCheck {
    private static void rejects(Runnable action) {
        try { action.run(); } catch (IllegalStateException expected) { return; }
        throw new AssertionError("Invalid ciphertext accepted");
    }
    public static void main(String[] args) throws Exception {
        try { check(args.length==0?null:new java.io.File(args[0])); } catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }
    private static void checkPhotoFiles(NoteCipher cipher,java.io.File root) throws Exception {
        android.content.Context c=new android.content.ContextWrapper(null){
            @Override public java.io.File getNoBackupFilesDir(){return root;}
        };
        // Isolated shell process, ephemeral test key, no access to the installed app's data.
        var key=PhotoStore.class.getDeclaredField("cipher");
        key.setAccessible(true);key.set(null,cipher);
        var write=PhotoStore.class.getDeclaredMethod("write",android.content.Context.class,String.class,android.graphics.Bitmap.class);
        write.setAccessible(true);
        java.io.File folder=new java.io.File(root,"photos");
        if(!folder.mkdir())throw new AssertionError("test directory");
        for(boolean small:new boolean[]{false,true}){
            int w=small?240:1600;
            android.graphics.Bitmap b=android.graphics.Bitmap.createBitmap(w,w/2,android.graphics.Bitmap.Config.ARGB_8888);
            b.eraseColor(0xff2587bc);
            write.invoke(null,c,"sample"+(small?".small":""),b);
            android.graphics.Bitmap copy=PhotoStore.load(c,"sample",small);
            if(copy.getWidth()!=w||copy.getHeight()!=w/2||Math.abs(android.graphics.Color.blue(copy.getPixel(0,0))-188)>5)
                throw new AssertionError("image mismatch");
            b.recycle();copy.recycle();
        }
        try{CaptureProvider.file(c,android.net.Uri.parse("content://test/../private"));throw new AssertionError("unsafe path");}
        catch(java.io.FileNotFoundException expected){}
        System.out.println("PASS: encrypted WebP image and thumbnail dimensions, pixels, camera path restriction");
    }
    private static void check(java.io.File argsDir) throws Exception {
        // app_process does not install the platform provider like the application runtime does.
        if (java.security.Security.getProvider("AndroidKeyStore") == null)
            Class.forName("android.security.keystore2.AndroidKeyStoreProvider").getMethod("install").invoke(null);
        String alias = "hedge.test." + UUID.randomUUID();
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        try (SQLiteDatabase db = SQLiteDatabase.create(null)) {
            NoteCipher cipher = NoteCipher.open(alias, true);
            byte[] photo=new byte[1048576];
            new java.security.SecureRandom().nextBytes(photo);
            byte[] encrypted=cipher.encrypt(0,"photo",photo);
            NoteCipher reader=NoteCipher.open(alias,false);
            if(!java.util.Arrays.equals(photo,reader.decrypt(0,"photo",encrypted)))throw new AssertionError("photo");
            rejects(()->reader.decrypt(0,"photo.small",encrypted));
            encrypted[123]^=1;
            rejects(()->reader.decrypt(0,"photo",encrypted));
            System.out.println("PASS: binary attachment round-trip, substitution and tamper rejection");
            if(argsDir!=null)checkPhotoFiles(cipher, argsDir);
            String body = "中文📌\n" + "字".repeat(35000);
            db.execSQL("CREATE TABLE notes(id INTEGER PRIMARY KEY,title TEXT,body TEXT,category TEXT)");
            db.execSQL("INSERT INTO notes VALUES(1,'测试',?,'生活'),(2,'空','','工作')",new Object[]{body});
            db.beginTransaction();
            try { NoteStore.migrate(db,cipher); } finally { db.endTransaction(); }
            try (var c=db.rawQuery("SELECT body FROM notes WHERE id=1",null)) {
                if (!c.moveToFirst() || !body.equals(c.getString(0))) throw new AssertionError("rollback");
            }
            NoteStore.migrate(db,cipher);
            NoteCipher reopened = NoteCipher.open(alias,false);
            try (var c=db.rawQuery("SELECT title,body,category FROM notes ORDER BY id",null)) {
                if (!c.moveToFirst() || c.getType(1)!=4 || !"生活".equals(c.getString(2))
                        || !"测试".equals(reopened.read(1,"title",c.getBlob(0)))) throw new AssertionError();
                byte[] data=c.getBlob(1);
                if (!body.equals(reopened.read(1,"body",data))) throw new AssertionError();
                rejects(() -> reopened.read(2,"body",data));
                rejects(() -> reopened.read(1,"title",data));
                data[20]^=1;
                rejects(() -> reopened.read(1,"body",data));
                if (!c.moveToNext() || !reopened.read(2,"body",c.getBlob(1)).isEmpty()) throw new AssertionError();
            }
            System.out.println("PASS: Keystore, migration, rollback, reopen, Unicode, empty body, tamper rejection");
        } finally {
            if (keys.containsAlias(alias)) keys.deleteEntry(alias);
        }
    }
}
