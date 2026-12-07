package com.wechattodo.assistant;

import android.database.sqlite.SQLiteDatabase;
import java.util.ArrayList;
import java.util.List;

// Run with app_process and the application APK on the classpath. Never opens the user's database.
public final class OverdueCleanupCheck {
    public static void main(String[] args) {
        try (SQLiteDatabase db = SQLiteDatabase.create(null)) {
            db.execSQL("CREATE TABLE tasks (_id INTEGER PRIMARY KEY, due INTEGER, body TEXT, done INTEGER, withdrawn INTEGER)");
            List<TaskStore.Task> snapshot = new ArrayList<>();
            for (int i=1; i<=10; i++) {
                db.execSQL("INSERT INTO tasks VALUES (?,10,'same',0,0)", new Object[]{i});
                if (i!=8) snapshot.add(new TaskStore.Task(i,"test","same",10L,false,false,null,null,null));
            }
            db.execSQL("UPDATE tasks SET done=1 WHERE _id=2");
            db.execSQL("UPDATE tasks SET withdrawn=1 WHERE _id=3");
            db.execSQL("UPDATE tasks SET due=NULL WHERE _id=4");
            db.execSQL("UPDATE tasks SET due=200 WHERE _id=5");
            db.execSQL("UPDATE tasks SET body='edited' WHERE _id=6");
            db.execSQL("UPDATE tasks SET due=20 WHERE _id=7");
            db.execSQL("DELETE FROM tasks WHERE _id=9");
            if (!TaskStore.deleteOverdue(db,snapshot,100).equals(List.of(1L,10L))) throw new AssertionError();
            if (!TaskStore.deleteOverdue(db,snapshot,100).isEmpty()) throw new AssertionError();
            try (var c=db.rawQuery("SELECT _id FROM tasks ORDER BY _id",null)) {
                for(int i=2;i<=8;i++) if(!c.moveToNext() || c.getInt(0)!=i) throw new AssertionError();
                if(c.moveToNext()) throw new AssertionError();
            }
            System.out.println("PASS: 2 deleted, 7 protected, 1 already gone, repeat safe");
        }
    }
}
