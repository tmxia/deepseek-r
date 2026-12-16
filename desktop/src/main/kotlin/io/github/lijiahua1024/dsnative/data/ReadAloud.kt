package io.github.lijiahua1024.dsnative.data

/**
 * 桌面朗读服务占位：Android 端由 AudioManager + 播放服务 + PCM 播放轨道实现；
 * JVM 等价走 SourceDataLine，随朗读专项（#619）落地。ChatStore 状态链目前只调用 stop()，
 * 这里先提供空实现保证状态链编译贯通，不产生出声或后台服务。
 */
object ReadAloud {
    fun stop() {
        // no-op：待 SourceDataLine 播放链路落地后补位停止逻辑。
    }
}
