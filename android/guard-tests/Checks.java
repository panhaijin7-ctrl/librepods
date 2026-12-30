package me.kavishdevar.librepods.guard;
import java.util.Random;
public final class Checks {
    static int count;
    static void ok(boolean b){if(!b)throw new AssertionError("condition "+(count+1));count++;}
    static Logic.Battery f(int m){return new Logic.Battery(97,98,m==0?-1:38,m,false);}
    public static void main(String[] args){
        ok("检测到仅左耳正在充电".equals(Logic.chargingLine(1)));
        ok("检测到仅右耳正在充电".equals(Logic.chargingLine(2)));
        ok(Logic.chargingLine(0)==null);ok(Logic.chargingLine(3)==null);
        ok(Logic.chargingLine(-1)==null);ok(Logic.chargingLine(7)==null);
        Logic.Watch w=new Logic.Watch();
        for(int s=1;s<=2;s++){
            w.reset();w.sample(f(s),0);ok(w.check(30000,false)==0);
            w.sample(f(3),31000);w.sample(f(s),33000);ok(w.check(66000,false)==0);
            w.sample(f(0),69000);w.sample(f(s),70000);w.sample(f(s),76000);
            ok(w.check(94999,false)==0);ok(w.check(95000,false)==s);ok(w.check(97000,false)==0);
            w.sample(f(0),100000);w.sample(f(s),101000);w.sample(f(3),103000);
            w.disconnected(true);ok(w.check(129000,false)==0);
            w.sample(f(0),131000);w.sample(f(s),132000);w.disconnected(true);ok(w.check(160000,false)==s);
            w.sample(f(0),161000);w.sample(f(s),165000);w.disconnected(false);ok(w.check(201000,false)==0);
            w.sample(f(0),205000);w.sample(f(s),206000);ok(w.check(233000,true)==0);ok(w.check(240000,false)==0);
            w.sample(f(0),250000);w.sample(f(s),251000);w.sample(null,252000);ok(w.check(281000,false)==0);
            w.sample(f(0),290000);w.sample(f(s),291000);w.sample(f(0),305000);ok(w.check(320000,false)==0);
            w.sample(f(s),400000);ok(w.check(500000,false)==0);
            w.sample(f(0),510000);w.sample(f(s),800000);ok(w.check(830000,false)==0);
        }
        Logic.Signal q=new Logic.Signal();ok(!q.push(127,0));ok(!q.push(0,1));ok(!q.push(-127,1));
        for(int i:new int[]{-55,-54,-98,-53,-52})q.push(i,100);
        ok(q.value==-54);ok(q.fresh(4700));ok(!q.fresh(4800));q.push(-86,5500);ok(q.value==-86);
        // Replay both the double-out trace and the alternating reporter trace.
        Logic.Lid p=new Logic.Lid();
        ok(!p.direct(f(3),0));ok(!p.radio(f(3),0x44,0,1));
        p.connected(1000);p.wear(1,1,2082);p.wear(2,2,2140);
        ok(!p.direct(null,2141));ok(!p.direct(f(0),2142));
        ok(p.direct(f(3),2148));ok(!p.radio(f(3),0x44,4,2769));
        p.wear(1,2,14000);p.wear(1,1,16000);
        for(long offset:new long[]{0,11006,44028,49531,55037,66049,93572,104585}){
            ok(!p.radio(f(0),0x20,0,16000+offset));
            ok(!p.radio(f(0),0,4,16000+offset));
        }
        // Counter and lid bits from the two buds can alternate at ~5.5s intervals.
        // The .2 build showed a card for each transition. Nothing can re-arm an
        // existing connection, even if an apparent close/open arrives on air.
        for(int i=0;i<48;i++){
            long t=121000+i*5500;
            p.wear(1,2,t);
            ok(!p.radio(f(1),0x40,i%16,t));
            ok(!p.radio(f(2),0x00,(i+8)%16,t+10));
            ok(!p.radio(f(3),0x44,i%8,t+90));
            ok(!p.direct(f(1),t+140));
            p.connected(t+150);ok(!p.direct(f(3),t+160));
        }
        p.reset();p.connected(480000);p.wear(2,2,481050);
        ok(!p.radio(f(3),0x44,12,481400)); // closed
        ok(!p.radio(f(3),0x44,3,479999)); // delayed batch
        ok(p.radio(f(3),0x44,3,485450));
        ok(!p.radio(f(3),0x44,4,491000));
        p.reset();p.connected(500000);p.wear(1,2,501100);
        ok(!p.direct(f(1),501150));ok(!p.radio(f(1),0x40,0,501300));
        ok(!p.radio(f(3),0x44,3,501500));
        p.wear(1,1,502100);p.wear(2,2,503400);ok(!p.direct(f(3),503500));
        p.reset();p.connected(600000);
        ok(!p.radio(f(3),0x44,3,616000));ok(!p.direct(f(3),618000));
        p.reset();p.connected(700000);p.wear(2,2,701200);
        ok(p.direct(new Logic.Battery(100,100,71,0,false),701210)); // fully charged
        p.reset();p.connected(702000);p.wear(2,2,702100);
        ok(!p.direct(f(3),703000)); // reject a transient reconnect
        ok(p.direct(f(3),707100));
        for(int s:new int[]{1,2}){
            Logic.Battery missing=new Logic.Battery(s==1?-1:88,s==2?-1:90,-1,0,false);
            // Observed relative times: 1,2 -> charging -> 1,2 -> absent
            // component -> 1,3 -> separate verified case and ear broadcasts.
            w.reset();w.sample(f(0),0);w.wear(1,1,320);
            w.wear(1,2,1655);w.sample(f(s),1662);
            w.wear(1,2,7271);w.sample(missing,7280);ok(w.pending==s);
            w.wear(1,3,10181);w.corroborate(missing,12294);
            w.corroborate(f(s),12294);w.sample(f(0),13200);
            ok(w.pending==s);ok(w.start==1662);
            ok(w.check(26661,false)==0);ok(w.check(26762,false)==s);
            ok(w.check(30000,false)==0);
            w.sample(f(s),30100);ok(w.pending==0);
            w.wear(2,2,38000);w.sample(f(3),38010);ok(w.pending==0);
            for(int i=0;i<7;i++){
                w.reset();w.sample(f(0),0);w.wear(1,2,990);w.sample(f(s),1000);
                w.sample(missing,6700);w.wear(1,3,9400);ok(w.pending==s);
                if(i==0)w.wear(1,1,14800);
                if(i==1)w.wear(2,2,14800);
                if(i==2)w.sample(f(3),14800);
                if(i==3)w.corroborate(f(3),14800);
                if(i==4)w.corroborate(f(3-s),14800);
                if(i==5)w.corroborate(new Logic.Battery(98,99,10,0,false),14800);
                if(i==6)w.wear(2,3,14800);
                ok(w.check(27000,false)==0);
            }
            w.reset();w.sample(f(0),0);w.wear(2,1,995);w.sample(f(s),1000);
            w.sample(f(0),6000);w.wear(3,1,9000);ok(w.check(26200,true)==0);
            w.reset();w.sample(f(0),0);w.sample(f(s),1000);w.sample(missing,6700);
            ok(w.check(27000,false)==0); // no independent dock evidence
        }
        q.clear();ok(q.push(-40,0));ok(!q.fresh(5500)&&q.recent(5500));
        ok(q.push(-60,5500));ok(q.count==2&&q.value==-60);
        ok(q.push(-64,16500));ok(q.count==3);ok(!q.recent(33000));
        ok(q.push(-48,33500));ok(q.count==1);
        ok(Logic.eligibleFix(180000,170000,49));ok(!Logic.eligibleFix(180000,1,49));
        ok(!Logic.eligibleFix(180000,220000,49));ok(!Logic.eligibleFix(180000,190000,5000));
        Random rnd=new Random(14);
        for(int i=0;i<1500;i++){
            int t=rnd.nextInt(2000000);
            w.reset();w.sample(f(0),t);w.sample(f(1+rnd.nextInt(2)),t+1000);
            w.sample(f(3),t+1001+rnd.nextInt(24999));w.disconnected(true);
            ok(w.check(t+29000,false)==0);
        }
        System.out.println(count+" checks OK");
    }
}
