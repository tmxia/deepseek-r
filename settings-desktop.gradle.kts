// 桌面端独立 settings：Windows 打包链路只配置 :desktop，不加载 :app(AGP/Android SDK)，
// 双端物理零耦合、互不影响。Android 构建仍走根 settings.gradle.kts（含 :app 与 :desktop）。
pluginManagement {
    repositories {
        maven("https://maven.aliyun.com/repository/gradle-plugin")
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/public")
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven("https://maven.aliyun.com/repository/google")
        maven("https://maven.aliyun.com/repository/public")
        google()
        mavenCentral()
    }
}

rootProject.name = "deepseek-app-replica-native"
include(":desktop")
