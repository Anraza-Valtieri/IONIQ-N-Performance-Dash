package com.grandeur5w.performance;

/** Layout regressions: overlay, already-reserved bars and late frame changes. */
public final class ViewportBoundsTest {
    private static int checks;
    private static void expect(ViewportBounds.Insets got,int l,int t,int r,int b){
        checks++;
        if(got==null||got.left!=l||got.top!=t||got.right!=r||got.bottom!=b)throw new AssertionError("visible area mismatch at "+checks);
    }
    private static void unavailable(ViewportBounds.Insets got){checks++;if(got!=null)throw new AssertionError("must wait for a valid visible frame");}
    public static void main(String[] args){
        // The old full-size root let the status bar cover the dashboard header.
        expect(ViewportBounds.intersection(0,0,1600,600,0,64,1600,600),0,64,0,0);
        // A correctly inset native window must not lose the same top area twice.
        expect(ViewportBounds.intersection(0,64,1600,536,0,64,1600,600),0,0,0,0);
        // Late status/navigation changes should release or reserve their exact area.
        expect(ViewportBounds.intersection(0,0,1600,600,0,64,1600,552),0,64,0,48);
        expect(ViewportBounds.intersection(0,0,1600,600,0,0,1600,600),0,0,0,0);
        expect(ViewportBounds.intersection(0,0,1600,600,48,0,1600,600),48,0,0,0);
        expect(ViewportBounds.intersection(48,0,1552,600,48,0,1600,600),0,0,0,0);
        expect(ViewportBounds.intersection(0,0,1600,600,0,0,1536,600),0,0,64,0);
        expect(ViewportBounds.intersection(20,30,1560,570,0,64,1600,600),0,34,0,0);
        expect(ViewportBounds.intersection(-12,-8,1624,616,0,0,1600,600),12,8,12,8);
        expect(ViewportBounds.intersection(0,64,1600,536,0,64,1600,400),0,0,0,200);
        // Detached, empty or fully obscured frames must not collapse the dashboard.
        unavailable(ViewportBounds.intersection(0,0,0,600,0,64,1600,600));
        unavailable(ViewportBounds.intersection(0,0,1600,600,0,0,0,0));
        unavailable(ViewportBounds.intersection(0,64,1600,536,0,0,1600,50));
        System.out.println("VIEWPORT_REGRESSION_CHECKS="+checks);
    }
}
