package com.langflow.keyboard

import com.langflow.keyboard.client.AssistClient
import com.langflow.keyboard.client.AssistException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AssistClientTest {
    @Test fun chatTextIsNeverSentUnencryptedOverTheInternet() {
        listOf("http://192.168.1.5:3000", "http://10.0.0.2:3000/", "http://172.16.4.4", "https://keyboard.example.com")
            .forEach { assertNull(it, AssistClient.checkServerUrl(it)) }
        listOf("", "http://example.com", "http://172.40.1.1", "http://10.example.com.evil.com:3000", "192.168.1.5", "ftp://192.168.1.5", "http://192.168.1.5:3000/api")
            .forEach { assertNotNull(it, AssistClient.checkServerUrl(it)) }
    }

    @Test fun readsAnAnswer() {
        val r = AssistClient.parse(
            """{"success":true,"data":{"meaning":"अर्थ","notice":null,"options":[{"label":"Polite","text":"Hi","meaning":null,"warnings":["Check: 5"]}]}}"""
        )
        assertEquals("अर्थ", r.meaning)
        assertNull(r.notice)
        assertNull(r.options[0].meaning)
        assertEquals(listOf("Check: 5"), r.options[0].warnings)
    }

    @Test fun errorsBecomeReadableMessages() {
        val e = assertThrows(AssistException::class.java) { AssistClient.parse("""{"success":false,"error":{"message":"No AI key"}}""") }
        assertEquals("No AI key", e.message)
        assertThrows(AssistException::class.java) { AssistClient.parse("<html>router login</html>") }
    }
}
