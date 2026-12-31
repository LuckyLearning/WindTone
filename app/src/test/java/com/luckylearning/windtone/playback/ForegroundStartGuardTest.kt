package com.luckylearning.windtone.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 后台启动前台服务受限的识别：
 *  - Android 12+ 的 ForegroundServiceStartNotAllowedException 是 IllegalStateException 子类；
 *  - 不同 ROM / 混淆后的同名异常按类名后缀兜底；
 *  - 普通运行时异常（NullPointerException / 普通 IllegalStateException）绝不能误判。
 */
class ForegroundStartGuardTest {

    /** 与系统异常同名的测试替身：验证「按类名后缀识别」的兜底分支（单测里造不出系统异常实例）。 */
    private class ForegroundServiceStartNotAllowedException : IllegalStateException()

    private class BackgroundServiceStartNotAllowedException : IllegalStateException()

    @Test
    fun `识别类名以 ForegroundServiceStartNotAllowedException 结尾的异常`() {
        assertTrue(isForegroundStartNotAllowed(ForegroundServiceStartNotAllowedException()))
    }

    @Test
    fun `识别类名以 BackgroundServiceStartNotAllowedException 结尾的异常`() {
        assertTrue(isForegroundStartNotAllowed(BackgroundServiceStartNotAllowedException()))
    }

    @Test
    fun `识别包装异常之外的普通 IllegalStateException 不误判`() {
        assertFalse(isForegroundStartNotAllowed(IllegalStateException("normal")))
    }

    @Test
    fun `普通运行时异常不误判`() {
        assertFalse(isForegroundStartNotAllowed(NullPointerException()))
        assertFalse(isForegroundStartNotAllowed(RuntimeException()))
    }

    @Test
    fun `仅前缀相同但类名不同的异常不误判`() {
        // 不能只做 contains：必须类名整体结尾匹配
        assertFalse(isForegroundStartNotAllowed(ForegroundServiceStartNotAllowedExceptionHolder()))
    }

    private class ForegroundServiceStartNotAllowedExceptionHolder :
        IllegalStateException()
}
