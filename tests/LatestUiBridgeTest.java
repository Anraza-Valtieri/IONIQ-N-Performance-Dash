package com.grandeur5w.performance;

public final class LatestUiBridgeTest {
    private static int checks;
    private static void yes(boolean result){checks++;if(!result)throw new AssertionError("check "+checks);}
    private static LatestUiBridge ready(){LatestUiBridge b=new LatestUiBridge(250,2000);b.replaceDestroyedWebView(1);b.documentReady(1,1);return b;}
    public static void main(String[] args){
        if(args.length>0){System.out.print(LatestUiBridge.documentScript("#document-test","window.GrandeurLive.render({sample:1})"));return;}

        LatestUiBridge b=ready();yes(b.offer(b.generationToken(),1,0,"A"));LatestUiBridge.Request a=b.take(0);yes(a!=null&&a.payload.equals("A"));
        for(int t=50;t<=1000;t+=50){yes(b.offer(b.generationToken(),1,t,"frame"+t));yes(b.take(t)==null);}
        yes(b.replacedFrames()==19);yes(b.acknowledge(a,1001)==LatestUiBridge.Ack.CURRENT);
        LatestUiBridge.Request newest=b.take(1001);yes(newest!=null&&newest.payload.equals("frame1000"));
        yes(b.acknowledge(a,1002)==LatestUiBridge.Ack.UNKNOWN);yes(b.hasInFlight());
        // Timeout must never create room for another call behind a hung WebView.
        yes(b.observeTimeout(3001));
        for(int t=3050;t<=10000;t+=50){yes(b.offer(b.generationToken(),1,t,"latest"+t));yes(b.take(t)==null);}
        yes(b.blockedByTimeout());yes(b.hasInFlight());
        yes(b.acknowledge(newest,10001)==LatestUiBridge.Ack.LATE);yes(!b.hasInFlight());
        LatestUiBridge.Request recovered=b.take(10001);yes(recovered!=null&&recovered.payload.equals("latest10000"));
        // Session resets do not release the old physical in-flight request.
        b.resume(2);yes(!b.offer(b.generationToken(),1,10002,"old epoch"));yes(b.offer(b.generationToken(),2,10002,"new epoch"));yes(b.take(10002)==null);
        yes(b.acknowledge(recovered,10003)==LatestUiBridge.Ack.OBSOLETE);
        LatestUiBridge.Request second=b.take(10003);yes(second!=null&&second.epoch==2);
        // A new document on the same WebView retains backpressure too.
        b.documentReady(2,3);yes(b.offer(b.generationToken(),3,10004,"new document"));yes(b.take(10004)==null);
        yes(b.acknowledge(second,10005)==LatestUiBridge.Ack.OBSOLETE);
        LatestUiBridge.Request third=b.take(10005);yes(third!=null&&third.document==2);
        // Clear shares the queue and remains useful even when old, without data.
        b.pauseWithClear(4,10006,"clear");yes(!b.offer(b.generationToken(),4,10007,"hidden data"));yes(b.take(10007)==null);
        yes(b.acknowledge(third,10008)==LatestUiBridge.Ack.OBSOLETE);
        LatestUiBridge.Request clear=b.take(10500);yes(clear!=null&&clear.clear&&clear.payload.equals("clear"));
        yes(b.acknowledge(clear,10501)==LatestUiBridge.Ack.CURRENT);yes(b.take(10502)==null);
        // Resume can replace an undispatched clear with an entirely new epoch.
        b.pauseWithClear(5,11000,"obsolete clear");b.resume(6);yes(b.offer(b.generationToken(),6,11001,"new session"));
        LatestUiBridge.Request six=b.take(11002);yes(six!=null&&!six.clear&&six.epoch==6);
        // Destroying old physical WebView is the only unconditional reset.
        b.replaceDestroyedWebView(2);b.documentReady(1,7);yes(b.offer(b.generationToken(),7,11003,"new WebView"));
        LatestUiBridge.Request seven=b.take(11004);yes(seven!=null&&seven.view==2);
        yes(b.acknowledge(six,11005)==LatestUiBridge.Ack.UNKNOWN);yes(b.hasInFlight());
        yes(b.acknowledge(seven,11006)==LatestUiBridge.Ack.CURRENT);
        // Never send an aged prepared frame or out-of-order worker completion.
        yes(b.offer(b.generationToken(),7,12000,"stale"));yes(b.take(12251)==null);yes(!b.offer(b.generationToken(),7,11999,"late preparation"));
        yes(b.offer(b.generationToken(),7,13000,"future"));yes(b.take(12999)==null);yes(b.droppedOldFrames()==3);
        yes(b.offer(b.generationToken(),7,14000,"boundary"));LatestUiBridge.Request edge=b.take(14250);yes(edge!=null);
        yes(b.acknowledge(edge,14251)==LatestUiBridge.Ack.CURRENT);
        long stale=b.generationToken();b.resume(7);yes(!b.offer(stale,7,15000,"same epoch stale generation"));
        long documentTicket=b.generationToken();b.documentReady(2,7);yes(!b.offer(documentTicket,7,15001,"old document same epoch"));
        b.suspend();yes(!b.offer(b.generationToken(),7,15002,"suspended"));
        yes(LatestUiBridge.nextTickNs(100,-1,103,50)==150);
        yes(LatestUiBridge.nextTickNs(150,150,153,50)==200);
        yes(LatestUiBridge.nextTickNs(410,200,415,50)==450);
        yes(LatestUiBridge.nextTickNs(100,-1,150,50)==200);
        yes(LatestUiBridge.nextTickNs(100,-1,260,50)==300);
        System.out.println("LATEST_UI_BRIDGE_CHECKS="+checks);
    }
}
