package com.wechattodo.assistant;

import android.database.sqlite.SQLiteDatabase;
import java.util.ArrayList;
import java.util.List;

// Run with app_process and the application APK on the classpath. Never opens the user's database.
public final class OverdueCleanupCheck {
    public static void main(String[] args) {
        try (SQLiteDatabase db = SQLiteDatabase.create(null)) {
            db.execSQL("CREATE TABLE tasks (_id INTEGER PRIMARY KEY, due INTEGER, body TEXT, done INTEGER, withdrawn INTEGER,title TEXT,manual_category TEXT,reminded INTEGER DEFAULT 0)");
            List<TaskStore.Task> snapshot = new ArrayList<>();
            for (int i=1; i<=12; i++) {
                db.execSQL("INSERT INTO tasks VALUES (?,10,'same',0,0,NULL,NULL,0)", new Object[]{i});
                if (i!=8) snapshot.add(new TaskStore.Task(i,"test","same",10L,false,false,null,null,null));
            }
            db.execSQL("UPDATE tasks SET done=1 WHERE _id=2");
            db.execSQL("UPDATE tasks SET withdrawn=1 WHERE _id=3");
            db.execSQL("UPDATE tasks SET due=NULL WHERE _id=4");
            db.execSQL("UPDATE tasks SET due=200 WHERE _id=5");
            db.execSQL("UPDATE tasks SET body='edited' WHERE _id=6");
            db.execSQL("UPDATE tasks SET due=20 WHERE _id=7");
            db.execSQL("DELETE FROM tasks WHERE _id=9");
            db.execSQL("UPDATE tasks SET title='renamed' WHERE _id=11");
            db.execSQL("UPDATE tasks SET manual_category='WORK' WHERE _id=12");
            if (TaskStore.markSubmitted(db, snapshot.get(4))) throw new AssertionError("stale due");
            if (TaskStore.markSubmitted(db, snapshot.get(1))) throw new AssertionError("completed");
            if (!TaskStore.markSubmitted(db, snapshot.get(10))) throw new AssertionError("submission");
            if (TaskStore.markSubmitted(db, snapshot.get(10))) throw new AssertionError("duplicate");
            // Same-time tasks remain separate. Completed, withdrawn, undated and notified rows stay out.
            var pending = TaskStore.pendingReminders(db);
            if (pending.size()!=7 || pending.get(6).due()!=200 ||
                    !pending.stream().map(TaskStore.PendingReminder::id).sorted().collect(java.util.stream.Collectors.toList())
                            .equals(List.of(1L,5L,6L,7L,8L,10L,11L))) throw new AssertionError("pending schedule");
            if (!TaskStore.deleteOverdue(db,snapshot,100).equals(List.of(1L,10L))) throw new AssertionError();
            if (!TaskStore.deleteOverdue(db,snapshot,100).isEmpty()) throw new AssertionError();
            try (var c=db.rawQuery("SELECT _id FROM tasks ORDER BY _id",null)) {
                for(int i=2;i<=8;i++) if(!c.moveToNext() || c.getInt(0)!=i) throw new AssertionError();
                for(int i=11;i<=12;i++) if(!c.moveToNext() || c.getInt(0)!=i) throw new AssertionError();
                if(c.moveToNext()) throw new AssertionError();
            }
            System.out.println("PASS: 2 deleted, 9 protected, 1 already gone, stale and duplicate submissions rejected");
        }
    }
}
