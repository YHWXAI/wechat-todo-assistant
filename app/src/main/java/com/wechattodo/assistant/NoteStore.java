package com.wechattodo.assistant;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;

final class NoteStore extends SQLiteOpenHelper {
    record Note(long id,String title,String body,String category,boolean pinned,long created){
        // Keep the complete source for editing, searching, copying and syncing.
        String preview() {
            var lines=body.lines().map(String::strip).filter(line -> !line.isEmpty()).iterator();
            if (!lines.hasNext()) return "";
            String first=lines.next();
            if (!first.equals(title.strip())) return first;
            return lines.hasNext() ? lines.next() : "";
        }
    }
    private static final String KEY = "hedge.notes.v1";
    private NoteCipher cipher;
    private final Context context;
    private static final String DATABASE = "notes.db";
    NoteStore(Context c){super(c,DATABASE,null,4);context=c.getApplicationContext();}

    // The home tile needs only a count. Never initialize keys, migrate or decrypt notes here.
    static int count(Context context) {
        java.io.File file = context.getDatabasePath(DATABASE);
        if (!file.isFile()) return 0;
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READONLY)) {
            return (int) android.database.DatabaseUtils.queryNumEntries(db, "notes");
        } catch (SQLiteException unavailable) {
            return -1;
        }
    }
    @Override public void onOpen(SQLiteDatabase db) {
        cipher = NoteCipher.open(KEY, false);
    }
    public void onCreate(SQLiteDatabase db){
        NoteCipher.open(KEY, true);
        categories(db);
        db.execSQL("CREATE TABLE notes(id INTEGER PRIMARY KEY,title BLOB,body BLOB,category TEXT,pinned INTEGER,created INTEGER,edited INTEGER)");
        cloudIdentity(db);
    }
    public void onUpgrade(SQLiteDatabase db,int old,int next){
        if(old<2)categories(db);
        // SQLiteOpenHelper commits the schema version only after all rows succeed.
        if(old<3)migrate(db, NoteCipher.open(KEY, true));
        if(old<4)cloudIdentity(db);
    }

    private static void cloudIdentity(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE notes ADD COLUMN cloud_id TEXT");
        db.execSQL("CREATE UNIQUE INDEX note_cloud_id ON notes(cloud_id)");
    }

    static void migrate(SQLiteDatabase db, NoteCipher cipher) {
        List<Long> ids = new ArrayList<>();
        try (Cursor rows = db.rawQuery("SELECT id FROM notes", null)) {
            while (rows.moveToNext()) ids.add(rows.getLong(0));
        }
        for (long id : ids) {
            String[] args = {Long.toString(id)};
            ContentValues values = new ContentValues();
            try (Cursor row = db.rawQuery("SELECT title,body FROM notes WHERE id=?", args)) {
                if (!row.moveToFirst()) throw new IllegalStateException("Missing note");
                for (int i = 0; i < 2; i++) {
                    String field = row.getColumnName(i);
                    String plain = row.isNull(i) ? "" : row.getString(i);
                    byte[] data = cipher.seal(id, field, plain);
                    if (!plain.equals(cipher.read(id, field, data))) throw new IllegalStateException("Migration mismatch");
                    values.put(field, data);
                }
            }
            if (db.update("notes", values, "id=?", args) != 1) throw new IllegalStateException("Migration failed");
        }
    }
    private void categories(SQLiteDatabase db){
        db.execSQL("CREATE TABLE categories(name TEXT PRIMARY KEY,kind TEXT,position INTEGER)");
        db.execSQL("INSERT INTO categories VALUES('工作','工作',1),('生活','生活',2),('灵感','灵感',3)");
    }
    LinkedHashMap<String,String> categories(){
        LinkedHashMap<String,String> result=new LinkedHashMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT name,kind FROM categories ORDER BY position",null)){
            while(c.moveToNext())result.put(c.getString(0),c.getString(1));
        }
        result.put("未分类","未分类");return result;
    }
    void change(String old,String name){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            if(old==null)db.execSQL("INSERT INTO categories SELECT ?,?,COALESCE(MAX(position),0)+1 FROM categories",new Object[]{name,""});
            else{
                db.execSQL("UPDATE notes SET category=? WHERE category=?",new Object[]{name==null?"未分类":name,old});
                if(name==null)db.delete("categories","name=?",new String[]{old});
                else db.execSQL("UPDATE categories SET name=? WHERE name=?",new Object[]{name,old});
            }
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        CloudSync.noteChanged(context);
    }
    void reorder(List<String> names){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            for(int i=0;i<names.size();i++)db.execSQL("UPDATE categories SET position=? WHERE name=?",new Object[]{i,names.get(i)});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        CloudSync.noteChanged(context);
    }
    List<Note> list(){
        List<Note> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("notes",null,null,null,null,null,"pinned DESC,edited DESC")){
            while(c.moveToNext())out.add(new Note(c.getLong(0),cipher.read(c.getLong(0),"title",c.getBlob(1)),cipher.read(c.getLong(0),"body",c.getBlob(2)),c.getString(3),c.getInt(4)==1,c.getLong(5)));
        }
        return out;
    }
    long save(Note n){
        return save(n, null);
    }
    long save(Note n, String cloudId){
        ContentValues v=new ContentValues();
        v.put("category",n.category());
        v.put("pinned",n.pinned());v.put("edited",System.currentTimeMillis());
        if (cloudId != null) v.put("cloud_id", cloudId);
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            long id = n.id();
            if (id == 0) {
                v.put("created", n.created() > 0 ? n.created() : System.currentTimeMillis());
                id = db.insertOrThrow("notes", null, v);
            }
            v.put("title", cipher.seal(id, "title", n.title()));
            v.put("body", cipher.seal(id, "body", n.body()));
            if (db.update("notes", v, "id=?", new String[]{Long.toString(id)}) != 1)
                throw new IllegalStateException("Note no longer exists");
            db.setTransactionSuccessful();return id;
        } finally {
            db.endTransaction();
            CloudSync.noteChanged(context);
        }
    }
    void delete(long id){
        getWritableDatabase().delete("notes","id=?",new String[]{""+id});
        CloudSync.noteChanged(context);
    }
}
