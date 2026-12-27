# PocketChat R8 / ProGuard rules
# Cefrium 0.22.0 + Chromium 158 consumer rules are merged automatically from cefrium-sdk-core.

# Preserve stack trace readability for field diagnostics while still shrinking/optimizing.
-keepattributes SourceFile,LineNumberTable

# SnakeYAML optional JavaBeans/desktop introspector classes are absent on Android;
# PocketChat only uses SafeConstructor + Composer + ParserImpl + StreamReader.
-dontwarn java.beans.**
-dontwarn org.yaml.snakeyaml.introspector.**
-dontwarn org.yaml.snakeyaml.constructor.CustomClassLoaderConstructor
# TypeDescription initializes its logger via Class.getPackage().getName().
# Keep it in a named package on Android, even when R8 repackages other classes.
-keep,allowshrinking,allowoptimization class org.yaml.snakeyaml.TypeDescription

# Direct JNI uses the class and method names exported by libpocket_core.
-keep class local.pocketchat.PocketRustCore { native <methods>; }

# Native instance entry points. Preserve the owner and all five descriptors
# independently of the AAR consumer rules (verified in ReleaseDexTest).
-keep class io.github.neoruaa.glasmio.glass.LiquidMenuNativeField { native <methods>; }

# Keep local.pocketchat component subclasses instantiated by Android framework / process isolation.
-keep public class local.pocketchat.PocketApplication { *; }
-keep public class local.pocketchat.** extends android.app.Activity { *; }
-keep public class local.pocketchat.** extends android.app.Service { *; }
-keep public class local.pocketchat.** extends android.content.ContentProvider { *; }
-keep public class local.pocketchat.** extends android.content.BroadcastReceiver { *; }

# These dynamic Chrome feature implementations are absent from Cefrium's
# monolithic Libre SDK. Their optional module lookup strings are not app code.
-dontwarn org.chromium.chrome.features.dev_ui.DevUiModule
-dontwarn org.chromium.chrome.browser.xr.scenecore.XrModule
-dontwarn org.chromium.chrome.browser.base.SplitChromeApplication
-dontwarn org.chromium.chrome.modules.on_demand.OnDemandModule
-dontwarn org.chromium.chrome.modules.stack_unwinder.StackUnwinderModule

# JNA + UniFFI rules for computer.iroh:iroh-android:2.0.0 (no bundled consumer-rules.pro).
-keep class com.sun.jna.** { *; }
-keep class * extends com.sun.jna.Structure { *; }
-keep class * extends com.sun.jna.Callback { *; }
-keep class * implements com.sun.jna.Library { *; }
-keep class * implements com.sun.jna.Callback { *; }
-keep class computer.iroh.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.platform.**
