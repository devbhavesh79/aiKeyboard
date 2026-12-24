package com.langflow.keyboard

import com.langflow.keyboard.client.AssistClient
import com.langflow.keyboard.client.AssistException
import com.langflow.keyboard.client.AssistResult
import com.langflow.keyboard.manager.CopiedMessage
import com.langflow.keyboard.manager.ownAnswer
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.InetSocketAddress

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

    private val option = """{"label":"Best reply","text":"Sure.","meaning":%s,"warnings":[]}"""
    private fun data(meaning: String) = """{"meaning":"अर्थ","notice":null,"options":[${option.format(meaning)}]}"""

    @Test fun theMeaningIsShownBeforeTheRepliesAreReady() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            x.requestBody.readBytes()
            x.responseHeaders.add("Content-Type", "application/x-ndjson; charset=utf-8")
            x.sendResponseHeaders(200, 0)
            for (line in listOf("""{"stage":"quick","meaning":"अर्थ","translation":null}""", """{"stage":"options","data":${data("null")}}""", """{"stage":"done","data":${data("\"ज़रूर।\"")}}""")) {
                x.responseBody.write((line + "\n").toByteArray()); x.responseBody.flush(); Thread.sleep(200)
            }
            x.close()
        }
        server.start()
        try {
            val start = System.currentTimeMillis()
            val seen = ArrayList<Pair<AssistResult, Long>>()
            val end = AssistClient("http://127.0.0.1:${server.address.port}", "en", "hi").reply("Can you come?", "") { seen += it to System.currentTimeMillis() - start }
            val total = System.currentTimeMillis() - start
            assertEquals(2, seen.size)
            assertEquals("अर्थ", seen[0].first.meaning)
            assertTrue(seen[0].first.options.isEmpty() && !seen[0].first.done)
            assertEquals("Sure.", seen[1].first.options[0].text)
            assertTrue("first part after ${seen[0].second} of $total ms", seen[0].second < total - 300)
            assertEquals("ज़रूर।", end.options[0].meaning)
            assertTrue(end.done)
        } finally { server.stop(0) }
    }

    @Test fun aBrokenOffOrFailedAnswerIsReported() {
        for (lines in listOf("""{"stage":"quick","meaning":"x"}""", """{"stage":"options","data":{"mea""", """{"stage":"error","message":"No"}""", ""))
            assertThrows(lines, AssistException::class.java) { AssistClient.readStages(lines.lineSequence()) {} }
    }

    @Test fun whatsAppNamesAndTimesAreNotPartOfTheMessage() {
        assertEquals("Hi\nCan you come?", CopiedMessage.clean("[24/12, 2:50 pm] Client A: Hi\n[24/12, 2:51 pm] +91 98000 00000: Can you come?"))
        assertEquals("[urgent] Note: call me", CopiedMessage.clean(" [urgent] Note: call me "))
        assertEquals("Total: 45 [ok]", CopiedMessage.clean("Total: 45 [ok]"))
    }

    @Test fun anOldReplyInTheBoxIsNotTheAnswerToANewMessage() {
        assertEquals("", ownAnswer("Sure, I will send it.", "Sure, I will send it. ", "Are you free?"))
        assertEquals("", ownAnswer(" Are you free?", "", "Are you free?"))
        assertEquals("haan free hu", ownAnswer("haan free hu ", "Sure, I will send it.", "Are you free?"))
    }
}
