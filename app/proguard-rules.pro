-repackageclasses "qmhelper"

# 模块入口：java_init.list 里写的是完整类名，混淆掉框架就找不到它了。
-keep class me.kofua.qmhelper.XposedInit {
    <init>();
}

# libxposed 是运行时由框架调用的，保留名字。
-keep class io.github.libxposed.api.** { *; }

# BaseHook 的默认诊断名称取自类名，保留名称以便用户识别。
-keepnames class me.kofua.qmhelper.hook.** implements me.kofua.qmhelper.hook.BaseHook

# DexKit 的 AAR consumer rules 保留 JNI 方法和签名类型。

# 注入进宿主进程后要按名字反射的数据模型（HookInfo 序列化）。
-keep class me.kofua.qmhelper.data.** { *; }

# DexMaker 在运行时生成代理类。保留代理构建器的类名，其余库代码由 R8 按引用裁剪。
-keepnames class com.android.dx.stock.ProxyBuilder
-dontwarn com.android.dx.**

# 注意：不能加 -overloadaggressively（dexmaker 的 super$xxx 桥接方法会被
# 重命名破坏），也不能依赖它解决 hook 签名冲突 —— libxposed 链式 hook 不需要。

-keepattributes RuntimeVisible*Annotations

-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void check*(...);
    public static void throw*(...);
}

-assumenosideeffects class java.util.Objects {
    public static ** requireNonNull(...);
}