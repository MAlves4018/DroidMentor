package ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import domain.provider.GeminiApiErrorCategory
import domain.provider.NoCompatibleModels
import domain.provider.ProviderFailure
import domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Settings validates a candidate key before the repository commits it. */
class SettingsViewModel(
    private val repository: SettingsRepository,
    initialState: SettingsUiState = SettingsUiState(),
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(initialState.copy(isLoading = true))
    val uiState: StateFlow<SettingsUiState> = mutableUiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.hasApiKey.catch { error ->
                if (error is CancellationException) throw error
                mutableUiState.update { it.copy(isLoading = false, errorMessage = "Could not read API key settings.") }
            }.collect { configured ->
                mutableUiState.update { it.copy(apiKeyConfigured = configured, isLoading = false,
                    validationMessage = if (configured) it.validationMessage else null) }
            }
        }
    }

    fun onAction(action: SettingsAction): SettingsEffect? = when (action) {
        SettingsAction.ToggleThemeClicked -> SettingsEffect.ToggleTheme
        SettingsAction.OpenAboutClicked -> SettingsEffect.OpenAbout
        SettingsAction.OpenApiKeyClicked -> {
            mutableUiState.update { it.copy(page = SettingsPage.API_KEY, errorMessage = null) }; null
        }
        SettingsAction.CloseApiKeyClicked -> {
            if (!uiState.value.isSaving) mutableUiState.update { it.copy(page = SettingsPage.OVERVIEW,
                apiKeyRevealed = false, confirmRemoveKey = false, errorMessage = null) }; null
        }
        is SettingsAction.ApiKeyChanged -> {
            if (!uiState.value.isSaving) mutableUiState.update {
                it.copy(apiKeyDraft = action.value, errorMessage = null, validationMessage = null)
            }; null
        }
        SettingsAction.ToggleApiKeyVisibility -> {
            if (!uiState.value.isSaving) mutableUiState.update { it.copy(apiKeyRevealed = !it.apiKeyRevealed) }; null
        }
        SettingsAction.SaveKeyClicked -> {
            val current = uiState.value
            if (current.canSave) {
                val draft = current.apiKeyDraft.trim()
                operation("Could not save API key. Try again.", remote = true) {
                    repository.saveApiKey(draft)
                    mutableUiState.update { it.copy(apiKeyDraft = "", apiKeyRevealed = false,
                        validationMessage = "Key validated and saved.") }
                }
            }; null
        }
        SettingsAction.ValidateKeyClicked -> {
            if (uiState.value.canValidate) operation("Could not validate API key. Try again.", remote = true) {
                val ids = repository.refreshModelCatalog()
                mutableUiState.update { it.copy(validationMessage = "Saved key validated. ${ids.size} compatible model(s).") }
            }; null
        }
        SettingsAction.RequestRemoveKeyClicked -> {
            mutableUiState.update { if (it.apiKeyConfigured && !it.isLoading && !it.isSaving)
                it.copy(confirmRemoveKey = true, errorMessage = null) else it }; null
        }
        SettingsAction.CancelRemoveKeyClicked -> {
            mutableUiState.update { if (it.isSaving) it else it.copy(confirmRemoveKey = false) }; null
        }
        SettingsAction.RemoveKeyClicked -> {
            val current = uiState.value
            if (current.confirmRemoveKey && current.apiKeyConfigured && !current.isSaving) {
                operation("Could not remove API key. Try again.") {
                    repository.removeApiKey()
                    mutableUiState.update { it.copy(confirmRemoveKey = false, apiKeyDraft = "",
                        apiKeyRevealed = false, validationMessage = null) }
                }
            }; null
        }
    }

    private fun operation(failure: String, remote: Boolean = false, block: suspend () -> Unit) {
        // Single writer from this screen; prevent overlapping validation/save/remove.
        if (uiState.value.isSaving) return
        mutableUiState.update { it.copy(isSaving = true, isValidating = remote, apiKeyRevealed = false, errorMessage = null,
            validationMessage = if (remote) null else it.validationMessage) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableUiState.update { it.copy(errorMessage = if (remote) validationError(e) else failure,
                    validationMessage = if (remote) null else it.validationMessage) }
            } finally {
                mutableUiState.update { it.copy(isSaving = false, isValidating = false) }
            }
        }
    }

    private fun validationError(e: Exception): String = when (e) {
        ProviderFailure.Authentication -> "Gemini rejected the API key. Nothing was saved."
        is NoCompatibleModels -> "No compatible Gemini models. Nothing was saved."
        ProviderFailure.Offline -> "No internet connection. Key was not saved."
        ProviderFailure.Timeout -> "Validation timed out. Try again."
        is ProviderFailure.RateLimited -> "Gemini rate limit reached. Try again later."
        is ProviderFailure.ServerError -> "Gemini is temporarily unavailable. Try again later."
        is ProviderFailure.Transport -> "Could not reach Gemini. Check connectivity."
        is ProviderFailure.GeminiApiError -> when (e.category) {
            GeminiApiErrorCategory.INVALID_API_KEY -> "Gemini rejected the API key. Nothing was saved."
            GeminiApiErrorCategory.PERMISSION_DENIED -> "Gemini denied access. Check key permissions."
            GeminiApiErrorCategory.BILLING_REQUIRED -> "Gemini reported a billing restriction."
            GeminiApiErrorCategory.QUOTA_EXCEEDED -> "Gemini quota reached. Review limits."
            else -> "Gemini rejected model discovery. Check the key and try again."
        }
        else -> "Could not validate or save API key. Try again."
    }
}
