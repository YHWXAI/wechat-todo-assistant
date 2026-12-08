package com.wechattodo.assistant;
import android.content.ContextWrapper;
import java.io.File;
import java.security.KeyStore;
public class UpgradeFlow {
 public static void main(String[] args) throws Exception {
  try { test(args[0],args[1]); } catch(Throwable t){t.printStackTrace();System.exit(1);}
 }
 static void test(String dir,String step)throws Exception{
  Class.forName("android.security.keystore2.AndroidKeyStoreProvider").getMethod("install").invoke(null);
  KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
  String key="hedge.notes.v1";
  File marker=new File(dir,"own");
  if(step.equals("clean")){if(marker.exists()&&ks.containsAlias(key))ks.deleteEntry(key);return;}
  if(step.equals("old")){if(ks.containsAlias(key))throw new AssertionError("existing shell alias");marker.createNewFile();}
  var ctx=new ContextWrapper(null){public android.content.Context getApplicationContext(){return this;} public File getDatabasePath(String name){return new File(dir,name);}};
  String body="周六带上收据📌\n地址：北门 3 号\n原文第二行";
  try (TaskStore tasks = TaskStore.get(ctx)) {
   if (step.equals("old")) {
    // The old APK returns void, while attachment-aware builds return the row ID.
    var insert=TaskStore.class.getDeclaredMethod("importTask",long.class,String.class,String.class,String.class,Long.class,TaskCategory.class);
    insert.invoke(tasks,0L,"手动添加","取件","北门取件",20000L,TaskCategory.DAILY);
    insert.invoke(tasks,0L,"手动添加","核对报价","客户报价单",10000L,TaskCategory.WORK);
    insert.invoke(tasks,0L,"手动添加","购物清单","牛奶",null,TaskCategory.DAILY);
   } else if (step.equals("upgrade")) {
    if (tasks.list(false).size()!=3 || tasks.pendingReminders().size()!=2) throw new AssertionError();
    var first=tasks.nextReminder();
    if (!first.title().equals("核对报价") || !tasks.postpone(first.id(),30000L)) throw new AssertionError();
    if (tasks.markReminded(first)) throw new AssertionError("old reminder changed new time");
    var pickup=tasks.nextReminder();
    if (!pickup.title().equals("取件")) throw new AssertionError();
    tasks.complete(pickup.id());
    if (tasks.markReminded(pickup)) throw new AssertionError("completed reminder");
    System.out.println("PASS task upgrade, untimed excluded, deadline order, postpone, stale submission, complete");
   } else {
    var quote=tasks.nextReminder();
    if (tasks.pendingReminders().size()!=1 || quote.due()!=30000L || quote.category()!=TaskCategory.WORK) throw new AssertionError();
    tasks.delete(quote.id());
    if (tasks.list(false).size()!=2 || tasks.nextReminder()!=null) throw new AssertionError();
    System.out.println("PASS reopened tasks, changed deadline retained, deletion isolated");
   }
  }
  try(NoteStore s=new NoteStore(ctx)){
   if(step.equals("old")){
    var save=NoteStore.class.getDeclaredMethod("save",NoteStore.Note.class);
    save.invoke(s,new NoteStore.Note(0,"取件",body,"生活",true,0));
    save.invoke(s,new NoteStore.Note(0,"报价","周一确认","工作",false,0));
    if(s.getReadableDatabase().getVersion()!=2)throw new AssertionError();
    System.out.println("PASS old store wrote two notes");return;
   }
   var notes=s.list();var n=notes.get(0);
   if(notes.size()!=2||!n.pinned()||!body.equals(n.body())||n.created()<=0||s.getReadableDatabase().getVersion()!=3)throw new AssertionError();
   if(step.equals("upgrade")){
    if(!n.title().equals("取件")||!n.category().equals("生活"))throw new AssertionError();
    s.save(new NoteStore.Note(n.id(),"取件改期",body,"工作",true,n.created()));
    System.out.println("PASS upgraded, content and pin retained, edited title and category");return;
   }
   if(!n.title().equals("取件改期")||!n.category().equals("工作"))throw new AssertionError();
   s.delete(n.id());
   if(s.list().size()!=1||!s.list().get(0).title().equals("报价"))throw new AssertionError();
   System.out.println("PASS reopened in third process, edit persisted, other note survived deletion");
  }
 }
}
