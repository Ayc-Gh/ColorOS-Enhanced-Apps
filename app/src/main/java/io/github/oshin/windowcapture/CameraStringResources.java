// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.content.Context;
import android.content.res.Resources;

/** Stock camera rows require a resource ID owned by the host APK. */
public final class CameraStringResources {
    private static final String HOST = "com.oplus.camera";
    private CameraStringResources() {}

    // Host names are from the module's fixed filter catalog. Module R.string
    // constants belong to another APK and cannot be passed to these views.
    @android.annotation.SuppressLint("DiscouragedApi")
    public static int id(Context context, String name) {
        if (context == null || name == null || name.isEmpty()
                || name.indexOf(':') >= 0 || name.indexOf('/') >= 0) return 0;
        try {
            Resources resources = context.getResources();
            int id = resources.getIdentifier(name, "string", HOST);
            return id != 0 && HOST.equals(resources.getResourcePackageName(id))
                    && "string".equals(resources.getResourceTypeName(id)) ? id : 0;
        } catch (Resources.NotFoundException invalid) {
            return 0;
        }
    }
}
