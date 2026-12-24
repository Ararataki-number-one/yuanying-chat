package local.pocketchat;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.*;
import java.util.*;
import org.json.*;

/** Edits one captured Chromium policy with cross-signal exit-IP consistency audit, WYSIWYG live report, and native CDP controls. */
final class ChromiumFingerprintUi {
  interface Callback {
    void save(JSONObject specification,boolean rotateSeed);
    void observe();
    default void viewLastReport(){observe();}
    default void openLanguageSheet(){}
  }
  private ChromiumFingerprintUi() {}

  private static final String[] TZ_VALUES={
      FingerprintEnvironmentPolicy.MODE_AUTO,
      FingerprintEnvironmentPolicy.MODE_SYSTEM,
      "America/Los_Angeles","America/New_York","Asia/Tokyo","Asia/Singapore",
      "Europe/London","Europe/Berlin","Asia/Hong_Kong","Asia/Taipei","Asia/Shanghai"
  };
  private static final String[] TZ_LABELS={
      "自动跟随出口 IP（推荐）","跟随手机系统",
      "美国西部 · America/Los_Angeles","美国东部 · America/New_York",
      "日本 · Asia/Tokyo","新加坡 · Asia/Singapore",
      "英国 · Europe/London","德国 · Europe/Berlin",
      "香港 · Asia/Hong_Kong","台湾 · Asia/Taipei","中国 · Asia/Shanghai"
  };

  private static final String[] LOCALE_VALUES={
      FingerprintEnvironmentPolicy.MODE_AUTO,
      FingerprintEnvironmentPolicy.MODE_SYSTEM,
      "en-US","en-GB","ja-JP","zh-TW","zh-HK","zh-CN","ko-KR","de-DE","fr-FR"
  };
  private static final String[] LOCALE_LABELS={
      "自动跟随出口 IP（推荐）","跟随手机系统",
      "英语 (美国) · en-US","英语 (英国) · en-GB","日语 · ja-JP",
      "繁體中文 (台湾) · zh-TW","繁體中文 (香港) · zh-HK","简体中文 · zh-CN",
      "韩语 · ko-KR","德语 · de-DE","法语 · fr-FR"
  };

  private static final String[] HW_VALUES={
      FingerprintEnvironmentPolicy.MODE_AUTO,
      FingerprintEnvironmentPolicy.MODE_SYSTEM,"4","6","8","12","16"
  };
  private static final String[] HW_LABELS={
      "按环境自动（推荐）","跟随真机","4 核","6 核","8 核","12 核","16 核"
  };

  private static final String[] MEM_VALUES={
      FingerprintEnvironmentPolicy.MODE_AUTO,
      FingerprintEnvironmentPolicy.MODE_SYSTEM,"2","4","8"
  };
  private static final String[] MEM_LABELS={
      "按设备画像（推荐 · 8 GB）","跟随真机","2 GB","4 GB","8 GB"
  };

  private static final String[] RES_VALUES={
      FingerprintEnvironmentPolicy.MODE_AUTO,
      "1920x1080","2560x1440","1680x1050","1600x900","1440x900","1366x768","1280x720"
  };
  private static final String[] RES_LABELS={
      "跟随设备画像（推荐）",
      "1920 × 1080 (FHD)","2560 × 1440 (2K)","1680 × 1050",
      "1600 × 900","1440 × 900","1366 × 768","1280 × 720"
  };

  private static final String[] DNT_VALUES={
      FingerprintEnvironmentPolicy.DNT_OFF,
      FingerprintEnvironmentPolicy.DNT_ON,
      FingerprintEnvironmentPolicy.DNT_SYSTEM
  };
  private static final String[] DNT_LABELS={
      "关闭（标准默认）","开启（发送 DNT=1）","跟随系统默认"
  };

  private static final String[] WEBGL_VALUES={
      FingerprintEnvironmentPolicy.WEBGL_REALISTIC,
      FingerprintEnvironmentPolicy.WEBGL_HIDE,
      FingerprintEnvironmentPolicy.WEBGL_OFF
  };
  private static final String[] WEBGL_LABELS={
      "拟真显卡画像 + readPixels 微扰（推荐）",
      "隐藏 GPU 调试标识（返回 null）",
      "关闭 WebGL 保护"
  };

  private static final String[] WEBRTC_VALUES={
      FingerprintEnvironmentPolicy.WEBRTC_PROXY,
      FingerprintEnvironmentPolicy.WEBRTC_BLOCK
  };
  private static final String[] WEBRTC_LABELS={
      "代理兼容 · 仅走代理且支持语音（推荐）",
      "完全禁用页面 WebRTC 构造器"
  };

  static void show(Activity activity,ChromiumFingerprintStore.State current,JSONObject receipt,boolean observing,Callback callback){
    show(activity,current,receipt,observing,null,false,callback);
  }

  static void show(Activity activity,ChromiumFingerprintStore.State current,JSONObject receipt,boolean observing,
      FingerprintEnvironmentPolicy.AuditReport audit,Callback callback){
    show(activity,current,receipt,observing,audit,false,callback);
  }

  static void show(Activity activity,ChromiumFingerprintStore.State current,JSONObject receipt,boolean observing,
      FingerprintEnvironmentPolicy.AuditReport audit,boolean hasLiveReport,Callback callback){
    if(activity.isFinishing()||activity.isDestroyed())return;
    final ChromiumFingerprintSpec selected;
    try{selected=ChromiumFingerprintSpec.from(current.spec());}
    catch(Exception unavailable){ReferenceUi.message(activity,"Chromium 指纹设置","配置暂时无法读取，原配置已保留。");return;}
    int dp=DesignUi.dp(activity,1);
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(activity,"Chromium 指纹设置")
        .subtitle(Profiles.display(activity,current.identity.slot)+" · 配置版本 "+current.revision)
        .asSheet();
    LinearLayout form=dialog.body;

    if(audit!=null){
      String bannerTitle=audit.summary==null?"":audit.summary;
      String bannerLead="";
      int midDot=bannerTitle.indexOf('·');
      if(midDot>0){
        bannerLead=bannerTitle.substring(midDot+1).trim();
        bannerTitle=bannerTitle.substring(0,midDot).trim();
      }
      StringBuilder issueBody=new StringBuilder();
      if(!bannerLead.isEmpty())issueBody.append(bannerLead).append("\n");
      if(audit.issues.isEmpty()){
        issueBody.append("出口地区、时区、语言、硬件并发与页内隐身防护高度一致，未发现明显穿帮项。");
      }else{
        for(int i=0;i<audit.issues.size();i++){
          FingerprintEnvironmentPolicy.AuditIssue item=audit.issues.get(i);
          if(i>0)issueBody.append("\n");
          issueBody.append("warn".equals(item.severity)?"• 风险：":"• 提示：").append(item.title).append(" — ").append(item.detail);
        }
      }
      boolean strong=audit.score>=85&&audit.aligned;
      form.addView(ReferenceUi.modalBanner(activity,strong?"check":"shield",bannerTitle,issueBody.toString(),strong),
          new LinearLayout.LayoutParams(-1,-2));
      if(audit.needsExitAlignment){
        Button alignBtn=ReferenceUi.button(activity,"一键对齐出口时区与语言",true,()->{
          JSONObject aligned=current.spec();
          try{
            aligned.put("timezoneMode",FingerprintEnvironmentPolicy.MODE_AUTO);
            aligned.put("localeMode",FingerprintEnvironmentPolicy.MODE_AUTO);
            aligned.put("hardwareMode",FingerprintEnvironmentPolicy.MODE_AUTO);
            ChromiumFingerprintSpec.from(aligned);
          }catch(Exception invalid){return;}
          confirm(activity,dialog,"一键对齐出口地区？","将自动启用“时区与语言跟随出口 IP”及“按环境硬件并发”，并重新加载此环境全部标签页。",()->callback.save(aligned,false));
        });
        ReferenceUi.stylePill(alignBtn,true,false);
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,-2);
        ap.topMargin=dp*10;
        form.addView(alignBtn,ap);
      }
    }

    // Compact 1-row Horology telemetry strip inside unified elevated card frame
    LinearLayout stripCard=ReferenceUi.modalGroup(activity);
    LinearLayout telemetryStrip=buildCompactTelemetryStrip(activity,receipt,selected);
    LinearLayout.LayoutParams stripInnerLp=new LinearLayout.LayoutParams(-1,-2);
    stripInnerLp.setMargins(dp*10,dp*10,dp*10,dp*10);
    stripCard.addView(telemetryStrip,stripInnerLp);
    LinearLayout.LayoutParams scLp=new LinearLayout.LayoutParams(-1,-2);
    scLp.topMargin=dp*10;
    form.addView(stripCard,scLp);

    // Prepare draft option catalogs and selection indices
    final String[] displayLabs={"手机版","电脑版（去触摸点与桌面 DPR）"};
    final int[] displayIdx={selected.desktop()?1:0};

    final List<String> dpVals=new ArrayList<>();
    final List<String> dpLabs=new ArrayList<>();
    dpVals.add(DeviceProfileCatalog.PROFILE_AUTO);
    dpLabs.add("按环境自动分配真实机型（推荐）");
    dpVals.add(DeviceProfileCatalog.PROFILE_GENERIC);
    dpLabs.add("通用标准画像");
    for(DeviceProfileCatalog.Profile p:DeviceProfileCatalog.MOBILE_PROFILES){
      dpVals.add(p.id);dpLabs.add("手机 · "+p.label);
    }
    for(DeviceProfileCatalog.Profile p:DeviceProfileCatalog.DESKTOP_PROFILES){
      dpVals.add(p.id);dpLabs.add("桌面 · "+p.label);
    }
    final int[] dpIdx={indexOrAppend(dpVals,dpLabs,selected.deviceProfile,"自定义 · "+selected.deviceProfile)};

    final List<String> tzVals=new ArrayList<>(Arrays.asList(TZ_VALUES));
    final List<String> tzLabs=new ArrayList<>(Arrays.asList(TZ_LABELS));
    final int[] tzIdx={indexOrAppend(tzVals,tzLabs,selected.timezoneMode,"自定义 · "+selected.timezoneMode)};

    final List<String> locVals=new ArrayList<>();
    final List<String> locLabs=new ArrayList<>();
    locVals.add(FingerprintEnvironmentPolicy.MODE_APP);
    locLabs.add("跟随应用语言（默认：中文随应用，其余英文）");
    locVals.add(FingerprintEnvironmentPolicy.MODE_AUTO);
    locLabs.add("跟随出口 IP（防关联）");
    locVals.add(FingerprintEnvironmentPolicy.MODE_SYSTEM);
    locLabs.add("跟随手机系统");
    for(FingerprintEnvironmentPolicy.LanguagePreset p:FingerprintEnvironmentPolicy.LANGUAGE_PRESETS){
      locVals.add(p.code);
      locLabs.add(p.label);
    }
    final int[] locIdx={indexOrAppend(locVals,locLabs,selected.localeMode,"自定义 · "+selected.localeMode.replace(","," > "))};

