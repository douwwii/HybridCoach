package fr.hybridcoach

import fr.hybridcoach.coach.selectChatGptModel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatGptModelTest {
    @Test
    fun usesTheVisibleModelSlugFromTheChatGptPlanCatalog() {
        val catalog = Json.parseToJsonElement(
            """{"models":[
                {"slug":"gpt-6.2-sol","display_name":"Preferred model","visibility":"hide"},
                {"slug":"gpt-6.1-sol","display_name":"Available model","visibility":"list"}
            ]}""",
        ).jsonObject

        assertEquals("gpt-6.1-sol", selectChatGptModel(catalog))
    }

    @Test
    fun retainsSupportForTheStandardModelCatalog() {
        val catalog = Json.parseToJsonElement(
            """{"data":[{"id":"gpt-6.1-sol"},{"id":"gpt-6.2-sol"}]}""",
        ).jsonObject

        assertEquals("gpt-6.2-sol", selectChatGptModel(catalog))
    }
}
