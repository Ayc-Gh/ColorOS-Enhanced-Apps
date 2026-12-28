// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import android.app.Activity;
import android.app.AlertDialog;
import io.github.oshin.x7ucamera.CameraOption;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

public final class GallerySettingsActivity extends Activity {
    private boolean saving;
    private ScrollView scroll;
    private final Runnable observer=()->{if(!saving&&!isFinishing()&&!isDestroyed())render();};
    @Override public void onCreate(Bundle state){super.onCreate(state);SettingsBridge.observe(observer);render();}
    @Override public void onDestroy(){SettingsBridge.unobserve(observer);super.onDestroy();}
    private void render(){
        int y=scroll==null?0:scroll.getScrollY();scroll=new ScrollView(this);scroll.setBackgroundColor(UiKit.BG);
        LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);int p=UiKit.dp(this,20);body.setPadding(p,UiKit.dp(this,16),p,p);scroll.addView(body);
        UiKit.header(this,body,"相机与相册","使用原生拍摄、AI 修图与保存流程");body.addView(UiKit.status(this,SettingsBridge.status));
        addNativeVideo(body);
        body.addView(UiKit.section(this, "哈苏水印与画框"));
        for (CameraOption option : new CameraOption[]{CameraOption.HASSEL_BLUR, CameraOption.HASSEL_XL}) {
            addPhotoToggle(body, option.key(), option.title(), option.summary(), supportsX7uCameraSettings());
        }
        body.addView(UiKit.note(this, "已在本机用测试图验证原厂绘制。实拍保存和录像成片待确认。"
                + "请先结束拍摄，修改开关后重启相机。关闭后恢复原有黑底和字号，已保存的作品不会改变。"));
        body.addView(UiKit.section(this, "照片与辅助快门"));
        CameraOption palm = CameraOption.REAR_PALM;
        addPhotoToggle(body, palm.key(), palm.title(), palm.summary(), supportsX7uCameraSettings());
        body.addView(UiKit.section(this,"相机滤镜"));
        body.addView(UiKit.toggle(this,"补齐相机滤镜","补齐和光、浓郁、反差黑白，以及照片模式中缺失的原生风格。街拍、三色保留和姜文滤镜可在下方单独选择。",SettingsBridge.prefs!=null&&SettingsBridge.prefs.getBoolean(Config.CAMERA_FILTERS,false),SettingsBridge.prefs!=null&&!saving,on->{saving=true;SettingsBridge.save(e->e.putBoolean(Config.CAMERA_FILTERS,on),ok->{saving=false;if(!ok)Toast.makeText(this,"保存失败，请检查配置连接",Toast.LENGTH_SHORT).show();if(!isFinishing()&&!isDestroyed())render();});}));
        for (CameraOption filter : new CameraOption[]{CameraOption.STREET, CameraOption.PHOTO_COLORS, CameraOption.VIDEO_COLORS,
                CameraOption.DIRECTOR, CameraOption.DIRECTOR_VIDEO}) {
            addPhotoToggle(body, filter.key(), filter.title(), filter.summary(), supportsX7uCameraSettings());
        }
        body.addView(UiKit.note(this, "以上选项均可独立使用。启用、关闭或停用模块时请先结束录像并等待保存。"
                + "结束相机进程后再打开才会应用选择，仅返回桌面可能仍沿用上次的设置。"));
        body.addView(UiKit.section(this, "相册个性画框"));
        addPhotoToggle(body, GalleryFramePolicy.KEY, "灵感取色画框底色（实验）",
                "在相册照片页打开普通 JPEG，进入编辑 → 水印 → 个性画框。再次点选一款「灵感取色」，在底色中可选择从照片取色。",
                CompatibilityPolicy.device(Build.MODEL));
        body.addView(UiKit.note(this, "适用于 PHY110 和相册 17.31.14。深色图请检查文字是否清晰。"
                + "改开关前请结束编辑，再重启相册。关闭后恢复原菜单，已保存的作品不变。"));
        body.addView(UiKit.section(this, "相册详情"));
        addPhotoToggle(body, GalleryLensPolicy.KEY, "详情显示镜头类型（实验）",
                "在相册中上滑查看详情。相册识别出长焦、超广角等镜头时，显示原厂镜头名称。原片保持不变。修改后请重启相册。",
                CompatibilityPolicy.device(Build.MODEL));
        body.addView(UiKit.section(this,"相册视频剪辑"));
        addPhotoToggle(body, GalleryReversePolicy.KEY, "视频倒放",
                "在相册编辑本机视频时，选中剪辑片段，向左滑动工具栏找到「倒放」。再点一次取消。转换需要临时空间。停用后，已保存的作品仍会保留。修改开关后请结束编辑并重启相册。",
                CompatibilityPolicy.device(Build.MODEL));
        body.addView(UiKit.section(this,"AI 修图师"));
        body.addView(UiKit.toggle(this,"解锁 AI 修图师","在照片编辑的 AI 功能中显示 AI 修图师。系统已经支持时保持原生处理。",SettingsBridge.prefs!=null&&SettingsBridge.prefs.getBoolean(GalleryPolicy.KEY,false),SettingsBridge.prefs!=null&&!saving,on->{saving=true;SettingsBridge.save(e->e.putBoolean(GalleryPolicy.KEY,on),ok->{saving=false;if(!ok)Toast.makeText(this,"保存失败，请检查配置连接",Toast.LENGTH_SHORT).show();if(!isFinishing()&&!isDestroyed())render();});}));
        body.addView(UiKit.section(this,"云端灵感推荐"));
        body.addView(UiKit.toggle(this,"解锁相机灵感推荐","恢复相机的云端灵感推荐入口；推荐图片、联网请求和参考／跟拍引导由相机原生流程处理。",SettingsBridge.prefs!=null&&SettingsBridge.prefs.getBoolean(CameraInspirationPolicy.KEY,false),SettingsBridge.prefs!=null&&!saving,on->{saving=true;SettingsBridge.save(e->e.putBoolean(CameraInspirationPolicy.KEY,on),ok->{saving=false;if(!ok)Toast.makeText(this,"保存失败，请检查配置连接",Toast.LENGTH_SHORT).show();if(!isFinishing()&&!isDestroyed())render();});}));
        addPhotoSettings(body);
        body.addView(UiKit.section(this,"专业视频"));
        body.addView(UiKit.toggle(this,"解锁 Log 视频","在“更多 → 专业视频 → 格式”中增加 Log。沿用相机原生录制与色彩处理，不改变曲线版本。",SettingsBridge.prefs!=null&&SettingsBridge.prefs.getBoolean(Config.CAMERA_LOG,false),SettingsBridge.prefs!=null&&!saving,on->{saving=true;SettingsBridge.save(e->e.putBoolean(Config.CAMERA_LOG,on),ok->{saving=false;if(!ok)Toast.makeText(this,"保存失败，请检查配置连接",Toast.LENGTH_SHORT).show();if(!isFinishing()&&!isDestroyed())render();});}));
        addX7uCameraSettings(body);
        if(!SettingsBridge.scope.contains(GalleryPolicy.HOST))body.addView(UiKit.note(this,"请在 LSPosed 为本模块勾选“相册”，然后重新打开相册。"));
        if(!SettingsBridge.scope.contains(CameraInspirationPolicy.HOST))body.addView(UiKit.note(this,"相机增强需要在 LSPosed 勾选“相机”。"));
        body.addView(UiKit.section(this,"打开系统应用"));
        Button gallery=UiKit.button(this,"打开相册",false);gallery.setOnClickListener(v->{try{Intent intent=getPackageManager().getLaunchIntentForPackage(GalleryPolicy.HOST);if(intent==null)throw new IllegalStateException();startActivity(intent);}catch(Exception error){Toast.makeText(this,"当前系统没有提供相册入口",Toast.LENGTH_SHORT).show();}});body.addView(gallery);
        Button camera=UiKit.button(this,"打开系统相机",false);camera.setOnClickListener(v->{try{Intent intent=getPackageManager().getLaunchIntentForPackage(CameraInspirationPolicy.HOST);if(intent==null)throw new IllegalStateException();startActivity(intent);}catch(Exception error){Toast.makeText(this,"当前系统没有提供相机入口",Toast.LENGTH_SHORT).show();}});body.addView(camera);
        Button status=UiKit.button(this,"查看功能运行状态",false);status.setOnClickListener(v->startActivity(new Intent(this,com.op.aod.enhance.ui.RuntimeStatusActivity.class).putExtra("section","gallery")));body.addView(status);
        body.addView(UiKit.section(this,"使用与恢复"));
        body.addView(UiKit.note(this,"修改开关后退出照片编辑并重新进入；首次安装适配后需重新打开相册。关闭后恢复原生入口，已经保存的图片保留。"));
        body.addView(UiKit.note(this,"进入相册选择照片，点击“编辑 → AI → AI 修图师”。按页面提示输入修图要求；联网授权、账号、服务额度及图片条件仍由系统检查。"));
        body.addView(UiKit.note(this,"灵感推荐使用相机的云端入口，不等同于本地实时灵感构图。成功列表和推荐图已在本机验证；并非所有场景都能返回推荐。"));
        body.addView(UiKit.note(this,"修改相机开关后，请强行停止并重新打开相机。首次升级后若运行状态仍显示旧版，请重启手机。Log 格式只在当前相机会话生效，重启相机后需重新选择。RAW、RAW MAX、专业视频与长曝光已由本机原生提供。"));
        setContentView(scroll);UiKit.applyBars(this,scroll);ScrollView current=scroll;current.post(()->current.scrollTo(0,y));
    }

    private void addNativeVideo(LinearLayout body) {
        body.addView(UiKit.section(this, "原厂录像设置"));
        for (CameraOption option : CameraOption.values()) {
            if (option == CameraOption.LOCK_LENS || option == CameraOption.LOCK_WB) addPhotoToggle(body, option.key(), option.title(), option.summary(),
                    supportsX7uCameraSettings());
        }
        body.addView(UiKit.note(this, "两项独立生效。重启相机进程后，在原厂相机设置的「视频」中打开所需项。"
                + "新补出的开关每次冷启动默认关闭。原厂已有的开关照常保存。"));
    }

    private void chooseBundle() {
        SharedPreferences current = SettingsBridge.prefs;
        if (current == null || saving) return;
        CameraOption[] options = java.util.Arrays.stream(CameraOption.values())
                .filter(CameraOption::bundled).toArray(CameraOption[]::new);
        String[] names = new String[options.length];
        boolean[] checked = new boolean[options.length];
        for (int i = 0; i < options.length; i++) {
            names[i] = options[i].title();
            Boolean selected = options[i].requestedForStatus(current, true);
            if (selected == null) {
                Toast.makeText(this, "无法核对原选择，请重新连接框架", Toast.LENGTH_SHORT).show();
                return;
            }
            checked[i] = selected;
        }
        new AlertDialog.Builder(this).setTitle("选择组合增强的分项")
                .setMultiChoiceItems(names, checked, (d, i, on) -> checked[i] = on)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, which) -> {
                    if (saving || current != SettingsBridge.prefs) {
                        Toast.makeText(this, "配置连接已变化，请重新选择", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    saving = true;
                    SettingsBridge.save(editor -> {
                        for (int i = 0; i < options.length; i++)
                            editor.putBoolean(options[i].key(), checked[i]);
                    }, saved -> {
                        saving = false;
                        if (!saved) Toast.makeText(this, "未能确认保存，请重新读取配置", Toast.LENGTH_SHORT).show();
                        if (!isFinishing() && !isDestroyed()) render();
                    });
                }).show();
    }

    private void addPhotoSettings(LinearLayout body) {
        boolean supported = supportsX7uCameraSettings();
        body.addView(UiKit.section(this, "拍照增强"));
        addPhotoToggle(body, Config.CAMERA_NORMAL_LIVE_UHD, "普通照片 16:9 4K 实况",
                "在后摄普通照片中选择 16:9 并开启原厂实况。实测后主摄 1× 运动轨为 3840×2160。", supported);
        addPhotoToggle(body, Config.CAMERA_HIGH_PIXEL_LIVE, "5000 万像素实况",
                "在后主摄高像素模式开启实况。成功时保留 5000 万像素静帧和 1920×1440 运动轨。若亮场快切只保存静帧，可先在普通照片模式关闭自动夜景。", supported);
        addPhotoToggle(body, Config.CAMERA_HASSELBLAD_STATIC, "哈苏超清 5000 万像素",
                "在原厂相机「更多」中打开哈苏超清，用后主摄拍摄静态 5000 万像素照片。", supported);
        if (supported) body.addView(UiKit.note(this,
                "5000 万像素实况和哈苏超清同时开启时，优先使用实况。"));
        addPhotoToggle(body, Config.CAMERA_SCENE_STAGE, "舞台演出预设", "", supported);
        addPhotoToggle(body, Config.CAMERA_SCENE_SUNSET, "夕阳剪影预设", "", supported);
        addPhotoToggle(body, Config.CAMERA_SCENE_FIREWORKS, "绚烂烟花预设", "", supported);
        body.addView(UiKit.note(this, supported
                ? "修改后重启相机。使用手动预设时，在后摄普通照片中点当前选中的「照片」打开场景列表。"
                : "拍照增强仅支持 PHY110，功能可用性由相机实际接口决定。"));
    }

    private void addPhotoToggle(LinearLayout body, String key, String title, String summary, boolean supported) {
        SharedPreferences prefs = SettingsBridge.prefs;
        boolean checked;
        try {
            checked = prefs != null && prefs.getBoolean(key, false);
        } catch (RuntimeException | LinkageError failure) {
            body.addView(UiKit.note(this, title + " · 无法读取当前选择，请重新连接框架。"));
            return;
        }
        body.addView(UiKit.toggle(this, title, summary, checked,
                prefs != null && !saving && (supported || checked), enabled -> {
                    saving = true;
                    SettingsBridge.save(editor -> editor.putBoolean(key, enabled), saved -> {
                        saving = false;
                        if (!saved) Toast.makeText(this, "保存失败，请检查配置连接", Toast.LENGTH_SHORT).show();
                        if (!isFinishing() && !isDestroyed()) render();
                    });
                }));
    }

    private void addX7uCameraSettings(LinearLayout body) {
        SharedPreferences prefs = SettingsBridge.prefs;
        Boolean currentMaster = CameraOption.masterForStatus(prefs);
        boolean requested = Boolean.TRUE.equals(currentMaster);
        boolean supported = supportsX7uCameraSettings();
        body.addView(UiKit.section(this, "X7 Ultra 相机增强"));
        body.addView(UiKit.toggle(this, "启用 X7 Ultra 相机增强",
                "补齐大师胶片、夜景 28/35 mm、专业视频 24 帧、片门全开、LUT 与波形监看、4K 延时、视频高码率、录像中心指示和全局曝光。",
                requested, currentMaster != null && !saving && (supported || requested), enabled -> {
                    saving = true;
                    SettingsBridge.save(editor -> editor.putBoolean(Config.CAMERA_X7U_ENHANCEMENTS, enabled), saved -> {
                        saving = false;
                        if (!saved) Toast.makeText(this, "保存失败，请检查配置连接", Toast.LENGTH_SHORT).show();
                        if (!isFinishing() && !isDestroyed()) render();
                    });
                }));
        if (supported) {
            if (currentMaster == null) body.addView(UiKit.note(this, "组合增强的开关状态暂时未知。"));
            int count = 0;
            boolean known = prefs != null;
            for (CameraOption o : CameraOption.values()) if (o.bundled()) {
                Boolean selected = o.requestedForStatus(prefs, true);
                if (selected == null) known = false;
                else if (selected) count++;
            }
            Button choices = UiKit.button(this, "选择组合增强分项" + (known ? " · 已选 " + count + " 项" : ""), false);
            choices.setEnabled(known && !saving);
            choices.setOnClickListener(v -> chooseBundle());
            body.addView(choices);
            body.addView(UiKit.note(this, "组合默认保留原有选择。GPU 直出需要同时选择自定义 LUT。上方的录像锁定、后摄手掌拍照、水印和滤镜均可独立选择。"));
            body.addView(UiKit.note(this, "迁移前先在 LSPosed 停用独立的「X7 Ultra 相机增强」，再开启本开关。重启相机后会逐项检测接口，请在下方查看各功能的实际加载状态。"));
            body.addView(UiKit.note(this, "专业视频的「片门全开」为 4:3（1920×1440），支持后摄 SDR 30 帧。切换到 Log 时会回到 1080p。"));
            body.addView(UiKit.note(this, "使用自定义 LUT 时，同时开启上方的「解锁 Log 视频」。在专业视频的后摄 1080p、30 帧 Log 中导入 3D .cube，边长 2～65、输入范围 0～1、单文件最多 16 MiB。重启相机后需重新导入。"));
            body.addView(UiKit.note(this, "在 1080p、30 帧 Log 下，使用 LUT 仅监看时仍录制原生 10 位 Log。GPU 录制效果直出会将 LUT 写入成片，后置主摄实测输出 8 位 HEVC。"));
        } else {
            body.addView(UiKit.note(this, "底层拍摄增强仅支持 PHY110。"));
        }
    }

    private boolean supportsX7uCameraSettings() {
        return CompatibilityPolicy.device(Build.MODEL);
    }
}
