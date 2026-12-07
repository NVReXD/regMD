-dontshrink
-dontoptimize
-dontnote
-dontwarn **
-ignorewarnings

-keepattributes Signature,InnerClasses,EnclosingMethod,Record,RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations,RuntimeVisibleParameterAnnotations,RuntimeInvisibleParameterAnnotations,AnnotationDefault
-renamesourcefileattribute SourceFile
-allowaccessmodification
-overloadaggressively
-repackageclasses 'regmd.o'

# Keep Fabric mod entrypoints
-keep public class com.regmd.RegMdMod {
    public <init>();
    public void onInitialize();
}
-keep public class com.regmd.client.RegMdClient {
    public <init>();
    public void onInitializeClient();
}

# Keep Gson-serialized models and TypeTokens intact
-keep class * extends com.google.gson.reflect.TypeToken
-keepclassmembers class * extends com.google.gson.reflect.TypeToken { *; }

-keep class com.regmd.auth.AuthStorage$AccountRecord { *; }
-keep class com.regmd.auth.HwidBanStorage$HwidBanRecord { *; }
-keep class com.regmd.auth.SmurfAlertStorage$SmurfAlert { *; }
-keep class com.regmd.anticheat.AntiCheatStorage$ModDump { *; }
-keep class com.regmd.anticheat.AntiCheatStorage$SuspiciousAlert { *; }
-keep class com.regmd.network.ModListChunkPayload$ModEntry { *; }
-keep class com.regmd.admin.PlayerProfileStorage$PlayerProfile { *; }
-keep class com.regmd.client.ClientAuthConfig$ConfigData { *; }

# Keep Mixins and their shadowed/injected members intact
-keep class com.regmd.mixin.** { *; }
-keep class com.regmd.client.mixin.** { *; }

# Keep Minecraft Screen subclasses so Intermediary overrides (init, render, isPauseScreen) are never renamed
-keep class com.regmd.client.AdminDashboardScreen { *; }
-keep class com.regmd.client.AdminDashboardScreen$* { *; }
-keep class com.regmd.client.CheckNoticeScreen { *; }

# Preserve Intermediary-remapped interface methods (CustomPacketPayload.type -> method_56479)
-keepclassmembers class * {
    public *** method_56479();
}
