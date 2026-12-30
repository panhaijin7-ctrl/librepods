// SPDX-License-Identifier: GPL-3.0-or-later
// LibrePods Guard local additions, 2026-12-30.
package me.kavishdevar.librepods.guard;

import java.util.Arrays;
import java.util.Locale;

/** Clock-driven rules with no Android dependency. Times are elapsed milliseconds. */
final class Logic {
    static final long WAIT=25000, MAX_GAP=240000, MAX_OVERDUE=70000;
    static String pct(int n){return n>=0&&n<=100?n+"%":"—";}
    static String chargingLine(int mask){
        if(mask==1)return "检测到仅左耳正在充电";
        if(mask==2)return "检测到仅右耳正在充电";
        return null;
    }
    static final class Battery {
        final int l,r,c,mask;
        final boolean power;
        Battery(int l,int r,int c,int mask,boolean power){
            this.l=l;this.r=r;this.c=c;this.mask=mask;this.power=power;
        }
        boolean pair(){return l>=0&&l<=100&&r>=0&&r<=100;}
        boolean usable(){return pair() && (l+r>0||mask==3);}
        boolean same(Battery x){return x!=null&&x.l==l&&x.r==r&&x.c==c&&x.mask==mask&&x.power==power;}
        String shortText(){return "左 "+pct(l)+"   右 "+pct(r)+"   盒 "+pct(c);}
    }
    static final class Watch {
        int previous=-1, pending=0;
        long last=-1,start=-1,oneDockAt=-1;
        void reset(){previous=-1;last=-1;oneDockAt=-1;cancel();}
        void cancel(){pending=0;start=-1;}
        // The order of wear sensors can change with the active earbud. Only the
        // battery component IDs identify left vs right. A docked bud can go to
        // sleep (1,2 -> 1,3) well before the grace period ends.
        void wear(int a,int b,long t){
            if(a==2&&b==2){
                previous=3;oneDockAt=-1;cancel();
            }else if((a==2&&b<=1)||(b==2&&a<=1)){
                oneDockAt=t;
            }else if(a<=1&&b<=1){
                if(oneDockAt>=0||pending!=0)previous=0;
                oneDockAt=-1;cancel();
            }else if((a==2&&b==3)||(a==3&&b==2)){
                // Neither sensor confirms a bud outside anymore.
                oneDockAt=-1;cancel();
            }
        }
        boolean singleDock(long t){return oneDockAt>=0&&t>=oneDockAt&&t-oneDockAt<=WAIT+6000;}
        void sample(Battery b,long t){
            if(b==null){reset();return;}
            if(last>=0&&(t<last||t-last>MAX_GAP))reset();
            int m=b.mask;
            // A missing component is not an observation that charging stopped.
            // Preserve an existing short timer only with independent dock evidence.
            // This branch can never start a timer or move its deadline.
            if(singleDock(t)&&previous>0&&previous<3&&(!b.usable()||m==0)
                    &&(m==0||m==previous)){last=t;return;}
            if(!b.usable()){reset();return;}
            if(m==3)oneDockAt=-1;
            if(m!=pending)cancel();
            // A removal (both -> one) and a stale first reading cannot arm a reminder.
            if(previous==0 && (m==1||m==2)){
                pending=m;start=t;
            }
            previous=m;last=t;
        }
        void corroborate(Battery observed,long t){
            if(pending==0||t<start||!observed.usable())return;
            if(observed.mask==3||(observed.mask!=0&&observed.mask!=pending)){
                previous=observed.mask;oneDockAt=-1;cancel();
            }else if(observed.mask==pending){
                oneDockAt=t;
            }else if(observed.c>=0){
                // A valid case reading with two explicit non-charging flags wins.
                previous=0;oneDockAt=-1;cancel();
            }
        }
        /** A normal link loss cannot arm anything. Preserve a pending check for a short period only. */
        void disconnected(boolean cleanRadio){
            if(!cleanRadio){reset();return;}
            previous=-1;
        }
        int check(long t,boolean busy){
            if(pending==0)return 0;
            if(t<start||t-start>MAX_OVERDUE){cancel();return 0;}
            if(t-start<WAIT)return 0;
            int m=pending;cancel();
            return busy?0:m;
        }
    }
    /** One opportunity per control connection, only with fresh case and
     * earbud evidence. Split AirPods 5 reporters disagree on the lid count.
     * Neither a counter change nor a gap between packets can re-arm it. */
    static final class Lid {
        private long linkedAt=-1,lastPopup=-60000;
        private boolean consumed,dual,split;
        void reset(){linkedAt=-1;consumed=dual=split=false;}
        void connected(long at){
            if(linkedAt>=0)return;
            linkedAt=at;consumed=dual=split=false;
        }
        void wear(int a,int b,long at){
            if(linkedAt<0||at<linkedAt)return;
            dual=a==2&&b==2;
            split=(a==2)!=(b==2);
            // Some connections report 1,1 for a few milliseconds before
            // the real 2,2 frame. Do not reject that initial settling frame.
            if(!dual&&at-linkedAt>=1800)consumed=true;
        }
        boolean direct(Battery b,long at){
            return accept(b,at,dual||b!=null&&b.mask==3);
        }
        boolean radio(Battery b,int status,int lid,long at){
            if(lid<0||status<0||(lid&8)!=0)return false;
            boolean caseReporter=(status&0x40)!=0;
            return accept(b,at,dual||(caseReporter&&b!=null&&b.mask==3));
        }
        private boolean accept(Battery b,long at,boolean docked){
            if(linkedAt<0||consumed||at<linkedAt||at-linkedAt>15000||at-lastPopup<5000)return false;
            if(!docked||split||b==null||!b.usable()||b.c<0||b.c>100)return false;
            consumed=true;lastPopup=at;return true;
        }
    }
    static final class Signal {
        final int[] bins=new int[5],points=new int[32];
        int n,count,idx;
        long last=-1;
        int value;
        boolean fresh(long now){return last>=0 && now>=last && now-last<4700;}
        boolean recent(long now){return last>=0 && now>=last && now-last<16500;}
        void clear(){n=idx=count=0;last=-1;value=0;Arrays.fill(points,0);}
        boolean push(int db,long now){
            if(db>=0||db< -125 || (last>=0&&now<last))return false;
            if(!recent(now))clear();
            else if(!fresh(now))n=idx=0; // retain the trace, not old smoothing samples
            bins[idx]=db;idx=(idx+1)%5;n=Math.min(5,n+1);
            int[] m=Arrays.copyOf(bins,n);Arrays.sort(m);value=m[n/2];
            if(count==points.length)System.arraycopy(points,1,points,0,points.length-1);
            else count++;
            points[count-1]=value;last=now;return true;
        }
        String trend(){
            if(count<6)return "多走几步观察变化";
            int diff=value-points[count-6];
            return diff>=4?"信号正在变强":diff<=-4?"信号正在变弱":"信号较稳定";
        }
        String label(){return value>=-52?"很强":value>=-65?"较强":value>=-78?"一般":"较弱";}
    }
    static boolean eligibleFix(long event,long fix,float error) {
        return event>=0 && fix>0 && fix>=event-120000L && fix<=event+30000L
            && Float.isFinite(error)&&error>0&&error<=3000;
    }
    static String distance(float meters) {
        return meters>=1000?String.format(Locale.CHINA,"%.1f 公里",meters/1000):Math.round(meters)+" 米";
    }
}
