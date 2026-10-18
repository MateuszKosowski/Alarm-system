# Pushy creates SDK components and MQTT callbacks through reflection. Keep its
# names while allowing R8 to remove the logging calls below in release builds.
-keep,allowoptimization class me.pushy.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod

# The SDK contains an optional Firebase adapter. We disable FCM before SDK
# startup and do not ship that adapter's dependencies. These are the three
# optional missing types reported by R8, not a blanket suppression of errors.
-dontwarn com.google.firebase.messaging.FirebaseMessaging
-dontwarn com.google.firebase.messaging.FirebaseMessagingService
-dontwarn com.google.firebase.messaging.RemoteMessage

# The SDK logs registration tokens even with payload logging disabled. Never
# ship those logs in a release APK. Debug builds are only for local development.
-assumenosideeffects class me.pushy.sdk.util.PushyLogger {
    public static void d(...);
    public static void e(...);
}
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
}
