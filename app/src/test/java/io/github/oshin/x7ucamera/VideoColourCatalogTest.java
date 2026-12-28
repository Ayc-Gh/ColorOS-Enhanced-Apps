// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static io.github.oshin.x7ucamera.VideoColourCatalog.*;
import static org.junit.Assert.*;
import java.util.*;
import java.lang.ref.WeakReference;
import org.junit.Test;

public class VideoColourCatalogTest {
    static final String CAMERA = "com.oplus.camera";
    static List<String> files(int count) {
        var result = new ArrayList<String>();
        for (int i=0; i<count; i++) result.add(i==0 ? "default" : "stock-"+i);
        return result;
    }
    static List<Integer> labels(int count) {
        var result = new ArrayList<Integer>();
        for (int i=0; i<count; i++) result.add(1000+i);
        return result;
    }
    static List<?> ipu(List<String> items) {
        var result = new ArrayList<Map<String,Object>>();
        for (String file : items) result.add(Map.of("drawing_item_filter_type",file,
                "drawing_item_filter_name",1000+result.size()));
        return result;
    }
    static VideoColourCatalog catalog(List<String> base) {
        return build(ipu(base), base, labels(base.size()), x -> x.item().code());
    }

    @Test public void delayedWritesRequireTheExactIssuedIdentityAndIndex() {
        Object presenter = new Object();
        Object mode = new String("commonVideo");
        var ownerRef = new WeakReference<>(presenter);
        var issued = new VideoColourAdapter.Issued(ownerRef, new WeakReference<>(mode), 20, 23);
        assertFalse(issued.matches(null, new String("commonVideo"), 21));
        assertFalse(issued.matches(null, null, 21));
        assertFalse(issued.matches(new Object(), null, 21));
        assertTrue(issued.matches(presenter, null, 22));
        assertFalse(issued.matches(null, mode, 19));
        assertFalse(issued.matches(null, mode, 23));
        ownerRef.clear();
        assertFalse(issued.matches(presenter, null, 20));
        for (int index = 20; index < 23; index++) assertTrue(issued.matches(null, mode, index));
    }

    @Test public void samePresenterReissuesAllThreeSlotsAfterCatalogRebuild() {
        Object presenter = new Object();
        Object mode = new Object();
        var owner = new WeakReference<>(presenter);
        var original = VideoColourAdapter.issueRange(List.of(), owner, new WeakReference<>(mode), 20);
        for (int size = 19; size <= 23; size++) {
            var tail = original.get(0).afterRebuild(size);
            var token = new WeakReference<>(mode);
            var next = VideoColourAdapter.issueRange(tail == null ? List.of() : List.of(tail),
                    owner, token, size);
            assertSame(next, VideoColourAdapter.issueRange(next, owner, token, size));
            for (int index = 0; index <= 26; index++) {
                int slot = index;
                boolean protectedSlot = index >= size && index < Math.max(23, size + 3);
                assertEquals(protectedSlot, next.stream().anyMatch(i -> i.matches(null, mode, slot)));
                assertEquals(protectedSlot, next.stream().anyMatch(i -> i.matches(presenter, null, slot)));
            }
            assertTrue(next.stream().anyMatch(i -> i.mode() == token));
        }
    }

    @Test public void rebuiltStockIndicesAreNeverRetired() {
        Object mode = new Object();
        var issued = new VideoColourAdapter.Issued(new WeakReference<>(null), new WeakReference<>(mode), 20, 23);
        assertSame(issued, issued.afterRebuild(19));
        assertNull(issued.afterRebuild(23));
        var tail = issued.afterRebuild(21);
        assertFalse(tail.matches(null, mode, 20));
        assertTrue(tail.matches(null, mode, 21));
        assertTrue(tail.matches(null, mode, 22));
        assertFalse(tail.matches(null, mode, 23));
        issued.mode().clear();
        assertNull(issued.afterRebuild(0));
    }

    @Test public void videoSelectionDoesNotWriteTheSharedStreetIndex() {
        String remote = "key_street_filter_remote_sensing_index";
        assertEquals(StreetCatalog.REMOTE, remote);
        assertTrue(KEYS.contains(remote));
        for (String scheme : List.of("mmkv", "sp")) {
            for (boolean preset : List.of(false, true)) {
                assertTrue(owns(scheme, CAMERA, REAR, remote, true, preset));
                assertFalse(owns(scheme, CAMERA, REAR, remote, false, preset));
                assertFalse(owns(scheme, CAMERA, BASE, remote, true, preset));
                assertFalse(owns(scheme, CAMERA, BASE + "_1", remote, true, preset));
                assertFalse(owns(scheme, "other", REAR, remote, true, preset));
            }
        }
        assertFalse(owns("memory", CAMERA, REAR, remote, true, false));
    }

    @Test public void independentOptIn() {
        var option=CameraOption.VIDEO_COLORS;
        assertEquals("camera_x7u_video_colors",option.key());
        assertFalse(option.bundled());
        assertNull(option.dependency());
        assertNull(option.nativeFlag());
        assertEquals(KEYS,CameraSessionKeys.forOption(option));
        assertFalse(CameraSessionKeys.needsReadHook(Set.of(option)));
        assertFalse(CameraSessionKeys.needsReadHook(Set.of(CameraOption.DIRECTOR_VIDEO)));
        for (String preference : List.of("pref_lasted_video_save_status", "pref_lasted_video_codec",
                "pref_video_codec_key")) assertFalse(KEYS.contains(preference));
        assertFalse(CameraSessionKeys.forOption(CameraOption.PHOTO_COLORS).contains(INDEX));
        assertFalse(KEYS.contains("key_filter_index"));
        assertFalse(KEYS.contains("pref_video_fps_key"));
        assertFalse(KEYS.contains("key_video_dolby"));
    }

    @Test public void copiesPairsWithoutTouchingTheOriginal() {
        var stock=files(20);
        var c=catalog(stock);
        assertEquals(20,c.baseSize());
        assertEquals(List.of("red-red.cube.rgb.bin","tree-green.cube.rgb.bin","sky-blue.cube.rgb.bin"),
                c.types().subList(20,23));
        assertEquals(List.of(71,72,73),c.titles().subList(20,23));
        assertEquals(files(20), stock);
        assertTrue(c.matches(stock,labels(20)));
        assertThrows(UnsupportedOperationException.class,()->c.types().add("bad"));
        assertThrows(UnsupportedOperationException.class,()->c.titles().clear());
        assertFalse(c.added(19));
        assertTrue(c.added(20));
        assertTrue(c.added(22));
        assertFalse(c.added(23));
        Collections.swap(stock,1,2);
        assertFalse(c.matches(stock,labels(20)));
        var ids=labels(20);
        Collections.swap(ids,1,2);
        assertFalse(c.matches(files(20),ids));
        assertEquals(101,catalog(files(98)).types().size());
        assertNull(catalog(files(99)));
        assertNull(catalog(files(0)));
    }

    @Test public void originalPresenceAndUnavailableResourceEachVetoTheWholeSet() {
        for(int i=0;i<8;i++) {
            int mask=i;
            var f=files(20);
            for(int n=0;n<3;n++) if ((i&(1<<n))!=0) f.set(n+2,ITEMS.get(n).item().type());
            assertEquals(i==0,catalog(f)!=null);
            var base=files(20);
            assertEquals(i==7,build(ipu(base),base,labels(20),
                    color -> (mask&(1<<ITEMS.indexOf(color)))!=0 ? color.item().code() : 0)!=null);
        }
        var stock=files(20);
        assertNull(build(ipu(stock),stock,labels(20),x->1001));
        assertNull(build(ipu(stock),stock,labels(20),x->71));
        assertNull(build(ipu(stock),stock,labels(19),x->x.item().code()));
        assertNull(build(null,stock,labels(20),x->x.item().code()));
        assertNull(build(ipu(stock),files(19),labels(19),x->x.item().code()));
        stock.set(3,"stock-2");
        assertNull(catalog(stock));
        stock.set(0,"no");
        assertNull(catalog(stock));
    }

    @Test public void retainsOnlyTheKnownLegacyTail() {
        var raw=ipu(files(20));
        var stock=files(20);
        stock.add("portra400_normal.bin");
        var result=build(raw,stock,labels(21),x->x.item().code());
        assertEquals(21,result.baseSize());
        assertTrue(result.added(21));
        stock.set(20,"unexpected");
        assertNull(build(raw,stock,labels(21),x->x.item().code()));
        assertNull(build(List.of(),files(1),labels(1),x->x.item().code()));
    }

    @Test public void onlyMainRearCommonVideoWithExplicitOff() {
        for(var raw : Arrays.asList("0","false","1","yes","",null)) for(int i=-1;i<2;i++) {
            assertEquals(i<=0 && ("0".equals(raw)||"false".equals(raw)),eligible(raw,false,i));
            assertFalse(eligible(raw,true,i));
        }
        var modes=List.of(MODE,"common","masterVideo","quickVideo","slowVideo","fastVideo","portrait","professional");
        for (String m:modes) for(String k:modes) for(int i=0;i<8;i++)
            assertEquals(MODE.equals(m)&&MODE.equals(k)&&i==1,rear(m,k,(i&1)!=0,(i&2)!=0,(i&4)!=0));
    }

    @Test public void storageIsNarrow() {
        for (String scheme:List.of("sp","mmkv")) {
            for (var key : List.of(INDEX,LAST,PRESET)) {
                for (String path:List.of(BASE,REAR)) {
                    assertTrue(owns(scheme,CAMERA,path,key,true,true));
                    assertFalse(owns(scheme,CAMERA,path,key,false,true));
                }
                assertFalse(owns(scheme,CAMERA,BASE+"_1",key,true,true));
                assertFalse(owns(scheme,CAMERA,REAR+"_from_other_app",key,true,true));
                assertFalse(owns(scheme,"com.oplus.other",REAR,key,true,true));
                assertFalse(owns("content",CAMERA,BASE,key,true,true));
            }
            assertFalse(owns(scheme,CAMERA,BASE,PRESET,true,false));
            assertEquals(9, PALETTE.size());
            for (var color:ITEMS) for (var part:List.of("intensity","saturation","contrast")) {
                String name="key_palette_"+part+"_commonVideo_"+color.item().type()+"_rear";
                assertTrue(owns(scheme,CAMERA,"/"+scheme,name,false,false));
                assertFalse(owns(scheme,CAMERA,REAR,name+"_suffix",true,true));
                assertFalse(owns(scheme,CAMERA,BASE,name.replace("_rear","_front"),true,true));
                assertFalse(owns(scheme,CAMERA,BASE,color.item().intensity(),true,true));
            }
        }
        assertFalse(owns("memory",CAMERA,BASE,INDEX,true,false));
        assertTrue(owns("memory",CAMERA,BASE,PREVIOUS,true,false));
        assertFalse(owns("memory",CAMERA,BASE,PREVIOUS,false,false));
    }
}
