package com.hypermusic.core.recognition

import com.hypermusic.core.utils.Logger

private fun isUnmockedAndroidLog(error: Throwable): Boolean =
    error is RuntimeException && error.message?.contains("not mocked") == true

internal fun recognitionDebug(tag: String, message: String) {
    try {
        Logger.d(tag, message)
    } catch (e: RuntimeException) {
        if (!isUnmockedAndroidLog(e)) throw e
    }
}

internal fun recognitionWarn(tag: String, message: String, throwable: Throwable? = null) {
    try {
        Logger.w(tag, message, throwable)
    } catch (e: RuntimeException) {
        if (!isUnmockedAndroidLog(e)) throw e
    }
}

internal fun recognitionError(tag: String, message: String, throwable: Throwable? = null) {
    try {
        Logger.e(tag, message, throwable)
    } catch (e: RuntimeException) {
        if (!isUnmockedAndroidLog(e)) throw e
    }
}