    final int[] hwIdx={indexOf(HW_VALUES,selected.hardwareMode,0)};
    final List<String> memVals=new ArrayList<>(Arrays.asList(MEM_VALUES));
    final List<String> memLabs=new ArrayList<>(Arrays.asList(MEM_LABELS));
    final int[] memIdx={indexOrAppend(memVals,memLabs,selected.deviceMemoryMode,selected.deviceMemoryMode+" GB")};
    final List<String> resVals=new ArrayList<>(Arrays.asList(RES_VALUES));
    final List<String> resLabs=new ArrayList<>(Arrays.asList(RES_LABELS));
    final int[] resIdx={indexOrAppend(resVals,resLabs,selected.resolutionMode,selected.resolutionMode)};
    final int[] dntIdx={indexOf(DNT_VALUES,selected.doNotTrackMode,0)};

    final List<String> geoVals=new ArrayList<>(Arrays.asList(
        FingerprintEnvironmentPolicy.GEO_AUTO,
        FingerprintEnvironmentPolicy.GEO_BLOCK,
        FingerprintEnvironmentPolicy.GEO_SYSTEM,
        "custom:35.6762,139.6503",
        "custom:37.7749,-122.4194",
        "custom:40.7128,-74.0060",
        "custom:51.5074,-0.1278",
        "custom:1.3521,103.8198",
        "custom:22.3193,114.1694"));
    final List<String> geoLabs=new ArrayList<>(Arrays.asList(
        "自动跟随出口 IP 城市坐标（推荐）",
        "静默拒绝网页读取位置（零 GPS 泄露）",
        "跟随系统按次弹窗授权",
        "固定 · 东京 (35.6762, 139.6503)",
        "固定 · 旧金山 (37.7749, -122.4194)",
        "固定 · 纽约 (40.7128, -74.0060)",
        "固定 · 伦敦 (51.5074, -0.1278)",
        "固定 · 新加坡 (1.3521, 103.8198)",
        "固定 · 香港 (22.3193, 114.1694)"));
    final int[] geoIdx={indexOrAppend(geoVals,geoLabs,selected.geolocationMode,"自定义 · "+selected.geolocationMode.replace("custom:",""))};
    final String[] customGeoOverride={FingerprintEnvironmentPolicy.isCustomGeolocationMode(selected.geolocationMode)?selected.geolocationMode:""};

    final int[] webglIdx={indexOf(WEBGL_VALUES,selected.webglMode,0)};
    final int[] webrtcIdx={indexOf(WEBRTC_VALUES,selected.webrtcMode,0)};
    final String[] workerLabs={"允许 · 保持网站兼容","限制新建 Worker 与后台联网"};
    final int[] workerIdx={selected.restrictWorkers()?1:0};
    final String[] protLabs={"保护模式 · 完整隐身与校验","兼容模式 · 允许降级继续加载"};
    final int[] protIdx={selected.protectedMode()?0:1};

    // Section 1: Device & Locale Profile (distinct icons, muted defaults vs cobalt custom overrides)
    ReferenceUi.modalSection(form,"设备与地区画像");
    LinearLayout profileGroup=ReferenceUi.modalGroup(activity);
    final ReferenceControls.SelectorRow[] displayRow={null};
    displayRow[0]=ReferenceUi.modalSelectorRow(profileGroup,displayIdx[0]==1?"desktop":"phone","网页显示模式",displayLabs[displayIdx[0]],displayIdx[0]==1,()->
        showChoiceSheet(activity,"网页显示模式",Arrays.asList(displayLabs),displayIdx[0],picked->{
          displayIdx[0]=picked;displayRow[0].setValue(displayLabs[picked],picked==1);
        }));
    final ReferenceControls.SelectorRow[] deviceRow={null};
    deviceRow[0]=ReferenceUi.modalSelectorRow(profileGroup,"window","设备机型画像",dpLabs.get(dpIdx[0]),dpIdx[0]!=0,()->
        showChoiceSheet(activity,"设备机型画像（UA-CH / GPU / 核数联动）",dpLabs,dpIdx[0],picked->{
          dpIdx[0]=picked;deviceRow[0].setValue(dpLabs.get(picked),picked!=0);
        }));
    final ReferenceControls.SelectorRow[] tzRow={null};
    tzRow[0]=ReferenceUi.modalSelectorRow(profileGroup,"globe","时区策略（原生 CDP）",tzLabs.get(tzIdx[0]),tzIdx[0]!=0,()->
        showChoiceSheet(activity,"时区策略",tzLabs,tzIdx[0],picked->{
          tzIdx[0]=picked;tzRow[0].setValue(tzLabs.get(picked),picked!=0);
        }));
    final ReferenceControls.SelectorRow[] locRow={null};
    locRow[0]=ReferenceUi.modalSelectorRow(profileGroup,"language","语言与 Accept-Language",locLabs.get(locIdx[0]),locIdx[0]!=0,()->
        showChoiceSheet(activity,"语言与 Accept-Language",locLabs,locIdx[0],picked->{
          locIdx[0]=picked;locRow[0].setValue(locLabs.get(picked),picked!=0);
        },"自定义多语言优先级列表",()->{dialog.dismiss();callback.openLanguageSheet();}));
    final ReferenceControls.SelectorRow[] hwRow={null};
    hwRow[0]=ReferenceUi.modalSelectorRow(profileGroup,"cpu","硬件并发数（CPU 核数）",HW_LABELS[hwIdx[0]],hwIdx[0]!=0,()->
        showChoiceSheet(activity,"硬件并发数",Arrays.asList(HW_LABELS),hwIdx[0],picked->{
          hwIdx[0]=picked;hwRow[0].setValue(HW_LABELS[picked],picked!=0);
        }));
    final ReferenceControls.SelectorRow[] memRow={null};
    memRow[0]=ReferenceUi.modalSelectorRow(profileGroup,"cpu","设备内存（deviceMemory）",memLabs.get(memIdx[0]),memIdx[0]!=0,()->
        showChoiceSheet(activity,"设备内存",memLabs,memIdx[0],picked->{
          memIdx[0]=picked;memRow[0].setValue(memLabs.get(picked),picked!=0);
        }));
    final ReferenceControls.SelectorRow[] resRow={null};
    resRow[0]=ReferenceUi.modalSelectorRow(profileGroup,"desktop","桌面屏幕分辨率",resLabs.get(resIdx[0]),resIdx[0]!=0,()->
        showChoiceSheet(activity,"桌面屏幕分辨率（电脑版生效）",resLabs,resIdx[0],picked->{
          resIdx[0]=picked;resRow[0].setValue(resLabs.get(picked),picked!=0);
        }));
    final ReferenceControls.SelectorRow[] geoRow={null};
    geoRow[0]=ReferenceUi.modalSelectorRow(profileGroup,"pin","地理位置策略（CDP + JS）",geoLabs.get(geoIdx[0]),geoIdx[0]!=0,()->
        showChoiceSheet(activity,"地理位置策略",geoLabs,geoIdx[0],picked->{
          geoIdx[0]=picked;geoRow[0].setValue(geoLabs.get(picked),picked!=0);
        },"输入自定义经纬度坐标",()->showCustomGeoDialog(activity,customGeoOverride[0],picked->{
          customGeoOverride[0]=picked;
          int idx=indexOrAppend(geoVals,geoLabs,picked,"自定义 · "+picked.replace("custom:",""));
          geoIdx[0]=idx;
          geoRow[0].setValue(geoLabs.get(idx),idx!=0);
        })));
    form.addView(profileGroup,new LinearLayout.LayoutParams(-1,-2));

