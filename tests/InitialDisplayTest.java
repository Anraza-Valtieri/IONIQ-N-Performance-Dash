package com.grandeur5w.performance;
public class InitialDisplayTest {
 static int n;static void ck(boolean b){n++;if(!b)throw new AssertionError("check"+n);}
 public static void main(String[] a){InitialDisplayMode d=new InitialDisplayMode();ck(d.observe(false,-1));ck(d.observe(true,-1));ck(d.observe(true,-1));ck(!d.observe(true,100));ck(!d.observe(false,-1));ck(!d.observe(true,-1));
 d=new InitialDisplayMode();ck(d.observe(false,-1));ck(d.observe(true,-1));ck(!d.observe(false,-1));ck(!d.observe(true,-1));
 d=new InitialDisplayMode();ck(!d.observe(true,0));d=new InitialDisplayMode();ck(!d.observe(false,0));
 AutoModeFeed.clear();AutoSportPolicy p=new AutoSportPolicy();p.enabled(true);p.contact(0);p.reverse(false,0);d=new InitialDisplayMode();for(int i=0;i<100;i++)ck(d.observe(true,-1));ck(!AutoModeFeed.hasSignal());ck(AutoModeFeed.read(1000000000L).raw==-1);ck(p.reserve(1000000000L)==0);
 p.mode(1,1,1000000000L,false);ck(p.reserve(1000000000L)!=0);ck(!d.observe(true,1000000000L));
 System.out.println("INITIAL_DISPLAY_POLICY_CHECKS="+n);}
}
