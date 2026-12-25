// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.x7ucamera;

import io.github.oshin.windowcapture.CameraProfile;
import io.github.oshin.windowcapture.InterfaceProbe;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.net.Uri;
import android.opengl.GLES20;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import io.github.libxposed.api.XposedInterface;
import io.github.oshin.windowcapture.R;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

final class VideoLut {
    private static final String CAMERA = "com.oplus.camera";
    private static final String TAG = "X7UVideoLut";
    private static final String SELECT_LUT = "com.android.camera.action.SELECT_LUT";
    private static final String OEM_DIRECTORY = "/data/vendor/camera_process/customize_lut";
    private static final String DEFAULTS_COPIED = "pref_master_video_default_lut_copied";
    private static final String RECORD_EFFECT = "pref_log_video_record_effect_switch";
    private static final String MONITOR_STATE = "pref_log_video_monitor_state";
    private static final String LUT_MODE = "pref_log_lut_video_key";
    private static final int REQUEST_LUT = 11115;
    private static final int LIMIT = 20;
    private static final int MEMORY_LIMIT = 64 * 1024 * 1024;
    private static final int DISPLAY_LUT = -27107;
    private static final int DISPLAY_HDR_LUT = -27108;
    private static final int EXTERNAL_TEXTURE = 36197;
    private static final String CENTER_INDICATOR = "pref_assist_center_indicator";
    private static final String NATIVE_SETTINGS_PATH = "/com.oplus.camera_preferences_x7u_unlock";
    private static final Set<String> NATIVE_SETTINGS = Set.of(
            CENTER_INDICATOR, "pref_global_exposure_compensation_key_commonVideo",
            "pref_global_exposure_compensation_key_portrait", "pref_global_exposure_compensation_key_highPixel");
    private static final Set<String> VIDEO_SETTINGS = Set.of(
            "pref_master_video_log_tone_mode", "pref_master_video_custom_lut_name",
            "pref_master_video_last_lut_tone_mode", "pref_master_video_last_custom_lut_name",
            MONITOR_STATE, LUT_MODE, RECORD_EFFECT, DEFAULTS_COPIED,
            "pref_master_video_format_key", "pref_log_video_key",
            "pref_master_video_fps_key", "pref_master_video_size_key",
            "pref_master_video_size_and_fps", "pref_master_video_eis_key",
            "pref_lasted_master_video_fps", "pref_lasted_master_video_size",
            "pref_master_video_fps_restore_key", "pref_master_video_size_restore_key",
            "pref_fast_video_size_key", "pre_camera_video_bitrate", "pref_pro_histogram_key",
            "key_waveform_histogram_switch_tip", "pref_camera_global_ev_key");

    private record Entry(Object model, VideoCube cube) { }
    private record DisplayFrame(Object canvas, VideoCube cube, LogMonitorPresets.Preset preset) { }
    private final CameraModule module;
    private final ClassLoader loader;
    private final List<XposedInterface.HookHandle> hooks = new ArrayList<>();
    private final Map<Uri, Object> settings = new ConcurrentHashMap<>();
    private Constructor<?> settingsBuffer;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    // Keep old descriptors alive until process exit because the native async reader can still hold a path.
    private final List<VideoCube> openCubes = new ArrayList<>();
    private int retainedBytes;
    private final ExecutorService importWorker = Executors.newSingleThreadExecutor();
    private final LogMonitorPresets monitorPresets;
    private volatile VideoCube selected;
    private volatile boolean burnRequested;
    private final GpuVideoBurn gpuBurn;
    private volatile boolean storageReady;
    private volatile boolean centerReady;
    private volatile boolean ready;

    boolean monitorReady() { return ready; }

    private void rollback(int mark) {
        while (hooks.size() > mark) {
            try {
                hooks.remove(hooks.size() - 1).unhook();
            } catch (RuntimeException | LinkageError error) {
                module.log(Log.WARN, TAG, "Video hook cleanup failed", error);
            }
        }
    }

    VideoLut(CameraModule module, ClassLoader loader) {
        this.module = module;
        this.loader = loader;
        monitorPresets = new LogMonitorPresets(module);
        gpuBurn = new GpuVideoBurn(module, loader, () -> ready && burnRequested, () -> selected);
    }

