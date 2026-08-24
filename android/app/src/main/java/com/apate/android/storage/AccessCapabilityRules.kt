package com.apate.android.storage

/** Pure policy for mapping grants and non-destructive probe outcomes to UI capability. */
internal object AccessCapabilityRules {
    fun decide(
        hasReadGrant: Boolean,
        hasWriteGrant: Boolean,
        hasSessionReadAccess: Boolean = false,
        probe: ProbeOutcome? = null,
    ): AccessCapability = when {
        !hasReadGrant && hasSessionReadAccess -> AccessCapability.SAVE_AS_ONLY("当前会话可读取，但未获得持久授权")
        !hasReadGrant -> AccessCapability.READ_ONLY("未获得持久读取授权")
        !hasWriteGrant -> AccessCapability.SAVE_AS_ONLY("未获得持久写入授权")
        probe == null || probe == ProbeOutcome.READY -> AccessCapability.IN_PLACE_READY
        probe == ProbeOutcome.RANDOM_ACCESS_UNSUPPORTED -> AccessCapability.SAVE_AS_ONLY("当前文件来源不支持随机访问")
        probe == ProbeOutcome.WRITE_DENIED -> AccessCapability.SAVE_AS_ONLY("当前文件来源拒绝原地写入")
        probe == ProbeOutcome.STORAGE_UNAVAILABLE -> AccessCapability.UNAVAILABLE("存储设备当前不可用")
        probe == ProbeOutcome.OTHER -> AccessCapability.SAVE_AS_ONLY("当前文件来源不能安全原地处理")
        else -> AccessCapability.SAVE_AS_ONLY("当前文件来源不能安全原地处理")
    }
}

internal enum class ProbeOutcome {
    READY,
    RANDOM_ACCESS_UNSUPPORTED,
    WRITE_DENIED,
    STORAGE_UNAVAILABLE,
    OTHER,
}
