# ===== 78HAM ProGuard 规则 =====
# release 已开启 minifyEnabled；以下保留项缺失会导致运行时崩溃或功能静默失效。

# --- Gson 反射序列化：数据类字段名必须保留 ---
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes InnerClasses
-keepattributes EnclosingMethod

-keep class com.ham78.app.data.** { *; }
-keep class com.ham78.app.network.ApiClient$* { *; }
-keep class com.ham78.app.network.ServerConnection { *; }
-keep class com.ham78.app.network.MessageStore$TextMessage { *; }
-keep enum com.ham78.app.network.MessageStore$MessageType { *; }
-keep class com.ham78.app.network.LiveSpeaker { *; }
-keep class com.ham78.app.network.OnlineDevice { *; }
-keep class com.ham78.app.network.Nrl21Protocol$* { *; }

# Gson 泛型 TypeToken 依赖匿名内部类的泛型签名
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# --- Opus 编解码（纯 Java 实现，JNI 无关但反射/内部结构敏感）---
-keep class io.github.jaredmdobson.concentus.** { *; }
-dontwarn io.github.jaredmdobson.concentus.**

# --- OkHttp / Okio（CallMonitor 的 WebSocket）---
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**

# --- Tink / EncryptedSharedPreferences ---
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**

# --- 系统组件与回调（反射实例化的 Receiver/Service）---
-keep class com.ham78.app.service.** { *; }
-keep class com.ham78.app.ptt.** { *; }

# 保留行号，便于线上崩溃栈定位
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
