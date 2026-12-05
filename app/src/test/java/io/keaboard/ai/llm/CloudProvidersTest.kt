package io.keaboard.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudProvidersTest {

    @Test
    fun presetsHaveUniqueIdsAndTitles() {
        assertEquals(CloudProviders.all.size, CloudProviders.all.map { it.id }.distinct().size)
        assertEquals(CloudProviders.all.size, CloudProviders.all.map { it.title }.distinct().size)
    }

    @Test
    fun endpointsAreHttpsExceptLocalOllama() {
        CloudProviders.all.forEach { preset ->
            if (preset.id == "ollama") {
                assertTrue(preset.baseUrl.startsWith("http://127.0.0.1"))
            } else {
                assertTrue(preset.baseUrl.startsWith("https://"))
            }
        }
    }

    @Test
    fun presetModelsAndUrlsAreFilled() {
        assertTrue(CloudProviders.all.all { it.model.isNotBlank() })
        assertTrue(CloudProviders.all.all { it.baseUrl.isNotBlank() })
        assertTrue(CloudProviders.all.none { it.baseUrl.endsWith("/") })
    }

    @Test
    fun openRouterPresetMatchesDefaultSettings() {
        val preset = CloudProviders.byId("openrouter")!!
        assertEquals(ProviderSettings.DEFAULT_BASE_URL, preset.baseUrl)
        assertEquals(ProviderSettings.DEFAULT_MODEL, preset.model)
    }

    @Test
    fun onlyOllamaWorksWithoutApiKey() {
        assertEquals(listOf("ollama"), CloudProviders.all.filter { !it.requiresKey }.map { it.id })
    }
}
