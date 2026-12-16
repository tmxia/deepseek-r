import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("com.android.library")
    kotlin("multiplatform")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
    kotlin("plugin.serialization")
}

compose.resources {
    // shared 为 library，app 需跨模块引用生成的资源访问器，故开放可见性并固定包名。
    publicResClass = true
    packageOfResClass = "io.github.lijiahua1024.dsnative.res"
    generateResClass = always
}

android {
    namespace = "io.github.lijiahua1024.dsnative.shared"
    compileSdk = 35
    defaultConfig {
        minSdk = 23
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }
    androidTarget {
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    jvm("desktop") {
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.animation)
            implementation(compose.components.resources)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
            implementation("org.commonmark:commonmark:0.24.0")
            implementation("org.commonmark:commonmark-ext-gfm-tables:0.24.0")
            implementation("org.commonmark:commonmark-ext-gfm-strikethrough:0.24.0")
            implementation("org.commonmark:commonmark-ext-autolink:0.24.0")
        }
        val androidMain by getting
        androidMain.dependencies {
            implementation("com.tencent:mmkv:1.2.7")
        }
        val desktopMain by getting
        desktopMain.dependencies {
            implementation(compose.desktop.currentOs)
        }
    }
}

compose.desktop {
    application {
        mainClass = "io.github.lijiahua1024.dsnative.shared.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            packageName = "dsnative"
            packageVersion = "0.1.0"
        }
    }
}