    String gpuState() { return gpuBurn.diagnosticState(); }

    void installStorage() throws Exception {
        try {
            installSettings();
            storageReady = true;
        } finally {
            if (!storageReady) rollback(0);
        }
    }

    void installCenter() throws ReflectiveOperationException {
        int mark = hooks.size();
        try {
            CameraProfile.resolve(this::prepareCenter).install();
            centerReady = true;
        } finally {
            if (!centerReady) rollback(mark);
        }
    }

    // Keep storage and the center indicator if a subsequent LUT component changes.
    void installMonitor() throws Exception {
        int mark = hooks.size();
        try {
            Method limit = CameraProfile.resolve(api -> InterfaceProbe.method(
                    type(api.pick("o9.h", "s9.h")).getDeclaredMethod("c", int.class, int.class), true, int.class));
            var preview = CameraProfile.resolve(this::preparePreview);
            var directory = CameraProfile.resolve(this::prepareDirectory);
            var picker = CameraProfile.resolve(this::preparePicker);
            directory.install();
            picker.install();
            preview.install();
            attach(limit, chain -> {
                int index = (Integer) chain.getArg(0);
                return ready && (index == 4 || index == 8) ? 1 : chain.proceed();
            });
            ready = true;
            note("Custom video LUT import and monitor hooks ready");
        } finally {
            if (!ready) {
                rollback(mark);
                importWorker.shutdownNow();
            }
        }
    }

    void installGpu() throws ReflectiveOperationException {
        int mark = hooks.size();
        try {
            installRecordOption();
            gpuBurn.install();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            rollback(mark);
            throw error;
        }
    }

    private static int shaderResource(Class<?> raw, String name) throws ReflectiveOperationException {
        var field = raw.getField(name);
        if (field.getType() != int.class || !java.lang.reflect.Modifier.isStatic(field.getModifiers()))
            throw new NoSuchFieldException(name);
        int id = field.getInt(null);
        if (id == 0) throw new NoSuchFieldException(name);
        return id;
    }

