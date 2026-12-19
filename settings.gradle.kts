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
// 桌面独立发布链路（Win jpackage/NSIS）用 -PdesktopOnly 触发，只配置 :desktop，
// 不加载 :app，避免 AGP / Android SDK 耦合；Android 常规构建默认同时配置双端。
if (!startParameter.projectProperties.containsKey("desktopOnly")) {
    include(":app")
}
