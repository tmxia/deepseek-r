import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File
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
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    // 桌面 JVM 端 Dispatchers.Main 由 swing 模块注册（Android 端由 coroutines-android 提供）。
    // 缺失会在 ChatStore 构造器 stateIn(Eagerly) 立即启动 Main 协程时抛 MissingMainDispatcher，
    // 表现为桌面/Windows 绿色包启动即崩溃、无窗口。
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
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
            // 交付形态：jpackage --type app-image 出免安装目录，再由 NSIS 脚本（desktop/installer）
            // 包装成单文件安装器（对齐官方 Electron 桌面端的 NSIS 交付）。此处不声明 Exe/Msi
            // targetFormats，避免触发 WiX light 链接阶段。
            packageName = "DeepSeek-R"
            packageVersion = "0.1.0"
            vendor = "tmxia"
            // 安装器元数据仅作记录；真正的安装目录/快捷方式/卸载项由 NSIS 脚本定义。
            description = "DeepSeek-R native desktop client"
            copyright = "tmxia"
            // 反射/ServiceLoader 加载较多（PDFBox、TwelveMonkeys、okhttp、serialization），
            // 包含全部模块避免 jlink 裁剪漏类；运行时体积换稳定性。
            includeAllModules = true

            windows {
                console = false
                iconFile.set(project.layout.projectDirectory.file("icons/DeepSeek-R.ico"))
            }
        }
    }
}

// 免安装应用镜像：jpackage --type app-image 产出可运行目录（JBR runtime + 启动 exe +
// uber jar + skiko natives），不经 WiX 安装器；目录供 NSIS 脚本 File /r 整体打包。
// 产物固定到 desktop/build/compose/binaries/app-image/DeepSeek-R/。
tasks.register<Exec>("packageReleaseAppImage") {
    dependsOn("packageReleaseUberJarForCurrentOS")
    val jarsDir = layout.buildDirectory.dir("compose/jars").get().asFile
    val destDir = layout.buildDirectory.dir("compose/binaries/app-image").get().asFile
    val jpackageLog = layout.buildDirectory.file("compose/logs/appimage-jpackage.log").get().asFile
    val isWindows = System.getProperty("os.name").lowercase().startsWith("win")
    val jpackage = File(File(System.getProperty("java.home"), "bin"), if (isWindows) "jpackage.exe" else "jpackage")
    val ico = project.layout.projectDirectory.file("icons/DeepSeek-R.ico").asFile

    doFirst {
        // 重建前清空目标目录，避免上一版残留的旧 jar/归档随 jpackage 叠加进新镜像。
        destDir.listFiles()?.forEach { it.deleteRecursively() }
        destDir.mkdirs()
        jpackageLog.parentFile!!.mkdirs()
        val uberJar = jarsDir.listFiles { f -> f.name.endsWith("-release.jar") }?.firstOrNull()
            ?: throw GradleException("No release uber jar found under $jarsDir")
        // 干净 staging：jpackage --input 会把输入目录整体拷进安装目录 app/。jarsDir 是
        // Compose 插件产物目录，可能混入其他 jar/归档/资源副产物；这里只复制 uber jar
        // 到独立 staging 目录作为输入，避免安装目录 app/ 残留非运行时必需文件。
        val stagingDir = layout.buildDirectory.dir("compose/staging-input").get().asFile
        stagingDir.deleteRecursively()
        stagingDir.mkdirs()
        val stagedJar = File(stagingDir, uberJar.name)
        uberJar.copyTo(stagedJar, overwrite = true)
        val cmd = listOf(
            jpackage.absolutePath,
            "--type", "app-image",
            "--name", "DeepSeek-R",
            "--app-version", "0.1.0",
            "--vendor", "tmxia",
            "--input", stagingDir.absolutePath,
            "--main-jar", stagedJar.name,
            "--main-class", "io.github.tmxia.deepseekr.desktop.MainKt",
            "--java-options", "-Dfile.encoding=UTF-8",
            "--dest", destDir.absolutePath
        ) + if (isWindows && ico.exists()) listOf("--icon", ico.absolutePath) else emptyList()
        jpackageLog.writeText("jpackage command:\n${cmd.joinToString("\n  ")}\n\n")
        standardOutput = FileOutputStream(jpackageLog, true)
        errorOutput = FileOutputStream(jpackageLog, true)
        commandLine(cmd)
    }

    doLast {
        // 运行时无用产物剔除：ct.sym 为编译期符号表，jdwp 为 JDWP 调试代理；release 运行不加载。
        val junk = setOf(
            "ct.sym", "libjdwp.so", "jdwp.dll", "jdwp.dylib", "jdk.jdwp.agent",
        )
        destDir.walkTopDown().filter { junk.contains(it.name) }.forEach {
            if (it.isDirectory) it.deleteRecursively() else it.delete()
        }
        // 冗余归档剔除：运行时只加载 app 目录下的启动主 jar；任何残留的分发包 zip
        // （构建中间产物被 jpackage --input 带入）不参与启动，且徒增安装包体积。
        destDir.walkTopDown().filter { it.isFile && it.extension == "zip" }.forEach { it.delete() }
    }
}
