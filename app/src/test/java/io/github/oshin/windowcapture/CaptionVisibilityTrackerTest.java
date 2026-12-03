package io.github.oshin.windowcapture;

import org.junit.Test;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.junit.Assert.*;

public class CaptionVisibilityTrackerTest {
    private static final int VISIBLE=0,INVISIBLE=4,GONE=8;

    @Test public void disablingOneControlDoesNotRevealTheOther(){
        Object top=new Object(),bottom=new Object();
        var tracker=new CaptionVisibilityTracker<Object>(VISIBLE,INVISIBLE);
        Map<Object,Integer> current=new HashMap<>();
        tracker.hideVisible(top,"top",VISIBLE,current::put);
        tracker.hideVisible(bottom,"bottom",VISIBLE,current::put);
        for(Object view:tracker.views())tracker.reconcileOne(view,current.get(view),"bottom"::equals,current::put);
        assertEquals(Integer.valueOf(VISIBLE),current.get(top));
        assertEquals(Integer.valueOf(INVISIBLE),current.get(bottom));
        tracker.reconcileOne(bottom,current.get(bottom),key->false,current::put);
        assertEquals(Integer.valueOf(VISIBLE),current.get(bottom));
    }

    @Test public void nativeGoneIsNeverMaskedOrRestoredAsVisible(){
        Object view=new Object();
        var tracker=new CaptionVisibilityTracker<Object>(VISIBLE,INVISIBLE);
        Map<Object,Integer> current=new HashMap<>();
        current.put(view,GONE);
        assertFalse(tracker.hideVisible(view,"top",current.get(view),current::put));
        assertEquals(Integer.valueOf(GONE),current.get(view));
        assertTrue(tracker.views().isEmpty());

        tracker.hideVisible(view,"top",VISIBLE,current::put);
        current.put(view,GONE); // The native host changes visibility between hook calls.
        tracker.reconcileOne(view,current.get(view),key->false,current::put);
        assertEquals(Integer.valueOf(GONE),current.get(view));
        assertTrue(tracker.views().isEmpty());
    }

    @Test public void delayedUiCallbackReadsLatestOption(){
        Object top=new Object();
        var tracker=new CaptionVisibilityTracker<Object>(VISIBLE,INVISIBLE);
        Map<Object,Integer> current=new HashMap<>();
        tracker.hideVisible(top,"top",VISIBLE,current::put);
        tracker.reconcileOne(top,current.get(top),key->true,current::put);
        assertEquals(Integer.valueOf(INVISIBLE),current.get(top));
        assertEquals(List.of(top),tracker.views());
        assertFalse(tracker.hideVisible(top,"top",current.get(top),current::put));
        tracker.reconcileOne(top,current.get(top),key->false,current::put);
        assertEquals(Integer.valueOf(VISIBLE),current.get(top));
    }
}
