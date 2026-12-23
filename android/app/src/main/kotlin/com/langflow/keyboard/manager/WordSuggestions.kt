package com.langflow.keyboard.manager

/** Small on-device word list: type "namaste", tap नमस्ते. Nothing leaves the phone. */
object WordSuggestions {
    private val hindi = mapOf(
        "namaste" to "नमस्ते",
        "namaskar" to "नमस्कार",
        "kaise" to "कैसे",
        "ho" to "हो",
        "kya" to "क्या",
        "kar" to "कर",
        "rahe" to "रहे",
        "hai" to "है",
        "hain" to "हैं",
        "aap" to "आप",
        "tum" to "तुम",
        "main" to "मैं",
        "me" to "मैं",
        "hum" to "हम",
        "aaj" to "आज",
        "kal" to "कल",
        "shukriya" to "शुक्रिया",
        "dhanyawad" to "धन्यवाद",
        "ha" to "हाँ",
        "haan" to "हाँ",
        "nahi" to "नहीं",
        "theek" to "ठीक",
        "thik" to "ठीक",
        "accha" to "अच्छा",
        "achha" to "अच्छा",
        "bahut" to "बहुत",
        "batao" to "बताओ",
        "milte" to "मिलते",
        "ja" to "जा",
        "raha" to "रहा",
        "hu" to "हूँ",
        "hoon" to "हूँ"
    )

    private val gujarati = mapOf(
        "kem" to "કેમ",
        "cho" to "છો",
        "namaste" to "નમસ્તે",
        "namaskar" to "નમસ્કાર",
        "maja" to "મજા",
        "majama" to "મજામાં",
        "saras" to "સરસ",
        "aabhar" to "આભાર",
        "dhanyawad" to "ધન્યવાદ",
        "tamne" to "તમને",
        "tame" to "તમે",
        "hu" to "હું",
        "ame" to "અમે",
        "aaje" to "આજે",
        "aavjo" to "આવજો",
        "ha" to "હા",
        "na" to "ના",
        "nathi" to "નથી",
        "su" to "શું",
        "shu" to "શું",
        "karo" to "કરો",
        "chho" to "છો",
        "saru" to "સારું"
    )

    fun forWord(word: String, language: String): List<String> {
        val key = word.lowercase()
        return when (language) {
            "hi" -> listOfNotNull(hindi[key])
            "gu" -> listOfNotNull(gujarati[key])
            else -> emptyList()
        }
    }
}