    // Section 2: Rendering & Network Stealth (unified left icon alignment across selectors + switches!)
    ReferenceUi.modalSection(form,"渲染与网络隐身");
    LinearLayout stealthGroup=ReferenceUi.modalGroup(activity);
    final ReferenceControls.SelectorRow[] webglRow={null};
    webglRow[0]=ReferenceUi.modalSelectorRow(stealthGroup,"image","WebGL 显卡指纹策略",WEBGL_LABELS[webglIdx[0]],webglIdx[0]!=0,()->
        showChoiceSheet(activity,"WebGL 显卡指纹策略",Arrays.asList(WEBGL_LABELS),webglIdx[0],picked->{
          webglIdx[0]=picked;webglRow[0].setValue(WEBGL_LABELS[picked],picked!=0);
        }));
    final ReferenceControls.SelectorRow[] webrtcRow={null};
    webrtcRow[0]=ReferenceUi.modalSelectorRow(stealthGroup,"globe","WebRTC 网络策略",WEBRTC_LABELS[webrtcIdx[0]],webrtcIdx[0]!=0,()->
        showChoiceSheet(activity,"WebRTC 网络策略",Arrays.asList(WEBRTC_LABELS),webrtcIdx[0],picked->{
          webrtcIdx[0]=picked;webrtcRow[0].setValue(WEBRTC_LABELS[picked],picked!=0);
        }));
    CompoundButton canvas=ReferenceUi.modalSwitchRow(stealthGroup,"shield","Canvas / Offscreen 画布保护",selected.canvas);
    CompoundButton audio=ReferenceUi.modalSwitchRow(stealthGroup,"audio","音频指纹保护（Audio / Analyser）",selected.audio);
    CompoundButton clientRects=ReferenceUi.modalSwitchRow(stealthGroup,"grid","ClientRects 亚像素微扰保护",selected.clientRects);
    CompoundButton thirdPartyCookies=ReferenceUi.modalSwitchRow(stealthGroup,"filter","屏蔽第三方 Cookie 跨站跟踪",selected.blockThirdPartyCookies);
    final ReferenceControls.SelectorRow[] dntRow={null};
    dntRow[0]=ReferenceUi.modalSelectorRow(stealthGroup,"shield","Do Not Track (DNT)",DNT_LABELS[dntIdx[0]],dntIdx[0]!=0,()->
        showChoiceSheet(activity,"Do Not Track",Arrays.asList(DNT_LABELS),dntIdx[0],picked->{
          dntIdx[0]=picked;dntRow[0].setValue(DNT_LABELS[picked],picked!=0);
        }));
    form.addView(stealthGroup,new LinearLayout.LayoutParams(-1,-2));

    // Section 3: Engine & Worker Policy
    ReferenceUi.modalSection(form,"内核与 Worker 策略");
    LinearLayout engineGroup=ReferenceUi.modalGroup(activity);
    final ReferenceControls.SelectorRow[] workerRow={null};
    workerRow[0]=ReferenceUi.modalSelectorRow(engineGroup,"cpu","Worker 与网站后台联网",workerLabs[workerIdx[0]],workerIdx[0]!=0,()->
        showChoiceSheet(activity,"Worker 与网站后台联网",Arrays.asList(workerLabs),workerIdx[0],picked->{
          workerIdx[0]=picked;workerRow[0].setValue(workerLabs[picked],picked!=0);
        }));
    final ReferenceControls.SelectorRow[] protRow={null};
    protRow[0]=ReferenceUi.modalSelectorRow(engineGroup,"settings","内核兼容策略",protLabs[protIdx[0]],protIdx[0]!=0,()->
        showChoiceSheet(activity,"内核兼容策略",Arrays.asList(protLabs),protIdx[0],picked->{
          protIdx[0]=picked;protRow[0].setValue(protLabs[picked],picked!=0);
        }));
    form.addView(engineGroup,new LinearLayout.LayoutParams(-1,-2));

