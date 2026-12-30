// SPDX-License-Identifier: GPL-3.0-or-later
// LibrePods Guard local additions, 2026-12-30.
package me.kavishdevar.librepods.guard;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.*;
import android.location.LocationManager;
import android.media.AudioManager;
import android.os.*;
import android.provider.Settings;
import android.util.Log;
import java.util.*;
import me.kavishdevar.librepods.R;
import me.kavishdevar.librepods.data.Battery;
import me.kavishdevar.librepods.data.BatteryComponent;
import me.kavishdevar.librepods.data.BatteryStatus;

/** Lives in the original AirPodsService. No external receiver, extra process, widget or second audio connection. */
@SuppressLint("MissingPermission")
public final class Guard {
    static final String TAG="LPGuard", CHANNEL="local_guard_check";
    static final int CHECK=9021,DEMO=9022;
    final Service app;
    final Handler h=new Handler(Looper.getMainLooper());
    final SharedPreferences p,settings;
    final NotificationManager nm;
    final Logic.Watch watch=new Logic.Watch();
    final Logic.Lid lid=new Logic.Lid();
    final Logic.Signal signal=new Logic.Signal();
    final Point.Locator locator;
    final Bubble bubble;
    Point point;
    Logic.Battery data;
    boolean locOn,online,dead,worn,wornKnown,verifiedWorn;
    long earAt=-1,lastLevel=-100000,lastRadio=-100000,lastWorn=-100000,lastDirectBattery=-100000;
    String placeState="";
    boolean foregroundReady;
    Notification ongoing;
    BluetoothDevice target;
    BluetoothGatt direct;
    boolean polling,search;
    String source="";
    long searchStart;
    public Guard(Service service) {
        app=service;
        p=app.getSharedPreferences("guard_private",Context.MODE_PRIVATE);
        settings=app.getSharedPreferences("settings",Context.MODE_PRIVATE);
        nm=app.getSystemService(NotificationManager.class);
        NotificationChannel ch=new NotificationChannel(CHANNEL,"单耳充电提醒",NotificationManager.IMPORTANCE_HIGH);
        nm.createNotificationChannel(ch);
        locator=new Point.Locator(this);point=Point.read(p);bubble=new Bubble(this);
    }
    static long now(){return SystemClock.elapsedRealtime();}
    static boolean allowed(Context c){
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED||
            c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED;
    }
    boolean radioOn(){
        try{return app.getSystemService(BluetoothManager.class).getAdapter().getState()==BluetoothAdapter.STATE_ON;}
        catch(RuntimeException e){return false;}
    }
    boolean notifications(){
        NotificationChannel ch=nm.getNotificationChannel(CHANNEL);
        return nm.areNotificationsEnabled()&&ch!=null&&ch.getImportance()>0;
    }
    boolean alertOn(){return p.getBoolean("alert",true);}
    boolean popOn(){return settings.getBoolean("show_bottom_sheet_popup",true);}
    boolean pinOn(){return p.getBoolean("pin",true);}
    public boolean isOnline(){return online && !dead;}
    public void run(Runnable block){
        if(Looper.myLooper()==Looper.getMainLooper()){if(!dead)block.run();}
        else h.post(()->{if(!dead)block.run();});
    }
    public void attach(Notification msg){ongoing=msg;foreground();}
    public void foreground(){
        if(dead||ongoing==null)return;
        boolean prev=locOn;
        boolean ask=pinOn()&&allowed(app)&&app.getSystemService(LocationManager.class).isLocationEnabled();
        if (foregroundReady && ask==locOn) return;
        int base=ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
        try{
            app.startForeground(1,ongoing,base|(ask?ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION:0));locOn=ask;foregroundReady=true;
        }catch(RuntimeException e){
            locOn=false;
            try{app.startForeground(1,ongoing,base);foregroundReady=true;}catch(RuntimeException blocked){Log.w(TAG,"foreground-start-deferred");}
        }
        if(!locOn){locator.stop();placeState="";}
        else if(!prev&&online)locator.begin(false);
    }
    public void connected(BluetoothDevice d){
        run(()->{
            if(online&&d.equals(target))return;
            closeDirect();target=d;online=true;wornKnown=false;worn=false;
            lid.reset();lid.connected(now());
            watch.reset();h.removeCallbacks(check);dismissCheck();lastDirectBattery=-100000;
            if(now()-lastLevel>4000)data=null;
            if(search&&direct==null)h.postDelayed(gattStart,2800);
            if(locOn)locator.begin(false);
            Log.i(TAG,"link-connected");
        });
    }
    public void lost(){
        run(()->{
            if(!online)return;
            boolean valid=radioOn();
            online=false;closeDirect();lid.reset();bubble.closePower();
            watch.disconnected(valid);
            if(valid){
                p.edit().putLong("disconnected",System.currentTimeMillis()).apply();
                if(locOn)locator.begin(true);
            }else locator.stop();
            Log.i(TAG,"link-closed radio="+valid);
        });
    }
    public void radioStopped(){
        run(()->{watch.reset();lid.reset();h.removeCallbacks(check);locator.stop();stopSearch();bubble.close();nm.cancel(CHECK);online=false;});
    }
    public void ear(byte[] packet){
        if(packet==null||packet.length!=8)return;
        int first=packet[6]&255,second=packet[7]&255;
        boolean active=first==0||second==0;
        run(()->{
            worn=active;wornKnown=true;earAt=now();
            lid.wear(first,second,earAt);
            if(online&&first==2&&second==2&&earAt-lastDirectBattery<2500
                    &&lid.direct(data,lastDirectBattery))open(false);
            int before=watch.pending;
            watch.wear(first,second,earAt);
            if((before!=0&&watch.pending==0)||(first==2&&second==2)||(first<=1&&second<=1)){
                h.removeCallbacks(check);dismissCheck();
            }
        });
    }
    static boolean charging(Battery x){return x!=null&&(x.getStatus()==BatteryStatus.CHARGING||x.getStatus()==BatteryStatus.OPTIMIZED_CHARGING);}
    static int level(Battery x){
        if(x==null||x.getStatus()==BatteryStatus.DISCONNECTED||x.getLevel()<0||x.getLevel()>100)return -1;
        return x.getLevel();
    }
    public void battery(List<Battery> cells){
        Battery l=null,r=null,c=null;
        for(Battery x:cells){
            if(x.getComponent()==BatteryComponent.LEFT)l=x;
            if(x.getComponent()==BatteryComponent.RIGHT)r=x;
            if(x.getComponent()==BatteryComponent.CASE)c=x;
        }
        Logic.Battery next=new Logic.Battery(level(l),level(r),level(c),(charging(l)?1:0)|(charging(r)?2:0),charging(c));
        run(()->{
            if(!online)return;
            long t=now();
            if(next.usable()||data==null||t-lastLevel>7000){
                data=next;lastLevel=t;
                bubble.refresh(data);
            }
            if(next.usable())lastDirectBattery=t;
            if(lid.direct(next,t))open(false);
            int before=watch.pending;
            if(alertOn()&&notifications())watch.sample(next,t);else watch.reset();
            if(next.mask==3||(watch.pending==0&&next.usable()&&next.mask==0&&!watch.singleDock(t)))dismissCheck();
            if(before!=watch.pending){
                h.removeCallbacks(check);
                if(watch.pending!=0)h.postDelayed(check,Logic.WAIT+100);
                Log.i(TAG,"check-armed="+watch.pending);
            }
        });
    }
    /** Fed solely by the upstream listener, after its paired-accessory verification. */
    public void verified(int db,long at,boolean inEar,int l,int r,int c,int flags,boolean power,int status,int code){
        run(()->{
            long t=now();
            if(t-at>4000||at>t+200||at<lastWorn)return;
            verifiedWorn=inEar;lastWorn=at;
            if(db<0&&db>=-125){
                lastRadio=at;
                if(search){
                    accept(db,at,"已核验的耳机广播");closeDirect();
                    h.removeCallbacks(gattStart);h.postDelayed(gattStart,12000);
                }
            }
            // 0xff means "absent", not a charging earbud at 127 percent.
            boolean left=l>=0&&l<=100,right=r>=0&&r<=100,live=c>=0&&c<=100;
            int mask=flags&((left?1:0)|(right?2:0));
            Logic.Battery observed=new Logic.Battery(left?l:-1,right?r:-1,live?c:-1,mask,power&&live);
            if(live&&watch.pending!=0){
                watch.corroborate(observed,at);
                if(watch.pending==0){h.removeCallbacks(check);dismissCheck();}
            }
            boolean edge=online&&lid.radio(observed,status,code,at);
            if(observed.usable()&&(!online||edge||t-lastDirectBattery>6000||live&&data!=null&&data.c<0)){
                data=observed;
                lastLevel=t;bubble.refresh(data);
            }
            if(edge)open(false);
        });
    }
    void open(boolean preview){
        if(!Settings.canDrawOverlays(app)||!preview&&!popOn())return;
        Logic.Battery show=preview||now()-lastLevel<7000?data:null;
        if(bubble.open(show))Log.i(TAG,preview?"popup-preview":"popup-verified-lid");
    }
    void dismissCheck(){nm.cancel(CHECK);bubble.closeNotice(false);}
    void disableCheck(){watch.reset();h.removeCallbacks(check);dismissCheck();bubble.closeNotice(true);nm.cancel(DEMO);}
    boolean activeUse(){
        AudioManager am=app.getSystemService(AudioManager.class);
        int mode=am.getMode();
        boolean inUse=wornKnown?worn:now()-lastWorn<6500&&verifiedWorn;
        return inUse||am.isMusicActive()||mode==AudioManager.MODE_IN_CALL||mode==AudioManager.MODE_IN_COMMUNICATION;
    }
    final Runnable check=()->{
        if(watch.pending==0)return;
        int m=watch.check(now(),!radioOn()||activeUse()||!alertOn());
        if(m!=0)alert(m,false);else Log.i(TAG,"check-suppressed");
    };
    void alert(int mask,boolean demo){
        String msg=Logic.chargingLine(mask);
        if(msg==null||!notifications())return;
        // While unlocked the small overlay has only the requested line. No status heading,
        // action, branding or test prefix. The notification fallback lets Android render its own chrome.
        if(bubble.notice(msg,demo)){
            nm.cancel(demo?DEMO:CHECK);
            Log.i(TAG,demo?"notice-preview":"notice-shown="+mask);
            return;
        }
        Notification n=new Notification.Builder(app,CHANNEL)
            .setSmallIcon(R.drawable.airpods).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true)
            .setContentText(msg).setOnlyAlertOnce(true)
            .setTimeoutAfter(demo?5000:120000).setCategory(Notification.CATEGORY_REMINDER).build();
        try{nm.notify(demo?DEMO:CHECK,n);Log.i(TAG,demo?"notice-preview-system":"notice-system="+mask);}
        catch(RuntimeException ignored){}
    }
    void forget(){
        locator.stop();point=null;placeState="";
        p.edit().remove("single.point").remove("disconnected").apply();
    }
    void accept(int db,long at,String label){
        if(!label.equals(source)){signal.clear();source=label;}
        if(signal.push(db,at)&&signal.count==1)Log.i(TAG,"signal-start "+label);
    }
    void startSearch(){
        stopSearch();search=true;searchStart=now();
        h.postDelayed(gattStart,2700);h.postDelayed(expire,90000);
    }
    final Runnable expire=this::stopSearch;
    final Runnable gattStart=this::tryDirect;
    void tryDirect(){
        if(dead||!search||!online||target==null||!radioOn()||direct!=null)return;
        if(signal.fresh(now())){h.removeCallbacks(gattStart);h.postDelayed(gattStart,4800);return;}
        try{
            if(target.getBondState()!=BluetoothDevice.BOND_BONDED)return;
            direct=target.connectGatt(app,false,new BluetoothGattCallback(){
                @Override public void onConnectionStateChange(BluetoothGatt c,int status,int state){
                    run(()->{
                        if(!search||direct!=c)return;
                        if(status==BluetoothGatt.GATT_SUCCESS&&state==BluetoothProfile.STATE_CONNECTED){
                            polling=true;h.post(poll);
                        }else if(status!=BluetoothGatt.GATT_SUCCESS||state==BluetoothProfile.STATE_DISCONNECTED)closeDirect();
                    });
                }
                @Override public void onReadRemoteRssi(BluetoothGatt c,int db,int status){
                    run(()->{if(search&&direct==c&&status==BluetoothGatt.GATT_SUCCESS&&db<0&&db>=-125)
                            accept(db,now(),"已配对耳机直连");});
                }
            },BluetoothDevice.TRANSPORT_BREDR);
            h.postDelayed(stopStale,10000);
        }catch(RuntimeException e){closeDirect();}
    }
    final Runnable stopStale=()->{if(!signal.fresh(now()))closeDirect();};
    final Runnable poll=new Runnable(){public void run(){
        if(!search||!polling||direct==null)return;
        try{direct.readRemoteRssi();h.postDelayed(this,950);}catch(RuntimeException e){closeDirect();}
    }};
    void closeDirect(){
        polling=false;h.removeCallbacks(poll);h.removeCallbacks(stopStale);
        if(direct!=null){try{direct.close();}catch(RuntimeException ignored){}direct=null;}
    }
    void stopSearch(){
        search=false;h.removeCallbacks(gattStart);h.removeCallbacks(expire);
        closeDirect();signal.clear();source="";
    }
    public void destroy(){
        dead=true;stopSearch();locator.stop();bubble.close();h.removeCallbacksAndMessages(null);
        nm.cancel(CHECK);nm.cancel(DEMO);
    }
}
