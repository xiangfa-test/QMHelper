@file:Suppress("UnstableApiUsage")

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

val consentRevision = MessageDigest.getInstance("SHA-256")
    .digest(file("src/main/res/raw/disclaimer_zh_cn.md").readText().replace("\r\n", "\n").trim().toByteArray())
    .joinToString("") { "%02x".format(it) }

val gitCommitCount = "git rev-list HEAD --count".execute().toInt()
val gitCommitHash = "git rev-parse --verify --short HEAD".execute()
val testFeature = providers.gradleProperty("testFeature").orNull?.trim()?.also {
    require(it.matches(Regex("[A-Za-z][A-Za-z0-9]*"))) { "testFeature must be a short alphanumeric feature name" }
}

// Changes to discovery or its serialized model invalidate cached host method signatures.
val locatorRevision = MessageDigest.getInstance("SHA-256").apply {
    val discovery = fileTree("src/main/java/me/kofua/qmhelper/host") {
        include("*Discovery.kt")
    }.files.sortedBy { it.name }
    (discovery + files(
        "src/main/java/me/kofua/qmhelper/QMPackage.kt",
        "src/main/java/me/kofua/qmhelper/host/PromotionPlacements.kt",
        "src/main/java/me/kofua/qmhelper/data/hookinfo.kt",
        "src/main/java/me/kofua/qmhelper/utils/DexHelper.kt",
        "src/main/java/me/kofua/qmhelper/utils/HookInterceptors.kt",
        "src/main/java/me/kofua/qmhelper/utils/Reflection.kt",
        "proguard-rules.pro",
    ).files.sortedBy { it.name }).forEach { source ->
        update(source.readText().replace("\r\n", "\n").toByteArray())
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
        // libxposed API 102 与 LSPosed 要求 Android 8.0+，minSdk 随之提升。
        minSdk = 26
        targetSdk = 34

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        versionCode = gitCommitCount
        versionName = testFeature?.let { "${appVerName.substringBefore('-')}-$gitCommitHash-$it" } ?: appVerName
        buildConfigField("String", "CONSENT_REVISION", "String.valueOf(\"$consentRevision\")")
        // Keep Kotlin callers from inlining stale version literals across incremental builds.
        buildConfigField("String", "MODULE_VERSION_NAME", "String.valueOf(BuildConfig.VERSION_NAME)")
        buildConfigField("int", "MODULE_VERSION_CODE", "Integer.valueOf(BuildConfig.VERSION_CODE).intValue()")
        buildConfigField("String", "HOOK_LOCATOR_REVISION", "\"$locatorRevision\"")

        if (testFeature == null && buildWithGitSuffix.toBoolean())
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
            // META-INF/xposed/* 是 libxposed 模块元数据，绝不能排除，否则框架不认模块。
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
            // libdexkit.so 由模块按绝对路径 dlopen，必须按原名解压出来。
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

// Gradle user properties can override the project setting on individual machines.
tasks.matching { it.name == "minifyReleaseWithR8" }.configureEach {
    check(providers.gradleProperty("android.enableR8.fullMode").get().toBoolean()) {
        "Release requires R8 full mode. Check Gradle user properties or use -Pandroid.enableR8.fullMode=true."
    }
}

afterEvaluate {
    android.applicationVariants.forEach { variant ->
        if (variant.name != "release") return@forEach
        val variantCapped = variant.name.replaceFirstChar { it.uppercaseChar() }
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
    testImplementation(libs.json)
}