package com.wechattodo.assistant;

import android.app.*;
import android.content.*;
import android.hardware.biometrics.*;
import android.os.CancellationSignal;
import android.text.*;
import android.widget.*;
import java.security.*;
import java.util.Base64;
import javax.crypto.*;
import javax.crypto.spec.PBEKeySpec;

final class NoteLock {
    final Activity a;
    final SharedPreferences prefs;
    CancellationSignal cancel;
    NoteLock(Activity activity){a=activity;prefs=a.getSharedPreferences("note_access",0);}
    boolean enabled(){return prefs.contains("hash");}
    boolean bio(){return a.getSystemService(BiometricManager.class).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)==BiometricManager.BIOMETRIC_SUCCESS;}
    byte[] hash(String pin,byte[] salt){
        try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new PBEKeySpec(pin.toCharArray(),salt,120000,256)).getEncoded();}
        catch(GeneralSecurityException e){throw new IllegalStateException(e);}
    }
    void first(Runnable ok){
        if(prefs.getBoolean("asked",false)){ok.run();return;}
        String storage = CloudSync.notesEnabled(a) ? "此设备已开启笔记同步。"
                : "未开启笔记同步时，新笔记保存在本机。";
        new ThemeUi.Builder(a).setTitle("开启笔记锁？").setMessage(storage + "可设置 4 位密码，支持的设备还可使用指纹或人脸解锁。")
          .setNegativeButton("暂不开启",(d,i)->{prefs.edit().putBoolean("asked",true).apply();ok.run();})
          .setPositiveButton("开启",(d,i)->pin(true,null,ok)).setOnCancelListener(d->a.finish()).show();
    }
    void settings(Runnable done){
        if(!enabled()){pin(true,null,done);return;}
        String[] items={prefs.getBoolean("bio",false)?"关闭生物识别":"开启生物识别","修改笔记密码","关闭笔记锁"};
        new ThemeUi.Builder(a).setTitle("笔记与隐私").setItems(items,(d,i)->pin(false,null,()->{
            if(i==1){pin(true,null,done);return;}
            if(i==2)prefs.edit().clear().putBoolean("asked",true).apply();
            else if(bio()||prefs.getBoolean("bio",false))prefs.edit().putBoolean("bio",!prefs.getBoolean("bio",false)).apply();
            else Toast.makeText(a,"设备未启用支持的生物识别",Toast.LENGTH_SHORT).show();
            done.run();
        })).show();
    }
    void unlock(Runnable ok){
        if(!bio()||!prefs.getBoolean("bio",false)){pin(false,null,ok);return;}
        cancel=new CancellationSignal();
        new BiometricPrompt.Builder(a).setTitle("解锁笔记").setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
          .setNegativeButton("使用密码",a.getMainExecutor(),(d,i)->pin(false,null,ok)).build()
          .authenticate(cancel,a.getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
              public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r){ok.run();}
              public void onAuthenticationError(int code,CharSequence msg){if(!a.isFinishing()&&!a.isDestroyed())pin(false,null,ok);}
          });
    }
    void pin(boolean setup,String first,Runnable ok){
        EditText input=new EditText(a);input.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});input.setHint("4 位数字");input.setGravity(17);
        AlertDialog d=new ThemeUi.Builder(a).setTitle(!setup?"输入笔记密码":first==null?"设置笔记密码":"再次输入密码")
          .setView(ThemeUi.dialogField(input)).setNegativeButton("取消",(x,i)->a.finish()).setPositiveButton("确定",null).setOnCancelListener(x->a.finish()).create();
        d.show();ThemeUi.style(d);
        d.getButton(-1).setOnClickListener(v->{
            String p=input.getText().toString();
            if(!p.matches("[0-9]{4}")){input.setError("请输入 4 位数字");return;}
            if(setup){
                if(first==null){d.dismiss();pin(true,p,ok);return;}
                if(!first.equals(p)){d.dismiss();Toast.makeText(a,"两次密码不同，请重新设置",Toast.LENGTH_SHORT).show();pin(true,null,ok);return;}
                byte[] salt=new byte[16];new SecureRandom().nextBytes(salt);
                prefs.edit().putBoolean("asked",true).putString("salt",Base64.getEncoder().encodeToString(salt))
                    .putString("hash",Base64.getEncoder().encodeToString(hash(p,salt))).apply();
                d.dismiss();
                if(bio()){new ThemeUi.Builder(a).setTitle("同时开启生物识别？").setCancelable(false)
                    .setNegativeButton("暂不开启",(x,i)->ok.run()).setPositiveButton("开启",(x,i)->{prefs.edit().putBoolean("bio",true).apply();ok.run();}).show();return;}
            }else{
                long now=System.currentTimeMillis();
                if(now<prefs.getLong("until",0)){input.setError("请稍后再试");return;}
                if(!MessageDigest.isEqual(hash(p,Base64.getDecoder().decode(prefs.getString("salt",""))),Base64.getDecoder().decode(prefs.getString("hash","")))){
                    int n=prefs.getInt("fails",0)+1;
                    prefs.edit().putInt("fails",n).putLong("until",n>=5?now+30000:0).apply();
                    input.setText("");input.setError(n>=5?"请等待 30 秒":"密码错误");return;
                }
                prefs.edit().remove("fails").remove("until").apply();d.dismiss();
            }
            ok.run();
        });
    }
}
