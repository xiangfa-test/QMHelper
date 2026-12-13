-repackageclasses "qmhelper"

# 入口类名与 META-INF/xposed/java_init.list 保持一致。
-keep,allowoptimization class me.kofua.qmhelper.XposedInit {
    public <init>();
}
-dontwarn io.github.libxposed.annotation.**

# DexKit 的 AAR consumer rules 保留 JNI 方法和签名类型。

# HookInfo 的对象流依赖 DTO 类名、实例字段和枚举常量名。
-keep,allowoptimization,allowshrinking class me.kofua.qmhelper.data.** implements java.io.Serializable
-keepclassmembers,allowoptimization class me.kofua.qmhelper.data.** implements java.io.Serializable {
    !static !transient <fields>;
    static final long serialVersionUID;
}
-keepclassmembers,allowoptimization enum me.kofua.qmhelper.data.FeatureMethod {
    public static final <fields>;
    public static me.kofua.qmhelper.data.FeatureMethod[] values();
}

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