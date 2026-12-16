import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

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
    // 桌面 JVM 端 Dispatchers.Main 由 swing 模块注册（Android 端由 coroutines-android 提供）。
    // 缺失会在 ChatStore 构造器 stateIn(Eagerly) 立即启动 Main 协程时抛 MissingMainDispatcher，
    // 表现为桌面/Windows 绿色包启动即崩溃、无窗口。
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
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
        mainClass = "io.github.tmxia.deepseekr.desktop.MainKt"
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
            // Windows 标准 .exe 安装器（jpackage --type exe，WiX 链接），安装到 Program Files，
            // 带开始菜单/桌面快捷方式与安装目录选择器；不再出绿色便携 zip / app-image 目录。
            targetFormats(TargetFormat.Exe)
            packageName = "DeepSeek-R"
            packageVersion = "0.1.0"
            vendor = "tmxia"
            // WiX 安装器数据库代码页为 1252（西欧），description/vendor/copyright/packageName
            // 等写入安装器元数据的字符串必须为 ASCII，否则 light.exe 报 LGHT0311 / 退出 311。
            description = "DeepSeek-R native desktop client"
            copyright = "tmxia"
            // 反射/ServiceLoader 加载较多（PDFBox、TwelveMonkeys、okhttp、serialization），
            // 包含全部模块避免 jlink 裁剪漏类；运行时体积换稳定性。
            includeAllModules = true

            windows {
                console = false
                shortcut = true
                menu = true
                dirChooser = true
                perUserInstall = false
                iconFile.set(project.layout.projectDirectory.file("icons/DeepSeek-R.ico"))
            }
        }
    }
}
