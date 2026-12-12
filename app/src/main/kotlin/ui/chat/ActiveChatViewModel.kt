package ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import domain.model.Conversation
import domain.repository.ImageAttachmentRepository
import domain.repository.ImageSource
import ui.chat.model.ChatAttachmentUi
import kotlinx.coroutines.Dispatchers
import domain.model.Role
import domain.model.identity.ConversationId
import domain.model.identity.MessageId
import domain.provider.MentorResponse
import domain.provider.ReasoningEffort
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.catch
import domain.provider.ProviderFailure
import domain.provider.GeminiApiErrorCategory
import platform.connectivity.ConnectivityObserver
import platform.connectivity.AlwaysOnlineConnectivityObserver
import domain.repository.ConversationRepository
import domain.repository.SettingsRepository
import domain.usecase.SendMessageUseCase
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.chat.model.ChatErrorKind
import ui.chat.model.ChatErrorDetails
import ui.chat.model.ConnectivityNotice
import ui.chat.model.ChatRequestState
import ui.chat.model.MessageEditState

class ActiveChatViewModel(
    val conversationId: ConversationId,
    private val repository: ConversationRepository,
    private val settingsRepository: SettingsRepository,
    private val sendMessageUseCase: SendMessageUseCase,
    private val connectivityObserver: ConnectivityObserver = AlwaysOnlineConnectivityObserver,
    initialUiState: ActiveChatUiState = ActiveChatUiState(
        providerConfigured = false,
        attachmentsEnabled = false,
        isOnline = connectivityObserver.isOnline.value,
    ),
    private val newMessageId: () -> MessageId = {
        MessageId(UUID.randomUUID().toString())
    },
) : ViewModel() {

    private val images = (repository as? ImageAttachmentRepository)?.takeIf { it.imagesEnabled }

    private val stateHolder = ActiveChatStateHolder(
        conversationId = conversationId,
        initialConversation = requireNotNull(
            repository.find(conversationId)
        ) {
            "Cannot open unknown or deleted conversation: ${conversationId.value}"
        },
        initialUiState = initialUiState.copy(branchingEnabled = repository.supportsBranching,
            attachmentsEnabled = images != null || initialUiState.attachmentsEnabled,
            attachmentDraft = images?.draftImage(conversationId)?.let { ChatAttachmentUi(it.displayName, it) }
                ?: initialUiState.attachmentDraft),
        onConversationChanged = ::persistConversation,
        onRewriteRequested = ::rewritePersistedMessage,
        newMessageId = newMessageId,
        nextSequence = repository::nextSequence,
    )

    val uiState: StateFlow<ActiveChatUiState> = stateHolder.uiState

    private val mutableConnectivityNotices = MutableSharedFlow<ConnectivityNotice>(extraBufferCapacity = 8)
    val connectivityNotices = mutableConnectivityNotices.asSharedFlow()

    private var requestJob: Job? = null
    private var saveJob: Job? = null
    private var requestVersion = 0L
    private var pendingUserId: MessageId? = stateHolder.currentConversation.messages
        .lastOrNull()?.takeIf { it.role == Role.USER }?.id
    private val branchNavigation = MutableSharedFlow<ConversationId>(extraBufferCapacity = 1)
    val openedBranches = branchNavigation.asSharedFlow()
    private val mutableImageNotices = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val imageNotices = mutableImageNotices.asSharedFlow()

    private suspend fun persistConversation(updated: Conversation) {
        try {
            repository.save(updated)
        } catch (cancelled: CancellationException) {
            val accepted = withContext(NonCancellable) {
                repository.initialize()
                repository.find(conversationId) == updated
            }

            if (!accepted) throw cancelled
        }
    }

    private suspend fun rewritePersistedMessage(
        messageId: MessageId,
        replacementText: String
    ): Conversation {
        try {
            return repository.rewriteUserMessage(
                conversationId = conversationId,
                messageId = messageId,
                replacementText = replacementText
            )
        } catch (cancelled: CancellationException) {
            val expected = stateHolder.currentConversation
                .rewriteUserMessage(
                    messageId = messageId,
                    replacementText = replacementText
                )

            val persisted = withContext(NonCancellable) {
                repository.initialize()
                repository.find(conversationId)
            }

            // Copy-on-write may allocate a new ID/sequence for an inherited message.
            if (persisted == expected || (persisted != null &&
                    persisted.branchTitle == expected.branchTitle &&
                    persisted.messages.dropLast(1) == expected.messages.dropLast(1) &&
                    persisted.messages.lastOrNull()?.let { it.role == Role.USER && it.content == expected.messages.last().content &&
                        it.attachment == expected.messages.last().attachment } == true)) {
                return persisted
            }

            throw cancelled
        }
    }

    init {
        if (pendingUserId != null) stateHolder.setRequestState(ChatRequestState.AwaitingReply)
        viewModelScope.launch {
            var receivedInitial = false
            connectivityObserver.isOnline.collect { online ->
                val previous = uiState.value.isOnline
                stateHolder.setIsOnline(online)
                if (receivedInitial && online != previous) {
                    mutableConnectivityNotices.tryEmit(ConnectivityNotice(online, manualCheck = false))
                }
                receivedInitial = true
            }
        }
        viewModelScope.launch {
            settingsRepository.hasApiKey.collect { configured ->
                stateHolder.setProviderConfigured(configured)
            }
        }
        viewModelScope.launch {
            settingsRepository.generationPreferences(conversationId.value).catch { error ->
                if (error is CancellationException) throw error
                mutableImageNotices.tryEmit("Could not read generation settings.")
            }.collect { stateHolder.setGenerationPreferences(it) }
        }
    }

    fun onAction(action: ActiveChatAction) {
        if ((uiState.value.changingBranch || uiState.value.imageBusy) && action !is ActiveChatAction.DraftChanged) return
        when (action) {
            is ActiveChatAction.BranchMessageClicked -> createBranch(action.messageId)
            ActiveChatAction.RemoveAttachmentClicked -> if (images != null) removeImage() else {
                viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) { stateHolder.onAction(action) }
            }
            ActiveChatAction.SendClicked -> send()
            is ActiveChatAction.ReasoningSelected -> selectGeneration(reasoning = action.level)
            is ActiveChatAction.ModelSelected -> selectGeneration(modelId = action.modelId)

            ActiveChatAction.CheckConnectivityClicked -> checkConnectivity()

            ActiveChatAction.RetryClicked -> retry()

            ActiveChatAction.StopClicked -> stop()

            ActiveChatAction.ConfirmRewriteClicked -> {
                if (uiState.value.modelSelectionRequired || uiState.value.reasoningSelectionBusy) {
                    mutableImageNotices.tryEmit("Select an available model before rewriting.")
                    return
                }
                val confirmation = uiState.value.editState as? MessageEditState.ConfirmRewrite ?: return
                if (stateHolder.isPersisting || saveJob?.isActive == true) return
                if (!connectivityObserver.refresh()) {
                    stateHolder.setIsOnline(false)
                    mutableConnectivityNotices.tryEmit(ConnectivityNotice(false, manualCheck = true))
                    return
                }
                saveJob = viewModelScope.launch(
                    start = CoroutineStart.UNDISPATCHED
                ) {
                    val before = stateHolder.currentConversation

                    try {
                        // Read the current key before any destructive local mutation.
                        val hasKey = !settingsRepository.getApiKey().isNullOrBlank()
                        if (uiState.value.editState != confirmation) return@launch
                        if (!hasKey) {
                            stateHolder.setProviderConfigured(false)
                            stateHolder.onAction(ActiveChatAction.ReturnToEditClicked)
                            return@launch
                        }

                        // Rewrite is persisted and reloaded first.
                        stateHolder.onAction(action)

                        if (before != stateHolder.currentConversation) {
                            // Ensure a previously cancelled request has
                            // finished before generating the new response.
                            requestJob?.join()

                            val last = stateHolder.currentConversation
                                .messages.lastOrNull()

                            pendingUserId = null

                            if (last?.role == Role.USER) {
                                pendingUserId = last.id

                                // Generates the replacement MODEL reply
                                // using the persisted rewritten history.
                                requestReply(last.id)
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        if (uiState.value.editState == confirmation) {
                            stateHolder.onAction(ActiveChatAction.ReturnToEditClicked)
                        }
                        stateHolder.setRequestState(
                            ChatRequestState.Error(ChatErrorKind.LOCAL_STORAGE)
                        )
                    }
                }
            }

            else -> {
                viewModelScope.launch(
                    start = CoroutineStart.UNDISPATCHED
                ) {
                    stateHolder.onAction(action)
                }
            }
        }
    }

    private fun selectGeneration(modelId: String? = null, reasoning: ui.chat.model.ReasoningLevelUi? = null) {
        val state = uiState.value
        if (!state.providerConfigured || state.isGenerating || state.changingBranch || state.imageBusy ||
            state.reasoningSelectionBusy || state.editState !is MessageEditState.None ||
            stateHolder.isPersisting || saveJob?.isActive == true || requestJob?.isCompleted == false ||
            (modelId != null && modelId !in state.availableModelIds) ||
            (reasoning != null && reasoning !in state.supportedReasoningLevels)) return
        stateHolder.setReasoningSelectionBusy(true)
        saveJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                if (modelId != null) settingsRepository.selectModel(conversationId.value, modelId)
                else if (reasoning != null) settingsRepository.selectReasoning(conversationId.value, ReasoningEffort.valueOf(reasoning.name))
                stateHolder.setGenerationPreferences(settingsRepository.generationPreferences(conversationId.value).first())
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { mutableImageNotices.tryEmit("Could not save conversation model or reasoning.") }
            finally { stateHolder.setReasoningSelectionBusy(false) }
        }
    }

    fun canPickImage(): Boolean = images != null && !uiState.value.isGenerating && !uiState.value.changingBranch &&
        !uiState.value.imageBusy && uiState.value.editState is MessageEditState.None && !stateHolder.isPersisting &&
        saveJob?.isActive != true && requestJob?.isCompleted != false && viewModelScope.isActive

    fun acceptImage(source: ImageSource) {
        if (!canPickImage()) { source.dispose(); return }
        val store = requireNotNull(images)
        val expected = uiState.value.attachmentDraft?.image
        changeImage("Could not attach image. Use a JPEG, PNG or WebP up to 8 MiB.") {
            try { store.stageImage(conversationId, expected, source) }
            finally { withContext(NonCancellable + Dispatchers.IO) { source.dispose() } }
        }
    }

    private fun removeImage() {
        if (!canPickImage()) return
        val expected = uiState.value.attachmentDraft?.image ?: return
        changeImage("Could not remove attachment.") { requireNotNull(images).removeImage(conversationId, expected) }
    }

    private fun changeImage(failureMessage: String, operation: suspend () -> Unit) {
        stateHolder.setImageBusy(true)
        saveJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try { operation() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { mutableImageNotices.tryEmit(failureMessage) }
            finally {
                try {
                    withContext(NonCancellable) { repository.initialize() }
                    stateHolder.setImageDraft(images?.draftImage(conversationId))
                } catch (_: Exception) {
                    mutableImageNotices.tryEmit("Could not reload attachment state.")
                } finally { stateHolder.setImageBusy(false) }
            }
        }
    }

    private fun createBranch(messageId: String) {
        val state = uiState.value
        if (!state.branchingEnabled || state.isGenerating || state.changingBranch ||
            state.editState !is MessageEditState.None || stateHolder.isPersisting ||
            saveJob?.isActive == true || requestJob?.isCompleted == false) return
        val expected = stateHolder.currentConversation
        stateHolder.setChangingBranch(true)
        saveJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val branch = repository.branchFrom(expected, MessageId(messageId))
                try {
                    settingsRepository.copyGenerationOptions(conversationId.value, branch.id.value)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { mutableImageNotices.tryEmit("Branch created; model preferences could not be copied.") }
                branchNavigation.tryEmit(branch.id)
            } catch (e: CancellationException) {
                // A local transaction may already have committed; refresh history, never replay navigation.
                withContext(NonCancellable) { repository.initialize() }
                throw e
            } catch (_: Exception) {
                stateHolder.setRequestState(ChatRequestState.Error(ChatErrorKind.LOCAL_STORAGE))
            } finally {
                stateHolder.setChangingBranch(false)
            }
        }
    }

    private fun checkConnectivity() {
        val online = connectivityObserver.refresh()
        stateHolder.setIsOnline(online)
        mutableConnectivityNotices.tryEmit(ConnectivityNotice(online, manualCheck = true))
    }

    private fun send() {
        if (!connectivityObserver.refresh()) {
            stateHolder.setIsOnline(false)
            return
        }
        if (
            saveJob?.isActive == true ||
            requestJob?.isCompleted == false ||
            !uiState.value.canSend
        ) return

        saveJob = viewModelScope.launch(
            start = CoroutineStart.UNDISPATCHED
        ) {
            try {
                val previousLastId =
                    stateHolder.currentConversation.messages
                        .lastOrNull()?.id

                stateHolder.onAction(
                    ActiveChatAction.SendClicked
                )

                val last =
                    stateHolder.currentConversation.messages
                        .lastOrNull() ?: return@launch

                if (
                    last.id == previousLastId ||
                    last.role != Role.USER
                ) return@launch

                pendingUserId = last.id

                requestReply(last.id)

            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                stateHolder.setRequestState(
                    ChatRequestState.Error(ChatErrorKind.LOCAL_STORAGE)
                )
            }
        }
    }

    private fun retry() {
        if (uiState.value.modelSelectionRequired || uiState.value.reasoningSelectionBusy) {
            mutableImageNotices.tryEmit("Select an available model before retrying.")
            return
        }
        if (!connectivityObserver.refresh()) {
            stateHolder.setIsOnline(false)
            return
        }
        if (
            stateHolder.isPersisting ||
            uiState.value.editState !is MessageEditState.None ||
            saveJob?.isActive == true
        ) return

        if (
            uiState.value.requestState !is ChatRequestState.Error &&
            uiState.value.requestState !is ChatRequestState.Stopped &&
            uiState.value.requestState !is ChatRequestState.AwaitingReply
        ) return

        val id = pendingUserId ?: return
        val previousRequest = requestJob
        if (previousRequest?.isCompleted == false) {
            if (uiState.value.requestState !is ChatRequestState.Stopped) return
            // Reserve the action while Stop finishes, then recheck the current chat state.
            saveJob = viewModelScope.launch {
                previousRequest.join()
                saveJob = null
                retry()
            }
            return
        }

        requestReply(id)
    }

    private fun stop() {
        val job = requestJob ?: return

        if (!job.isActive) return

        requestVersion++
        job.cancel()

        stateHolder.setRequestState(
            ChatRequestState.Stopped
        )
    }

    private fun discardObsoleteRequest() {
        val persisted = repository.find(conversationId)
        if (persisted != null) stateHolder.reconcileConversation(persisted)
        pendingUserId = persisted?.messages?.lastOrNull()
            ?.takeIf { it.role == Role.USER }?.id
        stateHolder.setRequestState(
            if (persisted != null && pendingUserId == null) ChatRequestState.Idle
            else ChatRequestState.Error(ChatErrorKind.PROTOCOL)
        )
    }

    private fun conversationIsCurrentAfterFailure(): Boolean = try {
        if (repository.find(conversationId)?.messages != stateHolder.currentConversation.messages) {
            discardObsoleteRequest()
            false
        } else {
            true
        }
    } catch (_: Exception) {
        stateHolder.setRequestState(ChatRequestState.Error(ChatErrorKind.LOCAL_STORAGE))
        false
    }

    private fun requestReply(userId: MessageId) {
        if (!connectivityObserver.isOnline.value) {
            stateHolder.setIsOnline(false)
            stateHolder.setRequestState(ChatRequestState.Error(ChatErrorKind.OFFLINE))
            return
        }
        if (
            !viewModelScope.isActive ||
            requestJob?.isCompleted == false
        ) return

        val version = ++requestVersion

        stateHolder.setRequestState(
            ChatRequestState.Generating
        )

        requestJob = viewModelScope.launch {
            var providerCallInProgress = false
            try {
                // Reload committed conversation history from Room.
                repository.initialize()

                if (
                    !currentCoroutineContext().isActive ||
                    version != requestVersion
                ) return@launch

                val history = repository.find(conversationId)
                    ?.messages
                    ?.toList()
                if (history == null) {
                    // The conversation disappeared while the request was starting.
                    // A current ViewModel must not remain stuck in Generating.
                    if (currentCoroutineContext().isActive && version == requestVersion) {
                        discardObsoleteRequest()
                    }
                    return@launch
                }

                if (
                    history.lastOrNull()?.id != userId ||
                    history.lastOrNull()?.role != Role.USER ||
                    stateHolder.currentConversation.messages != history
                ) {
                    discardObsoleteRequest()
                    return@launch
                }

                providerCallInProgress = true
                var completedText: String? = null

                sendMessageUseCase.generateResponse(history, conversationId.value).collect { event ->
                    if (!currentCoroutineContext().isActive || version != requestVersion) {
                        throw CancellationException("Obsolete mentor request")
                    }
                    if (repository.find(conversationId)?.messages != history ||
                        stateHolder.currentConversation.messages != history
                    ) {
                        discardObsoleteRequest()
                        throw CancellationException("Conversation changed")
                    }
                    if (completedText != null) throw ProviderFailure.Protocol()

                    when (event) {
                        is MentorResponse.ContentUpdated ->
                            stateHolder.updateStreamingText(event.text)
                        is MentorResponse.Completed ->
                            completedText = event.text
                    }
                }

                val reply = completedText?.takeIf { it.isNotBlank() }
                    ?: throw ProviderFailure.Protocol()
                providerCallInProgress = false

                // Cancellation/version mismatch is owned by Stop or ViewModel teardown.
                // Do not publish a stale completion or overwrite its terminal state.
                if (
                    !currentCoroutineContext().isActive ||
                    version != requestVersion
                ) return@launch

                // The response belongs to an obsolete conversation snapshot.
                // Discard it and leave Generating deterministically.
                if (
                    repository.find(conversationId)?.messages != history ||
                    stateHolder.currentConversation.messages != history
                ) {
                    discardObsoleteRequest()
                    return@launch
                }

                if (stateHolder.appendModelReply(reply)) {
                    pendingUserId = null

                    stateHolder.setRequestState(
                        ChatRequestState.Idle
                    )
                } else {
                    stateHolder.setRequestState(
                        ChatRequestState.Error(
                            ChatErrorKind.PROTOCOL
                        )
                    )
                }

            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ProviderFailure) {
                if (version == requestVersion) {
                    if (!conversationIsCurrentAfterFailure()) return@launch
                    stateHolder.setRequestState(
                        ChatRequestState.Error(
                            failure.toChatErrorKind(),
                            failure.toChatErrorDetails()
                        )
                    )
                }
            } catch (_: Exception) {
                if (version == requestVersion) {
                    if (!conversationIsCurrentAfterFailure()) return@launch
                    stateHolder.setRequestState(
                        ChatRequestState.Error(
                            if (providerCallInProgress) ChatErrorKind.GENERIC_PROVIDER_ERROR
                            else ChatErrorKind.LOCAL_STORAGE
                        )
                    )
                }
            }
        }
    }

    private fun ProviderFailure.toChatErrorDetails(): ChatErrorDetails? = when (this) {
        is ProviderFailure.GeminiApiError -> ChatErrorDetails(httpStatus, apiStatus, reason)
        is ProviderFailure.HttpError -> ChatErrorDetails(httpStatus = statusCode)
        is ProviderFailure.ServerError -> ChatErrorDetails(httpStatus = statusCode)
        else -> null
    }

    private fun ProviderFailure.toChatErrorKind(): ChatErrorKind =
        when (this) {
            is ProviderFailure.GeminiApiError -> when (category) {
                GeminiApiErrorCategory.INVALID_API_KEY -> ChatErrorKind.INVALID_API_KEY
                GeminiApiErrorCategory.PERMISSION_DENIED -> ChatErrorKind.PERMISSION_DENIED
                GeminiApiErrorCategory.BILLING_REQUIRED -> ChatErrorKind.BILLING_REQUIRED
                GeminiApiErrorCategory.MODEL_UNAVAILABLE -> ChatErrorKind.MODEL_UNAVAILABLE
                GeminiApiErrorCategory.INVALID_REQUEST -> ChatErrorKind.INVALID_REQUEST
                GeminiApiErrorCategory.QUOTA_EXCEEDED -> ChatErrorKind.QUOTA_EXCEEDED
            }

            is ProviderFailure.LocalAttachment -> ChatErrorKind.LOCAL_ATTACHMENT

            ProviderFailure.ModelUnavailable -> ChatErrorKind.MODEL_UNAVAILABLE

            ProviderFailure.Offline ->
                ChatErrorKind.OFFLINE

            ProviderFailure.Authentication ->
                ChatErrorKind.INVALID_API_KEY

            is ProviderFailure.RateLimited ->
                ChatErrorKind.RATE_LIMITED

            is ProviderFailure.ServerError ->
                ChatErrorKind.SERVER_UNAVAILABLE

            ProviderFailure.Timeout ->
                ChatErrorKind.TIMEOUT

            is ProviderFailure.Transport ->
                ChatErrorKind.TRANSPORT

            is ProviderFailure.Protocol ->
                ChatErrorKind.PROTOCOL

            is ProviderFailure.ContentBlocked ->
                ChatErrorKind.CONTENT_BLOCKED

            is ProviderFailure.ResponseTruncated ->
                ChatErrorKind.RESPONSE_TRUNCATED

            is ProviderFailure.HttpError ->
                ChatErrorKind.GENERIC_PROVIDER_ERROR
        }
}
