import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.FileOutputStream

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
            // 绿色免安装包由独立 task packageReleaseAppImage 走 jpackage --type app-image 产出，
            // 不经 WiX Exe/Msi 安装器（light.exe 在 runner 上退出 311）。故此处不再声明
            // Exe/Msi targetFormats；app-image 目录由 CI 压缩为便携 zip。
            // targetFormats(TargetFormat.Exe, TargetFormat.Msi)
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

// 绿色免安装包：jpackage --type app-image 直接产出可运行目录，不经过 WiX 安装器
// (Exe/Msi 链接阶段 light.exe 在 runner 上退出 311)。app-image 即用户需要的
// 便携目录，由 CI 压缩为 zip。复用 release uber jar（已含全部依赖与 skiko natives）。
tasks.register<Exec>("packageReleaseAppImage") {
    dependsOn("packageReleaseUberJarForCurrentOS")
    val jarsDir = layout.buildDirectory.dir("compose/jars").get().asFile
    val destDir = layout.buildDirectory.dir("compose/binaries/app-image").get().asFile
    val jpackageLog = layout.buildDirectory.file("compose/logs/appimage-jpackage.log").get().asFile
    val isWindows = System.getProperty("os.name").lowercase().startsWith("win")
    val jpackage = File(File(System.getProperty("java.home"), "bin"), if (isWindows) "jpackage.exe" else "jpackage")
    val ico = project.layout.projectDirectory.file("icons/dsnative.ico").asFile

    doFirst {
        destDir.mkdirs()
        jpackageLog.parentFile!!.mkdirs()
        val uberJar = jarsDir.listFiles { f -> f.name.endsWith("-release.jar") }?.firstOrNull()
            ?: throw GradleException("未找到 release uber jar 于 $jarsDir")
        val cmd = listOf(
            jpackage.absolutePath,
            "--type", "app-image",
            "--name", "dsnative",
            "--app-version", "0.1.0",
            "--vendor", "tmxia",
            "--input", jarsDir.absolutePath,
            "--main-jar", uberJar.name,
            "--main-class", "io.github.lijiahua1024.dsnative.desktop.MainKt",
            "--java-options", "-Dfile.encoding=UTF-8",
            "--dest", destDir.absolutePath
        ) + if (isWindows && ico.exists()) listOf("--icon", ico.absolutePath) else emptyList()
        jpackageLog.writeText("jpackage command:\n${cmd.joinToString("\n  ")}\n\n")
        standardOutput = FileOutputStream(jpackageLog, true)
        errorOutput = FileOutputStream(jpackageLog, true)
        commandLine(cmd)
    }
}
