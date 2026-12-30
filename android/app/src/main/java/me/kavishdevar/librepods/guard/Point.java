// SPDX-License-Identifier: GPL-3.0-or-later
// LibrePods Guard local additions, 2026-12-30.
package me.kavishdevar.librepods.guard;

import android.content.*;
import android.location.*;
import android.os.*;
import android.security.keystore.*;
import android.util.Base64;
import android.util.Log;
import java.io.*;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** One encrypted point. The OS keystore key is scoped to this app; never export a history. */
final class Point {
    private static final String KEY="librepods.guard.point.v1";
    final Location pos;
    final long when;
    final boolean atDrop;
    Point(Location l,long w,boolean d){pos=l;when=w;atDrop=d;}
    static SecretKey key(boolean create)throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        SecretKey k=(SecretKey)ks.getKey(KEY,null);
        if(k!=null || !create)return k;
        KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
    static Point read(SharedPreferences p){
        String s=p.getString("single.point",null);if(s==null)return null;
        try{
            byte[] enc=Base64.decode(s,Base64.NO_WRAP);
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,enc,0,12));
            DataInputStream in=new DataInputStream(new ByteArrayInputStream(c.doFinal(enc,12,enc.length-12)));
            Location l=new Location("stored");
            l.setLatitude(in.readDouble());l.setLongitude(in.readDouble());l.setAccuracy(in.readFloat());l.setTime(in.readLong());
            return new Point(l,in.readLong(),in.readBoolean());
        }catch(Exception e){Log.w(Guard.TAG,"point-read-error");return null;}
    }
    boolean save(SharedPreferences p){
        try{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            DataOutputStream out=new DataOutputStream(bytes);
            out.writeDouble(pos.getLatitude());out.writeDouble(pos.getLongitude());out.writeFloat(pos.getAccuracy());
            out.writeLong(pos.getTime());out.writeLong(when);out.writeBoolean(atDrop);out.flush();
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true));
            if(c.getIV().length!=12)return false;
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            data.write(c.getIV());data.write(c.doFinal(bytes.toByteArray()));
            p.edit().putString("single.point",Base64.encodeToString(data.toByteArray(),Base64.NO_WRAP)).apply();
            return true;
        }catch(Exception e){Log.w(Guard.TAG,"point-write-error");return false;}
    }
    static final class Locator {
        final Guard g;
        final Handler h;
        final LocationManager lm;
        long moment,wall;
        boolean drop,active;
        int generation;
        final List<CancellationSignal> cancels=new ArrayList<>();
        Location best;
        final Runnable finish=this::finish;
        Locator(Guard g){this.g=g;h=g.h;lm=g.app.getSystemService(LocationManager.class);}
        void stop(){
            generation++;active=false;h.removeCallbacks(finish);
            for(CancellationSignal s:cancels)s.cancel();cancels.clear();best=null;
        }
        void begin(boolean disconnect){
            stop();
            if(!g.locOn||!g.p.getBoolean("pin",true)||!Guard.allowed(g.app))return;
            if(!lm.isLocationEnabled()){g.placeState="系统定位已关闭";return;}
            active=true;drop=disconnect;moment=SystemClock.elapsedRealtime();wall=System.currentTimeMillis();
            g.placeState="正在获取手机位置";
            int cur=generation;
            for(String provider: new String[]{LocationManager.FUSED_PROVIDER,LocationManager.NETWORK_PROVIDER,LocationManager.GPS_PROVIDER}){
                try{
                    if(!lm.isProviderEnabled(provider))continue;
                    Location saved=lm.getLastKnownLocation(provider);
                    if(saved!=null)consider(cur,saved);
                    if(!active)return;
                    CancellationSignal signal=new CancellationSignal();
                    cancels.add(signal);
                    lm.getCurrentLocation(provider,signal,g.app.getMainExecutor(),l->consider(cur,l));
                }catch(RuntimeException ignored){}
            }
            h.postDelayed(finish,22000);
            Log.i(Guard.TAG,"point-request "+(drop?"disconnect":"connected"));
        }
        double cost(Location x){return x.getAccuracy()+1.7*Math.abs(x.getElapsedRealtimeNanos()/1000000L-moment)/1000.0;}
        void consider(int cur,Location l){
            if(!active||cur!=generation||l==null||!l.hasAccuracy()||l.isMock())return;
            long m=l.getElapsedRealtimeNanos()/1000000L;
            if(!Logic.eligibleFix(moment,m,l.getAccuracy())||Math.abs(l.getTime()-wall)>150000)return;
            if(best==null||cost(l)<cost(best))best=new Location(l);
            if(cost(best)<=30)finish();
        }
        void finish(){
            if(!active)return;
            if(best!=null&&g.p.getBoolean("pin",true)&&Guard.allowed(g.app)&&g.locOn){
                Point o=new Point(best,wall,drop);
                if(o.save(g.p)){
                    g.point=o;g.placeState="";Log.i(Guard.TAG,"point-saved "+(drop?"disconnect":"connected")+" verified="+(Point.read(g.p)!=null));
                }else g.placeState="本机加密保存失败";
            }else{g.placeState="未获得新位置";Log.i(Guard.TAG,"point-unavailable");}
            stop();
        }
    }
}
