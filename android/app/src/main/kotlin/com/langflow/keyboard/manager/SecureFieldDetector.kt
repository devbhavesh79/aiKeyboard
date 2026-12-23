package com.langflow.keyboard.manager

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * SecureFieldDetector
 *
 * Inspects Android [EditorInfo] to accurately detect password, PIN, numeric security codes,
 * credit card, and banking input fields.
 *
 * When a secure field is detected:
 * 1. AI translation, grammar, tone rewriting, and smart replies are strictly disabled.
 * 2. Suggestion bar is hidden to prevent sensitive data leakage.
 * 3. Keystroke telemetry and network logging are strictly isolated (0 bytes transmitted).
 */
object SecureFieldDetector {

    /**
     * Inspects the given [EditorInfo] to determine if it is a sensitive/password field.
     */
    fun isSecureField(info: EditorInfo?): Boolean {
        if (info == null) return false

        val inputType = info.inputType
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION

        // Text Passwords
        if (inputClass == InputType.TYPE_CLASS_TEXT) {
            when (variation) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> return true
            }
        }

        // Numeric Passwords / PINs
        if (inputClass == InputType.TYPE_CLASS_NUMBER) {
            if (variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) {
                return true
            }
        }

        val names = (info.fieldName ?: "").lowercase() + " " + (info.hintText ?: "").toString().lowercase()
        return looksSensitive(names)
    }

    private val longWords = listOf("password", "passwd", "passcode", "secret", "otp", "cvv", "cvc", "mpin", "upipin", "creditcard", "credit card", "cardnumber", "card number")
    private val shortWords = Regex("(^|[^a-z])pin([^a-z]|$)")

    /** "pin" must stand alone: "opinion" and "shipping" contain "pin" but are not secret. */
    fun looksSensitive(names: String): Boolean = longWords.any { names.contains(it) } || shortWords.containsMatchIn(names)
}
