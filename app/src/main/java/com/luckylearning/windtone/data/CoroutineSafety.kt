package com.luckylearning.windtone.data

import kotlinx.coroutines.CancellationException

/**
 * 协程安全的 `runCatching`：取消异常原样抛出，其余异常照常兜住。
 *
 * 标准 `runCatching` 会连 [CancellationException] 一起吞掉，于是「已经被取消的协程」
 * 继续往下跑 —— 切歌后旧歌词还在写回、搜索被新请求顶掉后旧请求仍占着 IO、
 * 页面离开后加载态不复位。对车机这种慢设备，堆积起来的无效请求会直接拖慢新请求。
 *
 * 用法与 `runCatching` 完全一致（返回 [Result]）。
 */
internal inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }
