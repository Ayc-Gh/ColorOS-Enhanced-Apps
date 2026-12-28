// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import static org.junit.Assert.*;
import static io.github.oshin.x7ucamera.DirectorPhotos.*;
import java.io.File;
import java.util.List;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import org.junit.Test;

public class DirectorPhotosTest {
    static final Tag NO=new Tag(true,"0",false), YES=new Tag(true,"1",true), ABSENT=new Tag(false,null,false);
    static final Reading OEM=new Reading(NO,YES,ABSENT,null);
    static class Feed implements Source {
        volatile Reading row=OEM;
        volatile boolean ready=true, fail;
        public boolean ready(){return ready;}
        public Reading read() throws ReflectiveOperationException {
            if(fail)throw new ReflectiveOperationException();
            return row;
        }
    }
    static StreetCatalog photo(String legacy) {
        return StreetCatalog.original(List.of("default",legacy),List.of(1,2));
    }
    static DirectorPhotos prepare(Feed source){return DirectorPhotos.prepare(photo("legacy"),source,c->c.item().code());}
    @Test public void eligibilityRequiresRealEffectiveValues() {
        assertTrue(OEM.eligible());
        assertTrue(new Reading(NO,YES,NO,"on").eligible());
        for(String s:List.of("off","ON","1",""," on"))assertFalse(new Reading(NO,YES,ABSENT,s).eligible());
        for(Tag bad: List.of(ABSENT,new Tag(true,null,false),new Tag(false,"0",false),YES,new Tag(true,"0",true)))
            assertFalse(new Reading(bad,YES,ABSENT,null).eligible());
        for(Tag bad: List.of(ABSENT,NO,new Tag(true,"1",false),new Tag(true,"bad",true),new Tag(false,"1",true)))
            assertFalse(new Reading(NO,bad,ABSENT,null).eligible());
        for(Tag bad:List.of(YES,new Tag(true,null,false),new Tag(false,null,true),new Tag(true,"none",false)))
            assertFalse(new Reading(NO,YES,bad,null).eligible());
        assertFalse(CameraOption.DIRECTOR.bundled());
        assertNull(CameraOption.DIRECTOR.nativeFlag());
        assertEquals(StreetCatalog.KEYS,CameraSessionKeys.forOption(CameraOption.DIRECTOR));
    }
    @Test public void stickyRevocationAndRebuild() {
        for(Reading denied:List.of(new Reading(YES,YES,ABSENT,null),new Reading(NO,NO,ABSENT,null),
                new Reading(NO,YES,YES,null),new Reading(NO,YES,ABSENT,"off"))) {
            Feed f=new Feed();f.ready=false;
            var d=prepare(f);assertFalse(d.live());assertFalse(d.retired());
            f.ready=true;assertTrue(d.live());
            f.row=denied;assertFalse(d.live());
            f.row=OEM;assertFalse(d.live());assertTrue(prepare(f).live());
        }
        Feed f=new Feed();var d=prepare(f);assertTrue(d.live());
        f.fail=true;assertFalse(d.live());assertTrue(d.retired());
        assertFalse(prepare(new Feed(){int n; public Reading read(){
            return n++==0?OEM:new Reading(NO,YES,NO,"on");
        }}).live());
    }
    @Test public void lateSuccessfulReadCannotReopen() throws Exception {
        CountDownLatch inside=new CountDownLatch(1),release=new CountDownLatch(1);
        Feed feed=new Feed(){public Reading read(){
            if (Thread.currentThread().getName().equals("stale-reader")) {
                inside.countDown();
                try { if(!release.await(4,TimeUnit.SECONDS)) throw new AssertionError(); }
                catch(InterruptedException e){throw new AssertionError(e);}
                return OEM;
            }
            return row;
        }};
        var p=prepare(feed);assertTrue(p.live());
        var task=new FutureTask<Boolean>(p::live);
        new Thread(task,"stale-reader").start();
        try {
            assertTrue(inside.await(4,TimeUnit.SECONDS));
            feed.row=new Reading(NO,NO,ABSENT,null);
            assertFalse(p.live());
        } finally {release.countDown();}
        assertFalse(task.get(4,TimeUnit.SECONDS));assertTrue(p.retired());
    }
    @Test public void noDuplicatesPartialOrOverflow() {
        for(String s:List.of("drjw1994.bin","drjw2010.bin",FILTERS.get(0).item().type(),FILTERS.get(1).item().type()))
            assertNull(DirectorPhotos.prepare(photo(s),new Feed(),x->x.item().code()));
        assertNull(DirectorPhotos.prepare(photo("legacy"),new Feed(),x->3));
        assertNull(DirectorPhotos.prepare(photo("legacy"),new Feed(),x->x.item().code()==59?3:0));
        for(int size:List.of(97,98,99,100,101)) {
            var base=StreetCatalog.original(IntStream.range(0,size).mapToObj(i->i==0?"default":"v"+i).toList(),
                    IntStream.range(100,100+size).boxed().toList());
            assertEquals(size==97,DirectorPhotos.prepare(base,new Feed(),x->x.item().code())!=null);
        }
    }
    @Test public void legacyStreetColorCombinationsAndIsolation() {
        for(int mask=0;mask<8;mask++){
            var base=photo((mask&1)==0?"stock":"blackandwhite_HC_normal.bin");
            if ((mask&2)!=0)base=StreetCatalog.merge(base.types(),base.titles(),
                    StreetCatalog.ITEMS.stream().map(StreetCatalog.Item::type).toList(),
                    StreetCatalog.ITEMS.stream().map(StreetCatalog.Item::code).toList(),(a,b)->true);
            if ((mask&4)!=0)base=PhotoColors.append(base,c->c.item().code());
            var d=DirectorPhotos.prepare(base,new Feed(),c->c.item().code());
            assertTrue(d.live());
            var x=d.extended;
            assertEquals(base.types(),x.types().subList(0,d.first));
            assertEquals(base.titles(),x.titles().subList(0,d.first));
            assertEquals(List.of(59,60,61,62),x.titles().subList(d.first,d.first+4));
            assertEquals(base.originalSize(),x.originalSize());
            for (var c:FILTERS) {
                var item=c.item();
                assertFalse(base.added(item.type()));assertTrue(x.added(item.type()));
                assertFalse(VideoColourCatalog.ITEMS.contains(c));
                for(String scheme:List.of("sp","mmkv")) {
                    String rear="/com.oplus.camera_preferences_0", host="com.oplus.camera";
                    assertTrue(x.owns(scheme,host,rear,StreetCatalog.INDEX,x.types().indexOf(item.type()),true));
                    assertTrue(x.owns(scheme,host,rear,StreetCatalog.PREVIOUS,item.type(),true));
                    assertTrue(x.owns(scheme,host,"/"+scheme,item.intensity(),30,true));
                    assertFalse(x.owns(scheme,host,rear,StreetCatalog.PREVIOUS,item.type(),false));
                    assertFalse(x.owns(scheme,host,rear+"1",StreetCatalog.PREVIOUS,item.type(),true));
                    assertFalse(x.owns(scheme,host,rear,item.intensity()+"x",30,true));
                }
            }
        }
        assertSame(PhotoColors.COLORS,VideoColourCatalog.ITEMS);
        assertEquals(3,VideoColourCatalog.ITEMS.size());
    }
    @Test public void exactFirmwareLuts() {
        String root=System.getProperty("phy110.fixture");
        for (var c:FILTERS) {
            assertFalse(c.matches(new File("missing-director-lut")));
            if(root!=null)assertTrue(c.matches(new File(root)));
        }
    }

