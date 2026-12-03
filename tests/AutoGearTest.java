package com.grandeur5w.performance;
public final class AutoGearTest {
    static int checks;
    static void ck(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
    static long ms(long n){return n*1000000L;}
    public static void main(String[] args){
        LiveModel m=new LiveModel();m.stream(0);m.selector(5,0);
        ck("D".equals(m.snapshot(0).gear),"missing actual gear keeps D");
        for(int i=1;i<=6;i++){m.current(i,0);ck(("D"+i).equals(m.snapshot(0).gear),"automatic actual step");}
        for(int i:new int[]{-1,0,7,15,255}){m.current(i,0);ck("D".equals(m.snapshot(0).gear),"invalid step never invented");}
        m.current(4,0);m.stream(ms(1000));m.selector(5,ms(1000));
        ck(m.snapshot(ms(1000)).remainingMs[3]==500,"current gear lease shorter than selector");
        ck("D4".equals(m.snapshot(ms(1499)).gear),"last fresh gear");
        ck("D".equals(m.snapshot(ms(1500)).gear),"stale step removed while selector fresh");
        m.selector(12,ms(1501));m.stream(ms(1501));ck(m.snapshot(ms(1501)).gear==null,"manual entry cannot borrow old automatic step");
        for(int i=1;i<=6;i++){m.current(i,ms(1501));ck(Integer.toString(i).equals(m.snapshot(ms(1501)).gear),"manual unchanged");}
        for(int s:new int[]{0,7,6}){m.selector(s,ms(1502));ck((s==0?"P":s==7?"R":"N").equals(m.snapshot(ms(1502)).gear),"PRN unchanged");}
        m.selector(5,ms(1503));m.current(6,ms(1503));m.stream(ms(1503));ck("D6".equals(m.snapshot(ms(1503)).gear),"return automatic");
        m.streamClosed();ck(m.snapshot(ms(1504)).gear==null,"disconnect clears");
        System.out.println("PASS actual LiveModel auto/manual freshness checks="+checks);
    }
}
