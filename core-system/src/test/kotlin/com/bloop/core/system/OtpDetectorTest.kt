package com.bloop.core.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OtpDetectorTest {
    @Test
    fun extractsStandardSixDigitOtp() {
        assertEquals("482910", OtpDetector.extract("HDFC Bank", "Your OTP is 482910 for login. Do not share."))
    }

    @Test
    fun extractsFourDigitVerificationCode() {
        assertEquals("7392", OtpDetector.extract("Verify account", "Use verification code 7392 to sign in"))
    }

    @Test
    fun extractsCodeFromEmailSubject() {
        assertEquals("904512", OtpDetector.extract("Your login code: 904512", "Expires in 10 minutes"))
    }

    @Test
    fun rejectsCurrencyAmounts() {
        assertNull(OtpDetector.extract("Payment alert", "Debited Rs. 1500 from your account"))
        assertNull(OtpDetector.extract("Order OTP summary", "Paid ₹4999 for shoes"))
    }

    @Test
    fun rejectsDummyRepeats() {
        assertNull(OtpDetector.extract("Test OTP", "Your verification code is 123456"))
        assertNull(OtpDetector.extract("PIN", "Use 0000"))
    }

    @Test
    fun ignoresYearFarFromKeyword() {
        assertNull(OtpDetector.extract("Account security code updated", "Thank you for being a loyal member with us since 2024."))
    }

    @Test
    fun ignoresRandomNumbersWithoutKeyword() {
        assertNull(OtpDetector.extract("Order #928412", "Your pizza is on the way"))
    }
}
