@file:Suppress("UnstableApiUsage")

import org.gradle.configurationcache.extensions.capitalized
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.agp.app)
    alias(libs.plugins.kotlin)
}

val appVerName: String by rootProject
val buildWithGitSuffix: String by rootProject

fun String.execute(currentWorkingDir: File = file("./")): String {
    val byteOut = ByteArrayOutputStream()
    exec {
        workingDir = currentWorkingDir
        commandLine = split(' ')
        standardOutput = byteOut
    }
    return String(byteOut.toByteArray()).trim()
}

val gitCommitCount = "git rev-list HEAD --count".execute().toInt()
val gitCommitHash = "git rev-parse --verify --short HEAD".execute()

// Changes to discovery or its serialized model invalidate cached host method signatures.
val locatorRevision = MessageDigest.getInstance("SHA-256").apply {
    listOf(
        "src/main/java/me/kofua/qmhelper/QMPackage.kt",
        "src/main/java/me/kofua/qmhelper/host/HookInfoDiscovery.kt",
        "src/main/java/me/kofua/qmhelper/host/NativeSettingsDiscovery.kt",
        "src/main/java/me/kofua/qmhelper/host/OnDemandHookDiscovery.kt",
        "src/main/java/me/kofua/qmhelper/host/FeatureHookDiscovery.kt",
        "src/main/java/me/kofua/qmhelper/host/PromotionPlacements.kt",
        "src/main/java/me/kofua/qmhelper/data/hookinfo.kt",
        "src/main/java/me/kofua/qmhelper/utils/DexHelper.kt",
        "src/main/java/me/kofua/qmhelper/utils/HookInterceptors.kt",
        "src/main/java/me/kofua/qmhelper/utils/Reflection.kt",
        "proguard-rules.pro",
    ).forEach { path ->
        update(file(path).readText().replace("\r\n", "\n").toByteArray())
        update(0.toByte())
    }
    update(libs.dexkit.get().version.toString().toByteArray())
}.digest().joinToString("") { "%02x".format(it) }

val ciArtifact = providers.gradleProperty("ciArtifact").orNull
val packageSuffix = when (ciArtifact) {
    null -> ""
    "main" -> ".ci"
    "preview" -> ".ci.preview"
    else -> error("ciArtifact must be main or preview")
}

android {
    namespace = "me.kofua.qmhelper"
    compileSdk = 34
    buildToolsVersion = "34.0.0"

    defaultConfig {
        applicationId = "io.github.xiangfa_test.qmhelper$packageSuffix"
        manifestPlaceholders["moduleLabel"] = when (ciArtifact) {
            "main" -> "Q 音助手 CI"
            "preview" -> "Q 音助手 CI 预览"
            else -> "@string/app_name"
        }
        // libxposed API 102 只支持 Android 8.0+（LSPosed 更是 9+），minSdk 跟着提上来，
        // 顺带避免在 API 23 上误用 java.lang.reflect.Executable 这类 26+ 的 API
        minSdk = 26
        targetSdk = 34

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        versionCode = gitCommitCount
        versionName = appVerName
        buildConfigField("String", "HOOK_LOCATOR_REVISION", "\"$locatorRevision\"")

        if (buildWithGitSuffix.toBoolean())
            versionNameSuffix = ".r$gitCommitCount.$gitCommitHash"
    }

    signingConfigs {
        val keystoreFile = when (ciArtifact) {
            "main" -> rootProject.file("ci-keystore.properties").also {
                require(it.isFile) { "CI signing requires ci-keystore.properties" }
            }
            "preview" -> null
            else -> rootProject.file("keystore.properties")
        }
        if (keystoreFile?.isFile == true) {
            val prop = Properties().apply {
                keystoreFile.inputStream().use(this::load)
            }
            create("release").apply {
                if (ciArtifact == "main") storeType = "PKCS12"
                storeFile = rootProject.file(prop.getProperty("keystore.path"))
                storePassword = prop.getProperty("keystore.password")
                keyAlias = prop.getProperty("key.alias")
                keyPassword = prop.getProperty("key.password")
            }
        }
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        all {
            signingConfig = signingConfigs.run {
                find { it.name == "release" } ?: find { it.name == "debug" }
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles("proguard-rules.pro")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs = listOf(
            "-Xno-param-assertions",
            "-Xno-call-assertions",
            "-Xno-receiver-assertions",
            "-opt-in=kotlin.RequiresOptIn",
            "-opt-in=kotlin.contracts.ExperimentalContracts",
        )
    }

    packaging {
        resources {
            // META-INF/xposed/* 承载现代（libxposed）模块元数据：
            //   module.prop     —— 版本与目标 API
            //   java_init.list  —— 模块入口类（必须是 io.github.libxposed.api.XposedModule 的子类）
            //   scope.list      —— 作用域包名
            // 打包时绝对不能把这些排掉，否则框架根本不认这个模块。
            excludes += "/META-INF/*.version"
            excludes += "/META-INF/*.kotlin_module"
            excludes += "/META-INF/DEPENDENCIES"
            excludes += "/META-INF/LICENSE"
            excludes += "/META-INF/LICENSE.txt"
            excludes += "/META-INF/NOTICE"
            excludes += "/META-INF/NOTICE.txt"
            excludes += "/kotlin/**"
            excludes += "/*.txt"
            excludes += "/*.bin"
        }
        dex {
            useLegacyPackaging = true
        }
        jniLibs {
            // DexKit 的 libdexkit.so 由模块自己按绝对路径 dlopen（宿主进程里
            // System.loadLibrary 找不到模块 APK 的 so），所以必须按原名解压出来。
            useLegacyPackaging = true
        }
    }

    lint {
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests {
            // 纯 JVM 测试里 android.* 的方法返回默认值，避免 "not mocked" 直接抛异常
            isReturnDefaultValues = true
        }
    }

    dependenciesInfo {
        includeInApk = false
    }

    androidResources {
        additionalParameters += arrayOf("--allow-reserved-package-id", "--package-id", "0x33")
    }
}

afterEvaluate {
    android.applicationVariants.forEach { variant ->
        if (variant.name != "release") return@forEach
        val variantCapped = variant.name.capitalized()
        val packageTask = tasks["package$variantCapped"]

        task<Sync>("sync${variantCapped}Apk") {
            into(variant.name)
            from(packageTask.outputs) {
                include("*.apk")
                rename(".*\\.apk", "QMHelper-v${variant.versionName}.apk")
            }
        }.let { packageTask.finalizedBy(it) }
    }
}

configurations.all {
    exclude("org.jetbrains.kotlin", "kotlin-stdlib-jdk7")
    exclude("org.jetbrains.kotlin", "kotlin-stdlib-jdk8")
}

dependencies {
    compileOnly(libs.xposed.api)
    implementation(libs.kotlin.stdlib)
    implementation(libs.kotlin.coroutines.android)
    implementation(libs.kotlin.coroutines.jdk)
    implementation(libs.androidx.annotation)
    implementation(libs.dexkit)
    implementation(libs.dexmaker)
    testImplementation(libs.junit)
    // 单元测试里要能加载 utils/HookInterceptors.kt（它的签名引用了 libxposed 的接口）
    testImplementation(libs.xposed.api)
    testImplementation(libs.kxml2)
    testImplementation("org.json:json:20240303")
}