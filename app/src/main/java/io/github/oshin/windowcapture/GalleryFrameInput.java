// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import static io.github.oshin.windowcapture.GalleryFrameAccess.field;
import static io.github.oshin.windowcapture.GalleryFrameAccess.host;
import static io.github.oshin.windowcapture.GalleryFrameAccess.query;

import android.content.Intent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/** Only inspect metadata already loaded by Gallery. No URI access or image decoding. */
final class GalleryFrameInput {
    private static final String VM = "com.oplus.aiunit.vision.";
    private final Class<?> media, frame;
    private final Method lookup, mime, mediaType, mediaFlags, video, live, hdr, ultra;
    private final Field source, videoFrame, mainImage, gain;
    private final Object still;

    GalleryFrameInput(ClassLoader loader, Object still) throws ReflectiveOperationException {
        this.still = still;
        media = host(VM + "pdw", loader);
        Class<?> flags = host(VM + "xdw", loader);
        lookup = query(host(VM + "gbn0", loader), "d", Object.class, host(VM + "jgr", loader), String.class);
        mime = InterfaceProbe.method(media.getDeclaredMethod("K"), false, String.class);
        mediaType = InterfaceProbe.method(media.getDeclaredMethod("J"), false, int.class);
        mediaFlags = InterfaceProbe.method(media.getDeclaredMethod("T"), false, long.class);
        for (Method method : new Method[]{mime, mediaType, mediaFlags}) method.setAccessible(true);
        video = query(flags, "H", boolean.class, media);
        live = query(flags, "y", boolean.class, media);
        hdr = query(flags, "w", boolean.class, media);
        ultra = query(flags, "F", boolean.class, media);
        frame = host(VM + "b3f0", loader);
        Class<?> pack = host(VM + "yhs", loader);
        Class<?> image = host(VM + "q1h", loader);
        source = field(frame, "a", pack);
        videoFrame = field(frame, "c", host(VM + "qun0", loader));
        mainImage = field(pack, "a", image);
        gain = field(image, "b", host(VM + "lfo", loader));
    }

    boolean matches(Intent intent, Object vm, Object state) throws ReflectiveOperationException {
        if (vm == null || state == null || intent == null) return false;
        Object transfer = lookup.invoke(null, vm, "WatermarkMasterVM/PersonalizedDataTransfer");
        if (!(transfer instanceof Map<?, ?> map) || map.get("personalized_data_watermark_info") != state)
            return false;
        Object edit = lookup.invoke(null, vm, "InputArgumentsVM/EditType");
        if (!GalleryFramePolicy.source(edit, intent.getStringExtra("invoker"),
                intent.getBooleanExtra("from_photopage", false), intent.getBooleanExtra("editor_from_photo", false),
                intent.getBooleanExtra("from_create_tab", false), intent.getBooleanExtra("from_camera", false),
                map.get("personalized_data_from_camera"))) return false;
        Object item = lookup.invoke(null, vm, "InputArgumentsVM/MediaItem");
        if (lookup.invoke(null, vm, "InputArgumentsVM/BaseImageType") != still || !media.isInstance(item)
                || !GalleryFramePolicy.still(mime.invoke(item), (int) mediaType.invoke(item),
                (long) mediaFlags.invoke(item), (boolean) video.invoke(null, item), (boolean) live.invoke(null, item),
                (boolean) hdr.invoke(null, item), (boolean) ultra.invoke(null, item))) return false;
        // Gallery does not always retain a parsed frame. Reject additional signals when present.
        Object original = lookup.invoke(null, vm, "OriginImageVM/OriginSinkFrame");
        if (original == null) return true;
        if (!frame.isInstance(original) || videoFrame.get(original) != null) return false;
        Object pack = source.get(original);
        Object image = pack == null ? null : mainImage.get(pack);
        return image != null && gain.get(image) == null;
    }
}