    private CameraProfile.Installation preparePreview(CameraProfile api) throws ReflectiveOperationException {
        // OEM resources are renumbered even on same-versionCode camera updates.
        // Read the same three symbols as the stock canvas before attaching its hooks.
        var raw = type("com.oplus.camera.common.R$raw");
        int vertex = shaderResource(raw, "texture_vertex_shader_v3");
        int externalFragment = shaderResource(raw, "render_3dlut_texture_fragment_shader_oes");
        int textureFragment = shaderResource(raw, "render_3dlut_texture_fragment_shader");
        if (vertex == externalFragment || vertex == textureFragment || externalFragment == textureFragment)
            throw new NoSuchFieldException("Duplicate LUT shader resources");
        Class<?> canvas = type(api.pick("com.oplus.camera.common.gl.o", "com.oplus.camera.common.gl.r"));
        var shader = type(api.pick("com.oplus.camera.common.gl.a1", "com.oplus.camera.common.gl.e1")).getDeclaredConstructor(int.class, int.class);
        var textureShader = canvas.getField(api.pick("h0", "i0"));
        var oesShader = canvas.getField(api.pick("i0", "j0"));
        textureShader.setAccessible(true);
        oesShader.setAccessible(true);
        var isLinked = shader.getDeclaringClass().getDeclaredMethod("g");
        var activeType = canvas.getField("v");
        var useManagedDisplayColor = canvas.getField("y");
        var displayColor = canvas.getDeclaredMethod(api.pick("z0", "B0"));
        if (textureShader.getType() != shader.getDeclaringClass() || oesShader.getType() != shader.getDeclaringClass()
                || displayColor.getReturnType() != boolean.class || isLinked.getReturnType() != boolean.class
                || activeType.getType() != int.class || useManagedDisplayColor.getType() != boolean.class) {
            throw new NoSuchMethodException("Unexpected camera shader contract");
        }
        var renderer = type(api.pick("qn.q", "pn.o"));
        var managerField = renderer.getField("y");
        var displayCanvas = renderer.getField("u");
        var modeHolder = type(api.pick("gm.r3", "gm.k4")).getField("a");
        var activeMode = type(api.pick("gm.f5", "gm.s5")).getField("a");
        var masterVideo = type(api.pick("um.d", "tm.b"));
        var isLog = masterVideo.getDeclaredMethod(api.pick("vk", "xk"));
        var monitorSelection = masterVideo.getDeclaredMethod(api.pick("Yj", "Xj"));
        var upload = canvas.getDeclaredMethod(api.pick("h0", "j0"), float[].class, int.class, int.class);
        var texture = type("com.oplus.camera.common.gl.c");
        var target = texture.getMethod("f");
        var transformedToP3 = texture.getField("l");
        if (isLog.getReturnType() != boolean.class || monitorSelection.getReturnType() != int.class
                || upload.getReturnType() != void.class || target.getReturnType() != int.class
                || transformedToP3.getType() != boolean.class)
            throw new NoSuchMethodException("Unexpected Log preview interface");
        var drawScreen = renderer.getDeclaredMethod("onDrawFrame");
        var drawCameraFrame = type(api.pick("pn.h1", "on.j1")).getDeclaredMethod("s",
                type("com.oplus.camera.common.gl.k"), int.class, int.class, int.class, int.class);
        var drawTexture = canvas.getDeclaredMethod(api.pick("y0", "A0"), texture);
        InterfaceProbe.field(displayCanvas, false, canvas);
        InterfaceProbe.field(managerField, false, modeHolder.getDeclaringClass());
        InterfaceProbe.field(modeHolder, false, activeMode.getDeclaringClass());
        if (!activeMode.getType().isAssignableFrom(masterVideo))
            throw new NoSuchFieldException("Video mode holder");
        InterfaceProbe.method(drawScreen, false, void.class);
        InterfaceProbe.method(drawCameraFrame, false, void.class);
        InterfaceProbe.method(drawTexture, false, shader.getDeclaringClass());
        InterfaceProbe.method(displayColor, false, boolean.class);
        Method select = InterfaceProbe.method(type("com.oplus.camera.common.utils.Lut3dDataManager")
                .getDeclaredMethod("n", String.class), false, void.class);
        return () -> {
            attach(displayColor, chain -> switch (activeType.getInt(chain.getThisObject())) {
                case DISPLAY_LUT -> useManagedDisplayColor.getBoolean(chain.getThisObject());
                case DISPLAY_HDR_LUT -> false;
                default -> chain.proceed();
            });
            var screenFrame = new ThreadLocal<DisplayFrame>();
            var framebuffer = ThreadLocal.withInitial(() -> new int[1]);
            Map<Object, VideoCube> uploaded = Collections.synchronizedMap(new WeakHashMap<>());
            Map<Object, VideoCube> uploadedHdr = Collections.synchronizedMap(new WeakHashMap<>());
            Set<Object> unsupported = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
            attach(select, chain -> {
                Object result = chain.proceed();
                synchronized (entries) {
                    selected = null;
                    for (Entry entry : entries.values()) {
                        if (entry.cube().path().equals(chain.getArg(0))) {
                            selected = entry.cube();
                            break;
                        }
                    }
                }
                return result;
            });
            var primaryDraw = new ThreadLocal<Boolean>();
            module.deoptimize(drawCameraFrame);
            attach(drawCameraFrame, chain -> {
                DisplayFrame frame = screenFrame.get();
                if (frame == null || frame.canvas() != chain.getArg(0)) return chain.proceed();
                primaryDraw.set(true);
                try {
                    return chain.proceed();
                } finally {
                    primaryDraw.remove();
                }
            });
            module.deoptimize(drawScreen);
            attach(drawScreen, chain -> {
                VideoCube cube = selected;
                Object host = chain.getThisObject();
                if (cube == null && !monitorPresets.hasPreparedFallback()) return chain.proceed();
                Object surface = displayCanvas.get(host);
                if (surface == null) return chain.proceed();
                Object manager = managerField.get(host);
                Object mode = manager == null ? null : activeMode.get(modeHolder.get(manager));
                if (!masterVideo.isInstance(mode) || !Boolean.TRUE.equals(isLog.invoke(mode))) return chain.proceed();
                LogMonitorPresets.Preset preset = null;
                if (cube == null) {
                    preset = LogMonitorPresets.Preset.fromPosition((Integer) monitorSelection.invoke(mode));
                    if (preset == null || (cube = monitorPresets.prepared(preset)) == null) return chain.proceed();
                }
                screenFrame.set(new DisplayFrame(surface, cube, preset));
                try {
                    return chain.proceed();
                } finally {
                    screenFrame.remove();
                }
            });
            module.deoptimize(drawTexture);
            attach(drawTexture, chain -> {
                DisplayFrame frame = screenFrame.get();
                Object surface = chain.getThisObject();
                if (frame == null || frame.canvas() != surface || primaryDraw.get() == null) return chain.proceed();
                VideoCube cube = frame.cube();
                Object source = chain.getArg(0);
                int format = (Integer) target.invoke(source);
                if (format != EXTERNAL_TEXTURE && format != GLES20.GL_TEXTURE_2D) return chain.proceed();
                // The native camera draw may first prepare a texture in an intermediate framebuffer.
                int[] binding = framebuffer.get();
                GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, binding, 0);
                if (binding[0] != 0) return chain.proceed();
                if (unsupported.contains(surface)) return chain.proceed();
                int previous = activeType.getInt(surface);
                boolean previousP3 = transformedToP3.getBoolean(source);
                boolean hdr = frame.preset() == LogMonitorPresets.Preset.HDR;
                int displayId = hdr ? DISPLAY_HDR_LUT : DISPLAY_LUT;
                var textures = hdr ? uploadedHdr : uploaded;
                try {
                    var program = format == EXTERNAL_TEXTURE ? oesShader : textureShader;
                    if (program.get(surface) == null) {
                        Object created = shader.newInstance(vertex, format == EXTERNAL_TEXTURE
                                ? externalFragment : textureFragment);
                        if (!Boolean.TRUE.equals(isLinked.invoke(created))) {
                            unsupported.add(surface);
                            note("Camera display LUT shader did not link");
                            return chain.proceed();
                        }
                        program.set(surface, created);
                    }
                    // Use display-only slots so OEM uploads cannot change the active monitor.
                    if (textures.get(surface) != cube) {
                        upload.invoke(surface, cube.points, displayId, cube.size);
                        textures.put(surface, cube);
                        note("Uploaded " + (frame.preset() == null ? "custom" : frame.preset().name())
                                + " monitor LUT to the camera display");
                    }
                } catch (ReflectiveOperationException | RuntimeException error) {
                    unsupported.add(surface);
                    module.log(Log.ERROR, TAG, "Unable to prepare the camera display LUT", error);
                    return chain.proceed();
                }
                activeType.setInt(surface, displayId);
                try {
                    return chain.proceed();
                } finally {
                    activeType.setInt(surface, previous);
                    transformedToP3.setBoolean(source, previousP3);
                }
            });
        };
    }

    private void installSettings() throws Exception {
        var api = CameraProfile.findStorage(loader);
        settingsBuffer = api.buffer();
        var storage = api.lookup();
        module.deoptimize(storage);
        attach(storage, chain -> {
            if (!storageReady || !(chain.getArg(0) instanceof Uri uri)) return chain.proceed();
            if (CAMERA.equals(uri.getAuthority()) && ("sp".equals(uri.getScheme()) || "mmkv".equals(uri.getScheme()))
                    && uri.getFragment() != null && NATIVE_SETTINGS.contains(uri.getFragment())
                    && (centerReady || !CENTER_INDICATOR.equals(uri.getFragment()))) {
                // Preserve the original URI for DataManager observers and redirect only its backing store.
                return chain.proceed(new Object[]{uri.buildUpon().scheme("sp").path(NATIVE_SETTINGS_PATH).build()});
            }
            Object alternate = settings.get(uri);
            return alternate == null ? chain.proceed() : alternate;
        });
        Method read = api.repository().read();
        Method write = api.repository().write();
        Method clear = api.repository().clear();
        module.deoptimize(read);
        module.deoptimize(write);
        module.deoptimize(clear);
        attach(read, chain -> {
            Uri uri = (Uri) chain.getArg(0);
            if (ready && isSetting(uri)) {
                if (DEFAULTS_COPIED.equals(uri.getFragment())) return true;
                boolean recordEffect = selected != null && gpuBurn.available() && burnRequested;
                if (RECORD_EFFECT.equals(uri.getFragment())) return recordEffect;
                Object value = chain.proceed();
                if (!recordEffect) {
                    if (MONITOR_STATE.equals(uri.getFragment()) && Integer.valueOf(2).equals(value)) return 1;
                    if (LUT_MODE.equals(uri.getFragment()) && "rec".equals(value)) return "preview";
                }
                return value;
            }
            return chain.proceed();
        });
        attach(write, chain -> {
            Uri uri = (Uri) chain.getArg(0);
            if (storageReady && isSetting(uri) && !prepareSetting(uri)) return null;
            if (ready && isSetting(uri) && RECORD_EFFECT.equals(uri.getFragment())) {
                burnRequested = gpuBurn.available() && selected != null && Boolean.TRUE.equals(chain.getArg(2));
            }
            return chain.proceed();
        });
        attach(clear, chain -> {
            Uri uri = (Uri) chain.getArg(0);
            if (storageReady && isSetting(uri) && !prepareSetting(uri)) return null;
            if (ready && isSetting(uri) && RECORD_EFFECT.equals(uri.getFragment())) burnRequested = false;
            return chain.proceed();
        });
    }

    private CameraProfile.Installation prepareCenter(CameraProfile api) throws ReflectiveOperationException {
        Class<?> store = type(api.pick("com.oplus.camera.ui.menu.x", "com.oplus.camera.ui.menu.w"));
        Class<?> dataManager = type("com.oplus.camera.data.DataManager");
        var instance = dataManager.getMethod("getInstance");
        var key = type(api.pick("n9.d", "r9.d")).getField("J0");
        var read = dataManager.getMethod("b", key.getType(), Object.class);
        var write = dataManager.getMethod("g", key.getType(), Object.class);
        var displayValue = store.getDeclaredMethod("Z", String.class, String.class);
        var setValue = store.getDeclaredMethod("e1", String.class, String.class);
        InterfaceProbe.method(instance, true, dataManager);
        InterfaceProbe.method(read, false, Object.class);
        InterfaceProbe.method(write, false, void.class);
        InterfaceProbe.method(displayValue, false, String.class);
        InterfaceProbe.method(setValue, false, void.class);
        if (!java.lang.reflect.Modifier.isStatic(key.getModifiers())) throw new NoSuchFieldException("Indicator key");
        return () -> {
            module.deoptimize(displayValue);
            module.deoptimize(setValue);
            attach(displayValue, chain -> {
                if (!centerReady || !CENTER_INDICATOR.equals(chain.getArg(0))) return chain.proceed();
                Object value = read.invoke(instance.invoke(null), key.get(null), "");
                return "".equals(value) ? chain.getArg(1) : value;
            });
            attach(setValue, chain -> {
                if (!centerReady || !CENTER_INDICATOR.equals(chain.getArg(0))) return chain.proceed();
                write.invoke(instance.invoke(null), key.get(null), chain.getArg(1));
                return null;
            });
        };
    }

    boolean prepareVideoFormatStorage(Uri uri) {
        return !storageReady || !isCameraPreference(uri) || prepareSetting(uri);
    }

    private boolean prepareSetting(Uri uri) {
        if (settings.containsKey(uri)) return true;
        try {
            settings.putIfAbsent(uri, settingsBuffer.newInstance("x7u-video-lut"));
            return true;
        } catch (ReflectiveOperationException | RuntimeException error) {
            module.log(Log.ERROR, TAG, "Unable to isolate a video LUT setting", error);
            return false;
        }
    }

    private static boolean isSetting(Uri uri) {
        return isCameraPreference(uri) && VIDEO_SETTINGS.contains(uri.getFragment());
    }

    private static boolean isCameraPreference(Uri uri) {
        return uri != null && CAMERA.equals(uri.getAuthority()) && uri.getFragment() != null
                && ("sp".equals(uri.getScheme()) || "mmkv".equals(uri.getScheme()));
    }

    private CameraProfile.Installation prepareDirectory(CameraProfile api) throws ReflectiveOperationException {
        var store = type(api.pick("jh.b", "mh.b"));
        Method path = store.getDeclaredMethod("b", String.class);
        Method load = store.getDeclaredMethod("d");
        Method merge = store.getDeclaredMethod("f", ArrayList.class);
        Method save = store.getDeclaredMethod("g", List.class);
        if (path.getReturnType() != String.class || !load.getReturnType().isAssignableFrom(ArrayList.class)
                || !List.class.isAssignableFrom(load.getReturnType())
                || !merge.getReturnType().isAssignableFrom(ArrayList.class)
                || !List.class.isAssignableFrom(merge.getReturnType()) || save.getReturnType() != boolean.class)
            throw new NoSuchMethodException("Unexpected LUT store interface");
        var item = type("com.oplus.camera.feature.logvideo.mode.EditorLutSelectItem");
        Method title = item.getMethod("getTitle");
        InterfaceProbe.method(title, false, String.class);
        Method mkdirs = File.class.getMethod("mkdirs");
        return () -> {
            attach(mkdirs, chain -> {
                File destination = (File) chain.getThisObject();
                if (OEM_DIRECTORY.equals(destination.getPath())) {
                    for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
                        if (store.getName().equals(frame.getClassName())
                                && ("<init>".equals(frame.getMethodName()) || "<clinit>".equals(frame.getMethodName()))) {
                            return false;
                        }
                    }
                }
                return chain.proceed();
            });
            attach(path, chain -> {
                if (!ready) return chain.proceed();
                Entry entry;
                synchronized (entries) { entry = entries.get((String) chain.getArg(0)); }
                return entry == null ? null : entry.cube().path();
            });
            attach(load, chain -> ready ? models() : chain.proceed());
            attach(merge, chain -> ready ? models() : chain.proceed());
            attach(save, chain -> {
                if (!ready) return chain.proceed();
                Set<String> kept = new HashSet<>();
                for (Object model : (List<?>) chain.getArg(0)) {
                    if (item.isInstance(model)) kept.add((String) title.invoke(model));
                }
                synchronized (entries) {
                    entries.keySet().retainAll(kept);
                    if (entries.values().stream().noneMatch(entry -> entry.cube() == selected)) selected = null;
                }
                return true;
            });
        };
    }

    private void installRecordOption() throws ReflectiveOperationException {
        var lutMenu = type("com.oplus.camera.feature.logvideo.view.LogLutMenuView");
        Method updateRecordRow = lutMenu.getDeclaredMethod("R");
        module.deoptimize(updateRecordRow);
        module.deoptimize(lutMenu.getDeclaredMethod("d", int.class));
        var recordOption = CameraProfile.resolve(api ->
                InterfaceProbe.method(lutMenu.getDeclaredMethod(api.pick("C", "B")), true, boolean.class));
        if (recordOption.getReturnType() != boolean.class || updateRecordRow.getReturnType() != void.class)
            throw new NoSuchMethodException("Unexpected LUT menu contract");
        attach(recordOption, chain -> ready ? gpuBurn.available() && selected != null : chain.proceed());
        Class<?> videoIds = type("com.oplus.camera.feature.logvideo.R$id");
        int recordTitle = videoIds.getField("record_effect_title").getInt(null);
        int recordDetail = videoIds.getField("log_record_restore_condition").getInt(null);
        attach(updateRecordRow, chain -> {
            Object result = chain.proceed();
            if (ready && gpuBurn.available() && selected != null) {
                updateGpuRecordLabels((View) chain.getThisObject(), recordTitle, recordDetail);
            }
            return result;
        });
    }

    void installMonitorPresets() throws ReflectiveOperationException {
        var manager = type("com.oplus.camera.common.utils.Lut3dDataManager");
        var paths = CameraProfile.resolve(api ->
                InterfaceProbe.field(manager.getField(api.pick("Y", "b0")), true, String.class));
        var compatibilityNotice = EnumSet.noneOf(LogMonitorPresets.Preset.class);
        var lutMenu = type("com.oplus.camera.feature.logvideo.view.LogLutMenuView");
        var apply = lutMenu.getDeclaredMethod("setSelectedLutPositionAndApply", int.class);
        attach(InterfaceProbe.method(apply, false, void.class), chain -> {
            var preset = LogMonitorPresets.Preset.fromPosition((Integer) chain.getArg(0));
            if (ready && preset != null) {
                var stock = preset.nativeFile((String) paths.get(null));
                if (!LogMonitorPresets.readable(stock)) {
                    var context = ((View) chain.getThisObject()).getContext();
                    if (monitorPresets.prepare(preset) == null) {
                        Toast.makeText(context, "无法加载 " + preset.name() + " 监看预置", Toast.LENGTH_SHORT).show();
                        return null;
                    }
                    Object result = chain.proceed();
                    if (compatibilityNotice.add(preset)) {
                        Toast.makeText(context, preset.name() + " 兼容监看 · 未经 X7 Ultra 色彩校准", Toast.LENGTH_SHORT).show();
                    }
                    return result;
                }
            }
            return chain.proceed();
        });
    }

    private void updateGpuRecordLabels(View menu, int titleId, int detailId) {
        CharSequence title;
        CharSequence detail;
        try {
            // The row belongs to the camera app, while these IDs belong to the module APK.
            Resources strings = menu.getContext().getPackageManager().getResourcesForApplication(
                    module.getModuleApplicationInfo(), menu.getResources().getConfiguration());
            title = strings.getText(R.string.x7u_gpu_record_title);
            detail = strings.getText(R.string.x7u_gpu_record_detail);
        } catch (PackageManager.NameNotFoundException | Resources.NotFoundException | SecurityException ignored) {
            title = "GPU LUT";
            detail = "1080p · 30 fps · 8-bit HEVC";
        }
        if (menu.findViewById(titleId) instanceof TextView titleView) titleView.setText(title);
        if (menu.findViewById(detailId) instanceof TextView detailView) detailView.setText(detail);
    }

    private CameraProfile.Installation preparePicker(CameraProfile api) throws ReflectiveOperationException {
        Class<?> camera = type("com.oplus.camera.Camera");
        var model = type("com.oplus.camera.feature.logvideo.mode.EditorLutSelectItem")
                .getConstructor(String.class, String.class);
        Method findManager = type(api.pick("gb.y0", "kb.c1")).getDeclaredMethod("y", Activity.class);
        Method findPresenter = type(api.pick("gb.y0", "kb.c1")).getDeclaredMethod("B");
        Method updateLutMenu = type(api.pick("ih.e", "lh.g")).getDeclaredMethod(api.pick("H2", "L2"), List.class);
        InterfaceProbe.method(findManager, true, findManager.getDeclaringClass());
        InterfaceProbe.method(findPresenter, false, updateLutMenu.getDeclaringClass());
        InterfaceProbe.method(updateLutMenu, false, void.class);
        Method resultHandler = InterfaceProbe.method(camera.getDeclaredMethod("onActivityResult",
                int.class, int.class, Intent.class), false, void.class);
        return () -> {
            attach(Activity.class.getMethod("startActivityForResult", Intent.class, int.class, Bundle.class), chain -> {
                Intent original = (Intent) chain.getArg(0);
                if (!ready || !camera.isInstance(chain.getThisObject()) || (Integer) chain.getArg(1) != REQUEST_LUT
                        || original == null || !SELECT_LUT.equals(original.getAction())
                        || !"com.coloros.gallery3d".equals(original.getPackage())) return chain.proceed();
                var picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                return chain.proceed(new Object[] { picker, REQUEST_LUT, chain.getArg(2) });
            });
            attach(resultHandler, chain -> {
                Intent result = (Intent) chain.getArg(2);
                if (!ready || (Integer) chain.getArg(0) != REQUEST_LUT || (Integer) chain.getArg(1) != Activity.RESULT_OK
                        || result == null || result.getData() == null || !"content".equals(result.getData().getScheme())) {
                    return chain.proceed();
                }
                Activity activity = (Activity) chain.getThisObject();
                Uri uri = result.getData();
                Object nativeResult = chain.proceed(new Object[] { REQUEST_LUT, Activity.RESULT_CANCELED, null });
                if (openCubes.size() >= LIMIT || retainedBytes >= MEMORY_LIMIT) {
                    showImportLimit(activity);
                    return nativeResult;
                }
                importWorker.execute(() -> {
                    try (var stream = activity.getContentResolver().openInputStream(uri)) {
                        String name = displayName(activity, uri);
                        VideoCube cube = VideoCube.open(stream);
                        activity.runOnUiThread(() -> {
                            if (activity.isFinishing() || activity.isDestroyed()) {
                                closeUnused(cube);
                                return;
                            }
                            if (openCubes.size() >= LIMIT || retainedBytes + cube.retainedBytes > MEMORY_LIMIT) {
                                closeUnused(cube);
                                showImportLimit(activity);
                                return;
                            }
                            String unique = null;
                            try {
                                Object manager = findManager.invoke(null, activity);
                                Object presenter = manager == null ? null : findPresenter.invoke(manager);
                                if (presenter == null) {
                                    closeUnused(cube);
                                    Toast.makeText(activity, "请在专业视频中重新导入 LUT", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                synchronized (entries) {
                                    unique = uniqueTitle(name);
                                    entries.put(unique, new Entry(model.newInstance(unique, cube.path()), cube));
                                }
                                openCubes.add(cube);
                                retainedBytes += cube.retainedBytes;
                                updateLutMenu.invoke(presenter, models());
                                note("Imported custom cube " + cube.size + "^3 in camera memory");
                                Toast.makeText(activity, "已导入 LUT，回到 LUT 菜单选择", Toast.LENGTH_SHORT).show();
                            } catch (ReflectiveOperationException error) {
                                synchronized (entries) {
                                    if (unique != null) entries.remove(unique);
                                }
                                if (!openCubes.contains(cube)) closeUnused(cube);
                                module.log(Log.ERROR, TAG, "Unable to update the camera LUT list", error);
                                Toast.makeText(activity, "无法更新 LUT 菜单", Toast.LENGTH_SHORT).show();
                            }
                        });
                    } catch (Exception error) {
                        String message = error instanceof IOException ? error.getMessage() : "无法导入此 LUT";
                        activity.runOnUiThread(() -> Toast.makeText(activity, message, Toast.LENGTH_SHORT).show());
                    }
                });
                return nativeResult;
            });
        };
    }

    private ArrayList<Object> models() {
        var rows = new ArrayList<>();
        synchronized (entries) {
            for (Entry entry : entries.values()) rows.add(entry.model());
        }
        return rows;
    }

    private void closeUnused(VideoCube cube) {
        try { cube.close(); }
        catch (IOException error) { module.log(Log.WARN, TAG, "Unable to close the unused LUT descriptor", error); }
    }

    private static void showImportLimit(Activity activity) {
        Toast.makeText(activity, "本次会话已达到 LUT 导入上限，重启相机后可继续导入。", Toast.LENGTH_SHORT).show();
    }

    private String uniqueTitle(String name) {
        String title = name;
        for (int index = 2; entries.containsKey(title); index++) title = name + " (" + index + ")";
        return title;
    }

    private static String displayName(Activity activity, Uri uri) {
        String name = "自定义 LUT";
        try (var cursor = activity.getContentResolver().query(uri, new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null) name = cursor.getString(0);
        }
        name = name.replaceAll("[\\p{Cntrl}/\\\\]", "_").replaceFirst("(?i)\\.cube$", "").strip();
        return name.isEmpty() ? "自定义 LUT" : name.substring(0, Math.min(60, name.length()));
    }

    private Class<?> type(String name) throws ClassNotFoundException { return Class.forName(name, false, loader); }

    private void attach(Method method, XposedInterface.Hooker hooker) { hooks.add(module.hook(method).intercept(hooker)); }

    private void note(String message) { module.log(Log.INFO, TAG, message); }
}
