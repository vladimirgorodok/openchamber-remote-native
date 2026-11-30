package ru.openchamber.remote.ocremote.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionParsingTest {

    @Test
    fun parsesEnvelopeSessionList() {
        val raw = """
        {
          "data": [
            {
              "id": "ses_1",
              "location": { "directory": "/repo/app" },
              "title": "Alpha",
              "time": { "created": 1, "updated": 2 }
            },
            {
              "id": "ses_child",
              "parentID": "ses_1",
              "location": { "directory": "/repo/app" },
              "title": "Child",
              "time": { "created": 3, "updated": 4 }
            },
            {
              "id": "ses_archived",
              "location": { "directory": "/repo/app" },
              "title": "Old",
              "time": { "created": 4, "updated": 5, "archived": 9 }
            }
          ],
          "cursor": { "next": "abc" }
        }
        """.trimIndent()

        val list = listOfSessionsFromRaw(raw)

        assertEquals(1, list.size)
        val s = list.first()
        assertEquals("ses_1", s.id)
        assertEquals("Alpha", s.name)
        assertEquals("/repo/app", s.directory)
        assertEquals(2L, s.updatedAt)
    }

    @Test
    fun parsesPlainArraySessionList() {
        val raw = """[{"id":"ses_1","title":"One","time":{"updated":7}}]"""
        val list = listOfSessionsFromRaw(raw)
        assertEquals(1, list.size)
        assertEquals("One", list[0].name)
        assertEquals(7L, list[0].updatedAt)
    }

    @Test
    fun sortsSessionsByUpdatedDescending() {
        val raw = """
        {"data":[
          {"id":"a","title":"A","time":{"updated":1}},
          {"id":"b","title":"B","time":{"updated":5}}
        ]}
        """.trimIndent()
        val list = listOfSessionsFromRaw(raw)
        assertEquals(listOf("b", "a"), list.map { it.id })
    }

    @Test
    fun parsesUserAndAssistantMessages() {
        val raw = """
        {
          "data": [
            { "id": "msg_u", "type": "user", "text": "Привет", "time": { "created": 1 } },
            {
              "id": "msg_a",
              "type": "assistant",
              "time": { "created": 2, "completed": 3 },
              "content": [
                { "type": "reasoning", "text": "думаю" },
                { "type": "text", "text": "Привет! " },
                { "type": "text", "text": "Чем помочь?" },
                { "type": "tool", "name": "read", "input": "{}" }
              ]
            }
          ],
          "cursor": {}
        }
        """.trimIndent()

        val messages = listOfMessagesFromRaw(raw)

        assertEquals(2, messages.size)
        assertEquals("user", messages[0].role)
        assertEquals("Привет", messages[0].content)

        val assistant = messages[1]
        assertEquals("assistant", assistant.role)
        assertEquals("Привет! Чем помочь?", assistant.content)
        assertEquals("думаю", assistant.reasoning)
        assertEquals(1, assistant.toolCalls.size)
        assertEquals("read", assistant.toolCalls[0].name)
        assertTrue(assistant.completed)
    }

    @Test
    fun assistantWithoutCompletedIsStreaming() {
        val raw = """
        {"data":[{"id":"m","type":"assistant","time":{"created":1},"content":[{"type":"text","text":"..."}]}]}
        """.trimIndent()
        val messages = listOfMessagesFromRaw(raw)
        assertEquals(1, messages.size)
        assertEquals(false, messages[0].completed)
    }

    @Test
    fun emptyOrBrokenBodyGivesEmptyList() {
        assertTrue(listOfSessionsFromRaw("").isEmpty())
        assertTrue(listOfSessionsFromRaw("not json").isEmpty())
        assertTrue(listOfMessagesFromRaw("{}").isEmpty())
    }
}
