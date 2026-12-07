package local.pocketchat;

import java.util.*;
import org.json.*;

/** Requested Chromium controls; never an acknowledgement of page or worker coverage. */
final class ChromiumFingerprintSpec {
  static final int SCHEMA=1;
  static final Set<String> FIELDS=Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
      "schema","engine","display","protection","canvas","webgl","audio","webrtc","workers",
      "timezoneMode","localeMode","hardwareMode","webglMode","webrtcMode","clientRects",
      "deviceProfile","blockThirdPartyCookies","geolocationMode",
      "deviceMemoryMode","resolutionMode","doNotTrackMode")));
  final String display,protection,workers;
  final String timezoneMode,localeMode,hardwareMode,webglMode,webrtcMode,deviceProfile,geolocationMode;
  final String deviceMemoryMode,resolutionMode,doNotTrackMode;
  final boolean canvas,webgl,audio,webrtc,clientRects,blockThirdPartyCookies;

  private ChromiumFingerprintSpec(
      String display,String protection,boolean canvas,boolean webgl,boolean audio,boolean webrtc,String workers,
      String timezoneMode,String localeMode,String hardwareMode,String webglMode,String webrtcMode,boolean clientRects,
      String deviceProfile,boolean blockThirdPartyCookies,String geolocationMode,
      String deviceMemoryMode,String resolutionMode,String doNotTrackMode){
    this.display=display;this.protection=protection;this.canvas=canvas;this.webgl=webgl;this.audio=audio;this.webrtc=webrtc;this.workers=workers;
    this.timezoneMode=timezoneMode;this.localeMode=localeMode;this.hardwareMode=hardwareMode;
    this.webglMode=webglMode;this.webrtcMode=webrtcMode;this.clientRects=clientRects;
    this.deviceProfile=deviceProfile;this.blockThirdPartyCookies=blockThirdPartyCookies;
    this.geolocationMode=geolocationMode;
    this.deviceMemoryMode=deviceMemoryMode;this.resolutionMode=resolutionMode;this.doNotTrackMode=doNotTrackMode;
  }

  static ChromiumFingerprintSpec defaults(){return from(new JSONObject());}
  static ChromiumFingerprintSpec fromJSONObject(JSONObject value){return from(value);}

  static ChromiumFingerprintSpec from(JSONObject value){
    if(value==null)throw new IllegalArgumentException("Chromium 指纹配置不能为空");
    for(Iterator<String> keys=value.keys();keys.hasNext();)
      if(!FIELDS.contains(keys.next()))throw new IllegalArgumentException("当前 Chromium 不支持此指纹字段");
    Object schema=value.opt("schema");
    if(schema!=null&&(!(schema instanceof Integer||schema instanceof Long)||((Number)schema).longValue()!=SCHEMA))
      throw new IllegalArgumentException("不支持此 Chromium 指纹配置版本");
    String engine=string(value,"engine","chromium");
    String display=string(value,"display","mobile");
    String protection=string(value,"protection","protected");
    if(!"chromium".equals(engine))throw new IllegalArgumentException("此配置仅用于 Chromium 内核");
    if(!"mobile".equals(display)&&!"desktop".equals(display))throw new IllegalArgumentException("请选择 Chromium 手机版或请求桌面版");
    if(!"protected".equals(protection)&&!"compatibility".equals(protection))throw new IllegalArgumentException("请选择 Chromium 页面保护或兼容模式");
    String workers=string(value,"workers","allow");
    if(!"allow".equals(workers)&&!"restrict".equals(workers))throw new IllegalArgumentException("请选择允许 Worker 或限制新建与后台联网");
    boolean enabled="protected".equals(protection);
    boolean canvas=bool(value,"canvas",enabled);
    boolean audio=bool(value,"audio",enabled);
    boolean clientRects=bool(value,"clientRects",enabled);
    boolean blockThirdPartyCookies=bool(value,"blockThirdPartyCookies",false);

    boolean hasWebglMode=value.has("webglMode")&&!value.isNull("webglMode");
    boolean webgl=bool(value,"webgl",enabled);
    String webglMode;
    if(hasWebglMode){
      webglMode=string(value,"webglMode",FingerprintEnvironmentPolicy.WEBGL_REALISTIC);
      if(!FingerprintEnvironmentPolicy.WEBGL_REALISTIC.equals(webglMode)
          &&!FingerprintEnvironmentPolicy.WEBGL_HIDE.equals(webglMode)
          &&!FingerprintEnvironmentPolicy.WEBGL_OFF.equals(webglMode)){
        throw new IllegalArgumentException("无效的 WebGL 保护模式");
      }
      webgl=!FingerprintEnvironmentPolicy.WEBGL_OFF.equals(webglMode);
    }else{
      webglMode=webgl?FingerprintEnvironmentPolicy.WEBGL_REALISTIC:FingerprintEnvironmentPolicy.WEBGL_OFF;
    }

    boolean hasWebrtcMode=value.has("webrtcMode")&&!value.isNull("webrtcMode");
    boolean webrtc=bool(value,"webrtc",enabled);
    String webrtcMode;
    if(hasWebrtcMode){
      webrtcMode=string(value,"webrtcMode",FingerprintEnvironmentPolicy.WEBRTC_PROXY);
      if(!FingerprintEnvironmentPolicy.WEBRTC_PROXY.equals(webrtcMode)
          &&!FingerprintEnvironmentPolicy.WEBRTC_BLOCK.equals(webrtcMode)){
        throw new IllegalArgumentException("无效的 WebRTC 策略");
      }
      webrtc=FingerprintEnvironmentPolicy.WEBRTC_BLOCK.equals(webrtcMode);
    }else{
      webrtcMode=webrtc?FingerprintEnvironmentPolicy.WEBRTC_BLOCK:FingerprintEnvironmentPolicy.WEBRTC_PROXY;
    }

    String timezoneMode=string(value,"timezoneMode",enabled?FingerprintEnvironmentPolicy.MODE_AUTO:FingerprintEnvironmentPolicy.MODE_SYSTEM);
    if(!FingerprintEnvironmentPolicy.isValidTimezoneMode(timezoneMode))
      throw new IllegalArgumentException("无效的时区策略");
    String localeMode=string(value,"localeMode",FingerprintEnvironmentPolicy.MODE_APP);
    if(!FingerprintEnvironmentPolicy.isValidLocaleMode(localeMode))
      throw new IllegalArgumentException("无效的语言策略");
    if(FingerprintEnvironmentPolicy.isCustomLocaleMode(localeMode))
      localeMode=FingerprintEnvironmentPolicy.normalizeLocaleList(localeMode);
    String hardwareMode=string(value,"hardwareMode",enabled?FingerprintEnvironmentPolicy.MODE_AUTO:FingerprintEnvironmentPolicy.MODE_SYSTEM);
    if(!FingerprintEnvironmentPolicy.isValidHardwareMode(hardwareMode))
      throw new IllegalArgumentException("无效的硬件并发策略");
    String deviceProfile=string(value,"deviceProfile",DeviceProfileCatalog.PROFILE_AUTO);
    if(!DeviceProfileCatalog.isValidProfileId(deviceProfile))
      throw new IllegalArgumentException("无效的设备画像模板");
    String geolocationMode=string(value,"geolocationMode",enabled?FingerprintEnvironmentPolicy.GEO_AUTO:FingerprintEnvironmentPolicy.GEO_SYSTEM);
    if(!FingerprintEnvironmentPolicy.isValidGeolocationMode(geolocationMode))
      throw new IllegalArgumentException("无效的地理位置策略");
    geolocationMode=FingerprintEnvironmentPolicy.normalizeGeolocationMode(geolocationMode);

    String deviceMemoryMode=string(value,"deviceMemoryMode",enabled?FingerprintEnvironmentPolicy.MODE_AUTO:FingerprintEnvironmentPolicy.MODE_SYSTEM);
    if(!FingerprintEnvironmentPolicy.isValidDeviceMemoryMode(deviceMemoryMode))
      throw new IllegalArgumentException("无效的设备内存策略");
    String resolutionMode=string(value,"resolutionMode",FingerprintEnvironmentPolicy.MODE_AUTO).trim().toLowerCase(Locale.ROOT);
    if(!FingerprintEnvironmentPolicy.isValidResolutionMode(resolutionMode))
      throw new IllegalArgumentException("无效的屏幕分辨率策略");
    String doNotTrackMode=string(value,"doNotTrackMode",enabled?FingerprintEnvironmentPolicy.DNT_OFF:FingerprintEnvironmentPolicy.DNT_SYSTEM);
    if(!FingerprintEnvironmentPolicy.isValidDoNotTrackMode(doNotTrackMode))
      throw new IllegalArgumentException("无效的 Do Not Track 策略");

    return new ChromiumFingerprintSpec(
        display,protection,canvas,webgl,audio,webrtc,workers,
        timezoneMode,localeMode,hardwareMode,webglMode,webrtcMode,clientRects,
        deviceProfile,blockThirdPartyCookies,geolocationMode,
        deviceMemoryMode,resolutionMode,doNotTrackMode);
  }

  static String string(JSONObject value,String name,String fallback){
    Object selected=value.opt(name);
    if(selected==null&&!value.has(name))return fallback;
    if(!(selected instanceof String))throw new IllegalArgumentException("Chromium "+name+" 必须是文字");
    return (String)selected;
  }

  static boolean bool(JSONObject value,String name,boolean fallback){
    Object selected=value.opt(name);
    if(selected==null&&!value.has(name))return fallback;
    if(!(selected instanceof Boolean))throw new IllegalArgumentException("Chromium "+name+" 必须是开关");
    return (Boolean)selected;
  }

  boolean desktop(){return "desktop".equals(display);}
  boolean protectedMode(){return "protected".equals(protection);}
  boolean restrictWorkers(){return "restrict".equals(workers);}
  boolean webrtcBlocked(){return FingerprintEnvironmentPolicy.WEBRTC_BLOCK.equals(webrtcMode);}
  boolean scriptsRequired(){return protectedMode()||canvas||webgl||audio||webrtc||clientRects||restrictWorkers();}

  JSONObject json(){
    return J.obj(
        "schema",SCHEMA,
        "engine","chromium",
        "display",display,
        "protection",protection,
        "canvas",canvas,
        "webgl",webgl,
        "audio",audio,
        "webrtc",webrtc,
        "workers",workers,
        "timezoneMode",timezoneMode,
        "localeMode",localeMode,
        "hardwareMode",hardwareMode,
        "webglMode",webglMode,
        "webrtcMode",webrtcMode,
        "clientRects",clientRects,
        "deviceProfile",deviceProfile,
        "blockThirdPartyCookies",blockThirdPartyCookies,
        "geolocationMode",geolocationMode,
        "deviceMemoryMode",deviceMemoryMode,
        "resolutionMode",resolutionMode,
        "doNotTrackMode",doNotTrackMode);
  }
}
