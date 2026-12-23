package com.langflow.keyboard

import com.langflow.keyboard.manager.SecureFieldDetector.looksSensitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecureFieldDetectorTest {
    @Test fun secretFieldsAreRecognised() {
        listOf("enter pin", "otpfield", "card_cvv", "upi pin", "password", "mpin").forEach { assertTrue(it, looksSensitive(it)) }
    }

    @Test fun normalFieldsStayUsable() {
        listOf("type a message", "share your opinion", "shipping address", "").forEach { assertFalse(it, looksSensitive(it)) }
    }
}
