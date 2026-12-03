package com.grandeur5w.performance;
/** Exact-profile periodic gateway observations. System callbacks never publish here. */
final class AutoModeFeed {
    private static boolean active,initial;private static long health=-1,at=-1,observedEnd=-1,revision;private static int valid,raw=-1;
    static synchronized void clear(){active=false;initial=false;health=-1;at=-1;observedEnd=-1;valid=0;raw=-1;revision++;}
    static synchronized void contact(long now){active=true;health=now;}
    static synchronized boolean hasSignal(){return at>=0;}
    static synchronized void mode(int v,int r,long now){if(now<at)return;if(v!=0&&r==15)return;valid=v;raw=r;at=now;observedEnd=now;initial=false;revision++;}
    static synchronized boolean initial(int v,int r,long start,long end){
        if(!active||at>=0||v==0||r<0||r>2||start<0||end<start||start<health||end-health>=AutoSportPolicy.CONTACT_TTL_NS)return false;
        valid=v;raw=r;at=start;observedEnd=end;initial=true;revision++;return true;
    }
    static synchronized Observation read(long now){boolean live=active&&health>=0&&now>=health&&now-health<GatewayModeGate.TTL_NS;return new Observation(live,valid,raw,at,observedEnd,revision,initial,live?(GatewayModeGate.TTL_NS-(now-health))/1000000L:0);}
    static final class Observation {
        final boolean healthy,initial;final int valid,raw;final long at,observedEnd,revision,remainingHealthMs;
        Observation(boolean h,int v,int r,long a,long e,long rev,boolean cache,long remaining){remainingHealthMs=remaining;healthy=h;valid=v;raw=r;at=a;observedEnd=e;revision=rev;initial=cache;}
    }
}
