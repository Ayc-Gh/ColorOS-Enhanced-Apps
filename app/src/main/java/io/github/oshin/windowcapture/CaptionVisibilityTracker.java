// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;
import java.util.WeakHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ObjIntConsumer;
import java.util.function.Predicate;
/** Tracks controls whose visible state the module temporarily masked. */
final class CaptionVisibilityTracker<T> {
    private final int visible,invisible;
    private final WeakHashMap<T,String> entries=new WeakHashMap<>();
    CaptionVisibilityTracker(int visible,int invisible){this.visible=visible;this.invisible=invisible;}
    synchronized boolean hideVisible(T view,String key,int current,ObjIntConsumer<T> setter){
        if(current==visible){
            entries.put(view,key);
            setter.accept(view,invisible);
            return true;
        }
        if(current!=invisible)entries.remove(view);
        return false;
    }
    synchronized List<T> views(){return new ArrayList<>(entries.keySet());}
    synchronized void reconcileOne(T view,int current,Predicate<String> enabled,ObjIntConsumer<T> setter){
        String key=entries.get(view);if(key==null)return;
        if(current!=invisible){entries.remove(view);return;}
        if(!enabled.test(key)){
            entries.remove(view);
            setter.accept(view,visible);
        }
    }
}
