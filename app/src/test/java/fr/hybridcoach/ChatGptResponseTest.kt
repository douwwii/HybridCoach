package fr.hybridcoach

import fr.hybridcoach.coach.readChatGptResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class ChatGptResponseTest {
    @Test
    fun reportsThePlanLimitFromEitherStreamingErrorShape() {
        val events = listOf(
            """{"type":"error","code":"subscription_sharing_usage_limit_exceeded"}""",
            """{"type":"response.failed","response":{"error":{"code":"subscription_sharing_usage_limit_exceeded"}}}""",
        )
        events.forEach { event ->
            val failure = assertThrows(IllegalArgumentException::class.java) {
                readChatGptResponse("data: $event".reader().buffered())
            }
            assertEquals(
                "Limite d’utilisation de ChatGPT atteinte. Consultez votre utilisation avant de réessayer.",
                failure.message,
            )
        }
    }

    @Test
    fun doesNotAttributeOtherInterruptionsToThePlanLimit() {
        val event = """{"type":"response.incomplete","response":{"incomplete_details":{"reason":"max_output_tokens"}}}"""
        val failure = assertThrows(IllegalArgumentException::class.java) {
            readChatGptResponse("data: $event".reader().buffered())
        }
        assertFalse(failure.message.orEmpty().contains("quota"))
    }

    @Test
    fun readsACompletedResponse() {
        val stream = """
            data: {"type":"response.output_text.delta","delta":"Bonjour"}
            data: {"type":"response.completed"}
        """.trimIndent()
        assertEquals("Bonjour", readChatGptResponse(stream.reader().buffered()))
    }
}