    // Section 4: Diagnostics & Seed Rotation
    ReferenceUi.modalSection(form,"实时自检与维护");
    LinearLayout diagGroup=ReferenceUi.modalGroup(activity);
    Button observeRow=ReferenceUi.modalRowAction(diagGroup,"shield",
        observing?"当前页面正在自检…":"自检当前页面（生成实时报告）",false,()->{
          if(observing)return;
          dialog.dismiss();callback.observe();
        });
    observeRow.setEnabled(!observing);
    if(observing)observeRow.setAlpha(0.55f);
    if(hasLiveReport){
      ReferenceUi.modalRowAction(diagGroup,"file","查看上次实时检测报告",false,()->{dialog.dismiss();callback.viewLastReport();});
    }
    ReferenceUi.modalRowAction(diagGroup,"info","保护范围与确认状态",false,()->ReferenceUi.message(activity,"Chromium 保护范围",details(receipt)));
    ReferenceUi.modalRowAction(diagGroup,"refresh","更换此环境的保护种子",false,()->confirm(activity,dialog,
        "更换保护种子？","此环境所有 Chromium 标签页将重新加载，未提交的网页内容可能丢失。新的种子会改变后续网页的 Canvas/WebGL/Audio/硬件画像；登录数据会保留。",()->callback.save(current.spec(),true)));
    form.addView(diagGroup,new LinearLayout.LayoutParams(-1,-2));

    ReferenceUi.modalFooterNote(form,"所有注入函数均自动启用原生 Function.prototype.toString 隐身伪装；同源/Blob Worker 已自动补注轻量指纹补丁；TLS / HTTP2 复用内置原生 Chromium 158 协议栈。");

