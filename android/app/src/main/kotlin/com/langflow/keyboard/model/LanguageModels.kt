package com.langflow.keyboard.model

data class LanguageOption(val code: String, val name: String) {
    companion object {
        val ALL = listOf(
            LanguageOption("en", "English"), LanguageOption("hi", "Hindi"), LanguageOption("gu", "Gujarati"),
            LanguageOption("mr", "Marathi"), LanguageOption("es", "Spanish"), LanguageOption("fr", "French"), LanguageOption("de", "German")
        )
    }
}
