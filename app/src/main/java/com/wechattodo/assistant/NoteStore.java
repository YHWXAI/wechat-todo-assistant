package com.wechattodo.assistant;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;

final class NoteStore extends SQLiteOpenHelper {
    record Note(long id,String title,String body,String category,boolean pinned,long created){}
    NoteStore(Context c){super(c,"notes.db",null,2);}
    public void onCreate(SQLiteDatabase db){
        categories(db);
        db.execSQL("CREATE TABLE notes(id INTEGER PRIMARY KEY,title TEXT,body TEXT,category TEXT,pinned INTEGER,created INTEGER,edited INTEGER)");
    }
    public void onUpgrade(SQLiteDatabase db,int old,int next){if(old<2)categories(db);}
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
    }
    void reorder(List<String> names){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            for(int i=0;i<names.size();i++)db.execSQL("UPDATE categories SET position=? WHERE name=?",new Object[]{i,names.get(i)});
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    List<Note> list(){
        List<Note> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().query("notes",null,null,null,null,null,"pinned DESC,edited DESC")){
            while(c.moveToNext())out.add(new Note(c.getLong(0),c.getString(1),c.getString(2),c.getString(3),c.getInt(4)==1,c.getLong(5)));
        }
        return out;
    }
    void save(Note n){
        ContentValues v=new ContentValues();
        v.put("title",n.title());v.put("body",n.body());v.put("category",n.category());
        v.put("pinned",n.pinned());v.put("edited",System.currentTimeMillis());
        if(n.id()==0){v.put("created",System.currentTimeMillis());getWritableDatabase().insertOrThrow("notes",null,v);}
        else getWritableDatabase().update("notes",v,"id=?",new String[]{""+n.id()});
    }
    void delete(long id){getWritableDatabase().delete("notes","id=?",new String[]{""+id});}
}
