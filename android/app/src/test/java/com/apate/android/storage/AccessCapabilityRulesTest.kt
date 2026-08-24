package com.apate.android.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class AccessCapabilityRulesTest {
    @Test
    fun `capability policy never enables in place without durable grants and a safe probe`() {
        assertEquals(
            AccessCapability.READ_ONLY("未获得持久读取授权"),
            AccessCapabilityRules.decide(hasReadGrant = false, hasWriteGrant = false),
        )
        assertEquals(
            AccessCapability.SAVE_AS_ONLY("未获得持久写入授权"),
            AccessCapabilityRules.decide(hasReadGrant = true, hasWriteGrant = false),
        )
        assertEquals(
            AccessCapability.IN_PLACE_READY,
            AccessCapabilityRules.decide(true, true, probe = ProbeOutcome.READY),
        )
        assertEquals(
            AccessCapability.SAVE_AS_ONLY("当前文件来源不支持随机访问"),
            AccessCapabilityRules.decide(true, true, probe = ProbeOutcome.RANDOM_ACCESS_UNSUPPORTED),
        )
        assertEquals(
            AccessCapability.UNAVAILABLE("存储设备当前不可用"),
            AccessCapabilityRules.decide(true, true, probe = ProbeOutcome.STORAGE_UNAVAILABLE),
        )
    }

    @Test
    fun `temporary readable grant remains save as only when persistence is unavailable`() {
        assertEquals(
            AccessCapability.SAVE_AS_ONLY("当前会话可读取，但未获得持久授权"),
            AccessCapabilityRules.decide(
                hasReadGrant = false,
                hasWriteGrant = false,
                hasSessionReadAccess = true,
            ),
        )
    }
}
