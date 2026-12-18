package com.wechattodo.assistant;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import org.json.JSONObject;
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
  var ctx=new ContextWrapper(null){
   public android.content.Context getApplicationContext(){return this;}
   public File getDatabasePath(String name){return new File(dir,name);}
   // Simulate sync off and no photo index without opening the installed app's preferences.
   public SharedPreferences getSharedPreferences(String name, int mode){
    return (SharedPreferences) java.lang.reflect.Proxy.newProxyInstance(UpgradeFlow.class.getClassLoader(),
        new Class<?>[]{SharedPreferences.class}, (proxy,method,values)->{
          if (method.getName().equals("getBoolean") || method.getName().equals("getString")) return values[1];
          throw new AssertionError(method.getName());
        });
   }
  };
  String body="周六带上收据📌\n地址：北门 3 号\n原文第二行";
  try (TaskStore tasks = TaskStore.get(ctx)) {
   if (step.equals("old")) {
    // The old APK returns void, while attachment-aware builds return the row ID.
    var legacy=Class.forName("com.wechattodo.assistant.TaskCategory");
    var daily=legacy.getField("DAILY").get(null);
    var work=legacy.getField("WORK").get(null);
    var insert=TaskStore.class.getDeclaredMethod("importTask",long.class,String.class,String.class,String.class,Long.class,legacy);
    insert.invoke(tasks,0L,"手动添加","取件","北门取件",20000L,daily);
    insert.invoke(tasks,0L,"手动添加","核对报价","客户报价单",10000L,work);
    insert.invoke(tasks,0L,"手动添加","购物清单","牛奶",null,daily);
   } else if (step.equals("upgrade")) {
    if (tasks.list(false).size()!=3 || tasks.pendingReminders().size()!=2) throw new AssertionError();
    var sorted=tasks.list(true);
    if (!sorted.get(0).body().equals("客户报价单") || !sorted.get(1).body().equals("北门取件")
        || sorted.get(2).due()!=null || !tasks.list(false).get(0).body().equals("牛奶")) throw new AssertionError("merged list");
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
    if (tasks.pendingReminders().size()!=1 || quote.due()!=30000L || !quote.body().equals("客户报价单")) throw new AssertionError();
    tasks.delete(quote.id());
    if (tasks.list(false).size()!=2 || tasks.nextReminder()!=null) throw new AssertionError();
    System.out.println("PASS reopened tasks, changed deadline retained, deletion isolated");
    long id=tasks.importTask(0L,"手动添加","报价","客户报价",60000L);
    var imported=tasks.nextReminder();
    if(imported.id()!=id || imported.legacyCategory()!=null)throw new AssertionError("manual task");
    tasks.importTask(id,"手动添加","买菜","明天买菜",60000L);
    if(tasks.nextReminder().id()!=id || !tasks.nextReminder().body().equals("明天买菜"))throw new AssertionError("edit");
    var auto=tasks.add("工作群 · 小张","明天记得买菜",70000L,12345L);
    if(auto==null||auto.legacyCategory()!=null||tasks.list(false).size()!=4)throw new AssertionError("auto task");
    System.out.println("PASS new, edited and notification tasks in one list without category");
    cloudTasks(ctx,tasks);
   }
  }
  try(NoteStore s=new NoteStore(ctx)){
   if(step.equals("old")){
    var save=NoteStore.class.getDeclaredMethod("save",NoteStore.Note.class);
    save.invoke(s,new NoteStore.Note(0,"取件",body,"生活",true,0));
    save.invoke(s,new NoteStore.Note(0,"报价","周一确认","工作",false,0));
    if(s.getReadableDatabase().getVersion()!=2 && s.getReadableDatabase().getVersion()!=4)throw new AssertionError();
    System.out.println("PASS old store wrote two notes");return;
   }
   var notes=s.list();var n=notes.get(0);
   if(notes.size()!=2||!n.pinned()||!body.equals(n.body())||n.created()<=0||s.getReadableDatabase().getVersion()!=4 || NoteStore.count(ctx)!=2)throw new AssertionError();
   if(step.equals("upgrade")){
    if(!n.title().equals("取件")||!n.category().equals("生活"))throw new AssertionError();
    s.save(new NoteStore.Note(n.id(),"取件改期",body,"工作",true,n.created()));
    System.out.println("PASS upgraded, content and pin retained, edited title and category");return;
   }
   if(!n.title().equals("取件改期")||!n.category().equals("工作"))throw new AssertionError();
   s.delete(n.id());
   if(NoteStore.count(ctx)!=1||s.list().size()!=1||!s.list().get(0).title().equals("报价"))throw new AssertionError();
   System.out.println("PASS reopened in third process, edit persisted, other note survived deletion");
  }
 }

 private static void cloudTasks(android.content.Context ctx,TaskStore tasks)throws Exception{
    int initial=tasks.list(false).size();
    for(String label:new String[]{"WORK","DAILY",null}){
        String id=java.util.UUID.randomUUID().toString();
        var data=new JSONObject().put("title","买菜").put("body","取牛奶").put("source","手动添加")
                .put("due",90000L).put("done",false).put("category",label);
        var item=new CloudData.Item(id,"task",data);
        CloudData.apply(ctx,item);
        CloudData.apply(ctx,item);
        if(tasks.list(false).size()!=initial+1 || tasks.list(false).get(0).legacyCategory()!=null)
            throw new AssertionError("duplicate or classified on restore");
        CloudData.apply(ctx,new CloudData.Item(id,"task",null));
        if(tasks.list(false).size()!=initial)throw new AssertionError("tombstone");
    }
    var payload=new JSONObject().put("category","WORK").put("body","客户报价").put("due",20000L);
    String hash=android.util.Base64.encodeToString(java.security.MessageDigest.getInstance("SHA-256")
        .digest(payload.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),android.util.Base64.NO_WRAP);
    var task=new CloudData.Item("1","task",payload.put("category","DAILY"));
    if(!CloudSync.sameContent(task,hash)||CloudSync.sameContent(new CloudData.Item("1","note",payload),hash))
        throw new AssertionError("legacy digest");
    payload.put("due",20001L);
    if(CloudSync.sameContent(task,hash))throw new AssertionError("changed deadline");
    System.out.println("PASS old or missing labels, repeat restore, tombstone, digest, changed time and note isolation");
 }
}
