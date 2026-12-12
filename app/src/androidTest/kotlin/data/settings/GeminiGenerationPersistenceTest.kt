package data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import domain.provider.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GeminiGenerationPersistenceTest {
    @get:Rule val temp = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
    @Test fun choicesSurviveReopenAndValidKeyReplacementWithoutLeakingBetweenChats() = runBlocking {
        val file = java.io.File(temp.root, "models.preferences_pb")
        val model = "gemini-2.5-flash"
        val ids = setOf(GeminiModelPolicy.DEFAULT_MODEL, model)
        fun repo(scope: CoroutineScope) = DataStoreSettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }),
            discoverModels = { if (it == "bad") throw ProviderFailure.Authentication else ids },
        )
        val first = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val settings = repo(first); settings.saveApiKey("fake-1")
            settings.selectModel("A", model); settings.selectReasoning("A", ReasoningEffort.HIGH)
            settings.selectReasoning("B", ReasoningEffort.LOW)
            settings.copyGenerationOptions("A", "branch")
            settings.selectReasoning("branch", ReasoningEffort.MEDIUM)
        } finally { first.coroutineContext[Job]!!.cancelAndJoin() }
        val second = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val settings = repo(second)
            assertEquals(ids, settings.availableModels.first())
            assertEquals(GenerationOptions(model, ReasoningEffort.HIGH), settings.getProviderConfiguration("A")!!.options)
            assertEquals(GenerationOptions(reasoning = ReasoningEffort.LOW), settings.getProviderConfiguration("B")!!.options)
            assertEquals(GenerationOptions(model, ReasoningEffort.MEDIUM), settings.getProviderConfiguration("branch")!!.options)
            assertSame(ProviderFailure.Authentication, runCatching { settings.saveApiKey("bad") }.exceptionOrNull())
            assertEquals("fake-1", settings.getApiKey())
            settings.saveApiKey("fake-2")
            assertEquals(GenerationOptions(model, ReasoningEffort.HIGH), settings.getProviderConfiguration("A")!!.options)
            settings.removeGenerationOptions("A"); assertEquals(GenerationOptions(), settings.getProviderConfiguration("A")!!.options)
            assertEquals(GenerationOptions(model, ReasoningEffort.MEDIUM), settings.getProviderConfiguration("branch")!!.options)
            settings.removeApiKey(); assertNull(settings.getProviderConfiguration("B"))
            settings.saveApiKey("fake-3"); assertEquals(GenerationOptions(reasoning = ReasoningEffort.LOW), settings.getProviderConfiguration("B")!!.options)
        } finally { second.coroutineContext[Job]!!.cancelAndJoin() }
    }
}
