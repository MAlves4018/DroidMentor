package ui.settings

import data.InMemorySettingsRepository
import domain.provider.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import test.MainDispatcherRule

@OptIn(ExperimentalCoroutinesApi::class)
class GeminiSettingsSelectionTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()
    private val ids = setOf(GeminiModelPolicy.DEFAULT_MODEL, "gemini-2.5-flash")
    @Test fun saveWaitsForRemoteAcceptanceAndBlocksRepeatedSave() = runTest {
        val gate = CompletableDeferred<Set<String>>()
        var calls = 0
        val repo = InMemorySettingsRepository { key -> assertEquals("new", key); calls++; gate.await() }
        val vm = SettingsViewModel(repo); advanceUntilIdle()
        vm.onAction(SettingsAction.ApiKeyChanged(" new ")); vm.onAction(SettingsAction.SaveKeyClicked); runCurrent()
        assertTrue(vm.uiState.value.isValidating); assertFalse(vm.uiState.value.canSave); assertNull(repo.getApiKey())
        vm.onAction(SettingsAction.SaveKeyClicked); vm.onAction(SettingsAction.ApiKeyChanged("other")); runCurrent()
        assertEquals(1, calls); assertEquals(" new ", vm.uiState.value.apiKeyDraft)
        gate.complete(ids); advanceUntilIdle()
        assertEquals("new", repo.getApiKey()); assertTrue(vm.uiState.value.apiKeyConfigured)
        assertEquals("", vm.uiState.value.apiKeyDraft); assertFalse(vm.uiState.value.isValidating)
        assertTrue(vm.uiState.value.validationMessage.orEmpty().contains("validated and saved"))
    }
    @Test fun invalidReplacementPreservesOldKeyAndConversationOptions() = runTest {
        val repo = InMemorySettingsRepository { if (it == "old") ids else throw ProviderFailure.Authentication }
        repo.saveApiKey("old"); repo.selectModel("A", "gemini-2.5-flash"); repo.selectReasoning("A", ReasoningEffort.HIGH)
        val vm = SettingsViewModel(repo); advanceUntilIdle()
        vm.onAction(SettingsAction.ApiKeyChanged("bad")); vm.onAction(SettingsAction.SaveKeyClicked); advanceUntilIdle()
        assertEquals("old", repo.getApiKey()); assertEquals("bad", vm.uiState.value.apiKeyDraft)
        assertNull(vm.uiState.value.validationMessage); assertFalse(vm.uiState.value.isSaving)
        assertTrue(vm.uiState.value.errorMessage.orEmpty().contains("rejected"))
        assertEquals(GenerationOptions("gemini-2.5-flash", ReasoningEffort.HIGH), repo.getProviderConfiguration("A")!!.options)
    }
    @Test fun offlineAndEmptyCatalogNeverPersistNewKey() = runTest {
        for (discovery in listOf<suspend (String) -> Set<String>>({ throw ProviderFailure.Offline }, { emptySet() })) {
            val repo = InMemorySettingsRepository(discovery); val vm = SettingsViewModel(repo); advanceUntilIdle()
            vm.onAction(SettingsAction.ApiKeyChanged("candidate")); vm.onAction(SettingsAction.SaveKeyClicked); advanceUntilIdle()
            assertNull(repo.getApiKey()); assertFalse(vm.uiState.value.apiKeyConfigured)
            assertNotNull(vm.uiState.value.errorMessage); assertEquals("candidate", vm.uiState.value.apiKeyDraft)
        }
    }
}
