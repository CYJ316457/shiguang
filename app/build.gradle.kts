import java.util.Properties
import java.util.concurrent.atomic.AtomicBoolean

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val localProperties = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun prop(key: String, default: String = ""): String =
    (localProperties.getProperty(key) ?: default).replace("\"", "\\\"")

// ---- Release 签名（读取本地 keystore.properties，文件与密钥均不入库）----
val keystoreProperties = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val releaseStoreFile = keystoreProperties.getProperty("storeFile")
    ?.let(rootProject::file)
    ?.takeIf { it.exists() }

// ---- 版本号自动管理（3 位版本 major.minor.patch，每次打包成功后 patch +1）----
// version.properties 记录「下一次打包将产出的版本」，打包成功后自动递增 PATCH 与 VERSION_CODE
val versionPropsFile = rootProject.file("version.properties")
val versionProps = Properties().apply {
    if (versionPropsFile.exists()) versionPropsFile.inputStream().use { load(it) }
}
val versionMajor = (versionProps.getProperty("VERSION_MAJOR", "1")).toInt()
val versionMinor = (versionProps.getProperty("VERSION_MINOR", "0")).toInt()
val versionPatch = (versionProps.getProperty("VERSION_PATCH", "0")).toInt()
val versionCodeValue = (versionProps.getProperty("VERSION_CODE", "1")).toInt()

// 打包成功后递增；AtomicBoolean 保证单次 Gradle 调用只递增一次
// （即使同时执行 assembleDebug + assembleRelease + install 也只 +1）
val bumpGuard = AtomicBoolean(false)
fun bumpVersion() {
    if (!bumpGuard.compareAndSet(false, true)) return
    val fresh = Properties().apply {
        if (versionPropsFile.exists()) versionPropsFile.inputStream().use { load(it) }
    }
    val major = (fresh.getProperty("VERSION_MAJOR", "1")).toInt()
    val minor = (fresh.getProperty("VERSION_MINOR", "0")).toInt()
    val patch = (fresh.getProperty("VERSION_PATCH", "0")).toInt()
    val code = (fresh.getProperty("VERSION_CODE", "1")).toInt()
    val nextPatch = patch + 1
    val nextCode = code + 1
    versionPropsFile.writeText(
        buildString {
            appendLine("# 版本号配置文件（由 Gradle 自动维护）")
            appendLine("# 版本格式：MAJOR.MINOR.PATCH（3 位，如 1.0.0）")
            appendLine("# 每次打包成功后 PATCH 与 VERSION_CODE 自动 +1；如需重置请手动修改")
            appendLine("# 本文件记录的是「下一次打包将产出的版本号」")
            appendLine("VERSION_MAJOR=$major")
            appendLine("VERSION_MINOR=$minor")
            appendLine("VERSION_PATCH=$nextPatch")
            appendLine("VERSION_CODE=$nextCode")
        }
    )
    println("[版本号] 本次打包: ${major}.${minor}.${patch} (versionCode=$code) → 下次打包: ${major}.${minor}.${nextPatch} (versionCode=$nextCode)")
}

// 在真正的打包任务（assemble / bundle / package / install）成功后触发递增。
// 排除 AGP 的编译类任务（如 bundleDebugClassesToCompileJar、packageDebugResources、
// packageDebugResourcesForUnitTest），它们名字虽以 bundle/package 开头但不是打包，
// 否则跑单测 / 编译也会误触发版本号 +1。
tasks.matching {
    val n = it.name
    val isPackagingFamily = n.startsWith("assemble") || n.startsWith("bundle") ||
        n.startsWith("package") || n.startsWith("install")
    isPackagingFamily && "Classes" !in n && "Resources" !in n && "UnitTest" !in n
}.configureEach {
    doLast { bumpVersion() }
}

android {
    namespace = "com.shiguang.baby"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.shiguang.baby"
        minSdk = 26
        targetSdk = 36
        versionCode = versionCodeValue
        versionName = "${versionMajor}.${versionMinor}.${versionPatch}"

        buildConfigField("String", "BAIDU_APP_KEY", "\"${prop("BAIDU_APP_KEY")}\"")
        buildConfigField("String", "BAIDU_SECRET_KEY", "\"${prop("BAIDU_SECRET_KEY")}\"")
        buildConfigField(
            "String",
            "BAIDU_REDIRECT_URI",
            "\"${prop("BAIDU_REDIRECT_URI", "shiguang://baidu/oauth")}\""
        )
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (releaseStoreFile != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.all {
            it.useJUnitPlatform()
        }
    }
}

// APK 输出命名: ShiGuang_<versionName>_<Debug|Release>.apk
androidComponents {
    onVariants { variant ->
        val buildType = variant.name.replaceFirstChar { it.uppercase() }
        val versionNameValue = "${versionMajor}.${versionMinor}.${versionPatch}"
        variant.outputs.forEach { output ->
            (output as com.android.build.api.variant.impl.VariantOutputImpl)
                .outputFileName.set("ShiGuang_${versionNameValue}_${buildType}.apk")
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.coil.compose)
    implementation(libs.coil.video)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)

    implementation(libs.okhttp)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.exifinterface)

    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    // JVM 单测提供真实 org.json（android.jar 只有 stub，会抛 "Stub!"）
    testImplementation("org.json:json:20240303")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.0")
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    useJUnitPlatform()
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
