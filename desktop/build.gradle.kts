import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
    kotlin("plugin.serialization")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(compose.runtime)
    implementation(compose.foundation)
    implementation(compose.material3)
    implementation(compose.animation)
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.commonmark:commonmark:0.24.0")
    implementation("org.commonmark:commonmark-ext-gfm-tables:0.24.0")
    implementation("org.commonmark:commonmark-ext-gfm-strikethrough:0.24.0")
    implementation("org.commonmark:commonmark-ext-autolink:0.24.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.json:json:20240303")
    implementation("org.apache.pdfbox:pdfbox:3.0.3")
    implementation("com.twelvemonkeys.imageio:imageio-webp:3.15.3")
    implementation("com.drewnoakes:metadata-extractor:2.22.0")
}

compose.desktop {
    application {
        mainClass = "io.github.lijiahua1024.dsnative.desktop.MainKt"
        jvmArgs("-Dfile.encoding=UTF-8")
        buildTypes {
            release {
                proguard {
                    // 关闭混淆/优化：依赖含 Java 21(class 65) 字节码，内置 ProGuard 7.2.2 仅支持到
                    // Java 18(class 62) 会读取失败；且 PDFBox/TwelveMonkeys/okhttp/serialization
                    // 大量反射与 ServiceLoader，便携包不做商业混淆，保留全量类更稳。
                    isEnabled.set(false)
                }
            }
        }
        nativeDistributions {
            // 1.7.3 TargetFormat 仅 AppImage/Deb/Rpm/Dmg/Pkg/Exe/Msi，无 Zip 枚举；
            // 绿色免安装目录取 jpackage app-image 中间产物，由 Windows CI 压缩为便携 zip。
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            packageName = "dsnative"
            packageVersion = "0.1.0"
            vendor = "tmxia"
            description = "DeepSeek R 原生客户端（桌面版）"
            copyright = "tmxia"
            // 反射/ServiceLoader 加载较多（PDFBox、TwelveMonkeys、okhttp、serialization），
            // 包含全部模块避免 jlink 裁剪漏类；运行时体积换稳定性。
            includeAllModules = true

            windows {
                // 绿色便携：不注册开始菜单/桌面快捷方式/安装目录选择器，不写 per-user 安装项。
                console = false
                shortcut = false
                menu = false
                perUserInstall = false
                dirChooser = false
                iconFile.set(project.layout.projectDirectory.file("icons/dsnative.ico"))
            }
        }
    }
}
