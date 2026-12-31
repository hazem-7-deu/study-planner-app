# The page talks to Java through @JavascriptInterface; R8 must not rename or strip those members.
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.hazem7deu.studyplanner.MainActivity { *; }
-keep class com.hazem7deu.studyplanner.MainActivity$Store { *; }
-keep class com.hazem7deu.studyplanner.MainActivity$NotifyBridge { *; }
-keep class com.hazem7deu.studyplanner.MainActivity$AppBridge { *; }
-keep class com.hazem7deu.studyplanner.AlarmReceiver { *; }
-keep class com.hazem7deu.studyplanner.BootReceiver { *; }
-dontwarn org.json.**