    dialog.buttons("关闭",dialog::dismiss,"保存并重新加载",()->{
      String selWebgl=WEBGL_VALUES[webglIdx[0]];
      String selWebrtc=WEBRTC_VALUES[webrtcIdx[0]];
      JSONObject specification=J.obj(
          "schema",1,
          "engine","chromium",
          "display",displayIdx[0]==1?"desktop":"mobile",
          "protection",protIdx[0]==0?"protected":"compatibility",
          "canvas",canvas.isChecked(),
          "webgl",!FingerprintEnvironmentPolicy.WEBGL_OFF.equals(selWebgl),
          "webglMode",selWebgl,
          "audio",audio.isChecked(),
          "webrtc",FingerprintEnvironmentPolicy.WEBRTC_BLOCK.equals(selWebrtc),
          "webrtcMode",selWebrtc,
          "clientRects",clientRects.isChecked(),
          "blockThirdPartyCookies",thirdPartyCookies.isChecked(),
          "deviceProfile",dpVals.get(dpIdx[0]),
          "timezoneMode",tzVals.get(tzIdx[0]),
          "localeMode",locVals.get(locIdx[0]),
          "hardwareMode",HW_VALUES[hwIdx[0]],
          "deviceMemoryMode",memVals.get(memIdx[0]),
          "resolutionMode",resVals.get(resIdx[0]),
          "doNotTrackMode",DNT_VALUES[dntIdx[0]],
          "geolocationMode",geoVals.get(geoIdx[0]),
          "workers",workerIdx[0]==1?"restrict":"allow");
      try{ChromiumFingerprintSpec.from(specification);}
      catch(Exception invalid){ReferenceUi.message(activity,"配置无法保存","请选择有效的 Chromium 指纹配置。");return;}
      confirm(activity,dialog,"应用指纹设置？","此环境所有 Chromium 标签页将重新加载，未提交的网页内容可能丢失。",()->callback.save(specification,false));
    });
    dialog.show();
    ReferenceUi.staggerReveal(form,20,110);
  }

  private static LinearLayout buildCompactTelemetryStrip(Activity activity,JSONObject receipt,ChromiumFingerprintSpec spec){
    JSONObject rows=fields(receipt);
    JSONObject nativeSetup=rows.optJSONObject("nativeSetup");
    JSONObject nativeVal=nativeSetup==null?null:nativeSetup.optJSONObject("value");
    JSONObject eff=nativeVal==null?null:nativeVal.optJSONObject("effectiveEnvironment");
    JSONObject selfTest=rows.optJSONObject("pageSelfTest");
    JSONObject selfVal=selfTest==null?null:selfTest.optJSONObject("value");
    JSONObject pageEnv=selfVal==null?null:selfVal.optJSONObject("environment");
    String dpLabel=eff==null?"":eff.optString("deviceProfileLabel");
    if(dpLabel.isEmpty())dpLabel=spec.desktop()?"桌面自动":"手机自动";
    else if(dpLabel.contains("·"))dpLabel=dpLabel.substring(0,dpLabel.indexOf('·')).trim();
    String tz=pageEnv!=null&&!pageEnv.optString("timezone").isEmpty()?pageEnv.optString("timezone"):(eff==null?"":eff.optString("timezone"));
    if(tz.isEmpty())tz=FingerprintEnvironmentPolicy.MODE_AUTO.equals(spec.timezoneMode)?"跟随出口":"跟随系统";
    else if(tz.contains("/"))tz=tz.substring(tz.lastIndexOf('/')+1);
    int cores=pageEnv!=null&&pageEnv.optInt("hardwareConcurrency")>0?pageEnv.optInt("hardwareConcurrency"):(eff==null?0:eff.optInt("hardwareConcurrency"));
    String cpuStr=cores>0?(cores+" 核"):(FingerprintEnvironmentPolicy.MODE_AUTO.equals(spec.hardwareMode)?"按环境":"真机");
    return ReferenceUi.specStrip(activity,new String[][]{
        {"当前画像",dpLabel},
        {"生效时区",tz},
        {"CPU 并发",cpuStr}
    });
  }

  static void showChoiceSheet(Activity activity,String title,List<String> labels,int selected,java.util.function.IntConsumer onPicked){
    showChoiceSheet(activity,title,labels,selected,onPicked,null,null);
  }

  static void showChoiceSheet(Activity activity,String title,List<String> labels,int selected,java.util.function.IntConsumer onPicked,String extraLabel,Runnable extraAction){
    if(activity==null||activity.isFinishing()||activity.isDestroyed())return;
    ReferenceUi.Modal picker=new ReferenceUi.Modal(activity,title).asSheet();
    LinearLayout group=ReferenceUi.modalGroup(activity);
    for(int i=0;i<labels.size();i++){
      final int idx=i;
      ReferenceUi.modalChoice(group,labels.get(i),"",idx==selected,()->{
        picker.dismiss();
        if(onPicked!=null)onPicked.accept(idx);
      });
    }
    picker.body.addView(group,new LinearLayout.LayoutParams(-1,-2));
    if(extraLabel!=null&&!extraLabel.isEmpty()&&extraAction!=null){
      LinearLayout extraCard=ReferenceUi.modalActionCard(activity);
      ReferenceUi.modalRowAction(extraCard,"new",extraLabel,false,()->{picker.dismiss();extraAction.run();});
      LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(-1,-2);
      ep.topMargin=DesignUi.dp(activity,10);
      picker.body.addView(extraCard,ep);
    }
    picker.show();
    ReferenceUi.staggerReveal(group,14,110);
  }

  /** Renders the WYSIWYG structured live fingerprint diagnostic report modal with green/amber/red verdicts vs exit IP. */
  static void showLiveReport(Activity activity,String envName,FingerprintLiveReport.Report report,Runnable retest,Runnable alignExit){
    if(activity==null||activity.isFinishing()||activity.isDestroyed()||report==null)return;
    String caption=(envName==null||envName.isEmpty()?"当前环境":envName)
        +(report.pageUrl.isEmpty()?"":" · "+report.pageUrl);
    ReferenceUi.Modal modal=new ReferenceUi.Modal(activity,"指纹实时检测报告").subtitle(caption).asSheet();
    LinearLayout body=modal.body;
    int dp=DesignUi.dp(activity,1);

    boolean allGood=report.failCount==0&&report.score>=85;
    String bannerTitle="实时评分 "+report.score+"/100 · "+report.headline;
    String bannerBody=report.exitSummary+"\n通过 "+report.passCount+" 项 · 注意 "+report.warnCount+" 项 · 不一致 "+report.failCount+" 项";
    body.addView(ReferenceUi.modalBanner(activity,allGood?"check":"shield",bannerTitle,bannerBody,allGood),
        new LinearLayout.LayoutParams(-1,-2));

    if(report.exitMismatch&&alignExit!=null){
      Button alignBtn=ReferenceUi.button(activity,"一键对齐出口并重新加载",true,()->{
        modal.dismiss();alignExit.run();
      });
      ReferenceUi.stylePill(alignBtn,true,false);
      LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,-2);
      ap.topMargin=dp*10;
      body.addView(alignBtn,ap);
    }

    LinearLayout card=ReferenceUi.modalGroup(activity);
    LinearLayout.LayoutParams cardLp=new LinearLayout.LayoutParams(-1,-2);
    cardLp.topMargin=dp*12;
    for(int i=0;i<report.items.size();i++){
      if(i>0)card.addView(ReferenceUi.modalDivider(activity,14));
      FingerprintLiveReport.Item item=report.items.get(i);
      LinearLayout row=DesignUi.column(activity);
      row.setPadding(dp*14,dp*11,dp*14,dp*11);

      LinearLayout head=DesignUi.row(activity);
      head.setGravity(Gravity.CENTER_VERTICAL);
      TextView lbl=ReferenceUi.crisp(ReferenceUi.workspaceText(activity,item.label,13,ReferenceUi.inkPrimary(),true));
      lbl.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
      head.addView(lbl,new LinearLayout.LayoutParams(0,-2,1));

      boolean isPass=FingerprintLiveReport.PASS.equals(item.verdict);
      boolean isWarn=FingerprintLiveReport.WARN.equals(item.verdict);
      int badgeInk=isPass?ReferenceUi.tone(0xff047857,0xff34d399)
          :isWarn?ReferenceUi.tone(0xffb45309,0xfffbbf24)
          :ReferenceUi.tone(0xffb91c1c,0xfff87171);
      int badgeBg=isPass?ReferenceUi.tone(0x1810b981,0x2810b981)
          :isWarn?ReferenceUi.tone(0x1af59e0b,0x2af59e0b)
          :ReferenceUi.tone(0x1aef4444,0x2aef4444);
      TextView badge=ReferenceUi.crisp(ReferenceUi.workspaceText(activity,item.badgeText,11,badgeInk,true));
      badge.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
      badge.setPadding(dp*8,dp*2,dp*8,dp*2);
      badge.setBackground(ReferenceUi.surface(activity,badgeBg,999,Color.TRANSPARENT));
      LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,-2);bp.setMarginStart(dp*8);
      head.addView(badge,bp);
      row.addView(head,new LinearLayout.LayoutParams(-1,-2));

      TextView obs=ReferenceUi.tabular(ReferenceUi.workspaceText(activity,item.observed,12,ReferenceUi.inkPrimary(),false));
      obs.setTextIsSelectable(true);
      obs.setPadding(0,dp*5,0,0);
      row.addView(obs,new LinearLayout.LayoutParams(-1,-2));

      int noteColor=isPass?ReferenceUi.secondaryInk():badgeInk;
      TextView note=ReferenceUi.crisp(ReferenceUi.workspaceText(activity,item.note,11,noteColor,false));
      note.setPadding(0,dp*3,0,0);
      row.addView(note,new LinearLayout.LayoutParams(-1,-2));

      card.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
    body.addView(card,cardLp);
    ReferenceUi.modalFooterNote(body,"以上全部数值均直接读取自当前网页实时 JS / WebGL / Intl 运行环境（所见即所得），非静态配置回显。");

    modal.buttons("复制报告",()->{
      ClipboardManager cm=(ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);
      if(cm!=null)cm.setPrimaryClip(ClipData.newPlainText("Chromium 指纹实时检测报告",report.toPlainText()));
      ReferenceUi.hapticConfirm(modal.root);
      if(activity instanceof BrowserActivity)((BrowserActivity)activity).message("已复制指纹实时检测报告（已自动脱敏）");
      else Toast.makeText(activity,"已复制指纹实时检测报告",Toast.LENGTH_SHORT).show();
    },"重新检测",()->{
      ReferenceUi.hapticClick(modal.root);
      modal.dismiss();
      if(retest!=null)retest.run();
    });
    modal.show();
    ReferenceUi.staggerReveal(card,16,180);
  }

  private static int indexOf(String[] values,String target,int fallback){
    for(int i=0;i<values.length;i++)if(values[i].equals(target))return i;
    return fallback;
  }

  private static int indexOrAppend(List<String> values,List<String> labels,String target,String customLabel){
    for(int i=0;i<values.size();i++)if(values.get(i).equals(target))return i;
    if(target!=null&&!target.isEmpty()){
      values.add(target);
      labels.add(customLabel);
      return values.size()-1;
    }
    return 0;
  }

  private static void confirm(Activity activity,ReferenceUi.Modal owner,String title,String message,Runnable accepted){
    if(activity.isFinishing()||activity.isDestroyed()||!owner.isShowing())return;
    ReferenceUi.Modal ask=new ReferenceUi.Modal(activity,title).hideClose();
    ask.body.addView(ReferenceUi.modalWarning(activity,"refresh",title,message),new LinearLayout.LayoutParams(-1,-2));
    ask.buttons("取消",ask::dismiss,"重新加载",()->{
      ask.dismiss();
      if(activity.isFinishing()||activity.isDestroyed()||!owner.isShowing())return;
      owner.dismiss();
      accepted.run();
    });
    ask.show();
  }

  static String summary(JSONObject receipt){
    JSONObject fields=fields(receipt);int nativeCount=0,pageCount=0,requested=0,failed=0;
    java.util.Iterator<String> names=fields.keys();while(names.hasNext()){
      JSONObject row=fields.optJSONObject(names.next());if(row==null)continue;
      String state=row.optString("state");if("native-readback".equals(state))nativeCount++;
      else if("page-observed".equals(state))pageCount++;else if("requested".equals(state))requested++;else if("failed".equals(state))failed++;
    }
    if(fields.length()==0)return "配置已保存；尚无当前页面的确认记录。";
    return "原生设置回读 "+nativeCount+" 项 · 页面观测 "+pageCount+" 项"+(requested>0?" · 待观测 "+requested+" 项":"")+(failed>0?" · 失败 "+failed+" 项":"")+"。确认结果对应当前页面及本次运行。";
  }

  static String effectiveEnvironmentSummary(JSONObject receipt){
    JSONObject rows=fields(receipt);
    JSONObject nativeSetup=rows.optJSONObject("nativeSetup");
    JSONObject nativeVal=nativeSetup==null?null:nativeSetup.optJSONObject("value");
    JSONObject eff=nativeVal==null?null:nativeVal.optJSONObject("effectiveEnvironment");
    JSONObject selfTest=rows.optJSONObject("pageSelfTest");
    JSONObject selfVal=selfTest==null?null:selfTest.optJSONObject("value");
    JSONObject pageEnv=selfVal==null?null:selfVal.optJSONObject("environment");
    if(eff==null&&pageEnv==null)return "";
    String tz=pageEnv!=null&&!pageEnv.optString("timezone").isEmpty()?pageEnv.optString("timezone"):(eff==null?"":eff.optString("timezone"));
    String loc=pageEnv!=null&&!pageEnv.optString("locale").isEmpty()?pageEnv.optString("locale"):(eff==null?"":eff.optString("locale"));
    int cores=pageEnv!=null&&pageEnv.optInt("hardwareConcurrency")>0?pageEnv.optInt("hardwareConcurrency"):(eff==null?0:eff.optInt("hardwareConcurrency"));
    String renderer=eff==null?"":eff.optString("webglRenderer");
    String dpLabel=eff==null?"":eff.optString("deviceProfileLabel");
    boolean block3p=eff!=null&&eff.optBoolean("blockThirdPartyCookies");
    StringBuilder sb=new StringBuilder("当前生效环境：");
    if(!dpLabel.isEmpty())sb.append(dpLabel).append("\n");
    sb.append("时区 ").append(tz.isEmpty()?"系统默认":tz);
    sb.append(" · 语言 ").append(loc.isEmpty()?"系统默认":loc);
    if(cores>0)sb.append(" · CPU ").append(cores).append(" 核");
    String geoCoords=eff==null?"":eff.optString("geolocationCoords","");
    if(!geoCoords.isEmpty())sb.append(" · 定位 ").append(geoCoords);
    if(block3p)sb.append(" · 已屏蔽第三方 Cookie");
    if(!renderer.isEmpty())sb.append("\nWebGL 画像：").append(renderer);
    return sb.toString();
  }

  static void showCustomGeoDialog(Activity activity,String currentMode,java.util.function.Consumer<String> onSelected){
    if(activity==null||activity.isFinishing()||activity.isDestroyed())return;
    double[] cur=FingerprintEnvironmentPolicy.parseCustomGeolocation(currentMode);
    String latInit=cur!=null?String.format(Locale.US,"%.4f",cur[0]):"35.6762";
    String lonInit=cur!=null?String.format(Locale.US,"%.4f",cur[1]):"139.6503";
    ReferenceUi.Modal modal=new ReferenceUi.Modal(activity,"自定义地理位置坐标").asSheet();
    modal.note("输入固定纬度（-90 至 90）与经度（-180 至 180），保存指纹后通过 Chromium CDP 与 JS 同步生效。");
    LinearLayout card=ReferenceUi.modalGroup(activity);
    EditText latInput=ReferenceUi.modalInput(card,"纬度 Latitude",latInit,"例如：35.6762",true);
    latInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
    EditText lonInput=ReferenceUi.modalInput(card,"经度 Longitude",lonInit,"例如：139.6503");
    lonInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
    modal.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    TextView err=ReferenceUi.modalErrorBanner(modal.body);
    modal.buttons("取消",modal::dismiss,"确定",()->{
      try{
        double lat=Double.parseDouble(latInput.getText().toString().trim());
        double lon=Double.parseDouble(lonInput.getText().toString().trim());
        String formatted=FingerprintEnvironmentPolicy.formatCustomGeolocation(lat,lon);
        modal.dismiss();
        if(onSelected!=null)onSelected.accept(formatted);
      }catch(Exception bad){
        ReferenceUi.fieldError(latInput,err,"请输入有效经纬度（纬度 -90~90，经度 -180~180）。");
        modal.resize();
      }
    });
    modal.show();
  }

  static String workerSummary(JSONObject receipt){
    JSONObject rows=fields(receipt),network=rows.optJSONObject("workerNetwork"),page=rows.optJSONObject("workerCreation");
    JSONObject actual=network==null?null:network.optJSONObject("value");
    String nativeState="Service Worker 后续联网：尚无本次原生确认";
    if(actual!=null&&"native-readback".equals(network.optString("state"))&&actual.optBoolean("confirmed")&&actual.optBoolean("nativeReadbackObserved")&&actual.optBoolean("nativeSettingMatches")&&actual.opt("nativeBlockNetworkLoads") instanceof Boolean)
      nativeState="Service Worker 后续联网："+(actual.optBoolean("nativeBlockNetworkLoads")?"已阻止":"已允许")+"（原生回读）";
    String pageState="新建 Worker：尚无当前页面观测";
    if(page!=null){JSONObject value=page.optJSONObject("value");String state=page.optString("state");
      if(value!=null&&"restrict".equals(value.optString("mode"))&&"page-observed".equals(state))pageState="新建 Worker：当前页面守卫已观测，不包含已有 Worker 执行";
      else if("failed".equals(state))pageState="新建 Worker：当前页面守卫自检失败";
      else if(value!=null&&"allow".equals(value.optString("mode")))pageState="新建 Worker：允许；未请求页面创建限制";
    }
    return nativeState+"\n"+pageState;
  }

  private static JSONObject fields(JSONObject receipt){
    if(receipt==null)return new JSONObject();JSONObject fields=receipt.optJSONObject("fields");return fields==null?receipt:fields;
  }

  private static String details(JSONObject receipt){
    return summary(receipt)+"\n\n原生引擎能力（Chromium "+CefriumEngine.chromiumVersion()+" / Cefrium "+CefriumEngine.sdkVersion()+"）："
        +"\n• UA 与 Client Hints（UA-CH）、WebRTC 禁用非代理 UDP（DISABLE_NON_PROXIED_UDP）。"
        +"\n• 原生 CDP 时区覆写（Emulation.setTimezoneOverride）、地区语言覆写（Emulation.setLocaleOverride）与 HTTP Accept-Language 请求头同步。"
        +"\n• 原生 CDP 硬件并发数（Emulation.setHardwareConcurrencyOverride）；电脑版自动关闭触摸点暴露（maxTouchPoints=0）并使用桌面级 1x/2x DPR。"
        +"\n\n文档起始隐身防护："
        +"\n• 原生 Function.prototype.toString 隐身伪装，隐藏所有包装函数痕迹。"
        +"\n• Canvas 2D 与 OffscreenCanvas 读出/导出保护（自动豁免用户手动选择的图片上传管线）。"
        +"\n• WebGL 拟真 ANGLE 显卡画像 + readPixels 确定性微扰（或可选隐藏模式）。"
        +"\n• AudioBuffer（copyFromChannel + getChannelData）与 AnalyserNode 完整微扰；ClientRects 亚像素微扰。"
        +"\n• WebRTC 支持「代理兼容（仅走代理且支持语音）」与「完全禁用构造器」两档。"
        +"\n\n已知边界：Worker 线程内深度 JS 注入、AudioWorklet、系统字体枚举及 TLS/HTTP2 协议栈未做独立伪装（直接复用主流原生 Chromium 158 协议栈）。";
  }
}