    @Test public void previousOffsetsRequireRebindingWhenTheirMeaningChanges() {
        var source = new Feed();
        var before = prepare(source);
        var previous = new Offsets();
        assertFalse(before.wasLive());
        assertTrue(before.live());
        previous.supersede(before);
        assertTrue(before.retired());
        assertTrue(previous.contains(before.first));
        var shifted = PhotoColors.append(photo("legacy"), color -> color.item().code());
        var after = DirectorPhotos.prepare(shifted, source, color -> color.item().code());
        assertTrue(after.live());
        for (int n = 0; n < 4; n++) {
            int i = before.first + n;
            assertTrue(before.index(i));
            assertTrue(previous.stale(i, null));
            assertTrue(previous.stale(i, after.extended));
            assertFalse(previous.stale(i, before.extended));
        }
        assertFalse(before.index(before.first - 1));
        assertFalse(before.index(before.first + 4));
        previous.bound(shifted);
        assertFalse(previous.contains(before.first));
        assertTrue(previous.contains(before.first + 3));
        previous.bound(after.extended);
        assertTrue(previous.empty());
        previous.supersede(prepare(source));
        assertTrue(previous.empty());
    }

    @Test public void onlyExactRearPhotoPaletteKeysAreEligible() {
        var group = prepare(new Feed());
        for (var filter : FILTERS) {
            var item = filter.item();
            assertTrue(DirectorPhotos.type(item.type()));
            assertTrue(DirectorPhotos.type(item.type() + ",morning.dream.cube.rgb.bin"));
            assertFalse(DirectorPhotos.type(item.type() + ".old"));
            for (var field : List.of("intensity", "saturation", "contrast")) {
                String k = item.palette(field);
                assertEquals(item, DirectorPhotos.paletteOwner(k));
                assertTrue(group.extended.intensity(k));
                assertNull(DirectorPhotos.paletteOwner(k + "2"));
                assertNull(DirectorPhotos.paletteOwner(k.replace("_rear", "_front")));
                assertNull(DirectorPhotos.paletteOwner(k.replace("_common_", "_commonVideo_")));
                assertFalse(StreetCatalog.storagePath("sp","com.oplus.camera","/mmkv",k));
                assertFalse(StreetCatalog.storagePath("mmkv","other","/mmkv",k));
                assertFalse(StreetCatalog.storagePath("mmkv","com.oplus.camera","/com.oplus.camera_preferences_1",k));
            }
        }
        assertEquals(List.of(98480,98480,98480,14855), FILTERS.stream().map(PhotoColors.Color::msBytes).toList());
    }
}
